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

    private fun newToken(): String {
        val bytes = ByteArray(18)
        SecureRandom().nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP)
            .trimEnd('=')
    }

    fun remoteToken(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        var token = prefs.getString("remote_token", "") ?: ""
        // v1.10.3：旧 token 曾在截图里明文暴露，升级后自动轮换一次
        if (token.isBlank() ||
            !prefs.getBoolean("remote_token_rotated_v1103", false)
        ) {
            token = newToken()
            prefs.edit().putString("remote_token", token)
                .putBoolean("remote_token_rotated_v1103", true).apply()
        }
        return token
    }

    /** 手动重置远程 Token（旧 token 立即失效，Agent 需重新复制接入说明）。 */
    fun resetRemoteToken(context: Context): String {
        val token = newToken()
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("remote_token", token)
            .putBoolean("remote_token_rotated_v1103", true).apply()
        return token
    }

    /** 分析方案："api"=第三方 AI 渠道，"agent"=绑定 Agent 经 Tailscale 回选项。 */
    fun analysisMode(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString("analysis_mode", "api") ?: "api"

    /** 切换分析方案立即落盘生效（不等保存），保证两方案严格互斥。 */
    fun saveAnalysisMode(context: Context, mode: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("analysis_mode", mode).apply()
    }

    fun musicEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean("music_enabled", true)

    fun saveMusic(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("music_enabled", enabled).apply()
    }

    fun saveRemoteEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("remote_enabled", enabled).apply()
    }

    fun authKey(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString("ts_auth_key", "") ?: ""

    fun save(
        context: Context, hotwords: String, punctuation: Boolean,
        remoteEnabled: Boolean, authKey: String,
        analysisMode: String = "api", musicEnabled: Boolean = true
    ) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("hotwords", hotwords.trim())
            .putBoolean("punctuation", punctuation)
            .putBoolean("remote_enabled", remoteEnabled)
            .putString("ts_auth_key", authKey.trim())
            .putString("analysis_mode", analysisMode)
            .putBoolean("music_enabled", musicEnabled)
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
            .remove("speaker_embedding")
            .remove("speaker_last_similarity").apply()
    }

    /** 声纹判定阈值：默认标准 0.55，宽松 0.45，严格 0.65，可滑杆细调。 */
    fun speakerThreshold(context: Context): Float =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getFloat("speaker_threshold", 0.55f).coerceIn(0.35f, 0.75f)

    fun saveSpeakerThreshold(context: Context, threshold: Float) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putFloat("speaker_threshold", threshold.coerceIn(0.35f, 0.75f)).apply()
    }

    /** 上次整句识别与本人声纹的相似度；没识别过返回 -1。 */
    fun lastSimilarity(context: Context): Float =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getFloat("speaker_last_similarity", -1f)

    fun saveLastSimilarity(context: Context, similarity: Double) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putFloat("speaker_last_similarity", similarity.toFloat()).apply()
    }

    fun permissionGuideDone(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean("permission_guide_done", false)

    fun savePermissionGuideDone(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("permission_guide_done", true).apply()
    }

    fun espConfig(context: Context): EspConfig {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return EspConfig(
            enabled = prefs.getBoolean("esp_enabled", true),
            skeleton = prefs.getBoolean("esp_skeleton", true),
            lineWidth = prefs.getFloat("esp_line_width", 2f),
            fontSize = prefs.getFloat("esp_font_size", 13f),
            profileName = prefs.getString("esp_profile_name", "") ?: "",
            profileRelation = prefs.getString("esp_profile_relation", "") ?: "",
            profileNote = prefs.getString("esp_profile_note", "") ?: "",
            customFields = prefs.getString("esp_custom_fields", "") ?: "",
            phoneHeightM = prefs.getFloat("esp_phone_height_m", 1.5f),
            userHeightCm = prefs.getFloat("esp_user_height_cm", 170f),
            pitchOffsetDeg = prefs.getFloat("esp_pitch_offset_deg", 0f),
            mapEnabled = prefs.getBoolean("map_enabled", true)
        )
    }

    fun saveEspConfig(context: Context, config: EspConfig) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("esp_enabled", config.enabled)
            .putBoolean("esp_skeleton", config.skeleton)
            .putFloat("esp_line_width", config.lineWidth)
            .putFloat("esp_font_size", config.fontSize)
            .putString("esp_profile_name", config.profileName.trim())
            .putString("esp_profile_relation", config.profileRelation.trim())
            .putString("esp_profile_note", config.profileNote.trim())
            .putString("esp_custom_fields", config.customFields.trim())
            .putFloat("esp_phone_height_m", config.phoneHeightM)
            .putFloat("esp_user_height_cm", config.userHeightCm)
            .putFloat("esp_pitch_offset_deg", config.pitchOffsetDeg)
            .putBoolean("map_enabled", config.mapEnabled)
            .apply()
        GalState.espConfig.value = config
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
    // 远程常驻前台服务是否在跑（v1.10.5，切后台/锁屏不断）
    val remoteResident = mutableStateOf(false)
    val remoteAuthUrl = mutableStateOf<String?>(null)
    val remoteIp = mutableStateOf<String?>(null)
    /** tsbridge 最近日志（设置页「远程日志」区，截图即可定位卡在哪段）。 */
    val remoteLog = mutableStateListOf<String>()

    fun logRemote(message: String) {
        val time = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)
            .format(java.util.Date())
        val line = "$time $message"
        // 可能从子进程读取线程调用，切回主线程改 Compose 状态
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            remoteLog.add(line)
            while (remoteLog.size > 40) remoteLog.removeAt(0)
        }
    }
    /** Agent 方案：有待分析句子在等绑定的 Agent 回选项。 */
    /** 人物检测框：当前检出的人、画面宽高比、设置（本地检测，不上传）。 */
    val espPersons = mutableStateOf<List<EspPerson>>(emptyList())
    val espImageAspect = mutableStateOf(16f / 9f)
    val espConfig = mutableStateOf(EspConfig())
    /** 左上角位置区：坐标/地名/精度，本地显示不上传。 */
    var appContext: Context? = null
    val locationLat = mutableStateOf<Double?>(null)
    val locationLon = mutableStateOf<Double?>(null)
    val locationName = mutableStateOf("")
    val locationAccuracyM = mutableStateOf(-1f)
    val agentWaiting = mutableStateOf(false)
    val agentLastSeenMs = mutableStateOf(0L)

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
            val similarity = runCatching {
                SpeechExtras.similarity(context, mine, audio)
            }.getOrNull()
            if (similarity != null) {
                // 存下来给设置页看，方便对照阈值调宽松/严格
                GalSettings.saveLastSimilarity(context, similarity)
                val label =
                    if (similarity >= GalSettings.speakerThreshold(context)) "我"
                    else "对方"
                result = "【$label】$result"
            }
        }
        return result
    }
}

/**
 * 绑定 Agent 分析队列（与第三方 AI API 渠道并行的方案）。
 * App 把待分析句子放进来，绑定的 Agent 经内置 Tailscale 拉 /pending，
 * 再 POST /options 回填；只保留最新一条，旧的自动作废。
 */
object AgentQueue {
    data class Task(
        val id: Long,
        val sentences: List<String>,
        val affectionPercent: Int,
        val createdAtMs: Long
    )

    private var current: Task? = null
    private var nextId = 1L

    @Synchronized
    fun enqueue(sentences: List<String>, affectionPercent: Int): Long {
        val task = Task(nextId++, sentences, affectionPercent, System.currentTimeMillis())
        current = task
        GalState.agentWaiting.value = true
        return task.id
    }

    /** 切到 API 方案时清掉待分析任务，Agent 不再产出选项。 */
    @Synchronized
    fun clear() {
        current = null
        GalState.agentWaiting.value = false
    }

    @Synchronized
    fun peek(): Task? {
        GalState.agentLastSeenMs.value = System.currentTimeMillis()
        return current
    }

    @Synchronized
    fun submit(id: Long, options: List<AiOption>): Boolean {
        val task = current ?: return false
        if (task.id != id) return false
        current = null
        GalState.options.value = options
        GalState.agentWaiting.value = false
        GalState.error.value = null
        GalState.agentLastSeenMs.value = System.currentTimeMillis()
        return true
    }
}
