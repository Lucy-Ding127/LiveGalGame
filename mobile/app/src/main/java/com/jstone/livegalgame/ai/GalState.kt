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

    private fun encodeEmbedding(embedding: FloatArray): String {
        val buffer = ByteBuffer.allocate(embedding.size * 4)
            .order(ByteOrder.LITTLE_ENDIAN)
        embedding.forEach { buffer.putFloat(it) }
        return Base64.encodeToString(buffer.array(), Base64.NO_WRAP)
    }

    private fun decodeEmbedding(encoded: String?): FloatArray? {
        if (encoded == null) return null
        return runCatching {
            val bytes = Base64.decode(encoded, Base64.NO_WRAP)
            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            FloatArray(bytes.size / 4) { buffer.getFloat(it * 4) }
        }.getOrNull()
    }

    /**
     * 保存声纹。isEnrollment=true 是照读录入：同时存一份录入原件备份
     * 并清零自适应计数，之后自适应更新只改当前声纹，可随时还原。
     */
    fun saveEmbedding(
        context: Context, embedding: FloatArray, isEnrollment: Boolean = false
    ) {
        val editor = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString("speaker_embedding", encodeEmbedding(embedding))
        if (isEnrollment) {
            editor.putString(
                "speaker_embedding_enrolled", encodeEmbedding(embedding)
            ).putInt("speaker_adaptive_count", 0)
        }
        editor.apply()
    }

    fun loadEmbedding(context: Context): FloatArray? = decodeEmbedding(
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString("speaker_embedding", null)
    )

    fun clearEmbedding(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove("speaker_embedding")
            .remove("speaker_embedding_enrolled")
            .remove("speaker_adaptive_count")
            .remove("speaker_last_similarity").apply()
    }

    /** 还原到照读录入时的声纹原件（清掉自适应更新的偏移）。 */
    fun resetEmbeddingToEnrolled(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val enrolled = prefs.getString("speaker_embedding_enrolled", null)
            ?: return false
        prefs.edit().putString("speaker_embedding", enrolled)
            .putInt("speaker_adaptive_count", 0).apply()
        return true
    }

    /** 自适应更新声纹：默认开，高置信判「我」的句子缓慢更新，越用越准。 */
    fun speakerAdaptive(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean("speaker_adaptive", true)

    fun saveSpeakerAdaptive(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("speaker_adaptive", enabled).apply()
    }

    fun speakerAdaptiveCount(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt("speaker_adaptive_count", 0)

    fun recordAdaptiveUpdate(context: Context, embedding: FloatArray) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit()
            .putString("speaker_embedding", encodeEmbedding(embedding))
            .putInt(
                "speaker_adaptive_count",
                prefs.getInt("speaker_adaptive_count", 0) + 1
            ).apply()
    }

    /**
     * 声纹判定阈值：默认宽松 0.45（本人常被误判「对方」下调的），
     * 标准 0.55，严格 0.65，可滑杆细调。旧版存的默认 0.55 一次性
     * 迁移到 0.45；迁移后用户再手动调回 0.55 不会被再次改动。
     */
    fun speakerThreshold(context: Context): Float {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean("speaker_threshold_v1111", false)) {
            val editor = prefs.edit()
                .putBoolean("speaker_threshold_v1111", true)
            if (prefs.getFloat("speaker_threshold", 0.45f) == 0.55f) {
                editor.putFloat("speaker_threshold", 0.45f)
            }
            editor.apply()
        }
        return prefs.getFloat("speaker_threshold", 0.45f).coerceIn(0.35f, 0.75f)
    }

    /** 二级菜单卡片拖动位置记忆（像素偏移，相对居中），按菜单分别存。 */
    fun menuOffset(context: Context, key: String): Pair<Float, Float> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.getFloat("menu_${key}_offset_x", 0f) to
            prefs.getFloat("menu_${key}_offset_y", 0f)
    }

    fun saveMenuOffset(context: Context, key: String, x: Float, y: Float) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putFloat("menu_${key}_offset_x", x)
            .putFloat("menu_${key}_offset_y", y).apply()
    }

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
    /** 海拔（米），定位没给时为 null，战术坐标块显示 --M。 */
    val locationAltitudeM = mutableStateOf<Double?>(null)
    val agentWaiting = mutableStateOf(false)
    /**
     * 好感度飘字事件：(序号, 变化百分点)。点选选项、触发事件这类
     * 离散变化才飘；环境衰减和说话微涨不飘，免得条边一直刷数字。
     */
    val affectionFloatEvent = mutableStateOf<Pair<Long, Int>?>(null)
    private var affectionFloatSeq = 0L

    fun floatAffection(deltaPoints: Int) {
        if (deltaPoints == 0) return
        affectionFloatEvent.value = (++affectionFloatSeq) to deltaPoints
    }
    val agentLastSeenMs = mutableStateOf(0L)

    // 上一句声纹标签：短句证据不足时沿用，避免乱判「对方」
    private var lastSpeakerLabel: String? = null
    private var lastSpeakerAtMs: Long = 0

    /**
     * 整句后处理：标点恢复 + 声纹标签。任何一步失败都原样返回，绝不丢句。
     * 标签带相似度数值【我·0.52】方便看与阈值的差距；有效时长不足
     * 1.5 秒的短句不判，沿用 2 分钟内上一句的标签【我·沿用】，
     * 没有上一句就不贴标签。高置信判「我」且够长时缓慢自适应更新声纹。
     */
    fun processSentence(context: Context, text: String, audio: FloatArray?): String {
        var result = text.trim()
        if (result.isBlank()) return result
        if (GalSettings.punctuation(context)) {
            result = runCatching { SpeechExtras.addPunctuation(context, result) }
                .getOrDefault(result)
        }
        val mine = GalSettings.loadEmbedding(context)
        if (mine != null && audio != null && audio.size >= 8000) {
            val analysis = runCatching {
                SpeechExtras.analyzeSpeaker(context, mine, audio)
            }.getOrNull()
            if (analysis != null) {
                val now = System.currentTimeMillis()
                if (analysis.voicedSec < 1.5) {
                    val inherited = lastSpeakerLabel?.takeIf {
                        now - lastSpeakerAtMs < 120_000
                    }
                    if (inherited != null) {
                        result = "【$inherited·沿用】$result"
                        lastSpeakerAtMs = now
                    }
                } else {
                    // 存下来给设置页看，方便对照阈值调宽松/严格
                    GalSettings.saveLastSimilarity(context, analysis.similarity)
                    val threshold = GalSettings.speakerThreshold(context)
                    val label =
                        if (analysis.similarity >= threshold) "我" else "对方"
                    val score = String.format(
                        java.util.Locale.US, "%.2f", analysis.similarity
                    )
                    result = "【$label·$score】$result"
                    lastSpeakerLabel = label
                    lastSpeakerAtMs = now
                    // 自适应：相似度明显高于阈值（至少 0.65）才更新，
                    // 权重 0.05 缓慢靠拢，别人偶然高分也带不偏多少
                    if (label == "我" && analysis.voicedSec >= 2.0 &&
                        analysis.similarity >= maxOf(threshold + 0.15f, 0.65f) &&
                        GalSettings.speakerAdaptive(context)
                    ) {
                        SpeechExtras.blendEmbedding(
                            mine, analysis.embedding, 0.05f
                        )?.let { GalSettings.recordAdaptiveUpdate(context, it) }
                    }
                }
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
