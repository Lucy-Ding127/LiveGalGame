package com.jstone.livegalgame.ai

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * 第三方 AI 接入。支持三种兼容协议：
 * - openai：POST {base}/chat/completions，Bearer 鉴权（DeepSeek/智谱/OpenAI 等）
 * - anthropic：POST {base}/v1/messages，x-api-key 鉴权
 * - responses：POST {base}/responses，Bearer 鉴权（OpenAI Responses API）
 * API Key 只保存在本机，只发往用户自己配置的接口地址。
 */
data class AiConfig(
    val protocol: String = "openai",
    // 默认 DeepSeek 预设：用户只需填 API Key
    val baseUrl: String = "https://api.deepseek.com/v1",
    val model: String = "deepseek-chat",
    val apiKey: String = "",
    // 默认常驻监听：对方每说完一句自动分析，选完回复继续听下一句
    val autoAnalyze: Boolean = true,
    // 语音识别与 AI 分析共用同一渠道；这是转写模型名
    val asrModel: String = "whisper-1"
)

/**
 * 一个回复选项。tag 是情感/风格标签（温柔/幽默/直接/调皮/认真等），
 * 可选：旧 Agent 或模型没给时为空串，界面不显示、不报错。
 */
data class AiOption(val text: String, val delta: Int, val tag: String = "")

object AiSettings {
    private const val PREFS = "ai_settings"

    fun load(context: Context): AiConfig {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return AiConfig(
            protocol = prefs.getString("protocol", null) ?: AiConfig().protocol,
            baseUrl = prefs.getString("base_url", null) ?: AiConfig().baseUrl,
            model = prefs.getString("model", null) ?: AiConfig().model,
            apiKey = prefs.getString("api_key", null) ?: "",
            autoAnalyze = prefs.getBoolean("auto_analyze", true),
            asrModel = prefs.getString("asr_model", null) ?: AiConfig().asrModel
        )
    }

    fun save(context: Context, config: AiConfig) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("protocol", config.protocol)
            .putString("base_url", config.baseUrl.trim())
            .putString("model", config.model.trim())
            .putString("api_key", config.apiKey.trim())
            .putBoolean("auto_analyze", config.autoAnalyze)
            .putString("asr_model", config.asrModel.trim())
            .apply()
    }
}

object AiAnalyzer {

    private fun baseOf(config: AiConfig): String =
        config.baseUrl.trim().trimEnd('/')
            .removeSuffix("/chat/completions")
            .removeSuffix("/messages")
            .removeSuffix("/responses")

    private fun open(
        config: AiConfig,
        path: String,
        method: String
    ): HttpURLConnection {
        val conn = URL(baseOf(config) + path).openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = 15_000
        conn.readTimeout = 60_000
        conn.setRequestProperty("Content-Type", "application/json")
        if (config.protocol == "anthropic") {
            conn.setRequestProperty("x-api-key", config.apiKey.trim())
            conn.setRequestProperty("anthropic-version", "2023-06-01")
        } else {
            conn.setRequestProperty("Authorization", "Bearer ${config.apiKey.trim()}")
        }
        return conn
    }

    private fun requestText(conn: HttpURLConnection, body: JSONObject?): String {
        try {
            if (body != null) {
                conn.doOutput = true
                conn.outputStream.use {
                    it.write(body.toString().toByteArray(Charsets.UTF_8))
                }
            }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (code !in 200..299) {
                val detail = runCatching {
                    val json = JSONObject(text)
                    json.optJSONObject("error")?.optString("message")
                        ?.takeIf { it.isNotBlank() }
                        ?: json.optString("message").takeIf { it.isNotBlank() }
                }.getOrNull() ?: text.take(200)
                throw IllegalStateException("AI 接口报错 $code：$detail")
            }
            return text
        } finally {
            conn.disconnect()
        }
    }

    /**
     * 语音转文字：POST {base}/audio/transcriptions（OpenAI 兼容 multipart），
     * 与 AI 分析共用同一渠道的地址和 Key。DeepSeek 官方接口不支持转写，
     * 需要硅基流动、OpenAI 这类同时提供对话和转写的渠道。
     */
    suspend fun transcribe(config: AiConfig, wav: ByteArray): String =
        withContext(Dispatchers.IO) {
            require(config.apiKey.isNotBlank()) { "先在 AI 设置里填 API Key" }
            val boundary = "----LiveGalGame" + System.currentTimeMillis()
            val conn = URL(baseOf(config) + "/audio/transcriptions")
                .openConnection() as HttpURLConnection
            try {
                conn.requestMethod = "POST"
                conn.connectTimeout = 15_000
                conn.readTimeout = 60_000
                conn.doOutput = true
                conn.setRequestProperty(
                    "Authorization", "Bearer ${config.apiKey.trim()}"
                )
                conn.setRequestProperty(
                    "Content-Type", "multipart/form-data; boundary=$boundary"
                )
                conn.outputStream.use { out ->
                    fun field(name: String, value: String) {
                        out.write(("--$boundary\r\n").toByteArray())
                        out.write(
                            ("Content-Disposition: form-data; name=\"$name\"\r\n\r\n")
                                .toByteArray()
                        )
                        out.write(value.toByteArray(Charsets.UTF_8))
                        out.write("\r\n".toByteArray())
                    }
                    field("model", config.asrModel.ifBlank { "whisper-1" })
                    field("language", "zh")
                    out.write(("--$boundary\r\n").toByteArray())
                    out.write(
                        ("Content-Disposition: form-data; name=\"file\"; " +
                            "filename=\"speech.wav\"\r\n").toByteArray()
                    )
                    out.write("Content-Type: audio/wav\r\n\r\n".toByteArray())
                    out.write(wav)
                    out.write("\r\n--$boundary--\r\n".toByteArray())
                }
                val code = conn.responseCode
                val text = (if (code in 200..299) conn.inputStream
                            else conn.errorStream)
                    ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
                if (code !in 200..299) {
                    val detail = runCatching {
                        JSONObject(text).optJSONObject("error")
                            ?.optString("message")?.takeIf { it.isNotBlank() }
                    }.getOrNull() ?: text.take(200)
                    throw IllegalStateException(
                        "语音识别接口报错 $code：$detail" +
                            "（DeepSeek 官方接口不支持转写，" +
                            "请换硅基流动或 OpenAI 渠道）"
                    )
                }
                JSONObject(text).optString("text")
            } finally {
                conn.disconnect()
            }
        }

    /** 拉取接口的模型列表（GET /models），失败抛带原因的异常。 */
    suspend fun fetchModels(config: AiConfig): List<String> =
        withContext(Dispatchers.IO) {
            require(config.apiKey.isNotBlank()) { "先填 API Key" }
            val path = if (config.protocol == "anthropic") "/v1/models" else "/models"
            val json = JSONObject(requestText(open(config, path, "GET"), null))
            val data = json.optJSONArray("data") ?: JSONArray()
            (0 until data.length())
                .mapNotNull { data.optJSONObject(it)?.optString("id") }
                .filter { it.isNotBlank() }
                .ifEmpty { throw IllegalStateException("接口没返回模型列表，手动填模型名吧") }
        }

    /**
     * 根据最近识别到的对话，生成 3 个回复选项及好感度变化预测。
     * 失败时抛异常，message 为可直接展示给用户的原因。
     */
    suspend fun analyze(
        config: AiConfig,
        sentences: List<String>,
        affectionPercent: Int,
        // 流式回调：先解析出一个选项先给界面显示，不等整批（IO 线程调用）
        onPartialOptions: ((List<AiOption>) -> Unit)? = null
    ): List<AiOption> = withContext(Dispatchers.IO) {
        require(config.apiKey.isNotBlank()) { "还没填 API Key，先点 AI设置" }
        val history = sentences.takeLast(10).joinToString("\n")
            .ifBlank { "（对方刚开口，还没识别到完整句子）" }
        val prompt = """
            你是恋爱互动教练。对方刚说的话（语音识别，可能有错字）：
            $history
            当前好感度：$affectionPercent%
            给出 3 个回复选项（简短、口语、能直接说出口），风格必须拉开分工，
            不要三个都稳妥：
            1. 稳妥温柔：体贴接住对方的话，tag 写「温柔」；
            2. 幽默调皮：带点玩笑和撩拨，tag 写「幽默」或「调皮」；
            3. 直接直球：直白表态、不绕弯，tag 写「直接」。
            每个选项带 tag 情感标签（温柔/幽默/直接/调皮/认真里选最贴的一个），
            并预测好感度变化 delta（-10 到 10 的整数）：三选项的 delta 要拉开
            差距（例如 +4、+1、-2 这种分布），不要都挤在 0 附近。
            只输出 JSON，不要任何解释：
            {"options":[{"text":"回复内容","delta":4,"tag":"温柔"},{"text":"...","delta":1,"tag":"幽默"},{"text":"...","delta":-2,"tag":"直接"}]}
        """.trimIndent()
        val model = config.model.trim()

        val content = when (config.protocol) {
            "anthropic" -> {
                val body = JSONObject().apply {
                    put("model", model)
                    put("stream", true)
                    put("max_tokens", 300)
                    put("system", "只输出 JSON。")
                    put("messages", JSONArray().put(JSONObject().apply {
                        put("role", "user")
                        put("content", prompt)
                    }))
                }
                val (streamed, payload) = streamContent(
                    config, "/v1/messages", body, onPartialOptions
                ) { event ->
                    if (event.optString("type") == "content_block_delta") {
                        event.optJSONObject("delta")?.opt("text") as? String
                    } else null
                }
                if (streamed) payload else {
                    val blocks = JSONObject(payload).getJSONArray("content")
                    (0 until blocks.length())
                        .mapNotNull { blocks.optJSONObject(it)?.optString("text") }
                        .joinToString("")
                }
            }
            "responses" -> {
                val body = JSONObject().apply {
                    put("model", model)
                    put("stream", true)
                    put("instructions", "只输出 JSON。")
                    put("input", prompt)
                    put("max_output_tokens", 300)
                }
                val (streamed, payload) = streamContent(
                    config, "/responses", body, onPartialOptions
                ) { event ->
                    if (event.optString("type") == "response.output_text.delta") {
                        event.opt("delta") as? String
                    } else null
                }
                if (streamed) payload else {
                    val json = JSONObject(payload)
                    json.optString("output_text").takeIf { it.isNotBlank() }
                        ?: run {
                            val output = json.optJSONArray("output") ?: JSONArray()
                            buildString {
                                for (i in 0 until output.length()) {
                                    val parts = output.optJSONObject(i)
                                        ?.optJSONArray("content") ?: continue
                                    for (j in 0 until parts.length()) {
                                        append(parts.optJSONObject(j)?.optString("text") ?: "")
                                    }
                                }
                            }
                        }
                }
            }
            else -> {
                val body = JSONObject().apply {
                    put("model", model)
                    put("stream", true)
                    put("temperature", 0.9)
                    put("max_tokens", 300)
                    put("messages", JSONArray().apply {
                        put(JSONObject().apply {
                            put("role", "system")
                            put("content", "只输出 JSON。")
                        })
                        put(JSONObject().apply {
                            put("role", "user")
                            put("content", prompt)
                        })
                    })
                    // 按服务商传思考参数：严格校验的端点收到未知参数会整单 400
                    val baseLower = baseOf(config).lowercase()
                    val modelLower = model.lowercase()
                    when {
                        baseLower.contains("deepseek") || modelLower.startsWith("deepseek") ||
                            baseLower.contains("bigmodel") || baseLower.contains("zhipu") ||
                            modelLower.startsWith("glm") ->
                            put("thinking", JSONObject().put("type", "disabled"))
                        baseLower.contains("api.openai.com") &&
                            Regex("^(o1|o3|o4|gpt-5)").containsMatchIn(modelLower) ->
                            put("reasoning_effort", "low")
                    }
                }
                val (streamed, payload) = streamContent(
                    config, "/chat/completions", body, onPartialOptions
                ) { event ->
                    event.optJSONArray("choices")?.optJSONObject(0)
                        ?.optJSONObject("delta")?.opt("content") as? String
                }
                if (streamed) payload else {
                    JSONObject(payload)
                        .getJSONArray("choices").getJSONObject(0)
                        .getJSONObject("message").getString("content")
                }
            }
        }
        parseOptions(content)
    }

    private fun optionOf(item: JSONObject): AiOption = AiOption(
        text = item.optString("text").trim(),
        delta = item.optInt("delta", 0).coerceIn(-10, 10),
        // tag 可选：没给就是空串，界面不显示
        tag = item.optString("tag").trim().take(6)
    )

    private fun parseOptions(content: String): List<AiOption> {
        val parsed = runCatching {
            val jsonText = content.substringAfter('{', "")
                .let { if (it.isEmpty()) content else "{$it" }
                .substringBeforeLast('}', "")
                .let { if (it.isEmpty()) content else "$it}" }
            val options = JSONObject(jsonText).getJSONArray("options")
            (0 until options.length()).map { i -> optionOf(options.getJSONObject(i)) }
                .filter { it.text.isNotBlank() }
        }.getOrNull()
        // 整包解析失败（如流被截断）时，退到已闭合的选项对象
        return (parsed?.takeIf { it.isNotEmpty() } ?: extractCompleteOptions(content))
            .ifEmpty { throw IllegalStateException("AI 没给出可用选项，换个模型试试") }
    }

    /**
     * 从还没写完的 JSON 文本里提取已闭合的选项对象（流式先到先显示）。
     * 只认 options 数组里完整的 {...}，字符串内的括号和转义不误判。
     */
    private fun extractCompleteOptions(content: String): List<AiOption> {
        val arrayStart = content.indexOf('[')
        if (arrayStart < 0) return emptyList()
        val result = mutableListOf<AiOption>()
        var i = arrayStart + 1
        while (i < content.length) {
            val ch = content[i]
            if (ch == ']') break
            if (ch != '{') {
                i++
                continue
            }
            var depth = 0
            var inString = false
            var escaped = false
            var end = -1
            var j = i
            while (j < content.length) {
                val c = content[j]
                when {
                    escaped -> escaped = false
                    inString && c == '\\' -> escaped = true
                    c == '"' -> inString = !inString
                    !inString && c == '{' -> depth++
                    !inString && c == '}' -> {
                        depth--
                        if (depth == 0) {
                            end = j
                            break
                        }
                    }
                }
                j++
            }
            if (end < 0) break
            runCatching { optionOf(JSONObject(content.substring(i, end + 1))) }
                .getOrNull()?.takeIf { it.text.isNotBlank() }
                ?.let { result.add(it) }
            i = end + 1
        }
        return result
    }

    /**
     * SSE 流式请求：逐行读 data: 事件，deltaOf 抽文本增量累积，
     * 每多闭合一个选项就回调 onPartialOptions 先显示。
     * 返回 (是否真流式, 累积文本或整包原文)；服务端忽略 stream
     * 直接回整包 JSON 时 streamed=false，调用方按原方式解析。
     */
    private fun streamContent(
        config: AiConfig,
        path: String,
        body: JSONObject,
        onPartialOptions: ((List<AiOption>) -> Unit)?,
        deltaOf: (JSONObject) -> String?
    ): Pair<Boolean, String> {
        val conn = open(config, path, "POST")
        try {
            conn.setRequestProperty("Accept", "text/event-stream")
            conn.doOutput = true
            conn.outputStream.use {
                it.write(body.toString().toByteArray(Charsets.UTF_8))
            }
            val code = conn.responseCode
            val reader = (if (code in 200..299) conn.inputStream
                          else conn.errorStream)
                ?.bufferedReader(Charsets.UTF_8)
                ?: throw IllegalStateException("AI 接口没返回内容（$code）")
            val accumulated = StringBuilder()
            val raw = StringBuilder()
            var sawSse = false
            var emitted = 0
            reader.useLines { lines ->
                for (line in lines) {
                    val trimmed = line.trim()
                    when {
                        trimmed.startsWith("data:") -> {
                            sawSse = true
                            val data = trimmed.removePrefix("data:").trim()
                            if (data.isEmpty() || data == "[DONE]") continue
                            val event = runCatching { JSONObject(data) }
                                .getOrNull() ?: continue
                            event.optJSONObject("error")?.let { error ->
                                throw IllegalStateException(
                                    "AI 接口报错：" +
                                        error.optString("message").ifBlank { data.take(200) }
                                )
                            }
                            val delta = deltaOf(event)
                            if (!delta.isNullOrEmpty()) {
                                accumulated.append(delta)
                                val partial = extractCompleteOptions(
                                    accumulated.toString()
                                )
                                if (partial.size > emitted) {
                                    emitted = partial.size
                                    onPartialOptions?.invoke(partial)
                                }
                            }
                        }
                        trimmed.startsWith("event:") -> sawSse = true
                        trimmed.isNotEmpty() && !sawSse ->
                            raw.append(line).append('\n')
                    }
                }
            }
            if (code !in 200..299) {
                val text = raw.toString()
                val detail = runCatching {
                    val json = JSONObject(text)
                    json.optJSONObject("error")?.optString("message")
                        ?.takeIf { it.isNotBlank() }
                        ?: json.optString("message").takeIf { it.isNotBlank() }
                }.getOrNull() ?: text.take(200)
                throw IllegalStateException("AI 接口报错 $code：$detail")
            }
            return if (sawSse) true to accumulated.toString()
            else false to raw.toString()
        } finally {
            conn.disconnect()
        }
    }
}
