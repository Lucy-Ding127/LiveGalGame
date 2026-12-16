package com.jstone.livegalgame.ai

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/**
 * 云端语音识别：和 AI 分析共用同一个渠道（Base URL + API Key）。
 * 麦克风常驻监听，能量 VAD 切句：停顿约 700ms 判定一句说完，
 * 整句音频发到同一接口的 /audio/transcriptions 转文字。
 * 渠道需要支持语音转写接口（如硅基流动、OpenAI）；DeepSeek 官方接口没有转写。
 */
class AsrEngine(
    private val scope: CoroutineScope,
    private val configProvider: () -> AiConfig,
    private val onSpeechStart: () -> Unit,
    private val onSentence: (String) -> Unit,
    private val onError: (String) -> Unit
) {
    @Volatile private var running = false
    private var job: Job? = null

    fun start() {
        if (running) return
        running = true
        job = scope.launch(Dispatchers.IO) { recordLoop() }
    }

    fun stop() {
        running = false
        job?.cancel()
        job = null
    }

    @SuppressLint("MissingPermission")
    private suspend fun recordLoop() {
        val sampleRate = 16000
        val minBuffer = AudioRecord.getMinBufferSize(
            sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION, sampleRate,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuffer, sampleRate)
            )
        } catch (e: Exception) {
            withContext(Dispatchers.Main) { onError("麦克风初始化失败：${e.message}") }
            return
        }
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            withContext(Dispatchers.Main) { onError("麦克风初始化失败") }
            recorder.release()
            return
        }
        recorder.startRecording()
        val chunk = ShortArray(320) // 20ms
        val preRoll = ArrayDeque<ShortArray>()
        var segment: ByteArrayOutputStream? = null
        var silenceMs = 0
        var speechMs = 0
        var noiseFloor = 300.0
        try {
            while (running) {
                val read = recorder.read(chunk, 0, chunk.size)
                if (read <= 0) continue
                var sum = 0.0
                for (i in 0 until read) sum += chunk[i].toDouble() * chunk[i]
                val rms = sqrt(sum / read)
                val threshold = maxOf(700.0, noiseFloor * 3.0)
                if (segment == null) {
                    // 更新噪声底（只在没说话时慢慢跟随环境）
                    noiseFloor = noiseFloor * 0.98 + rms * 0.02
                    preRoll.addLast(chunk.copyOf(read))
                    while (preRoll.size > 15) preRoll.removeFirst() // 300ms 预录
                    if (rms > threshold) {
                        segment = ByteArrayOutputStream()
                        preRoll.forEach { writePcm(segment, it, it.size) }
                        preRoll.clear()
                        silenceMs = 0
                        speechMs = 0
                        withContext(Dispatchers.Main) { onSpeechStart() }
                    }
                } else {
                    writePcm(segment, chunk, read)
                    speechMs += 20
                    if (rms > threshold) silenceMs = 0 else silenceMs += 20
                    if (silenceMs >= 700 || speechMs >= 15000) {
                        val wav = toWav(segment.toByteArray(), sampleRate)
                        segment = null
                        if (speechMs - silenceMs >= 400) {
                            transcribe(wav)
                        }
                    }
                }
            }
        } finally {
            runCatching { recorder.stop() }
            recorder.release()
        }
    }

    private fun writePcm(out: ByteArrayOutputStream, data: ShortArray, count: Int) {
        val buf = ByteBuffer.allocate(count * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until count) buf.putShort(data[i])
        out.write(buf.array())
    }

    private fun toWav(pcm: ByteArray, sampleRate: Int): ByteArray {
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray())
        header.putInt(36 + pcm.size)
        header.put("WAVE".toByteArray())
        header.put("fmt ".toByteArray())
        header.putInt(16)
        header.putShort(1) // PCM
        header.putShort(1) // mono
        header.putInt(sampleRate)
        header.putInt(sampleRate * 2)
        header.putShort(2)
        header.putShort(16)
        header.put("data".toByteArray())
        header.putInt(pcm.size)
        return header.array() + pcm
    }

    private fun transcribe(wav: ByteArray) {
        val config = configProvider()
        if (config.apiKey.isBlank()) return
        scope.launch(Dispatchers.IO) {
            try {
                val text = AiAnalyzer.transcribe(config, wav)
                if (text.isNotBlank()) {
                    withContext(Dispatchers.Main) { onSentence(text.trim()) }
                }
            } catch (e: Exception) {
                Log.e("AsrEngine", "transcribe failed", e)
                withContext(Dispatchers.Main) {
                    onError(e.message ?: "语音识别失败")
                }
            }
        }
    }
}
