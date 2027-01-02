package com.jstone.livegalgame.remote

import android.content.Context
import android.net.ConnectivityManager
import android.util.Log
import com.jstone.livegalgame.ai.AgentQueue
import com.jstone.livegalgame.ai.AiOption
import com.jstone.livegalgame.ai.GalSettings
import com.jstone.livegalgame.ai.GalState
import com.jstone.livegalgame.ai.SensorFusion
import com.jstone.livegalgame.overlay.OverlayService
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.ByteArrayOutputStream
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.SecureRandom
import kotlin.concurrent.thread

/**
 * 远程接口：本地 HTTP 服务只监听 127.0.0.1，外部只能经内置 Tailscale 节点进来。
 * 学 kilolonion/agent-vscreen 的 tsbridge：Go tsnet 编译成 libtsbridge.so 随 APK 打包，
 * 从 nativeLibraryDir 执行，不装 Tailscale App、不占系统 VPN。
 * 接口带 token 校验（Authorization: Bearer <token> 或 ?token=<token>）。
 *
 * v1.10.6 收尾（学 agent-vscreen 的 Tailnet 监督者）：
 * - 看门狗：监督线程盯 tsbridge 子进程，死了退避重启（1/2/4…30 秒封顶，
 *   跑满 60 秒或连上过就重置退避）；RemoteService 每 20 秒 tick 一次，
 *   健康心跳 90 秒没来、或已登录但控制面/中继断满 3 分钟，也重启节点
 *   （看门狗触发有 5 分钟冷却，防重启风暴）。治 v1.10.5 当晚节点失联
 *   后没人拉起的问题。
 * - 健康区分：tsbridge 报 TS_HEALTH（control_ok/relay_ok/relay/connecting/
 *   down_s/flaps/problem/peer），/status 的 tailscale 字段能看出来，
 *   不再只报 Running。
 * - secret 头：每次启动 tsbridge 生成随机 secret 经环境变量给它，转发时
 *   它塞 X-LiveGalGame-Tailnet 头、剥掉调用方自带的同类头；本地服务校验：
 *   带了这个头但对不上直接 403，peer 身份（WhoIs）只在 secret 对上时才认，
 *   防手机上其他应用伪造 tailnet 请求/身份。token 校验照旧。
 */
object RemoteServer {
    const val PORT = 18766
    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile private var tsProcess: Process? = null

    // ---- 监督者 / 看门狗状态 ----
    @Volatile private var desired = false
    @Volatile private var supervisorGen = 0
    @Volatile private var supervisorThread: Thread? = null
    @Volatile private var immediateRestart = false
    @Volatile private var tsSecret: String = ""
    @Volatile private var totalRestarts = 0
    @Volatile private var watchdogRestarts = 0
    @Volatile private var lastWatchdogRestartMs = 0L
    @Volatile private var lastHealthAtMs = 0L
    @Volatile private var linkUpSeenThisRun = false

    // ---- tsbridge 健康状态（TS_HEALTH 解析结果）----
    @Volatile private var tsState = "Stopped"
    @Volatile private var controlOk = false
    @Volatile private var relayOk = false
    @Volatile private var relay = ""
    @Volatile private var connecting = false
    @Volatile private var downS = 0
    @Volatile private var flaps = 0
    @Volatile private var problem = ""
    @Volatile private var lastPeer = ""
    @Volatile private var everLinkUp = false
    @Volatile private var linkDownSinceMs = 0L

    private val linkUp: Boolean
        get() = tsState == "Running" && controlOk && relayOk && !connecting

    fun start(context: Context) {
        desired = true
        startHttp(context.applicationContext)
        ensureSupervisor(context.applicationContext)
    }

    fun stop() {
        desired = false
        supervisorGen++
        runCatching { serverSocket?.close() }
        serverSocket = null
        runCatching { tsProcess?.destroy() }
        tsProcess = null
        tsSecret = ""
        tsState = "Stopped"
        controlOk = false
        relayOk = false
        connecting = false
        everLinkUp = false
        linkDownSinceMs = 0L
        GalState.logRemote("远程已关闭")
        GalState.remoteStatus.value = "未开启"
        GalState.remoteAuthUrl.value = null
        GalState.remoteIp.value = null
    }

    /** 重新获取 Tailscale 登录链接：重启 tsbridge 节点进程（监督者立即拉起）。 */
    fun restartTsBridge(context: Context) {
        val appContext = context.applicationContext
        GalState.remoteAuthUrl.value = null
        GalState.remoteIp.value = null
        GalState.remoteStatus.value = "Tailscale 节点重启中，重新获取登录链接…"
        immediateRestart = true
        desired = true
        startHttp(appContext)
        ensureSupervisor(appContext)
        runCatching { tsProcess?.destroy() }
    }

    /**
     * 看门狗 tick：RemoteService 每 20 秒调用。
     * 进程死了监督线程自己会退避拉起，这里管监督线程也死了、
     * 进程活着但假死（没心跳）、已登录但长时间不通三种情况。
     * NeedsLogin/Reconnecting/connecting 不触发——那是等登录/等网络，
     * 重启只会把登录链接和保存登录搅乱。
     */
    fun watchdogTick(context: Context) {
        if (!desired) return
        val appContext = context.applicationContext
        if (supervisorThread?.isAlive != true) {
            GalState.logRemote("看门狗：监督线程不在，重新拉起")
            ensureSupervisor(appContext)
            return
        }
        val proc = tsProcess
        if (proc?.isAlive != true) return // 监督线程退避中，别插手
        val now = System.currentTimeMillis()
        if (now - lastWatchdogRestartMs < 5 * 60_000L) return
        val healthAgeMs = if (lastHealthAtMs > 0) now - lastHealthAtMs else 0L
        val downMs = if (linkDownSinceMs > 0) now - linkDownSinceMs else 0L
        val reason = when {
            healthAgeMs > 90_000L ->
                "tsbridge ${healthAgeMs / 1000} 秒没健康心跳，疑似假死"
            everLinkUp && tsState == "Running" && !linkUp && !connecting &&
                downMs > 180_000L ->
                "已登录但连接不通满 ${downMs / 1000} 秒" +
                    "（control_ok=$controlOk relay_ok=$relayOk relay=$relay）"
            else -> null
        } ?: return
        lastWatchdogRestartMs = now
        watchdogRestarts++
        GalState.logRemote("看门狗重启 tsbridge：$reason")
        GalState.remoteStatus.value = "Tailscale 连接异常，看门狗重启节点中…"
        runCatching { proc.destroy() }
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
                while (true) {
                    val b = input.read()
                    if (b < 0) return if (bytes.size() == 0) null
                        else bytes.toString("UTF-8").trimEnd('\r')
                    if (b == '\n'.code) break
                    bytes.write(b)
                }
                return bytes.toString("UTF-8").trimEnd('\r')
            }
            val requestLine = readHeaderLine() ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0]
            val rawPath = parts[1]
            val headers = mutableMapOf<String, String>()
            var contentLength = 0
            while (true) {
                val line = readHeaderLine() ?: break
                if (line.isBlank()) break
                val name = line.substringBefore(":", "").trim().lowercase()
                val value = line.substringAfter(":", "").trim()
                if (name.isNotEmpty()) headers[name] = value
                if (name == "content-length") {
                    contentLength = value.toIntOrNull() ?: 0
                }
            }
            fun respond(code: Int, body: JSONObject) {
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
            if (contentLength > 1_048_576) {
                respond(413, JSONObject().put("error", "body 太大"))
                return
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
            val authorized = headers["authorization"] == "Bearer $expected" ||
                queryToken == expected
            // secret 头校验：tsbridge 转发时塞随机 secret。带了这个头就必须
            // 对上，对不上是手机上其他应用在伪造 tailnet 请求，直接拒。
            // 没带头的（本机直连）仍靠 token 校验，peer 身份不予采信。
            val secretHeader = headers["x-livegalgame-tailnet"]
            val viaTailnet = secretHeader != null && tsSecret.isNotEmpty() &&
                secretHeader == tsSecret
            val peer = if (viaTailnet) headers["x-livegalgame-peer"] ?: "" else ""
            val (code, body) = when {
                secretHeader != null && !viaTailnet ->
                    403 to JSONObject().put("error", "tailnet secret 不对")
                !authorized -> 401 to JSONObject().put("error", "token 不对")
                method == "GET" && path == "/status" ->
                    200 to statusJson(context, viaTailnet, peer)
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
            respond(code, body)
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
                    "{\"id\":<id>,\"options\":[{\"text\":\"选项\",\"delta\":好感度增量-10到10," +
                    "\"tag\":\"温柔\"}]}。三选项风格拉开分工：一稳妥温柔、一幽默调皮、" +
                    "一直接直球，不要三个都稳妥；每个选项带 tag 情感标签" +
                    "（温柔/幽默/直接/调皮/认真选最贴的一个，可省略）；" +
                    "delta 拉开差距（如 +4、+1、-2），不要都挤在 0 附近。"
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
                AiOption(
                    text,
                    item.optInt("delta", 0).coerceIn(-10, 10),
                    // tag 可选：旧 Agent 没给就是空串，不报错
                    item.optString("tag").trim().take(6)
                )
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

    private fun statusJson(context: Context, viaTailnet: Boolean, peer: String): JSONObject {
        val options = JSONArray()
        GalState.options.value.forEach { option ->
            options.put(
                JSONObject().put("text", option.text).put("delta", option.delta)
                    .put("tag", option.tag)
            )
        }
        val healthAgeS = if (lastHealthAtMs > 0)
            (System.currentTimeMillis() - lastHealthAtMs) / 1000 else -1L
        val tailscale = JSONObject()
            .put("state", tsState)
            .put("ip", GalState.remoteIp.value ?: JSONObject.NULL)
            .put("auth_url", GalState.remoteAuthUrl.value ?: JSONObject.NULL)
            .put("control_ok", controlOk)
            .put("relay_ok", relayOk)
            .put("relay", relay.ifBlank { JSONObject.NULL })
            .put("connecting", connecting)
            .put("link_up", linkUp)
            .put("down_s", downS)
            .put("flaps_10m", flaps)
            .put("problem", problem.ifBlank { JSONObject.NULL })
            .put("last_peer", lastPeer.ifBlank { JSONObject.NULL })
            .put("health_age_s", healthAgeS)
            .put("restarts", totalRestarts)
            .put("watchdog_restarts", watchdogRestarts)
            .put("via_tailnet", viaTailnet)
            .put("peer", peer.ifBlank { JSONObject.NULL })
        val sensors = JSONObject()
            .put("gyroscope", SensorFusion.hasGyroscope)
            .put("accelerometer", SensorFusion.hasAccelerometer)
            .put("magneticField", SensorFusion.hasMagneticField)
            .put("rotationVector", SensorFusion.hasRotationVector)
            .put("gameRotationVector", SensorFusion.hasGameRotationVector)
            .put("pressure", SensorFusion.hasPressure)
            .put("stepDetector", SensorFusion.hasStepDetector)
            .put("usingRotationVector", SensorFusion.usingRotationVector)
            .put("elevationDeg", SensorFusion.cameraElevationDeg.toDouble())
            .put("headingDeg", SensorFusion.headingDeg.toDouble())
            .put("pressureHpa", SensorFusion.pressureHpa?.toDouble()
                ?: JSONObject.NULL)
            .put("walking", SensorFusion.isWalking())
            .put("statusText", SensorFusion.statusText())
        val persons = JSONArray()
        GalState.espPersons.value.forEach { person ->
            persons.put(
                JSONObject()
                    .put("name", person.name)
                    .put("distanceM", person.distanceM?.toDouble()
                        ?: JSONObject.NULL)
                    .put("heightCm", person.heightCm?.toDouble()
                        ?: JSONObject.NULL)
                    .put("heightMethod", person.heightMethod)
                    .put("confidence", person.confidence)
                    .put("bearingDeg", person.bearingDeg?.toDouble()
                        ?: JSONObject.NULL)
            )
        }
        return JSONObject()
            .put("sensors", sensors)
            .put("persons", persons)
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
            .put("tailscale", tailscale)
    }

    /** 手机各网络的 DNS 服务器（Go 子进程在安卓上读不到 resolv.conf，
     *  必须把 DNS 喂给它，否则 controlplane 域名解析不了、登录链接永远不来）。
     *  活跃网络优先、其余网络也带上：代理 VPN 的 DNS 可能对本应用不可达，
     *  Wi-Fi/移动数据的还能用，tsbridge 并发问、谁先回用谁。 */
    private fun phoneDnsServers(context: Context): String = runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE)
            as ConnectivityManager
        @Suppress("DEPRECATION")
        val nets = listOfNotNull(cm.activeNetwork) +
            cm.allNetworks.filter { it != cm.activeNetwork }
        nets.flatMap { n ->
            runCatching {
                cm.getLinkProperties(n)?.dnsServers.orEmpty()
                    .mapNotNull { it.hostAddress }
            }.getOrDefault(emptyList())
        }.distinct().take(8).joinToString(",")
    }.getOrDefault("")

    private fun newSecret(): String =
        ByteArray(24).also { SecureRandom().nextBytes(it) }
            .joinToString("") { "%02x".format(it) }

    @Synchronized
    private fun ensureSupervisor(context: Context) {
        if (supervisorThread?.isAlive == true) return
        val gen = ++supervisorGen
        supervisorThread = thread(name = "gal-tsbridge-supervisor", isDaemon = true) {
            supervise(context, gen)
        }
    }

    /** 监督者（学 agent-vscreen supervise）：子进程死了退避重启，
     *  旧进程没退干净绝不起新进程（同 node key 两节点互踢）。 */
    private fun supervise(context: Context, gen: Int) {
        var restarts = 0
        while (desired && gen == supervisorGen) {
            tsProcess?.let { old ->
                if (old.isAlive) {
                    if (!runCatching {
                            old.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)
                        }.getOrDefault(false)
                    ) {
                        runCatching {
                            old.destroyForcibly()
                            old.waitFor(2, java.util.concurrent.TimeUnit.SECONDS)
                        }
                    }
                }
            }
            if (!desired || gen != supervisorGen) break
            val t0 = System.currentTimeMillis()
            linkUpSeenThisRun = false
            val exitCode = runCatching { runTsBridgeOnce(context, gen) }
                .getOrElse { error ->
                    Log.e("RemoteServer", "tsbridge failed", error)
                    GalState.remoteStatus.value =
                        "Tailscale 组件启动失败：${error.message}"
                    GalState.logRemote(
                        "进程启动失败：${error.javaClass.simpleName} ${error.message}"
                    )
                    null
                }
            if (!desired || gen != supervisorGen) break
            if (System.currentTimeMillis() - t0 > 60_000L || linkUpSeenThisRun) {
                restarts = 0
            }
            val waitMs = if (immediateRestart) {
                immediateRestart = false
                800L
            } else {
                (1_000L shl restarts.coerceAtMost(5)).coerceAtMost(30_000L)
            }
            restarts++
            totalRestarts++
            GalState.logRemote(
                "tsbridge 进程退出 exit=$exitCode，${waitMs / 1000} 秒后重启" +
                    "（累计重启 $totalRestarts 次）"
            )
            GalState.remoteStatus.value =
                "Tailscale 节点已退出（exit=$exitCode），${waitMs / 1000} 秒后自动重启…"
            // 分片睡，stop() 能及时打断
            var slept = 0L
            while (desired && gen == supervisorGen && slept < waitMs) {
                Thread.sleep(200)
                slept += 200
            }
        }
    }

    private fun runTsBridgeOnce(context: Context, gen: Int): Int? {
        val executable = File(context.applicationInfo.nativeLibraryDir, "libtsbridge.so")
        if (!executable.exists()) {
            GalState.remoteStatus.value = "内置 Tailscale 组件缺失（libtsbridge.so 不在包里）"
            GalState.logRemote("组件缺失：${executable.absolutePath} 不存在")
            // 组件缺失重试也没用，睡久一点别刷日志（监督者退避照常封顶 30 秒）
            Thread.sleep(30_000)
            return null
        }
        val stateDir = File(context.filesDir, "tsnet").apply { mkdirs() }
        // 工作目录设为状态目录：tsbridge 孤儿清理靠 cwd 认自己人，
        // 不误杀手机上 agent-vscreen 的同名桥。
        val builder = ProcessBuilder(executable.absolutePath)
            .directory(stateDir)
            .redirectErrorStream(true)
        val secret = newSecret()
        builder.environment().apply {
            put("TS_STATE_DIR", stateDir.absolutePath)
            put("TS_HOSTNAME", "livegalgame")
            put("TS_FORWARD_PORT", PORT.toString())
            put("TS_SECRET", secret)
            val authKey = GalSettings.authKey(context)
            if (authKey.isNotBlank()) put("TS_AUTH_KEY", authKey)
            val dns = phoneDnsServers(context)
            if (dns.isNotBlank()) put("TS_DNS", dns)
            GalState.logRemote("手机 DNS：${dns.ifBlank { "没读到，用公共 DNS 兜底" }}")
            put("HOME", context.filesDir.absolutePath)
            put("TMPDIR", context.cacheDir.absolutePath)
        }
        GalState.remoteStatus.value = "Tailscale 节点启动中…"
        val process = builder.start()
        synchronized(this) {
            if (gen != supervisorGen || !desired) {
                runCatching { process.destroy() }
                return runCatching { process.waitFor() }.getOrNull()
            }
            tsProcess = process
            tsSecret = secret
            lastHealthAtMs = System.currentTimeMillis()
        }
        GalState.logRemote(
            "tsbridge 进程已启动（${executable.length() / 1024 / 1024}MB），" +
                "状态目录 ${stateDir.absolutePath}"
        )
        process.inputStream.bufferedReader().forEachLine { line ->
            if (gen == supervisorGen) onTsBridgeLine(line)
        }
        val exitCode = runCatching { process.waitFor() }.getOrNull()
        synchronized(this) {
            if (tsProcess === process) tsProcess = null
        }
        return exitCode
    }

    private fun onTsBridgeLine(line: String) {
        Log.i("TsBridge", line)
        when {
            line.startsWith("TS_HEALTH=") -> onHealth(line.removePrefix("TS_HEALTH="))
            line.startsWith("AUTH_URL=") -> {
                GalState.logRemote(line.take(200))
                GalState.remoteAuthUrl.value = line.removePrefix("AUTH_URL=").trim()
                GalState.remoteStatus.value =
                    "等你在浏览器登录 Tailscale（设置页里有登录按钮）"
            }
            line.startsWith("TS_IP=") -> {
                GalState.logRemote(line.take(200))
                val ip = line.removePrefix("TS_IP=").trim()
                GalState.remoteIp.value = ip
                GalState.remoteAuthUrl.value = null
                if (linkUp || tsState != "Running") {
                    GalState.remoteStatus.value =
                        "已连上 Tailscale：http://$ip:$PORT/status"
                }
            }
            line.startsWith("TS_STATE=") -> {
                GalState.logRemote(line.take(200))
                val state = line.removePrefix("TS_STATE=").trim()
                tsState = state
                if (GalState.remoteIp.value == null &&
                    GalState.remoteAuthUrl.value == null
                ) {
                    GalState.remoteStatus.value = when (state) {
                        "NeedsLogin" ->
                            "等登录链接生成…（连不上 Tailscale 服务器" +
                                "时这里会一直停着，换网络或填 auth key）"
                        "Reconnecting" ->
                            "Tailscale 断网重连中（登录保着，不用重新登录）"
                        "NeedsMachineAuth" -> "已登录，等管理员批准这台设备"
                        "Starting" -> "Tailscale 节点启动中…"
                        else -> "Tailscale 状态：$state"
                    }
                }
            }
            line.startsWith("TS_LOG=") -> {
                GalState.logRemote(line.take(200))
                if (GalState.remoteIp.value == null &&
                    GalState.remoteAuthUrl.value == null
                ) {
                    GalState.remoteStatus.value =
                        "Tailscale：" + line.removePrefix("TS_LOG=")
                }
            }
            line.startsWith("TS_ERROR=") -> {
                GalState.logRemote(line.take(200))
                GalState.remoteStatus.value =
                    "Tailscale 出错：" + line.removePrefix("TS_ERROR=")
            }
            else -> GalState.logRemote(line.take(200))
        }
    }

    private fun onHealth(payload: String) {
        val fields = payload.split(";").mapNotNull { part ->
            val i = part.indexOf('=')
            if (i <= 0) null else part.substring(0, i) to part.substring(i + 1)
        }.toMap()
        val wasLinkUp = linkUp
        tsState = fields["state"] ?: tsState
        controlOk = fields["control_ok"] == "1"
        relayOk = fields["relay_ok"] == "1"
        relay = fields["relay"] ?: ""
        connecting = fields["connecting"] == "1"
        downS = fields["down_s"]?.toIntOrNull() ?: 0
        flaps = fields["flaps"]?.toIntOrNull() ?: 0
        problem = fields["problem"] ?: ""
        fields["peer"]?.takeIf { it.isNotBlank() }?.let { lastPeer = it }
        lastHealthAtMs = System.currentTimeMillis()
        val nowLinkUp = linkUp
        if (nowLinkUp) {
            everLinkUp = true
            linkUpSeenThisRun = true
            linkDownSinceMs = 0L
        } else if (everLinkUp && tsState == "Running" && !connecting &&
            linkDownSinceMs == 0L
        ) {
            linkDownSinceMs = System.currentTimeMillis()
        }
        if (nowLinkUp != wasLinkUp) {
            GalState.logRemote(
                if (nowLinkUp) "Tailscale 链路通了（中继 $relay）"
                else "Tailscale 链路断了：control_ok=$controlOk " +
                    "relay_ok=$relayOk relay=$relay $problem"
            )
        }
        val ip = GalState.remoteIp.value
        if (tsState == "Running" && ip != null) {
            GalState.remoteStatus.value = when {
                nowLinkUp -> "已连上 Tailscale：http://$ip:$PORT/status" +
                    if (relay.isNotBlank()) "（中继 $relay）" else ""
                connecting -> "Tailscale 已登录，中继连接中…"
                else -> "Tailscale 已登录但连接不通" +
                    "（控制面${if (controlOk) "通" else "不通"}、" +
                    "中继${if (relayOk) "通" else "不通"}），看门狗盯着"
            }
        } else if (tsState == "Reconnecting") {
            GalState.remoteStatus.value =
                "Tailscale 断网重连中（登录保着，不用重新登录）"
        }
    }
}
