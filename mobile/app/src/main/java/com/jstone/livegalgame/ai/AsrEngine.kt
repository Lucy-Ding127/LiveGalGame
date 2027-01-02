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
    // 整句回调带上这句的原始采样（16kHz，未经 AGC），供声纹判断用；
    // 必须与录入声纹同一条管道，喂 AGC 后的音频会系统性拉低相似度
    private val onSentence: (String, FloatArray) -> Unit,
    private val onError: (String) -> Unit,
    // 热词（sherpa 格式，每行一个词）；非空时改 beam search 解码
    private val hotwords: String = ""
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
            decodingMethod = if (hotwords.isBlank()) "greedy_search"
                else "modified_beam_search",
            maxActivePaths = 4,
            hotwordsScore = 2.0f
        )
        return OnlineRecognizer(assetManager = context.assets, config = config)
            .also { recognizer = it }
    }

    private fun initRecognizerFallback(): OnlineRecognizer {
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
            // 热词格式不对等原因导致初始化失败时，降级无热词重试，别整机哑掉
            if (hotwords.isNotBlank()) {
                Log.e("AsrEngine", "hotwords init failed, fallback", e)
                recognizer = null
                try {
                    initRecognizerFallback()
                } catch (e2: Exception) {
                    withContext(Dispatchers.Main) {
                        onError("语音模型加载失败：${e2.message}")
                    }
                    return
                }
            } else {
            Log.e("AsrEngine", "init failed", e)
                withContext(Dispatchers.Main) {
                    onError("语音模型加载失败：${e.message}")
                }
                return
            }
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
        val stream = rec.createStream(hotwords)
        val buffer = ShortArray(1600) // 100ms
        // Rust 管道输出缓冲复用同一数组，长开监听不反复分配
        val processed = FloatArray(1600)
        // 只用来在句末清空 Rust 环形缓冲（内容不用，声纹走原始音频）
        val drainBuffer = FloatArray(1)
        RustAudio.reset()
        var lastPartial = ""
        // 声纹用原始采样：与录入完全同管道（16kHz、PCM16/32768、未经
        // AGC/DC/软限幅），上限 20 秒。识别喂流仍走 Rust AGC 管道。
        val rawUtterance = ArrayList<Float>(16000 * 4)
        try {
            while (running) {
                val read = recorder.read(buffer, 0, buffer.size)
                if (read <= 0) continue
                // 识别喂流走 Rust 管道（直流阻断/AGC/软限幅/环形缓冲）；
                // 失败回退纯 Kotlin 转换，行为与旧版一致
                val raw = FloatArray(read) { buffer[it] / 32768.0f }
                if (rawUtterance.size < 16000 * 20) {
                    raw.forEach { rawUtterance.add(it) }
                }
                val written = RustAudio.process(buffer, read, sampleRate, processed)
                val samples = if (written > 0) {
                    processed.copyOf(written)
                } else {
                    raw
                }
                stream.acceptWaveform(samples, sampleRate)
                while (rec.isReady(stream)) rec.decode(stream)
                val text = rec.getResult(stream).text.trim()
                val endpoint = rec.isEndpoint(stream)
                if (endpoint) {
                    rec.reset(stream)
                    lastPartial = ""
                    // 清空 Rust 环形缓冲防跨句串扰；声纹音频用原始采样
                    RustAudio.takeUtterance(drainBuffer)
                    val audio = FloatArray(rawUtterance.size) { rawUtterance[it] }
                    rawUtterance.clear()
                    if (text.isNotBlank()) {
                        withContext(Dispatchers.Main) { onSentence(text, audio) }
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
