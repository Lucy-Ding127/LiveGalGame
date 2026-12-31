package com.jstone.livegalgame.ai

import android.content.Context
import android.util.Log
import com.k2fsa.sherpa.onnx.OfflinePunctuation
import com.k2fsa.sherpa.onnx.OfflinePunctuationConfig
import com.k2fsa.sherpa.onnx.OfflinePunctuationModelConfig
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractor
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractorConfig
import kotlin.math.sqrt

/**
 * 标点恢复（ct-transformer 中英 int8）与声纹（3D-Speaker CAM++ 中文）。
 * 模型随 APK 打包；加载失败一律降级为原样，不影响识别主流程。
 */
object SpeechExtras {
    private var punctuation: OfflinePunctuation? = null
    private var punctuationFailed = false
    private var extractor: SpeakerEmbeddingExtractor? = null
    private var extractorFailed = false

    @Synchronized
    private fun punctuation(context: Context): OfflinePunctuation? {
        if (punctuationFailed) return null
        if (punctuation == null) {
            punctuation = runCatching {
                OfflinePunctuation(
                    assetManager = context.assets,
                    config = OfflinePunctuationConfig(
                        model = OfflinePunctuationModelConfig(
                            ctTransformer = "punct/model.int8.onnx",
                            numThreads = 1,
                            provider = "cpu"
                        )
                    )
                )
            }.onFailure {
                Log.e("SpeechExtras", "punctuation init failed", it)
                punctuationFailed = true
            }.getOrNull()
        }
        return punctuation
    }

    fun addPunctuation(context: Context, text: String): String {
        val engine = punctuation(context) ?: return text
        val out = synchronized(engine) { engine.addPunctuation(text) }
        return out.ifBlank { text }
    }

    @Synchronized
    private fun extractor(context: Context): SpeakerEmbeddingExtractor? {
        if (extractorFailed) return null
        if (extractor == null) {
            extractor = runCatching {
                SpeakerEmbeddingExtractor(
                    assetManager = context.assets,
                    config = SpeakerEmbeddingExtractorConfig(
                        model = "speaker/model.onnx",
                        numThreads = 1,
                        provider = "cpu"
                    )
                )
            }.onFailure {
                Log.e("SpeechExtras", "speaker init failed", it)
                extractorFailed = true
            }.getOrNull()
        }
        return extractor
    }

    /** 从一段 16kHz 单声道采样算声纹向量；失败返回 null。 */
    fun embedding(context: Context, audio: FloatArray): FloatArray? {
        val engine = extractor(context) ?: return null
        return runCatching {
            synchronized(engine) {
                val stream = engine.createStream()
                try {
                    stream.acceptWaveform(audio, 16000)
                    stream.inputFinished()
                    if (!engine.isReady(stream)) return null
                    engine.compute(stream)
                } finally {
                    stream.release()
                }
            }
        }.onFailure { Log.e("SpeechExtras", "embedding failed", it) }.getOrNull()
    }

    /** 与本人声纹余弦相似度 >= 0.55 判「我」，否则「对方」。 */
    fun speakerLabel(context: Context, mine: FloatArray, audio: FloatArray): String? {
        val current = embedding(context, audio) ?: return null
        if (current.size != mine.size) return null
        var dot = 0.0
        var normA = 0.0
        var normB = 0.0
        for (i in current.indices) {
            dot += current[i] * mine[i]
            normA += current[i] * current[i]
            normB += mine[i] * mine[i]
        }
        if (normA <= 0 || normB <= 0) return null
        val similarity = dot / (sqrt(normA) * sqrt(normB))
        return if (similarity >= 0.55) "我" else "对方"
    }
}
