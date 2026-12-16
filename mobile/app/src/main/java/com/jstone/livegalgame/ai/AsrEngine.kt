package com.jstone.livegalgame.ai

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import com.k2fsa.sherpa.onnx.EndpointConfig
import com.k2fsa.sherpa.onnx.EndpointRule
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 内置离线语音识别：sherpa-onnx 流式 Zipformer 中文模型（int8），
 * 模型随 APK 打包，不用联网、不用 Key。常驻监听，实时出字幕，
 * 停顿判定一句说完后回调整句。AI 分析仍走用户配置的渠道。
 */
class AsrEngine(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onPartial: (String) -> Unit,
    private val onSentence: (String) -> Unit,
    private val onError: (String) -> Unit
) {
    @Volatile private var running = false
    private var job: Job? = null
    private var recognizer: OnlineRecognizer? = null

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

    private fun initRecognizer(): OnlineRecognizer {
        recognizer?.let { return it }
        val config = OnlineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = 16000, featureDim = 80),
            modelConfig = OnlineModelConfig(
                transducer = OnlineTransducerModelConfig(
                    encoder = "asr/encoder.int8.onnx",
                    decoder = "asr/decoder.onnx",
                    joiner = "asr/joiner.int8.onnx"
                ),
                tokens = "asr/tokens.txt",
                numThreads = 2,
                provider = "cpu",
                modelType = "zipformer2"
            ),
            endpointConfig = EndpointConfig(
                rule1 = EndpointRule(false, 2.4f, 0.0f),
                rule2 = EndpointRule(true, 0.8f, 0.0f),
                rule3 = EndpointRule(false, 0.0f, 20.0f)
            ),
            enableEndpoint = true,
            decodingMethod = "greedy_search"
        )
        return OnlineRecognizer(assetManager = context.assets, config = config)
            .also { recognizer = it }
    }

    @SuppressLint("MissingPermission")
    private suspend fun recordLoop() {
        val rec = try {
            initRecognizer()
        } catch (e: Exception) {
            Log.e("AsrEngine", "init failed", e)
            withContext(Dispatchers.Main) {
                onError("语音模型加载失败：${e.message}")
            }
            return
        }
        val sampleRate = 16000
        val minBuffer = AudioRecord.getMinBufferSize(
            sampleRate, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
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
        val stream = rec.createStream()
        val buffer = ShortArray(1600) // 100ms
        var lastPartial = ""
        try {
            while (running) {
                val read = recorder.read(buffer, 0, buffer.size)
                if (read <= 0) continue
                val samples = FloatArray(read) { buffer[it] / 32768.0f }
                stream.acceptWaveform(samples, sampleRate)
                while (rec.isReady(stream)) rec.decode(stream)
                val text = rec.getResult(stream).text.trim()
                val endpoint = rec.isEndpoint(stream)
                if (endpoint) {
                    rec.reset(stream)
                    lastPartial = ""
                    if (text.isNotBlank()) {
                        withContext(Dispatchers.Main) { onSentence(text) }
                    }
                } else if (text.isNotBlank() && text != lastPartial) {
                    lastPartial = text
                    withContext(Dispatchers.Main) { onPartial(text) }
                }
            }
        } finally {
            runCatching { recorder.stop() }
            recorder.release()
            stream.release()
        }
    }
}
