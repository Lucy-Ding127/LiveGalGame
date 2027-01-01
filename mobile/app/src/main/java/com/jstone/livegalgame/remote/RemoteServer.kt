package com.jstone.livegalgame.remote

import android.content.Context
import android.net.ConnectivityManager
import android.util.Log
import com.jstone.livegalgame.ai.AgentQueue
import com.jstone.livegalgame.ai.AiOption
import com.jstone.livegalgame.ai.GalSettings
import com.jstone.livegalgame.ai.GalState
import com.jstone.livegalgame.overlay.OverlayService
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.ByteArrayOutputStream
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import kotlin.concurrent.thread

/**
 * 远程接口：本地 HTTP 服务只监听 127.0.0.1，外部只能经内置 Tailscale 节点进来。
 * 学 kilolonion/agent-vscreen 的 tsbridge：Go tsnet 编译成 libtsbridge.so 随 APK 打包，
 * 从 nativeLibraryDir 执行，不装 Tailscale App、不占系统 VPN。
 * 接口带 token 校验（Authorization: Bearer <token> 或 ?token=）。
 */
object RemoteServer {
    const val PORT = 18766
    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile private var tsProcess: Process? = null

    fun start(context: Context) {
        startHttp(context.applicationContext)
        startTsBridge(context.applicationContext)
    }

    fun stop() {
        runCatching { serverSocket?.close() }
        serverSocket = null
        runCatching { tsProcess?.destroy() }
        tsProcess = null
        GalState.logRemote("远程已关闭")
        GalState.remoteStatus.value = "未开启"
        GalState.remoteAuthUrl.value = null
        GalState.remoteIp.value = null
    }

    /** 重新获取 Tailscale 登录链接：重启 tsbridge 节点进程。 */
    fun restartTsBridge(context: Context) {
        val appContext = context.applicationContext
        thread(name = "gal-tsbridge-restart", isDaemon = true) {
            runCatching { tsProcess?.destroy() }
            tsProcess = null
            GalState.remoteAuthUrl.value = null
            GalState.remoteIp.value = null
            GalState.remoteStatus.value = "Tailscale 节点重启中，重新获取登录链接…"
            Thread.sleep(800)
            startTsBridge(appContext)
        }
    }

    private fun startHttp(context: Context) {
        if (serverSocket != null) return
        thread(name = "gal-remote-http", isDaemon = true) {
            try {
                val socket = ServerSocket(PORT, 8, java.net.InetAddress.getByName("127.0.0.1"))
                serverSocket = socket
                while (!socket.isClosed) {
                    val client = runCatching { socket.accept() }.getOrNull() ?: break
                    thread(isDaemon = true) { handle(context, client) }
                }
            } catch (error: Exception) {
                Log.e("RemoteServer", "http failed", error)
                GalState.remoteStatus.value = "本地服务启动失败：${error.message}"
            }
        }
    }

    private fun handle(context: Context, client: Socket) {
        client.use { socket ->
            socket.soTimeout = 40_000
            // 按字节解析：Content-Length 是字节数，中文 UTF-8 字节数>字符数，
            // 用 Reader 按字符数读会一直等不够字符而挂起（v1.10.4 修）
            val input = BufferedInputStream(socket.getInputStream())
            fun readHeaderLine(): String? {
                val bytes = ByteArrayOutputStream()
                var prev = -1
                while (true) {
                    val b = input.read()
                    if (b < 0) return if (bytes.size() == 0) null
                        else bytes.toString("UTF-8").trimEnd('\r')
                    if (b == '\n'.code) break
                    bytes.write(b)
                    prev = b
                }
                return bytes.toString("UTF-8").trimEnd('\r')
            }
            val requestLine = readHeaderLine() ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0]
            val rawPath = parts[1]
            var authorization = ""
            var contentLength = 0
            while (true) {
                val line = readHeaderLine() ?: break
                if (line.isBlank()) break
                if (line.lowercase().startsWith("authorization:")) {
                    authorization = line.substringAfter(":").trim()
                }
                if (line.lowercase().startsWith("content-length:")) {
                    contentLength = line.substringAfter(":").trim().toIntOrNull() ?: 0
                }
            }
            val requestBody = if (contentLength > 0) {
                val buffer = ByteArray(contentLength)
                var read = 0
                while (read < contentLength) {
                    val count = input.read(buffer, read, contentLength - read)
                    if (count < 0) break
                    read += count
                }
                String(buffer, 0, read, Charsets.UTF_8)
            } else {
                ""
            }
            val path = rawPath.substringBefore("?")
            val query = rawPath.substringAfter("?", "")
            val queryToken = query.split("&").firstOrNull { it.startsWith("token=") }
                ?.substringAfter("=")
                ?.let { URLDecoder.decode(it, "UTF-8") } ?: ""
            val expected = GalSettings.remoteToken(context)
            val authorized = authorization == "Bearer $expected" || queryToken == expected
            val (code, body) = when {
                !authorized -> 401 to JSONObject().put("error", "token 不对")
                method == "GET" && path == "/status" -> 200 to statusJson(context)
                method == "GET" && path == "/pending" -> 200 to pendingJson(query)
                method == "POST" && path == "/options" -> submitOptions(requestBody)
                method == "GET" && path == "/history" -> 200 to JSONObject()
                    .put("sentences", JSONArray(GalState.sentences.toList()))
                method == "POST" && path == "/listen/start" -> {
                    if (GalState.overlayActive.value) {
                        OverlayService.send(context, OverlayService.ACTION_START_LISTEN)
                        200 to JSONObject().put("ok", true).put("listening", true)
                    } else {
                        409 to JSONObject().put(
                            "error",
                            "悬浮窗还没开：先在应用里打开悬浮窗模式，远程才能控制监听" +
                                "（安卓不允许后台直接开麦克风前台服务）"
                        )
                    }
                }
                method == "POST" && path == "/listen/stop" -> {
                    if (GalState.overlayActive.value) {
                        OverlayService.send(context, OverlayService.ACTION_STOP_LISTEN)
                    }
                    200 to JSONObject().put("ok", true).put("listening", false)
                }
                else -> 404 to JSONObject().put("error", "没有这个接口")
            }
            val payload = body.toString().toByteArray(Charsets.UTF_8)
            val head = "HTTP/1.1 $code OK\r\n" +
                "Content-Type: application/json; charset=utf-8\r\n" +
                "Content-Length: ${payload.size}\r\n" +
                "Connection: close\r\n\r\n"
            socket.getOutputStream().apply {
                write(head.toByteArray(Charsets.UTF_8))
                write(payload)
                flush()
            }
        }
    }

    /** Agent 拉待分析句子。?wait=25 长轮询最多等 25 秒，没有就返回 pending=false。 */
    private fun pendingJson(query: String): JSONObject {
        val waitSec = query.split("&").firstOrNull { it.startsWith("wait=") }
            ?.substringAfter("=")?.toIntOrNull()?.coerceIn(0, 30) ?: 0
        var task = AgentQueue.peek()
        val deadline = System.currentTimeMillis() + waitSec * 1000L
        while (task == null && System.currentTimeMillis() < deadline) {
            Thread.sleep(400)
            task = AgentQueue.peek()
        }
        if (task == null) return JSONObject().put("pending", false)
        return JSONObject()
            .put("pending", true)
            .put("id", task.id)
            .put("sentences", JSONArray(task.sentences))
            .put("affectionPercent", task.affectionPercent)
            .put("createdAtMs", task.createdAtMs)
            .put(
                "instruction",
                "根据 sentences 给出 3 个回复选项，POST /options 回填 " +
                    "{\"id\":<id>,\"options\":[{\"text\":\"选项\",\"delta\":好感度增量-10到10}]}"
            )
    }

    private fun submitOptions(requestBody: String): Pair<Int, JSONObject> {
        GalState.agentLastSeenMs.value = System.currentTimeMillis()
        val json = runCatching { JSONObject(requestBody) }.getOrNull()
            ?: return 400 to JSONObject().put("error", "body 不是 JSON")
        val id = json.optLong("id", -1)
        val array = json.optJSONArray("options")
            ?: return 400 to JSONObject().put("error", "缺 options 数组")
        val options = mutableListOf<AiOption>()
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val text = item.optString("text").trim()
            if (text.isBlank()) continue
            options.add(
                AiOption(text, item.optInt("delta", 0).coerceIn(-10, 10))
            )
        }
        if (options.isEmpty()) {
            return 400 to JSONObject().put("error", "options 是空的")
        }
        return if (AgentQueue.submit(id, options)) {
            200 to JSONObject().put("ok", true)
        } else {
            409 to JSONObject().put("error", "id 已过期或没有待分析句子，重新拉 /pending")
        }
    }

    private fun statusJson(context: Context): JSONObject {
        val options = JSONArray()
        GalState.options.value.forEach { option ->
            options.put(
                JSONObject().put("text", option.text).put("delta", option.delta)
            )
        }
        return JSONObject()
            .put("listening", GalState.listening.value)
            .put("overlayActive", GalState.overlayActive.value)
            .put("partial", GalState.partial.value)
            .put("lastSentence", GalState.sentences.lastOrNull() ?: "")
            .put("options", options)
            .put("affectionPercent", (GalState.affection.value * 100).toInt())
            .put("remoteStatus", GalState.remoteStatus.value)
            .put("analysisMode", GalSettings.analysisMode(context))
            .put("agentWaiting", GalState.agentWaiting.value)
            .put("agentLastSeenMs", GalState.agentLastSeenMs.value)
    }

    /** 手机当前网络的 DNS 服务器（Go 子进程在安卓上读不到 resolv.conf，
     *  必须把 DNS 喂给它，否则 controlplane 域名解析不了、登录链接永远不来）。 */
    private fun phoneDnsServers(context: Context): String = runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE)
            as ConnectivityManager
        val props = cm.getLinkProperties(cm.activeNetwork)
        props?.dnsServers?.mapNotNull { it.hostAddress }?.joinToString(",") ?: ""
    }.getOrDefault("")

    private fun startTsBridge(context: Context) {
        if (tsProcess?.isAlive == true) return
        val executable = File(context.applicationInfo.nativeLibraryDir, "libtsbridge.so")
        if (!executable.exists()) {
            GalState.remoteStatus.value = "内置 Tailscale 组件缺失（libtsbridge.so 不在包里）"
            GalState.logRemote("组件缺失：${executable.absolutePath} 不存在")
            return
        }
        GalState.logRemote(
            "组件就绪：${executable.length() / 1024 / 1024}MB " +
                "可执行=${executable.canExecute()}"
        )
        val stateDir = File(context.filesDir, "tsnet").apply { mkdirs() }
        val builder = ProcessBuilder(executable.absolutePath)
            .redirectErrorStream(true)
        builder.environment().apply {
            put("TS_STATE_DIR", stateDir.absolutePath)
            put("TS_HOSTNAME", "livegalgame")
            put("TS_FORWARD_PORT", PORT.toString())
            val authKey = GalSettings.authKey(context)
            if (authKey.isNotBlank()) put("TS_AUTH_KEY", authKey)
            val dns = phoneDnsServers(context)
            if (dns.isNotBlank()) put("TS_DNS", dns)
            GalState.logRemote("手机 DNS：${dns.ifBlank { "没读到，用公共 DNS 兜底" }}")
            put("HOME", context.filesDir.absolutePath)
            put("TMPDIR", context.cacheDir.absolutePath)
        }
        GalState.remoteStatus.value = "Tailscale 节点启动中…"
        thread(name = "gal-tsbridge", isDaemon = true) {
            try {
                val process = builder.start()
                tsProcess = process
                GalState.logRemote("tsbridge 进程已启动，状态目录 ${stateDir.absolutePath}")
                process.inputStream.bufferedReader().forEachLine { line ->
                    Log.i("TsBridge", line)
                    GalState.logRemote(line.take(200))
                    when {
                        line.startsWith("AUTH_URL=") -> {
                            GalState.remoteAuthUrl.value =
                                line.removePrefix("AUTH_URL=").trim()
                            GalState.remoteStatus.value =
                                "等你在浏览器登录 Tailscale（设置页里有登录按钮）"
                        }
                        line.startsWith("TS_IP=") -> {
                            val ip = line.removePrefix("TS_IP=").trim()
                            GalState.remoteIp.value = ip
                            GalState.remoteStatus.value =
                                "已连上 Tailscale：http://$ip:$PORT/status"
                            GalState.remoteAuthUrl.value = null
                        }
                        line.startsWith("TS_STATE=") -> {
                            val state = line.removePrefix("TS_STATE=").trim()
                            if (GalState.remoteIp.value == null &&
                                GalState.remoteAuthUrl.value == null
                            ) {
                                GalState.remoteStatus.value = when (state) {
                                    "NeedsLogin" ->
                                        "等登录链接生成…（连不上 Tailscale 服务器" +
                                            "时这里会一直停着，换网络或填 auth key）"
                                    "NeedsMachineAuth" -> "已登录，等管理员批准这台设备"
                                    "Starting" -> "Tailscale 节点启动中…"
                                    else -> "Tailscale 状态：$state"
                                }
                            }
                        }
                        line.startsWith("TS_LOG=") -> {
                            if (GalState.remoteIp.value == null &&
                                GalState.remoteAuthUrl.value == null
                            ) {
                                GalState.remoteStatus.value =
                                    "Tailscale：" + line.removePrefix("TS_LOG=")
                            }
                        }
                        line.startsWith("TS_ERROR=") -> {
                            GalState.remoteStatus.value =
                                "Tailscale 出错：" + line.removePrefix("TS_ERROR=")
                        }
                    }
                }
                val exitCode = runCatching { process.waitFor() }.getOrNull()
                GalState.logRemote("tsbridge 进程退出，exit=$exitCode")
                if (tsProcess === process) {
                    GalState.remoteStatus.value =
                        "Tailscale 节点已退出（exit=$exitCode），看下面远程日志"
                }
            } catch (error: Exception) {
                Log.e("RemoteServer", "tsbridge failed", error)
                GalState.remoteStatus.value = "Tailscale 组件启动失败：${error.message}"
                GalState.logRemote("进程启动失败：${error.javaClass.simpleName} ${error.message}")
            }
        }
    }
}
