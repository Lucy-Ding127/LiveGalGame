package com.jstone.livegalgame.remote

import android.content.Context
import android.util.Log
import com.jstone.livegalgame.ai.GalSettings
import com.jstone.livegalgame.ai.GalState
import com.jstone.livegalgame.overlay.OverlayService
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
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
        GalState.remoteStatus.value = "未开启"
        GalState.remoteAuthUrl.value = null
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
            socket.soTimeout = 10_000
            val reader = BufferedReader(
                InputStreamReader(socket.getInputStream(), Charsets.UTF_8)
            )
            val requestLine = reader.readLine() ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0]
            val rawPath = parts[1]
            var authorization = ""
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isBlank()) break
                if (line.lowercase().startsWith("authorization:")) {
                    authorization = line.substringAfter(":").trim()
                }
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
                method == "GET" && path == "/status" -> 200 to statusJson()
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

    private fun statusJson(): JSONObject {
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
    }

    private fun startTsBridge(context: Context) {
        if (tsProcess?.isAlive == true) return
        val executable = File(context.applicationInfo.nativeLibraryDir, "libtsbridge.so")
        if (!executable.exists()) {
            GalState.remoteStatus.value = "内置 Tailscale 组件缺失（libtsbridge.so 不在包里）"
            return
        }
        val stateDir = File(context.filesDir, "tsnet").apply { mkdirs() }
        val builder = ProcessBuilder(executable.absolutePath)
            .redirectErrorStream(true)
        builder.environment().apply {
            put("TS_STATE_DIR", stateDir.absolutePath)
            put("TS_HOSTNAME", "livegalgame")
            put("TS_FORWARD_PORT", PORT.toString())
            val authKey = GalSettings.authKey(context)
            if (authKey.isNotBlank()) put("TS_AUTH_KEY", authKey)
            put("HOME", context.filesDir.absolutePath)
            put("TMPDIR", context.cacheDir.absolutePath)
        }
        GalState.remoteStatus.value = "Tailscale 节点启动中…"
        thread(name = "gal-tsbridge", isDaemon = true) {
            try {
                val process = builder.start()
                tsProcess = process
                process.inputStream.bufferedReader().forEachLine { line ->
                    Log.i("TsBridge", line)
                    when {
                        line.startsWith("AUTH_URL=") -> {
                            GalState.remoteAuthUrl.value =
                                line.removePrefix("AUTH_URL=").trim()
                            GalState.remoteStatus.value =
                                "等你在浏览器登录 Tailscale（设置页里有登录按钮）"
                        }
                        line.startsWith("TS_IP=") -> {
                            val ip = line.removePrefix("TS_IP=").trim()
                            GalState.remoteStatus.value =
                                "已连上 Tailscale：http://$ip:$PORT/status"
                            GalState.remoteAuthUrl.value = null
                        }
                        line.startsWith("TS_ERROR=") -> {
                            GalState.remoteStatus.value =
                                "Tailscale 出错：" + line.removePrefix("TS_ERROR=")
                        }
                    }
                }
                GalState.remoteStatus.value = "Tailscale 节点已退出，关掉远程再开一次试试"
            } catch (error: Exception) {
                Log.e("RemoteServer", "tsbridge failed", error)
                GalState.remoteStatus.value = "Tailscale 组件启动失败：${error.message}"
            }
        }
    }
}
