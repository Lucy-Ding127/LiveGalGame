package com.jstone.livegalgame.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.res.Configuration
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.jstone.livegalgame.MainActivity
import com.jstone.livegalgame.ai.AiAnalyzer
import com.jstone.livegalgame.ai.AiOption
import com.jstone.livegalgame.ai.AiSettings
import com.jstone.livegalgame.ai.AsrEngine
import com.jstone.livegalgame.ai.GalSettings
import com.jstone.livegalgame.ai.GalState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * 悬浮窗模式：前台服务（麦克风类型）保活监听，窗口浮在别的 App 上面。
 * 切到微信语音等场景时字幕和选项继续刷新；点选项记好感度，不打断监听。
 */
class OverlayService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var windowManager: WindowManager? = null
    private var rootView: LinearLayout? = null
    private var windowParams: WindowManager.LayoutParams? = null
    private var captionView: TextView? = null
    private var optionsBox: LinearLayout? = null
    private var engine: AsrEngine? = null
    private var analyzing = false
    // 已显示过的选项键：流式重渲染时只给新到的一条做错峰淡入
    private val renderedOptionKeys = mutableSetOf<String>()
    private var waitingAnimator: ObjectAnimator? = null
    private var pending = false
    private var partialJob: Job? = null
    private var lastPartial = ""

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForegroundCompat()
        showWindow()
        GalState.overlayActive.value = true
        startListening()
        // Agent 回填选项是异步的：轮询状态变化刷新悬浮窗
        scope.launch {
            var lastOptions = GalState.options.value
            var lastWaiting = analyzing || GalState.agentWaiting.value
            while (true) {
                delay(800)
                val waiting = analyzing || GalState.agentWaiting.value
                if (GalState.options.value !== lastOptions ||
                    waiting != lastWaiting
                ) {
                    lastOptions = GalState.options.value
                    lastWaiting = waiting
                    renderOptions()
                    renderCaption()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_LISTEN -> stopListening()
            ACTION_START_LISTEN -> startListening()
            ACTION_CLOSE -> stopSelf()
        }
        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (rootView != null) {
            val oldX = windowParams?.x ?: 0
            val oldY = windowParams?.y ?: dp(48)
            removeWindow()
            showWindow(oldX, oldY)
        }
    }

    override fun onDestroy() {
        stopListening()
        removeWindow()
        GalState.overlayActive.value = false
        // 悬浮窗保活没了：远程还开着就让常驻服务补挂前台通知
        com.jstone.livegalgame.remote.RemoteService.promoteIfNeeded(applicationContext)
        scope.cancel()
        super.onDestroy()
    }

    private fun startForegroundCompat() {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID, "悬浮窗监听", NotificationManager.IMPORTANCE_LOW
                )
            )
        }
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification: Notification =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Notification.Builder(this, CHANNEL_ID)
            } else {
                @Suppress("DEPRECATION") Notification.Builder(this)
            }
                .setContentTitle("LiveGalGame 悬浮窗监听中")
                .setContentText("字幕和回复选项在悬浮窗里，点通知回应用")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentIntent(openIntent)
                .setOngoing(true)
                .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun startListening() {
        if (engine != null) return
        val created = AsrEngine(
            context = applicationContext,
            scope = scope,
            hotwords = GalSettings.hotwordsForSherpa(applicationContext),
            onPartial = { partial ->
                GalState.partial.value = partial
                renderCaption()
                if (AiSettings.load(applicationContext).autoAnalyze &&
                    partial != lastPartial
                ) {
                    partialJob?.cancel()
                    partialJob = scope.launch {
                        delay(700)
                        lastPartial = partial
                        analyze(extraSentence = partial)
                    }
                }
            },
            onSentence = { text, audio ->
                partialJob?.cancel()
                val processed = GalState.processSentence(applicationContext, text, audio)
                if (processed.isNotBlank()) {
                    GalState.sentences.add(processed)
                    while (GalState.sentences.size > 200) {
                        GalState.sentences.removeAt(0)
                    }
                }
                GalState.partial.value = ""
                GalState.error.value = null
                renderCaption()
                if (AiSettings.load(applicationContext).autoAnalyze) analyze()
            },
            onError = { message ->
                GalState.error.value = message
                renderCaption()
            }
        )
        engine = created
        GalState.listening.value = true
        created.start()
    }

    private fun stopListening() {
        engine?.stop()
        engine = null
        partialJob?.cancel()
        GalState.listening.value = false
    }

    private fun analyze(extraSentence: String = "") {
        val contextSentences = GalState.sentences.toList() +
            listOf(extraSentence).filter { it.isNotBlank() }
        if (contextSentences.none { !it.startsWith("▶") && it.isNotBlank() }) return
        if (GalSettings.analysisMode(applicationContext) == "agent") {
            com.jstone.livegalgame.ai.AgentQueue.enqueue(
                contextSentences.takeLast(10),
                (GalState.affection.value * 100).roundToInt()
            )
            GalState.options.value = emptyList()
            GalState.error.value = null
            renderOptions()
            renderCaption()
            return
        }
        val config = AiSettings.load(applicationContext)
        if (config.apiKey.isBlank()) return
        if (analyzing) {
            pending = true
            return
        }
        analyzing = true
        GalState.options.value = emptyList()
        GalState.error.value = null
        renderOptions()
        scope.launch {
            try {
                val options = AiAnalyzer.analyze(
                    config, contextSentences,
                    (GalState.affection.value * 100).roundToInt(),
                    onPartialOptions = { partial ->
                        // 流式先到先显示（回调在 IO 线程，切回主线程渲染）
                        scope.launch {
                            if (GalSettings.analysisMode(applicationContext) !=
                                "agent"
                            ) {
                                GalState.options.value = partial
                                renderOptions()
                            }
                        }
                    }
                )
                // 期间切到 Agent 方案了，这批 API 选项作废，不与 Agent 抢
                if (GalSettings.analysisMode(applicationContext) != "agent") {
                    GalState.options.value = options
                    GalState.error.value = null
                }
            } catch (error: Exception) {
                Log.e("OverlayService", "analyze failed", error)
                GalState.error.value = error.message ?: "AI 分析失败"
            } finally {
                analyzing = false
                renderOptions()
                renderCaption()
                if (pending) {
                    pending = false
                    analyze()
                }
            }
        }
    }

    private fun choose(option: AiOption) {
        GalState.affection.value =
            (GalState.affection.value + option.delta / 100f).coerceIn(0f, 1f)
        GalState.floatAffection(option.delta)
        GalState.sentences.add("▶ " + option.text)
        GalState.options.value = emptyList()
        renderOptions()
        renderCaption()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).roundToInt()

    private fun showWindow(startX: Int = 0, startY: Int = dp(48)) {
        val manager = getSystemService(WindowManager::class.java)
        windowManager = manager
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Color.argb(225, 16, 22, 30))
            }
        }
        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleRow.addView(TextView(this).apply {
            text = "LiveGalGame · 拖我移动"
            setTextColor(Color.rgb(159, 179, 200))
            textSize = 13f
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
            )
        })
        titleRow.addView(Button(this).apply {
            text = "回应用"
            textSize = 12f
            setOnClickListener {
                startActivity(
                    Intent(this@OverlayService, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        })
        titleRow.addView(Button(this).apply {
            text = "关闭"
            textSize = 12f
            setOnClickListener { stopSelf() }
        })
        root.addView(titleRow)
        // 分栏原则与主界面一致：宽窗左右分（接收字幕左、回复选项右），
        // 窄窗上下分（字幕上、选项下），两边互不重叠
        val windowWidthDp =
            resources.displayMetrics.widthPixels * 0.86f /
                resources.displayMetrics.density
        val sideBySide = windowWidthDp >= 560f
        val content = LinearLayout(this).apply {
            orientation = if (sideBySide) {
                LinearLayout.HORIZONTAL
            } else {
                LinearLayout.VERTICAL
            }
        }
        captionView = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = if (sideBySide) 15f else 16f
            maxLines = if (sideBySide) 6 else 4
            layoutParams = if (sideBySide) {
                LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
                ).apply { marginEnd = dp(8) }
            } else {
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }
        }
        content.addView(captionView)
        optionsBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = if (sideBySide) {
                LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
                )
            } else {
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }
        }
        content.addView(optionsBox)
        root.addView(content)

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        }
        val params = WindowManager.LayoutParams(
            (resources.displayMetrics.widthPixels * 0.86).roundToInt(),
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = startX
            y = startY.coerceAtLeast(0)
        }
        windowParams = params
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        titleRow.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startX = params.x
                    startY = params.y
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = startX + (event.rawX - downX).roundToInt()
                    params.y = startY + (event.rawY - downY).roundToInt()
                    runCatching { manager.updateViewLayout(root, params) }
                    true
                }
                else -> false
            }
        }
        manager.addView(root, params)
        rootView = root
        renderCaption()
        renderOptions()
    }

    private fun renderCaption() {
        val view = captionView ?: return
        val last = GalState.sentences.lastOrNull() ?: ""
        val partial = GalState.partial.value
        val error = GalState.error.value
        view.text = when {
            error != null -> error
            partial.isNotBlank() -> partial
            last.isNotBlank() -> last
            else -> "正在听…"
        }
    }

    private fun tagColor(tag: String): Int = when {
        tag.contains("温柔") -> Color.rgb(255, 143, 171)
        tag.contains("幽默") -> Color.rgb(255, 200, 87)
        tag.contains("调皮") -> Color.rgb(199, 146, 234)
        tag.contains("直接") -> Color.rgb(0, 229, 255)
        tag.contains("认真") -> Color.rgb(123, 196, 127)
        else -> Color.rgb(159, 179, 200)
    }

    private fun renderOptions() {
        val box = optionsBox ?: return
        waitingAnimator?.cancel()
        waitingAnimator = null
        box.removeAllViews()
        val options = GalState.options.value
        if (options.isEmpty()) renderedOptionKeys.clear()
        options.forEachIndexed { index, option ->
            box.addView(Button(this).apply {
                // 情感标签在选项前、按标签染色；无 tag 不显示
                val tagPart = if (option.tag.isNotBlank()) {
                    "【" + option.tag + "】"
                } else {
                    ""
                }
                val full = tagPart + option.text + "  (" +
                    (if (option.delta >= 0) "+" else "") + option.delta + ")"
                text = if (tagPart.isEmpty()) {
                    full
                } else {
                    SpannableString(full).apply {
                        setSpan(
                            ForegroundColorSpan(tagColor(option.tag)),
                            0, tagPart.length,
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                        )
                    }
                }
                textSize = 15f
                maxLines = 3
                isAllCaps = false
                setOnClickListener { choose(option) }
                // 逐条错峰淡入：整批到达一条条出现，流式只新到的一条淡入
                val optionKey = option.text + "|" + option.delta + "|" +
                    option.tag
                if (renderedOptionKeys.add(optionKey)) {
                    alpha = 0f
                    translationY = dp(12).toFloat()
                    animate().alpha(1f).translationY(0f)
                        .setStartDelay(index * 150L)
                        .setDuration(320)
                        .start()
                }
            })
        }
        // 呼吸式等待提示：等待期间选项栏不干等
        if (analyzing || GalState.agentWaiting.value) {
            val waitingView = TextView(this).apply {
                text = when {
                    options.isNotEmpty() -> "▸ 还在想…"
                    GalState.agentWaiting.value -> "▸ 等 Agent 回选项…"
                    else -> "▸ 正在想回复…"
                }
                setTextColor(Color.rgb(0, 229, 255))
                textSize = if (options.isEmpty()) 15f else 13f
                setPadding(dp(8), dp(6), dp(8), dp(6))
                alpha = 0.35f
            }
            box.addView(waitingView)
            waitingAnimator = ObjectAnimator.ofFloat(
                waitingView, "alpha", 0.35f, 1f
            ).apply {
                duration = 900
                repeatMode = ValueAnimator.REVERSE
                repeatCount = ValueAnimator.INFINITE
                start()
            }
        }
    }

    private fun removeWindow() {
        waitingAnimator?.cancel()
        waitingAnimator = null
        rootView?.let { view ->
            runCatching { windowManager?.removeView(view) }
        }
        rootView = null
        captionView = null
        optionsBox = null
    }

    companion object {
        const val ACTION_START_LISTEN = "com.jstone.livegalgame.START_LISTEN"
        const val ACTION_STOP_LISTEN = "com.jstone.livegalgame.STOP_LISTEN"
        const val ACTION_CLOSE = "com.jstone.livegalgame.CLOSE_OVERLAY"
        private const val CHANNEL_ID = "overlay_listen"
        private const val NOTIFICATION_ID = 1001

        fun start(context: Context) {
            val intent = Intent(context, OverlayService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun send(context: Context, action: String) {
            val intent = Intent(context, OverlayService::class.java)
                .setAction(action)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
