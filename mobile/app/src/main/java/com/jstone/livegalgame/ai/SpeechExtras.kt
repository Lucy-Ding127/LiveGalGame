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

    /** 两个声纹向量的余弦相似度；维度不一致或零向量返回 null。 */
    fun cosine(a: FloatArray, b: FloatArray): Double? {
        if (a.size != b.size || a.isEmpty()) return null
        var dot = 0.0
        var normA = 0.0
        var normB = 0.0
        for (i in a.indices) {
            dot += a[i] * b[i]
            normA += a[i] * a[i]
            normB += b[i] * b[i]
        }
        if (normA <= 0 || normB <= 0) return null
        return dot / (sqrt(normA) * sqrt(normB))
    }

    /** 这段音频与本人声纹的相似度（0~1 附近）；算不出返回 null。 */
    fun similarity(context: Context, mine: FloatArray, audio: FloatArray): Double? {
        val current = embedding(context, audio) ?: return null
        return cosine(current, mine)
    }

    /** 与本人声纹余弦相似度 >= 阈值判「我」，否则「对方」。 */
    fun speakerLabel(
        context: Context, mine: FloatArray, audio: FloatArray,
        threshold: Double = 0.55
    ): String? {
        val similarity = similarity(context, mine, audio) ?: return null
        return if (similarity >= threshold) "我" else "对方"
    }

    data class EnrollResult(
        val embedding: FloatArray,
        /** 各句与平均声纹的平均相似度，越高说明这次录得越稳。 */
        val selfSimilarity: Double,
        val segmentCount: Int
    )

    /**
     * 多句录入：每句单独提 embedding、各自归一化后按时长加权平均，
     * 再归一化存为本人声纹。比整段拼起来提一次更稳——某一句读错、
     * 咳嗽或有杂音只占一票，不会把整段向量带偏。
     */
    fun enrollEmbedding(context: Context, segments: List<FloatArray>): EnrollResult? {
        val usable = segments.filter { it.size >= 12000 } // 至少 0.75 秒
        if (usable.isEmpty()) return null
        val vectors = usable.mapNotNull { segment ->
            val raw = embedding(context, segment) ?: return@mapNotNull null
            var norm = 0.0
            raw.forEach { norm += it * it }
            if (norm <= 0) return@mapNotNull null
            val scale = (1.0 / sqrt(norm)).toFloat()
            // 时长权重开平方封顶：长句多占一点，但不压过其他句
            val weight = sqrt(segment.size / 16000.0).coerceIn(0.7, 1.6)
            Triple(FloatArray(raw.size) { raw[it] * scale }, weight, segment.size)
        }
        if (vectors.isEmpty()) return null
        val dim = vectors[0].first.size
        if (vectors.any { it.first.size != dim }) return null
        val average = DoubleArray(dim)
        var totalWeight = 0.0
        for ((vector, weight, _) in vectors) {
            totalWeight += weight
            for (i in 0 until dim) average[i] += vector[i] * weight
        }
        var norm = 0.0
        for (i in 0 until dim) {
            average[i] /= totalWeight
            norm += average[i] * average[i]
        }
        if (norm <= 0) return null
        val centroid = FloatArray(dim) { (average[it] / sqrt(norm)).toFloat() }
        val selfSimilarity = vectors
            .mapNotNull { cosine(it.first, centroid) }
            .average()
        return EnrollResult(centroid, selfSimilarity, vectors.size)
    }

    data class Quality(val severe: Boolean, val message: String)

    /**
     * 录入质量检查（用含停顿的整段录音估底噪）。
     * severe=true 时不保存、提示重录，旧声纹保持不动。
     */
    fun qualityWarning(audio: FloatArray): Quality? {
        if (audio.isEmpty()) return Quality(true, "没录到声音，检查麦克风权限后重录")
        var sumSquares = 0.0
        var clipped = 0
        for (sample in audio) {
            sumSquares += sample * sample
            if (kotlin.math.abs(sample) >= 0.98f) clipped++
        }
        val rms = sqrt(sumSquares / audio.size)
        val clipRatio = clipped.toDouble() / audio.size
        // 20ms 一帧的帧能量，用低分位估底噪、高分位估说话音量
        val frame = 320
        val frameRms = ArrayList<Double>()
        var i = 0
        while (i + frame <= audio.size) {
            var acc = 0.0
            for (j in i until i + frame) acc += audio[j] * audio[j]
            frameRms.add(sqrt(acc / frame))
            i += frame
        }
        if (frameRms.isEmpty()) return Quality(true, "录得太短，照着念完四句再结束")
        frameRms.sort()
        val noiseFloor = frameRms[(frameRms.size * 0.10).toInt().coerceIn(0, frameRms.size - 1)]
        val speechLevel = frameRms[(frameRms.size * 0.90).toInt().coerceIn(0, frameRms.size - 1)]
        if (speechLevel < 0.02 || rms < 0.008) {
            return Quality(true, "声音太小了，离手机近一点、正常音量重录")
        }
        if (clipRatio > 0.01) {
            return Quality(true, "声音太大爆音了，离手机远一点重录")
        }
        if (noiseFloor > 0.025 && speechLevel < noiseFloor * 3) {
            return Quality(true, "周围太吵了，换个安静点的地方重录")
        }
        if (rms < 0.02) return Quality(false, "声音偏小，下次离近一点会更准")
        if (clipRatio > 0.001) return Quality(false, "有一点爆音，下次离远一点会更准")
        if (noiseFloor > 0.015) return Quality(false, "背景有点吵，安静环境录会更准")
        return null
    }
}
