package com.jstone.livegalgame.ai

import android.content.Context
import android.util.Base64
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.SecureRandom

/** v1.10 新增设置的存取：热词、标点、声纹、远程。 */
object GalSettings {
    private const val PREFS = "gal_settings"

    fun hotwords(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString("hotwords", "") ?: ""

    fun punctuation(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean("punctuation", true)

    fun remoteEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean("remote_enabled", false)

    fun remoteToken(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        var token = prefs.getString("remote_token", "") ?: ""
        if (token.isBlank()) {
            val bytes = ByteArray(18)
            SecureRandom().nextBytes(bytes)
            token = Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP)
                .trimEnd('=')
            prefs.edit().putString("remote_token", token).apply()
        }
        return token
    }

    fun authKey(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString("ts_auth_key", "") ?: ""

    fun save(
        context: Context, hotwords: String, punctuation: Boolean,
        remoteEnabled: Boolean, authKey: String
    ) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("hotwords", hotwords.trim())
            .putBoolean("punctuation", punctuation)
            .putBoolean("remote_enabled", remoteEnabled)
            .putString("ts_auth_key", authKey.trim())
            .apply()
    }

    /** 热词转 sherpa 格式：中文按字空格分隔，每行一个词带分数。 */
    fun hotwordsForSherpa(context: Context): String =
        hotwords(context).lines().map { it.trim() }.filter { it.isNotBlank() }
            .joinToString("\n") { word ->
                word.toCharArray().joinToString(" ") + " :2.0"
            }

    fun saveEmbedding(context: Context, embedding: FloatArray) {
        val buffer = ByteBuffer.allocate(embedding.size * 4)
            .order(ByteOrder.LITTLE_ENDIAN)
        embedding.forEach { buffer.putFloat(it) }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(
                "speaker_embedding",
                Base64.encodeToString(buffer.array(), Base64.NO_WRAP)
            ).apply()
    }

    fun loadEmbedding(context: Context): FloatArray? {
        val encoded = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString("speaker_embedding", null) ?: return null
        return runCatching {
            val bytes = Base64.decode(encoded, Base64.NO_WRAP)
            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            FloatArray(bytes.size / 4) { buffer.getFloat(it * 4) }
        }.getOrNull()
    }

    fun clearEmbedding(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove("speaker_embedding").apply()
    }
}

/**
 * 主界面、悬浮窗、远程接口共享的同一份状态。
 * 谁在监听谁往里写，另外两边只读展示，避免三处各记一份对不上。
 */
object GalState {
    val sentences = mutableStateListOf<String>()
    val partial = mutableStateOf("")
    val options = mutableStateOf<List<AiOption>>(emptyList())
    val affection = mutableStateOf(0.5f)
    val listening = mutableStateOf(false)
    val overlayActive = mutableStateOf(false)
    val error = mutableStateOf<String?>(null)
    val remoteStatus = mutableStateOf("未开启")
    val remoteAuthUrl = mutableStateOf<String?>(null)

    /** 整句后处理：标点恢复 + 声纹标签。任何一步失败都原样返回，绝不丢句。 */
    fun processSentence(context: Context, text: String, audio: FloatArray?): String {
        var result = text.trim()
        if (result.isBlank()) return result
        if (GalSettings.punctuation(context)) {
            result = runCatching { SpeechExtras.addPunctuation(context, result) }
                .getOrDefault(result)
        }
        val mine = GalSettings.loadEmbedding(context)
        if (mine != null && audio != null && audio.size >= 16000) {
            val label = runCatching {
                SpeechExtras.speakerLabel(context, mine, audio)
            }.getOrNull()
            if (label != null) result = "【$label】$result"
        }
        return result
    }
}
