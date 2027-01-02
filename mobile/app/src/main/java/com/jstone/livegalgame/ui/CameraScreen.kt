package com.jstone.livegalgame.ui

import android.content.ContentValues
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.compose.runtime.mutableStateListOf
import android.util.Log
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Slider
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.jstone.livegalgame.ai.AiAnalyzer
import com.jstone.livegalgame.ai.AiConfig
import com.jstone.livegalgame.ai.AiOption
import com.jstone.livegalgame.ai.AiSettings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
// CompositionLocalProvider / LocalMinimumTouchTargetEnforcement removed to avoid dependency on material
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
// ...existing imports
import com.jstone.livegalgame.Utils.cropBitmapToAspectRatio
import com.jstone.livegalgame.Utils.takePhoto
import com.jstone.livegalgame.ui.theme.LiveGG1Theme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import org.json.JSONObject
import com.jstone.livegalgame.ai.AsrEngine
import com.jstone.livegalgame.ai.GalSettings
import com.jstone.livegalgame.ai.GalState
import com.jstone.livegalgame.ai.SpeechExtras
import com.jstone.livegalgame.ai.PersonAnalyzer
import com.jstone.livegalgame.ai.SensorFusion
import com.jstone.livegalgame.ai.MapLocation
import com.jstone.livegalgame.overlay.OverlayService
import com.jstone.livegalgame.remote.RemoteServer
import com.jstone.livegalgame.remote.RemoteService
import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import java.io.IOException
import java.util.concurrent.ExecutorService
import androidx.camera.core.Preview as CameraPreview
import androidx.core.content.ContextCompat
import android.media.MediaPlayer
import java.lang.IllegalStateException
import android.os.Build
import android.provider.MediaStore
import android.view.View
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.cos
import kotlin.random.Random
import kotlin.math.min
import kotlin.math.max
import android.graphics.Canvas as AndroidCanvas

@Composable
fun CameraScreen(
    cameraExecutor: ExecutorService,
    chapterTitle: String = "Chapter 1",
    onRecognizedText: (text: String, isFinal: Boolean) -> Unit = { _, _ -> },
    isDialogVisible: Boolean = false,
    idleBgmAsset: String = "bgm.mp3",
    onManageTriggers: () -> Unit = {},
    affectionEventId: Long = 0L,
    affectionEventDelta: Float = 0f,
    whiteFlashEventId: Long = 0L
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val configuration = LocalConfiguration.current
    val screenAspectRatio = configuration.screenWidthDp.toFloat() / configuration.screenHeightDp.toFloat()
    val coroutineScope = rememberCoroutineScope()
    val rootView = LocalView.current

    // --- 状态管理 ---
    var imageToShow by remember { mutableStateOf<Bitmap?>(null) }
    var lastBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var isInForeground by remember { mutableStateOf(true) }

    // 进度条相关：显示距离下一次更新的剩余时间
    var updateIntervalMs by remember { mutableStateOf(3500L) } // 每次更新间隔（毫秒）
    var progress by remember { mutableStateOf(0f) } // 0f 开始，逐渐增长到 1f
    var timeRemainingSec by remember { mutableStateOf(updateIntervalMs / 1000f) }
    var isIntervalDialogVisible by remember { mutableStateOf(false) }
    var pendingIntervalSec by remember { mutableStateOf(updateIntervalMs / 1000f) }
    // 默认实时预览：定时拍 CG 是整活效果，但默认开会让人以为相机卡死
    var isRealtimePreview by remember { mutableStateOf(true) }
    val minIntervalSec = 1f
    val maxIntervalSec = 10f

    LaunchedEffect(updateIntervalMs) {
        val clamped = (updateIntervalMs / 1000f).coerceIn(minIntervalSec, maxIntervalSec)
        pendingIntervalSec = clamped
        if (!isRealtimePreview) {
            timeRemainingSec = clamped
        }
    }

    val affectionState = remember {
        val min = 1f / 3f
        val max = 2f / 3f
        mutableStateOf(min + Random.nextFloat() * (max - min))
    }
    var affectionLevel by affectionState
    var flashAlpha by remember { mutableStateOf(0f) }

    LaunchedEffect(isInForeground) {
        if (!isInForeground) return@LaunchedEffect
        val decayIntervalMs = 2000L
        val decayStep = 0.01f
        while (isActive) {
            delay(decayIntervalMs)
            affectionLevel = (affectionLevel - decayStep).coerceIn(0f, 1f)
        }
    }

    LaunchedEffect(affectionEventId) {
        if (affectionEventId > 0L) {
            affectionLevel = (affectionLevel + affectionEventDelta).coerceIn(0f, 1f)
            GalState.floatAffection((affectionEventDelta * 100).roundToInt())
        }
    }

    LaunchedEffect(whiteFlashEventId) {
        if (whiteFlashEventId > 0L) {
            // Quick double-flash: 0.3s on, 0.5s off, 0.3s on.
            flashAlpha = 1f
            delay(300)
            flashAlpha = 0f
            delay(500)
            flashAlpha = 1f
            delay(300)
            flashAlpha = 0f
            delay(600)
            flashAlpha = 1f
            delay(300)
            flashAlpha = 0f
        }
    }
// 好感度提高速度
    fun bumpAffection() {
        coroutineScope.launch {
            affectionLevel = (affectionLevel + 0.009f).coerceIn(0f, 1f)
        }
    }

    fun saveCurrentScreen(label: String) {
        coroutineScope.launch {
            if (rootView.width == 0 || rootView.height == 0) {
                Log.w("CameraScreen", "Skipping screenshot; view not laid out")
                return@launch
            }
            val bitmap = captureViewBitmap(rootView)
            try {
                withContext(Dispatchers.IO) {
                    saveBitmapToGallery(context, bitmap, label)
                }
                Log.i("CameraScreen", "Screenshot saved: $label")
            } catch (error: Exception) {
                Log.e("CameraScreen", "Screenshot save failed", error)
            } finally {
                bitmap.recycle()
            }
        }
    }

    fun togglePreviewMode() {
        if (isRealtimePreview) {
            Log.d("CameraScreen", "Switching to timed preview")
            isRealtimePreview = false
            progress = 0f
            timeRemainingSec = updateIntervalMs / 1000f
        } else {
            Log.d("CameraScreen", "Switching to realtime preview")
            isRealtimePreview = true
            progress = 1f
            timeRemainingSec = 0f
            val bitmapToRecycle = lastBitmap ?: imageToShow
            bitmapToRecycle?.let { candidate ->
                if (!candidate.isRecycled) {
                    candidate.recycle()
                }
            }
            lastBitmap = null
            imageToShow = null
        }
    }

    // 新的状态管理：用于连续识别
    val recognizedSentences = remember { mutableStateListOf<String>() }
    var currentPartialText by remember { mutableStateOf("") }

    // 组合最终显示的字幕
    val captionToShow by remember {
        derivedStateOf {
            val combinedText = (recognizedSentences + currentPartialText).joinToString(separator = "\n")
            errorText ?: combinedText
        }
    }


    // --- 相机设置 ---
    val imageCapture = remember {
        ImageCapture.Builder()
            // 背景图不需要全分辨率：限 720p + 最小延迟，拍照和解码都快得多
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .setResolutionSelector(ResolutionSelector.Builder()
                .setResolutionStrategy(
                    ResolutionStrategy(
                        android.util.Size(1280, 720),
                        ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                    )
                )
                .build())
            .build()
    }
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            // SurfaceView 直出，比默认 TextureView 合成流畅得多
            implementationMode = PreviewView.ImplementationMode.PERFORMANCE
        }
    }

    // --- BGM 控制 ---
    var musicEnabled by remember { mutableStateOf(GalSettings.musicEnabled(context)) }
    var mediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    var currentBgm by remember { mutableStateOf<String?>(null) }

    fun releasePlayer() {
        mediaPlayer?.let {
            try {
                it.stop()
            } catch (_: IllegalStateException) {
                // 忽略停止异常
            }
            it.release()
        }
        mediaPlayer = null
        currentBgm = null
    }

    fun switchBgm(assetName: String) {
        if (!musicEnabled) return
        if (currentBgm == assetName) return
        releasePlayer()
        runCatching {
            context.assets.openFd(assetName).use { afd ->
                val player = MediaPlayer().apply {
                    setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                    isLooping = true
                    prepare()
                    start()
                }
                mediaPlayer = player
                currentBgm = assetName
                Log.d("CameraScreen", "BGM switched to $assetName")
            }
        }.onFailure { error ->
            Log.w("CameraScreen", "Failed to play BGM $assetName: ${error.message}", error)
            releasePlayer()
        }
    }

    LaunchedEffect(isDialogVisible, idleBgmAsset, isInForeground, musicEnabled) {
        if (!isInForeground || !musicEnabled) {
            releasePlayer()
        } else {
            val targetAsset = if (isDialogVisible) "TeaBreak.mp3" else idleBgmAsset
            switchBgm(targetAsset)
        }
    }

    // --- 第三方 AI 分析 ---
    val aiOptionsState = remember { mutableStateOf<List<AiOption>>(emptyList()) }
    val aiLoadingState = remember { mutableStateOf(false) }
    val aiErrorState = remember { mutableStateOf<String?>(null) }
    var showAiSettings by remember { mutableStateOf(false) }
    var showPermissionGuide by remember {
        mutableStateOf(!GalSettings.permissionGuideDone(context))
    }
    var permissionGuideAutoClose by remember {
        mutableStateOf(!GalSettings.permissionGuideDone(context))
    }
    // 选完回复后自己会把这句说出口：这段时间识别到的多半是自己的声音，
    // 要忽略，否则会把自己的回复当成对方的话再分析一遍
    val aiSuppressUntilState = remember { mutableStateOf(0L) }
    // 选项已给出、等使用者开口回答：这期间听到的下一句就是使用者的回答，
    // 说完即关闭选项（不管他说的是不是选项里的话），然后继续听对方
    val aiAwaitingReplyState = remember { mutableStateOf(false) }
    val aiGenerationState = remember { mutableStateOf(0) }
    val aiPartialJobState = remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val aiLastPartialState = remember { mutableStateOf("") }
    val aiLastChosenState = remember { mutableStateOf("") }
    // 分析进行中又听到新句：记下来，当前分析完立刻用最新上下文再分析
    val aiPendingState = remember { mutableStateOf(false) }

    // 启动应用就自动开启常驻分析（填过 Key 的情况下）
    LaunchedEffect(Unit) {
        val config = AiSettings.load(context)
        if (config.apiKey.isNotBlank() && !config.autoAnalyze) {
            AiSettings.save(context, config.copy(autoAnalyze = true))
        }
    }

    fun analyzeAi(manual: Boolean = false, extraSentence: String = "") {
        val agentMode = GalSettings.analysisMode(context) == "agent"
        val config = AiSettings.load(context)
        if (!agentMode && config.apiKey.isBlank()) {
            if (manual) showAiSettings = true
            return
        }
        if (aiLoadingState.value) {
            aiPendingState.value = true
            return
        }
        // 还没听到对方说话时不分析：刚开机上下文为空，
        // AI 只会编一堆没头没尾的选项（如截图里那种）
        val contextSentences = recognizedSentences.toList() +
            listOf(extraSentence).filter { it.isNotBlank() }
        val hasRealSentence = contextSentences.any {
            !it.startsWith("▶") && it.isNotBlank()
        }
        if (!hasRealSentence) {
            if (manual) aiErrorState.value = "还没听到对方说话，先等一句"
            return
        }
        if (agentMode) {
            // 绑定 Agent 方案：句子排队等 Agent 经 Tailscale 拉走回填，不需要 API Key
            GalState.affection.value = affectionState.value
            com.jstone.livegalgame.ai.AgentQueue.enqueue(
                contextSentences.takeLast(10),
                (affectionState.value * 100).roundToInt()
            )
            // 不置 aiLoadingState：等 Agent 期间新句子要能直接刷新队列任务（新 id），
            // 否则会被 pending 吞掉、/pending 一直是旧 id 旧句子（v1.10.4 修）
            aiLoadingState.value = false
            // 清掉上一批旧选项，右半屏改显示呼吸式等待提示，不干等也不误点旧的
            aiOptionsState.value = emptyList()
            GalState.options.value = emptyList()
            aiErrorState.value = null
            return
        }
        aiLoadingState.value = true
        aiErrorState.value = null
        aiAwaitingReplyState.value = true
        // 新一轮先清旧选项：等待时右半屏呼吸提示，流式先到的先显示
        aiOptionsState.value = emptyList()
        GalState.options.value = emptyList()
        val generation = ++aiGenerationState.value
        coroutineScope.launch {
            try {
                val options = AiAnalyzer.analyze(
                    config = config,
                    sentences = contextSentences,
                    affectionPercent = (affectionState.value * 100).roundToInt(),
                    onPartialOptions = { partial ->
                        if (generation == aiGenerationState.value) {
                            aiOptionsState.value = partial
                            GalState.options.value = partial
                        }
                    }
                )
                // 使用者已经开口回答了，这批选项作废，不再弹出
                if (generation == aiGenerationState.value) {
                    aiOptionsState.value = options
                    GalState.options.value = options
                    GalState.affection.value = affectionState.value
                }
            } catch (error: Exception) {
                Log.e("AiAnalyzer", "analyze failed", error)
                aiErrorState.value = error.message ?: "AI 分析失败"
            } finally {
                aiLoadingState.value = false
                if (aiPendingState.value) {
                    aiPendingState.value = false
                    analyzeAi()
                }
            }
        }
    }

    // --- 内置离线语音识别：常驻监听，实时字幕 ---
    val asrEngine = remember {
        AsrEngine(
            context = context,
            scope = coroutineScope,
            hotwords = GalSettings.hotwordsForSherpa(context),
            onPartial = { partialText ->
                currentPartialText = partialText
                GalState.partial.value = partialText
                bumpAffection()
                aiErrorState.value = null
                // 不等整句说完：停顿 700ms 就先分析
                if (AiSettings.load(context).autoAnalyze &&
                    partialText != aiLastPartialState.value
                ) {
                    aiPartialJobState.value?.cancel()
                    aiPartialJobState.value = coroutineScope.launch {
                        delay(700)
                        aiLastPartialState.value = partialText
                        analyzeAi(extraSentence = partialText)
                    }
                }
            },
            onSentence = { text, audio ->
                // 只要听到一句话就给出选项；标点和声纹标签在这里补上
                aiPartialJobState.value?.cancel()
                aiErrorState.value = null
                val processed = GalState.processSentence(context, text, audio)
                recognizedSentences.add(processed)
                GalState.sentences.clear()
                GalState.sentences.addAll(recognizedSentences)
                GalState.partial.value = ""
                currentPartialText = ""
                onRecognizedText(processed, true)
                bumpAffection()
                if (AiSettings.load(context).autoAnalyze) analyzeAi()
            },
            onError = { message ->
                aiErrorState.value = message
                currentPartialText = ""
            }
        )
    }

    LaunchedEffect(isInForeground, GalState.overlayActive.value) {
        if (isInForeground && !GalState.overlayActive.value) {
            isLoading = false
            GalState.listening.value = true
            asrEngine.start()
        } else {
            if (!GalState.overlayActive.value) GalState.listening.value = false
            asrEngine.stop()
        }
    }

    // 悬浮窗关掉后，把它期间听到的句子和好感度同步回主界面
    LaunchedEffect(GalState.overlayActive.value) {
        if (!GalState.overlayActive.value && GalState.sentences.isNotEmpty()) {
            recognizedSentences.clear()
            recognizedSentences.addAll(GalState.sentences)
            aiOptionsState.value = GalState.options.value
            affectionState.value = GalState.affection.value
        }
    }

    // Agent 回填的选项同步到主界面
    LaunchedEffect(GalState.options.value) {
        if (GalSettings.analysisMode(context) == "agent" &&
            GalState.options.value.isNotEmpty()
        ) {
            aiOptionsState.value = GalState.options.value
            aiLoadingState.value = false
            aiErrorState.value = null
        }
    }

    // 人物检测框设置载入 + 传感器融合（俯仰角/航向，身高距离几何解算用）
    LaunchedEffect(Unit) {
        GalState.espConfig.value = GalSettings.espConfig(context)
        GalState.appContext = context.applicationContext
        SensorFusion.start(context)
        MapLocation.start(context)
    }
    DisposableEffect(Unit) {
        onDispose { SensorFusion.stop(); MapLocation.stop() }
    }

    // 启动只起保存方案对应的一个：Agent 方案才起远程，API 方案绝不起 tsbridge
    LaunchedEffect(Unit) {
        if (GalSettings.analysisMode(context) == "agent" &&
            GalSettings.remoteEnabled(context)
        ) {
            RemoteService.start(context)
        }
    }

    // --- 核心逻辑：绑定相机和资源管理 ---
    DisposableEffect(lifecycleOwner) {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        val lifecycle = lifecycleOwner.lifecycle
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME -> isInForeground = true
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    isInForeground = false
                    asrEngine.stop()
                    releasePlayer()
                }
                Lifecycle.Event.ON_DESTROY -> isInForeground = false
                else -> {}
            }
        }
        lifecycle.addObserver(observer)
        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()
            val preview = CameraPreview.Builder()
                // 预览限 720p：屏幕上看不出差别，但帧率和发热好很多
                .setResolutionSelector(ResolutionSelector.Builder()
                .setResolutionStrategy(
                    ResolutionStrategy(
                        android.util.Size(1280, 720),
                        ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                    )
                )
                .build())
                .build()
                .also { it.setSurfaceProvider(previewView.surfaceProvider) }
            val cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
            // 人物检测分析流：640x480 + 只留最新帧，分析器内再节流到约 5fps
            val analysis = ImageAnalysis.Builder()
                .setResolutionSelector(ResolutionSelector.Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            android.util.Size(640, 480),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                        )
                    ).build())
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
                .also {
                    it.setAnalyzer(
                        java.util.concurrent.Executors.newSingleThreadExecutor(),
                        PersonAnalyzer(context)
                    )
                }
            try {
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(
                    lifecycleOwner, cameraSelector, preview, imageCapture, analysis
                )
            } catch (exc: Exception) {
                // 分析流绑不上就退回预览+拍照，检测框没有也不影响主功能
                Log.e("CameraScreen", "bind with analysis failed, fallback", exc)
                runCatching {
                    cameraProvider.unbindAll()
                    cameraProvider.bindToLifecycle(
                        lifecycleOwner, cameraSelector, preview, imageCapture
                    )
                }
            }
        }, ContextCompat.getMainExecutor(context))

        onDispose {
            lifecycle.removeObserver(observer)
            cameraProviderFuture.get().unbindAll()
            asrEngine.stop()
            releasePlayer()
            lastBitmap?.let {
                if (!it.isRecycled) {
                    it.recycle()
                }
            }
            lastBitmap = null
            imageToShow?.let {
                if (!it.isRecycled) {
                    it.recycle()
                }
            }
            imageToShow = null
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            releasePlayer()
        }
    }

    // --- 核心逻辑：定时拍照更新背景 ---
    LaunchedEffect(imageCapture, isInForeground, isRealtimePreview, updateIntervalMs) {
        if (!isInForeground) {
            progress = 0f
            timeRemainingSec = updateIntervalMs / 1000f
            return@LaunchedEffect
        }

        val shouldCaptureStills = !isRealtimePreview

        if (shouldCaptureStills) {
            // 首次启动时，先拍一张照片作为背景
            takePhoto(
                imageCapture,
                cameraExecutor,
                { bitmap ->
                    if (isRealtimePreview) {
                        if (!bitmap.isRecycled) {
                            bitmap.recycle()
                        }
                    } else {
                        imageToShow = cropBitmapToAspectRatio(bitmap, screenAspectRatio)
                    }
                },
                {}
            )
            delay(1000)
        } else {
            progress = 0f
            timeRemainingSec = updateIntervalMs / 1000f
        }

        // 主循环：每 updateIntervalMs 更新一次。内部按 100ms 步进更新进度和剩余时间。
        val stepMs = 100L
        while (isActive) {
            var elapsed = 0L
            while (isActive && elapsed < updateIntervalMs) {
                delay(stepMs)
                elapsed += stepMs
                // 实时模式不刷进度状态，避免每 100ms 触发整屏重组压相机帧率
                if (shouldCaptureStills) {
                    val remaining = (updateIntervalMs - elapsed).coerceAtLeast(0L)
                    progress = (elapsed.toFloat() / updateIntervalMs.toFloat()).coerceIn(0f, 1f)
                    timeRemainingSec = remaining / 1000f
                }
            }

            if (!isActive) break

            if (shouldCaptureStills) {
                takePhoto(
                    imageCapture = imageCapture,
                    executor = cameraExecutor,
                    onImageCaptured = { newBitmap ->
                        if (isRealtimePreview) {
                            if (!newBitmap.isRecycled) {
                                newBitmap.recycle()
                            }
                        } else {
                            val croppedBitmap = cropBitmapToAspectRatio(newBitmap, screenAspectRatio)
                            lastBitmap?.let { oldBitmap ->
                                if (oldBitmap != croppedBitmap && !oldBitmap.isRecycled) {
                                    oldBitmap.recycle()
                                }
                            }
                            lastBitmap = croppedBitmap
                            imageToShow = croppedBitmap
                            Log.d("MainLoop", "Background photo updated.")
                        }
                    },
                    onError = { Log.e("MainLoop", "Photo capture failed", it) }
                )
            }

            // 重置进度（下一刻开始倒计时）
            progress = 0f
            timeRemainingSec = updateIntervalMs / 1000f
        }
    }

    // --- UI 界面 ---

    if (showPermissionGuide) {
        PermissionGuideDialog(
            autoCloseWhenAllGranted = permissionGuideAutoClose,
            onClose = {
                GalSettings.savePermissionGuideDone(context)
                showPermissionGuide = false
                // 刚授予位置权限时把定位拉起来
                MapLocation.start(context)
            }
        )
    }

    if (isIntervalDialogVisible) {
        val intervalMenu = rememberDraggableMenu("cg_interval")
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { isIntervalDialogVisible = false },
            properties = androidx.compose.ui.window.DialogProperties(
                usePlatformDefaultWidth = false
            )
        ) {
            ClearDialogDim()
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Transparent)
                    .onSizeChanged { intervalMenu.onParentSize(it) }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { isIntervalDialogVisible = false },
                contentAlignment = Alignment.Center
            ) {
                Box(modifier = Modifier.menuCardPosition(intervalMenu)) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth(0.80f)
                            .widthIn(max = 360.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0xD10B111A))
                            .border(
                                1.dp, Color(0xFF00E5FF).copy(alpha = 0.55f),
                                RoundedCornerShape(16.dp)
                            )
                            .clickable(
                                interactionSource =
                                    remember { MutableInteractionSource() },
                                indication = null
                            ) {}
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        DraggableMenuTitle(intervalMenu, "调整CG更新间隔")
                        Text(
                            "拖动滑块来设定画面更新的间隔时间",
                            color = Color.White, fontSize = 12.sp
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Slider(
                            value = pendingIntervalSec,
                            onValueChange = {
                                pendingIntervalSec =
                                    it.coerceIn(minIntervalSec, maxIntervalSec)
                            },
                            valueRange = minIntervalSec..maxIntervalSec
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            String.format("%.1f 秒", pendingIntervalSec),
                            color = Color.White, fontSize = 12.sp
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(onClick = {
                                isIntervalDialogVisible = false
                            }) {
                                Text("取消", color = Color.White)
                            }
                            TextButton(onClick = {
                                val clamped = pendingIntervalSec
                                    .coerceIn(minIntervalSec, maxIntervalSec)
                                val newIntervalMs =
                                    (clamped * 1000f).roundToInt().toLong()
                                updateIntervalMs = newIntervalMs
                                progress = 0f
                                timeRemainingSec = newIntervalMs / 1000f
                                isIntervalDialogVisible = false
                            }) {
                                Text("确定", color = Color(0xFF00E5FF))
                            }
                        }
                    }
                    DraggableMenuEdges(intervalMenu)
                }
            }
        }
    }

    if (showAiSettings) {
        val saved = remember { AiSettings.load(context) }
        var protocol by remember { mutableStateOf(saved.protocol) }
        var baseUrl by remember { mutableStateOf(saved.baseUrl) }
        var modelName by remember { mutableStateOf(saved.model) }
        var apiKey by remember { mutableStateOf(saved.apiKey) }
        var autoAnalyze by remember { mutableStateOf(saved.autoAnalyze) }
        var showKey by remember { mutableStateOf(false) }
        var fetching by remember { mutableStateOf(false) }
        var hotwords by remember { mutableStateOf(GalSettings.hotwords(context)) }
        var punctuation by remember {
            mutableStateOf(GalSettings.punctuation(context))
        }
        var remoteEnabled by remember {
            mutableStateOf(GalSettings.remoteEnabled(context))
        }
        var tsAuthKey by remember { mutableStateOf(GalSettings.authKey(context)) }
        var analysisMode by remember { mutableStateOf(GalSettings.analysisMode(context)) }
        var enrollStatus by remember {
            mutableStateOf(
                if (GalSettings.loadEmbedding(context) != null) "已录入本人声纹"
                else "还没录入声纹"
            )
        }
        var enrolling by remember { mutableStateOf(false) }
        // 照读录入：当前念到第几句（-1 未开始，0~3 进行中，4 念完）
        var enrollStep by remember { mutableStateOf(-1) }
        var enrollStop by remember { mutableStateOf(false) }
        var speakerThreshold by remember {
            mutableStateOf(GalSettings.speakerThreshold(context))
        }
        var lastSimilarity by remember {
            mutableStateOf(GalSettings.lastSimilarity(context))
        }
        var speakerAdaptive by remember {
            mutableStateOf(GalSettings.speakerAdaptive(context))
        }
        var adaptiveCount by remember {
            mutableStateOf(GalSettings.speakerAdaptiveCount(context))
        }
        var espConfig by remember { mutableStateOf(GalSettings.espConfig(context)) }
        var espName by remember { mutableStateOf(espConfig.profileName) }
        var espRelation by remember { mutableStateOf(espConfig.profileRelation) }
        var espNote by remember { mutableStateOf(espConfig.profileNote) }
        var espCustomFields by remember { mutableStateOf(espConfig.customFields) }
        fun updateEsp(newConfig: com.jstone.livegalgame.ai.EspConfig) {
            espConfig = newConfig
            GalSettings.saveEspConfig(context, newConfig)
        }
        var fetchedModels by remember { mutableStateOf<List<String>>(emptyList()) }
        var fetchError by remember { mutableStateOf<String?>(null) }
        val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
        val dialogScope = rememberCoroutineScope()

        fun currentConfig() = AiConfig(
            protocol, baseUrl.trim(), modelName.trim(), apiKey.trim(),
            autoAnalyze, saved.asrModel
        )

        // 紧凑卡片式二级菜单：居中、可滚动、点外部关闭，背景板收小；
        // 横屏宽 44%/高自适应上限 62% 屏高，竖屏宽 80%/高上限 65%，
        // 半透明深色底，霓虹只用在细描边和文字点缀
        val settingsConfig = LocalConfiguration.current
        val settingsLandscape =
            settingsConfig.screenWidthDp > settingsConfig.screenHeightDp
        var settingsVisible by remember { mutableStateOf(false) }
        val settingsMenu = rememberDraggableMenu("settings")
        LaunchedEffect(Unit) { settingsVisible = true }
        fun closeSettings() {
            if (!settingsVisible) return
            settingsVisible = false
            dialogScope.launch {
                delay(210)
                showAiSettings = false
            }
        }
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { closeSettings() },
            properties = androidx.compose.ui.window.DialogProperties(
                usePlatformDefaultWidth = false
            )
        ) {
            ClearDialogDim()
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Transparent)
                    .onSizeChanged { settingsMenu.onParentSize(it) }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { closeSettings() },
                contentAlignment = Alignment.Center
            ) {
                AnimatedVisibility(
                    visible = settingsVisible,
                    enter = slideInVertically(tween(260)) { it / 4 } + fadeIn(tween(260)),
                    exit = slideOutVertically(tween(200)) { it / 4 } + fadeOut(tween(200))
                ) {
                Box(modifier = Modifier.menuCardPosition(settingsMenu)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(if (settingsLandscape) 0.44f else 0.80f)
                        .widthIn(max = if (settingsLandscape) 400.dp else 380.dp)
                        .heightIn(
                            max = (settingsConfig.screenHeightDp *
                                (if (settingsLandscape) 0.62f else 0.65f)).dp
                        )
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xD10B111A))
                        .border(
                            1.dp, Color(0xFF00E5FF).copy(alpha = 0.55f),
                            RoundedCornerShape(16.dp)
                        )
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {}
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                // 去掉按钮/勾选框 48dp 最小触控尺寸顶高，默认字号收一档
                CompositionLocalProvider(
                    LocalMinimumInteractiveComponentSize provides Dp.Unspecified,
                    LocalTextStyle provides TextStyle(fontSize = 12.sp)
                ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    DraggableMenuTitle(
                        settingsMenu,
                        if (analysisMode == "agent") "绑定 Agent（内置 Tailscale）"
                        else "添加 AI 渠道"
                    )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        "分析方案（二选一，切换立即生效）当前生效：" +
                            if (analysisMode == "agent") "绑定 Agent" else "第三方 AI 渠道",
                        color = Color(0xFF9FB3C8), fontSize = 12.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(
                            "api" to "第三方 AI 渠道（填 Key）",
                            "agent" to "绑定 Agent（不用 Key）"
                        ).forEach { (value, label) ->
                            TextButton(contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), 
                                onClick = {
                                    // 严格互斥：切换立即落盘，停掉另一方案
                                    analysisMode = value
                                    GalSettings.saveAnalysisMode(context, value)
                                    aiGenerationState.value++
                                    aiLoadingState.value = false
                                    aiPendingState.value = false
                                    aiOptionsState.value = emptyList()
                                    GalState.options.value = emptyList()
                                    if (value == "agent") {
                                        // 停 API：上面已作废在途请求，之后只走队列
                                        aiErrorState.value =
                                            "等绑定的 Agent 回选项…（确认远程已开、Agent 已绑定）"
                                        if (remoteEnabled) RemoteService.start(context)
                                    } else {
                                        // 停远程：关本地服务+tsbridge，清 Agent 队列
                                        com.jstone.livegalgame.ai.AgentQueue.clear()
                                        RemoteService.stop(context)
                                        aiErrorState.value = null
                                    }
                                },
                                modifier = Modifier.weight(1f).background(
                                    if (analysisMode == value) Color(0xFF3A4A5E)
                                    else Color(0xFF232D3A),
                                    RoundedCornerShape(20.dp)
                                )
                            ) {
                                Text(label, color = Color.White, fontSize = 12.sp)
                            }
                        }
                    }
                    if (analysisMode == "agent") {
                        Text(
                            "绑定步骤：1) 下面打开「开启远程接口」并登录 Tailscale；" +
                                "2) 点「复制 Agent 接入说明」发给你的 Agent；" +
                                "3) 保存。之后每句话 Agent 拉走分析、回填选项，" +
                                "不用填任何 API Key。",
                            color = Color(0xFF9FB3C8), fontSize = 11.sp
                        )
                        TextButton(contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), onClick = {
                            val ip = GalState.remoteIp.value ?: "<手机的 Tailscale 地址>"
                            // 复制内容带完整 Token 明文和全部接口说明，
                            // 整段粘给任何 Agent 就能照着直接接入；
                            // 设置页界面上仍只掩码显示
                            val token = GalSettings.remoteToken(context)
                            val guide = """
LiveGalGame Agent 绑定接入说明（照着做即可，不用再问用户）

【这是什么】
手机应用 LiveGalGame 在听现场对话并实时转成文字句子。你（Agent）通过手机内置 Tailscale 暴露的 HTTP 接口长轮询拿待分析句子，根据对话给出 3 个回复选项回填，选项会显示在手机画面上供用户点选。不要填任何 API Key。

【地址与鉴权】
基础地址：http://$ip:18766
Token：$token
每个请求都必须带请求头：Authorization: Bearer $token
（也可用查询参数 ?token=$token 代替请求头，但优先用请求头。）
请求/返回都是 JSON，编码 UTF-8。POST 时带 Content-Type: application/json。

【先确认模式（重要）】
先 GET /status 看 analysisMode：
- "agent"：当前是绑定 Agent 方案，你可以开始长轮询干活。
- "api"：用户切到了第三方 AI 渠道方案，两个方案严格互斥，这时你不要抢、不要回填选项，停下等待用户切回 Agent 方案再继续。
status 返回示例：{"listening":true,"overlayActive":true,"partial":"正在识别的半句","lastSentence":"【我】上一句","options":[{"text":"选项","delta":2,"tag":"温柔"}],"affectionPercent":55,"remoteStatus":"已连上 Tailscale","analysisMode":"agent","agentWaiting":true,"agentLastSeenMs":1735689600000,"tailscale":{...连接诊断，一般不用看...}}
字段含义：listening=是否在听；overlayActive=悬浮窗是否开着；partial=还没说完的半句；lastSentence=最近一整句；options=当前画面上显示的选项（每项含 text/delta/tag，tag 是情感标签）；affectionPercent=好感度 0~100；agentWaiting=有没有句子在等你回选项。

【主循环：长轮询拿句子】
循环执行：GET /pending?wait=25
wait 是长轮询等待秒数（0~30），建议 25。没句子时请求会挂住等，有句子立刻返回；等满还没句子返回 {"pending":false}，这不是错误，马上再发下一次，不要退出、不要报错给用户。
有句子时返回示例：{"pending":true,"id":7,"sentences":["【对方】今天过得怎么样","【我】还行，就是有点累"],"affectionPercent":55,"createdAtMs":1735689600000,"instruction":"..."}
- id：这批句子的编号，回填时必须原样带回；只保留最新一批，旧 id 会过期。
- sentences：最近几句对话（按时间顺序），据此理解上下文。
- affectionPercent：当前好感度 0~100，越高关系越亲近，给选项时语气可随之调整。

【句子标签与错字】
句首【我·0.52】=用户本人在说话，数字是声纹相似度；【对方·0.31】=对话的另一方在说话；【我·沿用】是短句沿用上一句判断；没标签=没录声纹或没判断出来，按上下文推断谁说的。
语音识别可能有错字、同音字、标点不准，按语义理解，不要纠结字面，更不要在选项里指出错字。

【回填选项】
想好 3 个回复选项后：POST /options
请求体示例：{"id":7,"options":[{"text":"累就早点休息，我陪你聊会儿","delta":4,"tag":"温柔"},{"text":"累成这样，要我给你捶捶背不","delta":1,"tag":"调皮"},{"text":"我陪你，你先别睡","delta":-1,"tag":"直接"}]}
- options 固定给 3 个，text 是用户可以照着说出口的回复（口语、简短、贴合上下文，站在用户【我】的立场说）。
- 三选项风格必须拉开分工，不要三个都稳妥：一个稳妥温柔（体贴接住对方）、一个幽默调皮（带点玩笑撩拨）、一个直接直球（直白表态不绕弯）。
- tag 是情感标签，每项都带，从「温柔/幽默/直接/调皮/认真」里选最贴这句的一个；显示在选项前小字。实在拿不准可以省略 tag，界面就不显示，不会报错。
- delta 是好感度增量，整数 -10~10：体贴加分、冷淡敷衍减分；一般在 -5~5，极端情况才用满。三个选项的 delta 要拉开差距（例如 +4、+1、-2 这种分布），不要都挤在 0 附近。用户点选后好感度按 delta 变化（百分点），并在好感条旁飘字。
成功返回 200 {"ok":true}，然后立刻回到长轮询等下一批。
返回 409 {"error":"id 已过期或没有待分析句子..."}：说明用户已经说了新话、这批作废了，不要重试旧 id，直接重新 GET /pending?wait=25 拿最新一批。
返回 400：请求体不是合法 JSON 或 options 为空，检查格式后重发（id 还没过期的话）。

【其他接口】
GET /history：返回 {"sentences":[...]}，本轮全部已识别句子。刚接入或断线重连时先拉一次补上下文。
POST /listen/start：远程开始监听，返回 {"ok":true,"listening":true}。若返回 409，说明手机悬浮窗还没开（安卓不允许后台直接开麦），提示用户先在应用里打开悬浮窗模式，你不要反复重试。
POST /listen/stop：远程停止监听，返回 {"ok":true,"listening":false}。
GET /status：见上，查模式、监听状态、好感度和连接诊断。

【错误处理】
401 {"error":"token 不对"}：Token 错了或用户重置过 Token。停下，告诉用户重新点「复制 Agent 接入说明」发你新版，不要猜 Token。
404：接口路径写错，核对上面的路径（注意 /pending、/options、/history、/status、/listen/start、/listen/stop）。
连接超时/连不上：手机可能离线、锁屏久了或 Tailscale 断了。隔几秒重试几次；长时间连不上就停下并告诉用户检查手机应用和网络，不要无限快速重试刷屏。
空闲时（pending 一直 false）就保持长轮询安静等待，这是正常状态，不要给用户发消息汇报"没句子"。

【curl 示例】
curl -H "Authorization: Bearer $token" "http://$ip:18766/status"
curl -H "Authorization: Bearer $token" "http://$ip:18766/pending?wait=25"
curl -X POST -H "Authorization: Bearer $token" -H "Content-Type: application/json" -d '{"id":7,"options":[{"text":"选项一","delta":4,"tag":"温柔"},{"text":"选项二","delta":1,"tag":"幽默"},{"text":"选项三","delta":-2,"tag":"直接"}]}' "http://$ip:18766/options"

【一句话总结流程】
GET /status 确认 analysisMode=agent → GET /history 补上下文 → 循环 { GET /pending?wait=25 → pending=true 就按 sentences 想 3 个选项 → POST /options 带 id 回填 → 409 就丢弃重拉 }。
""".trimIndent()
                            clipboard.setText(
                                androidx.compose.ui.text.AnnotatedString(guide)
                            )
                            android.widget.Toast.makeText(
                                context, "接入说明已复制（含完整 Token），直接粘给 Agent",
                                android.widget.Toast.LENGTH_SHORT
                            ).show()
                        }) {
                            Text("复制 Agent 接入说明（含 Token）", color = Color(0xFF00E5FF))
                        }
                    }
                    if (analysisMode == "agent") {
                    Text("远程（内置 Tailscale）", color = Color(0xFF9FB3C8), fontSize = 12.sp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = remoteEnabled,
                            onCheckedChange = {
                                remoteEnabled = it
                                GalSettings.saveRemoteEnabled(context, it)
                                // 勾上立刻启动，不等点保存（保存会关设置页，
                                // 登录按钮就看不见了）
                                if (it) RemoteService.start(context)
                                else RemoteService.stop(context)
                            }
                        )
                        Text("开启远程接口（勾上立即启动）", color = Color.White)
                    }
                    Text(
                        "状态：" + GalState.remoteStatus.value +
                            (if (GalState.remoteResident.value) "（常驻中，切后台不断）" else ""),
                        color = Color.White, fontSize = 12.sp
                    )
                    var tokenTick by remember { mutableStateOf(0) }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        // 掩码显示，别整串明文常驻（截图会暴露）
                        Text(
                            "Token：••••••••（已隐藏，旧 Token 已自动轮换）",
                            color = Color(0xFF9FB3C8), fontSize = 11.sp
                        )
                        TextButton(contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), onClick = {
                            clipboard.setText(
                                androidx.compose.ui.text.AnnotatedString(
                                    GalSettings.remoteToken(context)
                                )
                            )
                            android.widget.Toast.makeText(
                                context, "Token 已复制",
                                android.widget.Toast.LENGTH_SHORT
                            ).show()
                        }) {
                            Text("复制 Token", color = Color(0xFF8AB4F8))
                        }
                        TextButton(contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), onClick = {
                            GalSettings.resetRemoteToken(context)
                            tokenTick++
                            android.widget.Toast.makeText(
                                context,
                                "Token 已重置，旧 Token 失效，请重新复制接入说明给 Agent",
                                android.widget.Toast.LENGTH_LONG
                            ).show()
                        }) {
                            Text("重置 Token", color = Color.White)
                        }
                    }
                    if (remoteEnabled && GalState.remoteIp.value == null) {
                        val authUrl = GalState.remoteAuthUrl.value
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), 
                                enabled = authUrl != null,
                                onClick = {
                                    authUrl?.let { url ->
                                        runCatching {
                                            context.startActivity(
                                                Intent(
                                                    Intent.ACTION_VIEW,
                                                    Uri.parse(url)
                                                )
                                            )
                                        }.onFailure {
                                            clipboard.setText(
                                                androidx.compose.ui.text
                                                    .AnnotatedString(url)
                                            )
                                            android.widget.Toast.makeText(
                                                context,
                                                "打不开浏览器，登录链接已复制，粘贴到浏览器打开",
                                                android.widget.Toast.LENGTH_LONG
                                            ).show()
                                        }
                                    }
                                }
                            ) {
                                Text(
                                    if (authUrl != null) "在浏览器登录 Tailscale"
                                    else "登录链接获取中…",
                                    color = if (authUrl != null) {
                                        Color(0xFF8AB4F8)
                                    } else {
                                        Color(0xFF9FB3C8)
                                    }
                                )
                            }
                            if (authUrl != null) {
                                TextButton(contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), onClick = {
                                    clipboard.setText(
                                        androidx.compose.ui.text.AnnotatedString(authUrl)
                                    )
                                }) {
                                    Text("复制登录链接", color = Color(0xFF8AB4F8))
                                }
                            }
                            TextButton(contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), onClick = {
                                RemoteServer.restartTsBridge(context)
                            }) {
                                Text("重新获取登录链接", color = Color.White)
                            }
                        }
                        authUrl?.let {
                            Text(it, color = Color(0xFF9FB3C8), fontSize = 10.sp)
                        }
                    }
                    OutlinedTextField(
                        value = tsAuthKey, onValueChange = { tsAuthKey = it },
                        label = { Text("Tailscale auth key（可选，代替浏览器登录）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        "浏览器登录走不通时用 auth key：在电脑打开 " +
                            "login.tailscale.com → Settings → Keys → " +
                            "Generate auth key，生成后粘贴到上面，点下面按钮立即生效。",
                        color = Color(0xFF9FB3C8), fontSize = 11.sp
                    )
                    TextButton(contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), onClick = {
                        GalSettings.save(
                            context, hotwords, punctuation,
                            true, tsAuthKey, analysisMode, musicEnabled
                        )
                        remoteEnabled = true
                        RemoteServer.restartTsBridge(context)
                        android.widget.Toast.makeText(
                            context, "已用 auth key 重启 Tailscale 节点",
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                    }) {
                        Text("用 auth key 登录（立即生效）", color = Color(0xFF8AB4F8))
                    }
                    Text("远程日志（卡住时截图这块）", color = Color(0xFF9FB3C8), fontSize = 12.sp)
                    Text(
                        "进程状态：" + GalState.remoteStatus.value +
                            "；登录链接：" +
                            (GalState.remoteAuthUrl.value ?: "还没拿到") +
                            "；地址：" + (GalState.remoteIp.value ?: "未连上"),
                        color = Color.White, fontSize = 11.sp
                    )
                    GalState.remoteLog.takeLast(15).forEach { logLine ->
                        Text(logLine, color = Color(0xFF9FB3C8), fontSize = 10.sp)
                    }
                    TextButton(contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), onClick = {
                        clipboard.setText(
                            androidx.compose.ui.text.AnnotatedString(
                                GalState.remoteLog.joinToString("\n")
                            )
                        )
                    }) {
                        Text("复制远程日志", color = Color(0xFF8AB4F8))
                    }
                    }
                    if (analysisMode == "api") {
                    Text("兼容协议", color = Color(0xFF9FB3C8), fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(
                            "openai" to "OpenAI",
                            "anthropic" to "Anthropic",
                            "responses" to "Responses"
                        ).forEach { (value, label) ->
                            TextButton(contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), 
                                onClick = { protocol = value },
                                modifier = Modifier.background(
                                    if (protocol == value) Color(0xFF3A4A5E)
                                    else Color(0xFF232D3A),
                                    RoundedCornerShape(20.dp)
                                )
                            ) {
                                Text(label, color = Color.White, fontSize = 12.sp)
                            }
                        }
                    }
                    Text("常用预设（选完只填 Key）", color = Color(0xFF9FB3C8), fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(
                            "DeepSeek" to ("https://api.deepseek.com/v1" to "deepseek-chat"),
                            "硅基流动" to ("https://api.siliconflow.cn/v1" to
                                "deepseek-ai/DeepSeek-V3"),
                            "智谱" to ("https://open.bigmodel.cn/api/paas/v4" to "glm-4-flash"),
                            "OpenAI" to ("https://api.openai.com/v1" to "gpt-4o-mini")
                        ).forEach { (name, preset) ->
                            TextButton(contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), 
                                onClick = {
                                    protocol = "openai"
                                    baseUrl = preset.first
                                    modelName = preset.second
                                },
                                modifier = Modifier.background(
                                    if (baseUrl == preset.first) Color(0xFF3A4A5E)
                                    else Color(0xFF232D3A),
                                    RoundedCornerShape(20.dp)
                                )
                            ) {
                                Text(name, color = Color.White, fontSize = 12.sp)
                            }
                        }
                    }
                    OutlinedTextField(
                        value = baseUrl, onValueChange = { baseUrl = it },
                        label = { Text("Base URL") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        OutlinedTextField(
                            value = apiKey, onValueChange = { apiKey = it },
                            label = { Text("API Key") }, singleLine = true,
                            visualTransformation = if (showKey) {
                                androidx.compose.ui.text.input.VisualTransformation.None
                            } else {
                                PasswordVisualTransformation()
                            },
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), onClick = {
                            clipboard.getText()?.text?.let { apiKey = it.trim() }
                        }) { Text("粘贴", color = Color(0xFF8AB4F8)) }
                        TextButton(contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), onClick = { showKey = !showKey }) {
                            Text(if (showKey) "隐藏" else "显示", color = Color(0xFF8AB4F8))
                        }
                    }
                    Text(
                        "Key 只存本机，只发往上面填的地址。",
                        color = Color(0xFF9FB3C8), fontSize = 11.sp
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        OutlinedTextField(
                            value = modelName, onValueChange = { modelName = it },
                            label = { Text("模型（可手动填）") }, singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), 
                            enabled = !fetching,
                            onClick = {
                                fetching = true
                                fetchError = null
                                dialogScope.launch {
                                    try {
                                        fetchedModels =
                                            AiAnalyzer.fetchModels(currentConfig())
                                    } catch (error: Exception) {
                                        fetchError = error.message ?: "获取模型失败"
                                    } finally {
                                        fetching = false
                                    }
                                }
                            }
                        ) {
                            Text(
                                if (fetching) "获取中…" else "获取模型",
                                color = Color(0xFF8AB4F8)
                            )
                        }
                    }
                    fetchError?.let {
                        Text(it, color = Color(0xFFFF8A80), fontSize = 11.sp)
                    }
                    fetchedModels.forEach { fetched ->
                        TextButton(contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), 
                            onClick = { modelName = fetched },
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (modelName == fetched) Color(0xFF3A4A5E)
                                    else Color(0xFF232D3A),
                                    RoundedCornerShape(10.dp)
                                )
                        ) {
                            Text(fetched, color = Color.White, fontSize = 12.sp)
                        }
                    }
                    Text(
                        "语音识别是内置离线引擎，不用联网、不用 Key。" +
                            "这里填的渠道只负责 AI 分析。",
                        color = Color(0xFF9FB3C8), fontSize = 11.sp
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = autoAnalyze,
                            onCheckedChange = { autoAnalyze = it }
                        )
                        Text("每句说完自动分析", color = Color.White)
                    }
                    }
                    Text("通用设置", color = Color(0xFF9FB3C8), fontSize = 12.sp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = musicEnabled,
                            onCheckedChange = {
                                musicEnabled = it
                                GalSettings.saveMusic(context, it)
                                if (!it) releasePlayer()
                            }
                        )
                        Text("背景音乐", color = Color.White)
                    }
                    Text("热词（人名、地名，一行一个）", color = Color(0xFF9FB3C8), fontSize = 12.sp)
                    OutlinedTextField(
                        value = hotwords, onValueChange = { hotwords = it },
                        label = { Text("例如：螺母") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = punctuation,
                            onCheckedChange = { punctuation = it }
                        )
                        Text("标点恢复（离线模型）", color = Color.White)
                    }
                    Text("声纹分人", color = Color(0xFF9FB3C8), fontSize = 12.sp)
                    Text(enrollStatus, color = Color.White, fontSize = 12.sp)
                    Text(
                        "点开始后照着念下面四句，念完一句停一下会自动跳下一句。" +
                            "录之前先关电视、风扇和音乐，旁边的人先别说话；" +
                            "离手机一臂远、用平时说话的距离和音量，别贴太近也别喊，" +
                            "四句念完最准（约 15 秒）。旧声纹在新录成功前不会被覆盖。" +
                            "本版录入与识别统一了音频管道，升级后建议重新录入一次。",
                        color = Color(0xFF9FB3C8), fontSize = 11.sp
                    )
                    ENROLL_PROMPTS.forEachIndexed { index, prompt ->
                        val isCurrent = enrolling && enrollStep == index
                        val isDone = enrollStep > index || enrollStep == ENROLL_PROMPTS.size
                        Text(
                            (if (isDone) "✓ " else if (isCurrent) "▶ " else "${index + 1}. ") + prompt,
                            color = if (isCurrent) Color(0xFF8AB4F8)
                            else if (isDone) Color(0xFF7BC47F) else Color.White,
                            fontSize = if (isCurrent) 15.sp else 13.sp,
                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (isCurrent) Color(0xFF2A3A4F) else Color(0xFF232D3A),
                                    RoundedCornerShape(10.dp)
                                )
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), 
                            enabled = !enrolling,
                            onClick = {
                                enrolling = true
                                enrollStop = false
                                enrollStep = 0
                                enrollStatus = "录音中，照着念第一句，念完停一下…"
                                dialogScope.launch {
                                    val recording = recordEnrollmentAudio(
                                        onSentence = { done ->
                                            dialogScope.launch {
                                                enrollStep = done
                                                enrollStatus = if (done >= ENROLL_PROMPTS.size)
                                                    "四句念完了，正在生成声纹…"
                                                else "录音中，接着念第 ${done + 1} 句…"
                                            }
                                        },
                                        shouldStop = { enrollStop }
                                    )
                                    if (recording == null || recording.segments.isEmpty()) {
                                        enrollStatus = "没录到声音，检查麦克风权限后重试（旧声纹还在）"
                                        enrollStep = -1
                                    } else {
                                        val quality =
                                            SpeechExtras.qualityWarning(recording.allAudio)
                                        if (quality?.severe == true) {
                                            enrollStatus = quality.message + "（旧声纹还在）"
                                            enrollStep = -1
                                        } else {
                                            val result = SpeechExtras.enrollEmbedding(
                                                context, recording.segments
                                            )
                                            if (result != null) {
                                                GalSettings.saveEmbedding(
                                                    context, result.embedding,
                                                    isEnrollment = true
                                                )
                                                adaptiveCount = 0
                                                enrollStep = ENROLL_PROMPTS.size
                                                enrollStatus =
                                                    "已录入本人声纹（${result.segmentCount} 句平均，" +
                                                        "自检相似度 " +
                                                        String.format(
                                                            "%.2f", result.selfSimilarity
                                                        ) + "），之后每句会标【我/对方】" +
                                                        (quality?.let { "。${it.message}" } ?: "")
                                            } else {
                                                enrollStatus =
                                                    "录入失败，检查麦克风权限后重试（旧声纹还在）"
                                                enrollStep = -1
                                            }
                                        }
                                    }
                                    enrolling = false
                                }
                            }
                        ) {
                            Text(
                                if (enrolling) "录音中…" else "开始照读录入（约 15 秒）",
                                color = Color(0xFF8AB4F8)
                            )
                        }
                        if (enrolling) {
                            TextButton(contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), onClick = { enrollStop = true }) {
                                Text("提前结束并保存", color = Color(0xFFFFCC80))
                            }
                        }
                        TextButton(contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), 
                            enabled = !enrolling,
                            onClick = {
                                GalSettings.clearEmbedding(context)
                                enrollStep = -1
                                lastSimilarity = -1f
                                adaptiveCount = 0
                                enrollStatus = "已清除声纹，不再标【我/对方】"
                            }
                        ) { Text("清除声纹", color = Color.White) }
                        TextButton(contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            enabled = !enrolling && adaptiveCount > 0,
                            onClick = {
                                if (GalSettings.resetEmbeddingToEnrolled(context)) {
                                    adaptiveCount = 0
                                    enrollStatus = "已还原到录入时的声纹"
                                }
                            }
                        ) { Text("还原录入声纹", color = Color.White) }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = speakerAdaptive,
                            onCheckedChange = {
                                speakerAdaptive = it
                                GalSettings.saveSpeakerAdaptive(context, it)
                            }
                        )
                        Text(
                            "自适应更新声纹（高置信判【我】时缓慢更新" +
                                if (adaptiveCount > 0) "，已更新 $adaptiveCount 次）"
                                else "）",
                            color = Color.White, fontSize = 12.sp
                        )
                    }
                    Text(
                        "判定阈值 " + String.format("%.2f", speakerThreshold) +
                            "（默认宽松 0.45）：相似度达到它才判【我】，每句标签" +
                            "带相似度数值。自己常被判【对方】就调宽松，" +
                            "别人常被判【我】就调严格。不足 1.5 秒的短句不判，" +
                            "沿用上一句标签。",
                        color = Color(0xFF9FB3C8), fontSize = 11.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(0.45f to "宽松 0.45（默认）", 0.55f to "标准 0.55", 0.65f to "严格 0.65")
                            .forEach { (value, label) ->
                                TextButton(contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), 
                                    onClick = {
                                        speakerThreshold = value
                                        GalSettings.saveSpeakerThreshold(context, value)
                                    },
                                    modifier = Modifier.background(
                                        if (speakerThreshold == value) Color(0xFF3A4A5E)
                                        else Color(0xFF232D3A),
                                        RoundedCornerShape(10.dp)
                                    )
                                ) { Text(label, color = Color.White) }
                            }
                    }
                    Slider(
                        value = speakerThreshold,
                        onValueChange = {
                            speakerThreshold = it
                            GalSettings.saveSpeakerThreshold(context, it)
                        },
                        valueRange = 0.35f..0.75f,
                        steps = 39
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            if (lastSimilarity < 0f) "上次识别相似度：还没识别过"
                            else "上次识别相似度：" +
                                String.format("%.2f", lastSimilarity) +
                                if (lastSimilarity >= speakerThreshold) "（判为【我】）"
                                else "（判为【对方】）",
                            color = Color.White, fontSize = 12.sp
                        )
                        TextButton(contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), onClick = {
                            lastSimilarity = GalSettings.lastSimilarity(context)
                        }) { Text("刷新", color = Color(0xFF8AB4F8)) }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), onClick = {
                            permissionGuideAutoClose = false
                            showPermissionGuide = true
                            closeSettings()
                        }) {
                            Text("重新打开权限引导", color = Color(0xFF00E5FF))
                        }
                        Checkbox(
                            checked = espConfig.mapEnabled,
                            onCheckedChange = {
                                updateEsp(espConfig.copy(mapEnabled = it))
                            }
                        )
                        Text("左上角地图/指南针", color = Color.White)
                    }
                    Text("人物检测框（本地检测，不上传画面）", color = Color(0xFF00E5FF), fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                    Text(
                        "角标框锁人、骨骼线、头顶名字/距离/年龄/身高（估算）。" +
                            "姿态优先用旋转矢量融合，身高距离用俯仰角和手机离地高" +
                            "三角解算（几何）；脚被挡住时用肩/髋/膝关键点比例推" +
                            "全身高（比例），标方法和可信度。档案显示在画面里最大" +
                            "的人身上（不做身份识别）。",
                        color = Color(0xFF9FB3C8), fontSize = 11.sp
                    )
                    var sensorTick by remember { mutableStateOf(0) }
                    LaunchedEffect(Unit) {
                        while (true) {
                            delay(800)
                            sensorTick++
                        }
                    }
                    Text(
                        if (sensorTick >= 0) SensorFusion.probe(context) else "",
                        color = Color(0xFF7BC47F), fontSize = 11.sp
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = espConfig.enabled,
                            onCheckedChange = { updateEsp(espConfig.copy(enabled = it)) }
                        )
                        Text("开启人物检测框", color = Color.White)
                        Checkbox(
                            checked = espConfig.skeleton,
                            onCheckedChange = { updateEsp(espConfig.copy(skeleton = it)) }
                        )
                        Text("骨骼线", color = Color.White)
                    }
                    Text(
                        "线宽 " + String.format("%.1f", espConfig.lineWidth) +
                            " · 字号 " + espConfig.fontSize.toInt(),
                        color = Color(0xFF9FB3C8), fontSize = 11.sp
                    )
                    Slider(
                        value = espConfig.lineWidth,
                        onValueChange = { updateEsp(espConfig.copy(lineWidth = it)) },
                        valueRange = 1f..5f, steps = 7
                    )
                    Slider(
                        value = espConfig.fontSize,
                        onValueChange = { updateEsp(espConfig.copy(fontSize = it)) },
                        valueRange = 10f..20f, steps = 9
                    )
                    Text(
                        "手机离地高 " + String.format("%.2f", espConfig.phoneHeightM) +
                            " 米 · 自己身高 " + espConfig.userHeightCm.toInt() + " 厘米",
                        color = Color(0xFF9FB3C8), fontSize = 11.sp
                    )
                    Slider(
                        value = espConfig.phoneHeightM,
                        onValueChange = { updateEsp(espConfig.copy(phoneHeightM = it)) },
                        valueRange = 0.8f..2.0f, steps = 23
                    )
                    Slider(
                        value = espConfig.userHeightCm,
                        onValueChange = { updateEsp(espConfig.copy(userHeightCm = it)) },
                        valueRange = 140f..200f, steps = 59
                    )
                    Text(
                        "校准身高：先量平时举手机时镜头离地多高（站着约1.4~1.6米、" +
                            "坐着约1.1~1.3米），上面滑杆填这个数；再水平举手机点下面" +
                            "校准俯仰。手机离地高填错，身高距离会整体偏。",
                        color = Color(0xFF9FB3C8), fontSize = 11.sp
                    )
                    TextButton(contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), onClick = {
                        // 水平举手机对准前方时点：把当前俯仰读数归零校准
                        updateEsp(
                            espConfig.copy(
                                pitchOffsetDeg = -SensorFusion.cameraElevationDeg
                            )
                        )
                        android.widget.Toast.makeText(
                            context, "俯仰角已校准（当前姿态记为水平）",
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                    }) {
                        Text("一键校准俯仰角（水平举手机时点）", color = Color(0xFF00E5FF))
                    }
                    OutlinedTextField(
                        value = espName, onValueChange = { espName = it },
                        label = { Text("档案名字") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = espRelation, onValueChange = { espRelation = it },
                        label = { Text("关系") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = espNote, onValueChange = { espNote = it },
                        label = { Text("备注") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = espCustomFields,
                        onValueChange = { espCustomFields = it },
                        label = { Text("自定义字段（一行一个，如：生日：10月6日）") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), onClick = { closeSettings() }) {
                            Text("取消", color = Color.White)
                        }
                        TextButton(contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), onClick = {
                            GalSettings.saveEspConfig(
                                context,
                                espConfig.copy(
                                    profileName = espName,
                                    profileRelation = espRelation,
                                    profileNote = espNote,
                                    customFields = espCustomFields
                                )
                            )
                            AiSettings.save(context, currentConfig())
                            GalSettings.save(
                                context, hotwords, punctuation,
                                remoteEnabled, tsAuthKey,
                                analysisMode, musicEnabled
                            )
                            if (analysisMode == "agent" && remoteEnabled) {
                                RemoteService.start(context)
                            } else {
                                RemoteService.stop(context)
                            }
                            closeSettings()
                        }) {
                            Text(
                                "保存", color = Color(0xFF00E5FF), fontSize = 13.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }
                }
                }
                }
                DraggableMenuEdges(settingsMenu)
                }
                }
            }
        }
    }

    CameraScreenContent(
        isLoading = isLoading,
        imageToShow = imageToShow,
        captionToShow = captionToShow,
        progress = progress,
        timeRemainingSec = timeRemainingSec,
        isRealtimePreview = isRealtimePreview,
        chapterTitle = chapterTitle,
        previewView = { AndroidView({ previewView }, modifier = Modifier.fillMaxSize()) },
        affectionLevel = affectionLevel,
        onSaveSnapshot = ::saveCurrentScreen,
        onManageTriggers = onManageTriggers,
        onAdjustInterval = {
            pendingIntervalSec = (updateIntervalMs / 1000f).coerceIn(minIntervalSec, maxIntervalSec)
            isIntervalDialogVisible = true
        },
        onTogglePreviewMode = ::togglePreviewMode,
        flashAlpha = flashAlpha,
        aiOptions = aiOptionsState.value,
        aiLoading = aiLoadingState.value,
        aiWaiting = aiLoadingState.value || GalState.agentWaiting.value,
        aiWaitingText = if (GalState.agentWaiting.value) {
            "等 Agent 回选项…"
        } else {
            "正在想回复…"
        },
        aiError = aiErrorState.value,
        onAiAnalyze = {
            analyzeAi(manual = true, extraSentence = currentPartialText)
        },
        onAiSettings = { showAiSettings = true },
        onOverlay = {
            if (!Settings.canDrawOverlays(context)) {
                aiErrorState.value = "先允许悬浮窗权限，回来再点一次"
                context.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + context.packageName)
                    )
                )
            } else {
                GalState.sentences.clear()
                GalState.sentences.addAll(recognizedSentences)
                GalState.options.value = aiOptionsState.value
                GalState.affection.value = affectionState.value
                OverlayService.start(context)
            }
        },
        onAiOptionSelected = { option ->
            affectionState.value =
                (affectionState.value + option.delta / 100f).coerceIn(0f, 1f)
            // 点选的 delta 在好感条旁飘 +N/-N
            GalState.floatAffection(option.delta)
            // 点选只是记好感度，不打断监听：下一句一说完立刻更新新选项
            recognizedSentences.add("▶ " + option.text)
            aiOptionsState.value = emptyList()
            aiLastChosenState.value = option.text
            val config = AiSettings.load(context)
            if (!config.autoAnalyze) {
                AiSettings.save(context, config.copy(autoAnalyze = true))
            }
        }
    )
}

@Composable
private fun CameraScreenContent(
    isLoading: Boolean,
    imageToShow: Bitmap?,
    captionToShow: String,
    progress: Float,
    timeRemainingSec: Float,
    isRealtimePreview: Boolean = false,
    chapterTitle: String,
    previewView: @Composable () -> Unit,
    affectionLevel: Float,
    onSaveSnapshot: (String) -> Unit = {},
    onManageTriggers: () -> Unit = {},
    onAdjustInterval: () -> Unit = {},
    onTogglePreviewMode: () -> Unit = {},
    flashAlpha: Float = 0f,
    aiOptions: List<AiOption> = emptyList(),
    aiLoading: Boolean = false,
    aiWaiting: Boolean = false,
    aiWaitingText: String = "正在想回复…",
    aiError: String? = null,
    onAiAnalyze: () -> Unit = {},
    onAiSettings: () -> Unit = {},
    onOverlay: () -> Unit = {},
    onAiOptionSelected: (AiOption) -> Unit = {}
) {
    val configuration = LocalConfiguration.current

    val density = LocalDensity.current
    // 小地图贴左上角（8dp 边距）：罗盘条 20 + 圆 104 + 战术坐标块约 84，
    // 好感度细条（无贴图）排在坐标块下方；地图关掉时排在章节文字下方
    val minimapEnabled = GalState.espConfig.value.mapEnabled
    val affectionTopOffset = if (minimapEnabled) 224.dp else 48.dp
    val affectionBarWidth = 6.dp

    // 左右分栏（竖屏上下分）：接收字幕一栏、回复选项一栏，互不重叠。
    // 横屏字幕占左半屏、选项占右半屏；竖屏字幕占上半屏、选项占下半屏。
    // 两栏都避开左上角圆地图和底部按钮行（底部留 64dp）。
    val landscape = configuration.screenWidthDp > configuration.screenHeightDp
    val captionMaxHeight = if (landscape) {
        // 顶不进地图+坐标块区（底约 224dp），底不进按钮行
        (configuration.screenHeightDp.dp -
            (if (minimapEnabled) 232.dp else 48.dp) - 64.dp)
            .coerceAtLeast(80.dp)
    } else {
        (configuration.screenHeightDp.dp / 2 - 48.dp).coerceAtLeast(80.dp)
    }
    val optionsMaxHeight = if (landscape) {
        (configuration.screenHeightDp.dp - 128.dp).coerceAtLeast(96.dp)
    } else {
        (configuration.screenHeightDp.dp / 2 - 72.dp).coerceAtLeast(96.dp)
    }
    // 字号自适应：半屏宽度下长句换行，历史越长字越小，窄横屏也降一档
    val captionFontSize = when {
        captionToShow.length > 600 -> 15.sp
        captionToShow.length > 300 -> 17.sp
        landscape && configuration.screenWidthDp < 720 -> 17.sp
        else -> 20.sp
    }
    val optionFontSize =
        if (landscape && configuration.screenWidthDp < 720) 15.sp else 17.sp
    val captionScroll = rememberScrollState()
    LaunchedEffect(captionToShow, captionScroll.maxValue) {
        captionScroll.scrollTo(captionScroll.maxValue)
    }

    val fallbackCaptionTop = (configuration.screenHeightDp.toFloat() * 0.6f).dp
    val fallbackBarHeight =
        (fallbackCaptionTop - affectionTopOffset).coerceAtLeast(0.dp)

    var captionTopPx by remember { mutableStateOf<Float?>(null) }

    val columnTopOffsetPx = with(density) { affectionTopOffset.toPx() }
    val computedBarHeightPx = captionTopPx?.let { top ->
        max(0f, top - columnTopOffsetPx)
    }
    // 竖屏字幕在上半屏，好感度条只排到屏幕中线，不跟字幕抢
    val affectionBarHeight = if (landscape) {
        computedBarHeightPx?.let { px -> with(density) { px.toDp() } }
            ?: fallbackBarHeight
    } else {
        (configuration.screenHeightDp.dp / 2 - affectionTopOffset)
            .coerceAtLeast(0.dp)
    }

    val columnTopOffset = affectionTopOffset

    Box(modifier = Modifier.fillMaxSize()) {
        // 1. 摄像头预览或占位图一直在最底层
        previewView()

        // 人物检测框层（角标框/骨骼线/名字距离/侧边好感度条）
        EspOverlay(affectionLevel = affectionLevel)

        // 左上角小地图：真正贴屏幕左上角，只留 8dp 小边距
        MapCompassOverlay(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 8.dp, top = 8.dp)
                .zIndex(3.5f)
        )

        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .then(
                    if (minimapEnabled) {
                        // 与圆地图同宽居中，排在地图下方不重叠
                        Modifier.padding(start = 8.dp).width(104.dp)
                    } else {
                        Modifier.padding(start = 32.dp).offset(x = 30.dp)
                    }
                )
                .offset(y = columnTopOffset)
                .zIndex(3f),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(contentAlignment = Alignment.TopCenter) {
                AffectionBar(
                    affectionLevel = affectionLevel,
                    modifier = Modifier.zIndex(0f),
                    barHeight = affectionBarHeight,
                    barWidth = affectionBarWidth
                )
                // 好感度飘字：常驻只留细条，变化时 +N/-N 在条旁上浮淡出
                var floatEvent by remember {
                    mutableStateOf<Pair<Long, Int>?>(null)
                }
                var lastFloatId by remember {
                    mutableStateOf(
                        GalState.affectionFloatEvent.value?.first ?: 0L
                    )
                }
                LaunchedEffect(GalState.affectionFloatEvent.value) {
                    val event = GalState.affectionFloatEvent.value
                    if (event != null && event.first != lastFloatId) {
                        lastFloatId = event.first
                        floatEvent = event
                        delay(1500)
                        if (floatEvent?.first == event.first) {
                            floatEvent = null
                        }
                    }
                }
                floatEvent?.let { event ->
                    key(event.first) {
                        val progress = remember { Animatable(0f) }
                        LaunchedEffect(Unit) {
                            progress.animateTo(1f, tween(1400))
                        }
                        val p = progress.value
                        Text(
                            text = (if (event.second >= 0) "+" else "") +
                                event.second,
                            color = if (event.second >= 0) {
                                Color(0xFFFF2E88)
                            } else {
                                Color(0xFF00E5FF)
                            },
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            style = TextStyle(
                                shadow = Shadow(Color.Black, Offset(2f, 2f), 6f)
                            ),
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .offset(x = 26.dp, y = (10f - 40f * p).dp)
                                .graphicsLayer { alpha = 1f - p * p }
                                .zIndex(5f)
                        )
                    }
                }
            }
        }

        // 章节：只留纯文字（绿牌贴图已删），阴影保可读
        Text(
            text = chapterTitle,
            color = Color(0xFF00E5FF),
            fontSize = if (minimapEnabled) 13.sp else 15.sp,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
            style = TextStyle(
                shadow = Shadow(Color.Black, Offset(2f, 2f), 6f)
            ),
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(
                    start = if (minimapEnabled) 124.dp else 16.dp,
                    top = if (minimapEnabled) 10.dp else 16.dp
                )
                .zIndex(2f)
        )

        // 2. 图像或加载指示器
        when {
            isLoading -> {
                Box(
                    modifier = Modifier.fillMaxSize().background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = Color(0xFF00E5FF))
                        Text("正在准备监听...", modifier = Modifier.padding(top = 8.dp), color = Color.White)
                    }
                }
            }
            imageToShow != null -> {
                Image(
                    bitmap = imageToShow.asImageBitmap(),
                    contentDescription = "Captured Image",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            }
            else -> if (!isRealtimePreview) {
                Box(modifier = Modifier.fillMaxSize().background(Color.Black))
            }
        }

        // 底部区：无半透明渐变遮罩，画面全透，只留字幕/按钮/细进度条
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
        ) {
            // 进度细条（右下角，蛋糕贴图和厚描边已删）
            val screenWidthDp = configuration.screenWidthDp.dp
            val progressWidth = (screenWidthDp / 8)
            LinearProgressIndicator(
                progress = progress,
                color = Color(0xFF00E5FF),
                trackColor = Color(0xFF1A2433).copy(alpha = 0.45f),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 24.dp, bottom = 40.dp)
                    .width(progressWidth)
                    .height(3.dp)
                    .zIndex(3f)
            )

            // 底部小按钮行（高度与进度条接近）
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .offset(x = -screenWidthDp / 12)
                    .padding(bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(-10.dp)
            ) {
                    val btnHeight = 16.dp
                    // 只留真能用的键：原项目的 LOAD/Q.LOAD 和三个图标假按钮已删，
                    // SAVE/Q.SAVE 本质都是截图，合并成一个「截图」
                    CyberTextButton("截图", Color.White, { onSaveSnapshot("save") }, modifier = Modifier.height(btnHeight))
                    CyberTextButton(
                        if (aiLoading) "AI分析中" else "AI分析",
                        Color(0xFF00E5FF), onAiAnalyze,
                        enabled = !aiLoading, modifier = Modifier.height(btnHeight)
                    )
                    CyberTextButton("AI设置", Color.White, onAiSettings, modifier = Modifier.height(btnHeight))
                    CyberTextButton("悬浮窗", Color(0xFFFF2E88), onOverlay, modifier = Modifier.height(btnHeight))
                    CyberTextButton("CG间隔", Color.White, { onAdjustInterval() }, modifier = Modifier.height(btnHeight))
                    CyberTextButton(
                        if (isRealtimePreview) "实时画面" else "定时CG",
                        if (isRealtimePreview) Color(0xFF00E5FF) else Color.White,
                        onTogglePreviewMode, modifier = Modifier.height(btnHeight)
                    )
            }
        }

        // 字幕层（分栏）：横屏只占左半屏、竖屏占上半屏，背景透明、
        // 只靠文字阴影保可读；历史长了在栏内滚动并自动滚到最新一句，
        // 不再横贯全屏压住右侧选项。partial 高频更新时文字直接刷新，
        // 不做逐字动画免得拖慢字幕。
        AnimatedVisibility(
            visible = captionToShow.isNotEmpty(),
            enter = fadeIn(tween(220)) + slideInVertically(tween(220)) { it / 3 },
            exit = fadeOut(tween(160)) + slideOutVertically(tween(160)) { it / 3 },
            modifier = Modifier
                .align(
                    if (landscape) Alignment.BottomStart else Alignment.TopStart
                )
                .then(
                    if (landscape) Modifier.fillMaxWidth(0.5f)
                    else Modifier.fillMaxWidth()
                )
                .padding(
                    // 文字缩进避开左上角圆地图和好感度条那一列
                    start = if (minimapEnabled) 120.dp else 16.dp,
                    end = if (landscape) 12.dp else 16.dp,
                    top = if (landscape) 0.dp else 48.dp,
                    // 横屏底部留给按钮行和进度条
                    bottom = if (landscape) 64.dp else 0.dp
                )
                .zIndex(3f)
        ) {
            Column(
                modifier = Modifier
                    .heightIn(max = captionMaxHeight)
                    .verticalScroll(captionScroll)
                    .onGloballyPositioned { coordinates ->
                        captionTopPx = coordinates.positionInRoot().y
                    }
            ) {
                val shadow = Shadow(color = Color.Black, offset = Offset(3f, 3f), blurRadius = 10f)
                Text(
                    text = captionToShow,
                    color = Color.White,
                    fontSize = captionFontSize,
                    lineHeight = (captionFontSize.value * 1.25f).sp,
                    textAlign = TextAlign.Start,
                    style = TextStyle(shadow = shadow),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // AI 回复选项（分栏：横屏只占右半屏、竖屏占下半屏，
        // 点选后按预测值增减好感度；错误/等待提示也只在这一栏里）
        // 文字背景透明、无底框，只靠阴影保可读；出现淡入右滑、消失淡出
        var shownOptions by remember { mutableStateOf<List<AiOption>>(emptyList()) }
        var shownError by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(aiOptions, aiError, aiWaiting) {
            // 等待新一轮时清掉旧选项只留呼吸提示；点选后保留旧的播完淡出
            if (aiOptions.isNotEmpty() || aiError != null || aiWaiting) {
                shownOptions = aiOptions
                shownError = aiError
            }
        }
        AnimatedVisibility(
            visible = aiOptions.isNotEmpty() || aiError != null || aiWaiting,
            enter = fadeIn(tween(240)) + slideInHorizontally(tween(240)) { it / 4 },
            exit = fadeOut(tween(180)) + slideOutHorizontally(tween(180)) { it / 4 },
            modifier = Modifier
                .align(
                    if (landscape) Alignment.CenterEnd
                    else Alignment.BottomStart
                )
                .then(
                    if (landscape) Modifier.fillMaxWidth(0.5f)
                    else Modifier.fillMaxWidth()
                )
                .padding(
                    start = if (landscape) 12.dp else 16.dp,
                    end = 16.dp,
                    bottom = if (landscape) 0.dp else 64.dp
                )
                .zIndex(4f)
        ) {
            Column(
                modifier = Modifier
                    .heightIn(max = optionsMaxHeight)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                shownError?.let { error ->
                    Text(
                        text = error,
                        color = Color(0xFFFF8A80),
                        fontSize = if (optionFontSize.value < 17f) 13.sp else 14.sp,
                        style = TextStyle(
                            shadow = Shadow(Color.Black, Offset(3f, 3f), 10f)
                        ),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                    )
                }
                // 逐条错峰淡入：Agent 整批到达时一条条出现，
                // 流式先到的一条也淡入，后到的不影响已显示的
                shownOptions.forEachIndexed { index, option ->
                    key(option.text, option.delta, option.tag) {
                        var appeared by remember { mutableStateOf(false) }
                        LaunchedEffect(Unit) {
                            delay(index * 150L)
                            appeared = true
                        }
                        val itemAlpha by animateFloatAsState(
                            targetValue = if (appeared) 1f else 0f,
                            animationSpec = tween(320), label = "optionIn"
                        )
                        val itemShift by animateFloatAsState(
                            targetValue = if (appeared) 0f else 28f,
                            animationSpec = tween(320), label = "optionShift"
                        )
                        val interaction = remember { MutableInteractionSource() }
                        val pressed by interaction.collectIsPressedAsState()
                        val scale by animateFloatAsState(
                            targetValue = if (pressed) 0.96f else 1f,
                            animationSpec = tween(120), label = "optionPress"
                        )
                        TextButton(
                            onClick = { onAiOptionSelected(option) },
                            interactionSource = interaction,
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer {
                                    alpha = itemAlpha
                                    translationX = itemShift
                                    scaleX = scale
                                    scaleY = scale
                                }
                        ) {
                            // 情感标签：选项前小字、按标签不同色；无 tag 不显示
                            if (option.tag.isNotBlank()) {
                                Text(
                                    text = "【" + option.tag + "】",
                                    color = optionTagColor(option.tag),
                                    fontSize = 12.sp,
                                    style = TextStyle(
                                        shadow = Shadow(
                                            Color.Black, Offset(2f, 2f), 6f
                                        )
                                    ),
                                    modifier = Modifier.padding(end = 2.dp)
                                )
                            }
                            Text(
                                text = "▸ " + option.text + "  ",
                                color = Color.White,
                                fontSize = optionFontSize,
                                lineHeight = (optionFontSize.value * 1.25f).sp,
                                textAlign = TextAlign.Start,
                                style = TextStyle(
                                    shadow = Shadow(Color.Black, Offset(3f, 3f), 10f)
                                ),
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Text(
                                text = "(" + (if (option.delta >= 0) "+" else "") +
                                    option.delta + ")",
                                color = Color(0xFFFF2E88),
                                fontSize = 15.sp,
                                fontFamily = FontFamily.Monospace,
                                style = TextStyle(
                                    shadow = Shadow(Color.Black, Offset(3f, 3f), 10f)
                                )
                            )
                        }
                    }
                }
                // 呼吸式等待提示：没选项时占右半屏，已有流式选项时在下方小字
                if (aiWaiting) {
                    val breathing = rememberInfiniteTransition(
                        label = "waitingBreath"
                    )
                    val breathAlpha by breathing.animateFloat(
                        initialValue = 0.35f,
                        targetValue = 1f,
                        animationSpec = infiniteRepeatable(
                            animation = tween(900),
                            repeatMode = RepeatMode.Reverse
                        ),
                        label = "waitingAlpha"
                    )
                    Text(
                        text = if (shownOptions.isEmpty()) {
                            "▸ " + aiWaitingText
                        } else {
                            "▸ 还在想…"
                        },
                        color = Color(0xFF00E5FF),
                        fontSize = if (shownOptions.isEmpty()) 16.sp else 13.sp,
                        style = TextStyle(
                            shadow = Shadow(Color.Black, Offset(3f, 3f), 10f)
                        ),
                        modifier = Modifier
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                            .graphicsLayer { alpha = breathAlpha }
                    )
                }
            }
        }

        if (flashAlpha > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.White.copy(alpha = flashAlpha))
                    .zIndex(10f)
            )
        }
    }
}

@Composable
private fun PermissionRow(
    title: String, purpose: String,
    isGranted: Boolean, statusText: String? = null,
    action: (() -> Unit)? = null
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                (if (isGranted) "✓ " else "○ ") + title,
                color = if (isGranted) Color(0xFF7BC47F) else Color.White,
                fontSize = 12.sp
            )
            Text(purpose, color = Color(0xFF9FB3C8), fontSize = 10.sp)
        }
        if (statusText != null) {
            Text(
                statusText, color = Color(0xFF7BC47F), fontSize = 11.sp,
                fontFamily = FontFamily.Monospace
            )
        } else if (isGranted) {
            Text(
                "已授予", color = Color(0xFF7BC47F), fontSize = 11.sp,
                fontFamily = FontFamily.Monospace
            )
        } else if (action != null) {
            TextButton(contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), onClick = action) {
                Text("去授予", color = Color(0xFFFF2E88))
            }
        }
    }
}


/**
 * 二级菜单卡片拖动状态：拖标题栏或卡片边缘移动，位置持久化记忆，
 * 边界钳制保证至少 64dp 宽和标题栏留在屏幕内，双击标题回居中。
 * 内容区不挂拖动手势，滚动和按钮优先，不误触。
 */
private class DraggableMenuState(
    val prefKey: String,
    initialX: Float,
    initialY: Float,
    private val minVisiblePx: Float,
    private val titlePx: Float
) {
    var offsetX by mutableStateOf(initialX)
    var offsetY by mutableStateOf(initialY)
    private var parentW = 0
    private var parentH = 0
    private var cardW = 0
    private var cardH = 0

    fun onParentSize(size: androidx.compose.ui.unit.IntSize) {
        if (size.width == parentW && size.height == parentH) return
        parentW = size.width
        parentH = size.height
        clamp()
    }

    fun onCardSize(size: androidx.compose.ui.unit.IntSize) {
        if (size.width == cardW && size.height == cardH) return
        cardW = size.width
        cardH = size.height
        clamp()
    }

    fun dragBy(dx: Float, dy: Float) {
        offsetX += dx
        offsetY += dy
        clamp()
    }

    private fun clamp() {
        if (parentW == 0 || parentH == 0 || cardW == 0 || cardH == 0) return
        val maxX = ((parentW + cardW) / 2f - minVisiblePx).coerceAtLeast(0f)
        offsetX = offsetX.coerceIn(-maxX, maxX)
        // 纵向：卡片顶不越过屏幕顶（标题始终可见），
        // 往下拖最多让标题栏还留在屏幕内
        val minY = -(parentH - cardH) / 2f
        val maxY = (parentH + cardH) / 2f - titlePx
        offsetY = offsetY.coerceIn(minOf(minY, maxY), maxOf(minY, maxY))
    }

    fun persist(context: Context) {
        GalSettings.saveMenuOffset(context, prefKey, offsetX, offsetY)
    }

    fun recenter(context: Context) {
        offsetX = 0f
        offsetY = 0f
        persist(context)
    }
}

@Composable
private fun rememberDraggableMenu(prefKey: String): DraggableMenuState {
    val context = LocalContext.current
    val density = LocalDensity.current
    return remember(prefKey) {
        val (x, y) = GalSettings.menuOffset(context, prefKey)
        DraggableMenuState(
            prefKey, x, y,
            minVisiblePx = with(density) { 64.dp.toPx() },
            titlePx = with(density) { 44.dp.toPx() }
        )
    }
}

/** 拖动手势：标题栏和卡片边缘共用；双击回居中（仅标题栏开启）。 */
private fun Modifier.menuDragHandle(
    state: DraggableMenuState,
    context: Context,
    doubleTapRecenter: Boolean = false
): Modifier {
    var modifier = this
    if (doubleTapRecenter) {
        modifier = modifier.pointerInput(state) {
            detectTapGestures(onDoubleTap = { state.recenter(context) })
        }
    }
    return modifier.pointerInput(state) {
        detectDragGestures(
            onDragEnd = { state.persist(context) },
            onDragCancel = { state.persist(context) }
        ) { change, dragAmount ->
            change.consume()
            state.dragBy(dragAmount.x, dragAmount.y)
        }
    }
}

/** 卡片定位：居中 + 记忆偏移，并上报卡片尺寸做边界钳制。 */
private fun Modifier.menuCardPosition(state: DraggableMenuState): Modifier =
    this.offset {
        IntOffset(state.offsetX.roundToInt(), state.offsetY.roundToInt())
    }.onSizeChanged { state.onCardSize(it) }

/** 二级菜单标题栏：整行可拖，双击回居中；标题移出滚动区不抢滚动。 */
@Composable
private fun DraggableMenuTitle(state: DraggableMenuState, title: String) {
    val context = LocalContext.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .menuDragHandle(state, context, doubleTapRecenter = true)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            title, color = Color(0xFF00E5FF), fontSize = 14.sp,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.weight(1f)
        )
        Text(
            "≡ 拖动 · 双击回中", color = Color(0xFF9FB3C8), fontSize = 10.sp
        )
    }
}

/** 卡片左右/底边缘拖动条（透明，10dp，只占边框和内边距）。 */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.DraggableMenuEdges(
    state: DraggableMenuState
) {
    val context = LocalContext.current
    Box(
        modifier = Modifier
            .align(Alignment.CenterStart)
            .width(10.dp)
            .fillMaxHeight()
            .menuDragHandle(state, context)
    )
    Box(
        modifier = Modifier
            .align(Alignment.CenterEnd)
            .width(10.dp)
            .fillMaxHeight()
            .menuDragHandle(state, context)
    )
    Box(
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .height(10.dp)
            .menuDragHandle(state, context)
    )
}

/** Dialog 默认会给背景压一层系统暗幕；这里归零，画面保持全透，
 * 只留透明点击层点外部关闭。 */
@Composable
private fun ClearDialogDim() {
    val view = LocalView.current
    SideEffect {
        val window = (view.parent as?
            androidx.compose.ui.window.DialogWindowProvider)?.window
        window?.setDimAmount(0f)
    }
}

/** 首次启动权限引导：逐项说明用途、一键授予、状态实时刷新，可跳过。 */
@Composable
private fun PermissionGuideDialog(
    autoCloseWhenAllGranted: Boolean,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val guideMenu = rememberDraggableMenu("permission_guide")
    val guideConfig = LocalConfiguration.current
    val guideLandscape = guideConfig.screenWidthDp > guideConfig.screenHeightDp
    var tick by remember { mutableStateOf(0) }
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }
    LaunchedEffect(Unit) {
        while (true) {
            delay(700)
            tick++
        }
    }
    val runtimeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { tick++ }
    fun granted(permission: String): Boolean =
        androidx.core.content.ContextCompat.checkSelfPermission(
            context, permission
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
    val micGranted = tick >= 0 && granted(android.Manifest.permission.RECORD_AUDIO)
    val cameraGranted = granted(android.Manifest.permission.CAMERA)
    val notificationGranted = Build.VERSION.SDK_INT < 33 ||
        granted(android.Manifest.permission.POST_NOTIFICATIONS)
    val overlayGranted = Settings.canDrawOverlays(context)
    val batteryGranted = runCatching {
        val pm = context.getSystemService(Context.POWER_SERVICE)
            as android.os.PowerManager
        pm.isIgnoringBatteryOptimizations(context.packageName)
    }.getOrDefault(false)
    val locationGranted = granted(android.Manifest.permission.ACCESS_FINE_LOCATION) ||
        granted(android.Manifest.permission.ACCESS_COARSE_LOCATION)
    val activityGranted = Build.VERSION.SDK_INT < 29 ||
        granted(android.Manifest.permission.ACTIVITY_RECOGNITION)
    // 普通权限：Manifest 声明后安装即授予（Android 12+ 才有这个限制）
    val highSamplingGranted = Build.VERSION.SDK_INT < 31 ||
        granted("android.permission.HIGH_SAMPLING_RATE_SENSORS")
    val sensorStatus = if (tick >= 0) SensorFusion.probe(context) else "" 
    val allGranted = micGranted && cameraGranted && notificationGranted &&
        overlayGranted && batteryGranted && locationGranted && activityGranted
    LaunchedEffect(allGranted) {
        if (allGranted && autoCloseWhenAllGranted) {
            delay(600)
            onClose()
        }
    }
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(
            usePlatformDefaultWidth = false
        )
    ) {
        ClearDialogDim()
        Box(
            modifier = Modifier.fillMaxSize().background(Color.Transparent)
                .onSizeChanged { guideMenu.onParentSize(it) },
            contentAlignment = Alignment.Center
        ) {
            AnimatedVisibility(
                visible = visible,
                enter = slideInVertically(tween(260)) { it / 4 } + fadeIn(tween(260)),
                exit = slideOutVertically(tween(200)) { it / 4 } + fadeOut(tween(200))
            ) {
                Box(modifier = Modifier.menuCardPosition(guideMenu)) {
                CompositionLocalProvider(
                    LocalMinimumInteractiveComponentSize provides Dp.Unspecified,
                    LocalTextStyle provides TextStyle(fontSize = 12.sp)
                ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth(if (guideLandscape) 0.44f else 0.80f)
                        .widthIn(max = if (guideLandscape) 400.dp else 380.dp)
                        .heightIn(
                            max = (guideConfig.screenHeightDp *
                                (if (guideLandscape) 0.62f else 0.65f)).dp
                        )
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xD10B111A))
                        .border(
                            1.dp, Color(0xFF00E5FF).copy(alpha = 0.55f),
                            RoundedCornerShape(16.dp)
                        )
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    DraggableMenuTitle(guideMenu, "权限引导")
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        "这些权限都在本机用，不上传画面、声音和位置。逐项点「去授予」，都绿了就能完整用了；也可以先跳过，之后在设置里重新打开。",
                        color = Color(0xFF9FB3C8), fontSize = 11.sp
                    )
                    PermissionRow("麦克风", "离线语音识别、声纹录入和分人", micGranted) {
                        runtimeLauncher.launch(
                            arrayOf(android.Manifest.permission.RECORD_AUDIO)
                        )
                    }
                    PermissionRow("相机", "画面预览和人物检测框", cameraGranted) {
                        runtimeLauncher.launch(
                            arrayOf(android.Manifest.permission.CAMERA)
                        )
                    }
                    PermissionRow(
                        "悬浮窗（显示在其他应用上层）",
                        "切到别的 App 时字幕和选项还浮在上面", overlayGranted
                    ) {
                        runCatching {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:" + context.packageName)
                                )
                            )
                        }
                    }
                    PermissionRow("通知", "常驻保活通知，远程接口切后台不断", notificationGranted) {
                        if (Build.VERSION.SDK_INT >= 33) {
                            runtimeLauncher.launch(
                                arrayOf(android.Manifest.permission.POST_NOTIFICATIONS)
                            )
                        }
                    }
                    PermissionRow("忽略电池优化", "后台监听和远程接口不被系统杀掉", batteryGranted) {
                        val opened = runCatching {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                    Uri.parse("package:" + context.packageName)
                                )
                            )
                            true
                        }.getOrDefault(false)
                        if (!opened) {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                )
                            }
                        }
                    }
                    PermissionRow(
                        "精确位置", "小地图和指南针显示你所在位置",
                        locationGranted
                    ) {
                        runtimeLauncher.launch(
                            arrayOf(
                                android.Manifest.permission.ACCESS_FINE_LOCATION,
                                android.Manifest.permission.ACCESS_COARSE_LOCATION
                            )
                        )
                    }
                    PermissionRow(
                        "运动传感器（不用授权）",
                        "陀螺/加速度/磁力/旋转矢量/气压计算俯仰、方位、" +
                            "身高距离；系统不设运行时权限，直接可用。" +
                            sensorStatus,
                        true, statusText = "免授权"
                    )
                    PermissionRow(
                        "高采样率传感器",
                        "已在 Manifest 声明，安装即授予，不用点；" +
                            "允许运动传感器高采样率不被系统限速",
                        highSamplingGranted,
                        statusText = if (highSamplingGranted) "已声明" else "未声明"
                    )
                    PermissionRow(
                        "身体活动（步数，可选）",
                        "只判断走动中、降低身高可信度防跳变，不记步数历史",
                        activityGranted
                    ) {
                        if (Build.VERSION.SDK_INT >= 29) {
                            runtimeLauncher.launch(
                                arrayOf(
                                    android.Manifest.permission.ACTIVITY_RECOGNITION
                                )
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), onClick = onClose) {
                            Text("先跳过", color = Color.White)
                        }
                        TextButton(contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), onClick = onClose) {
                            Text(
                                if (allGranted) "全部授予，进入主界面" else "进入主界面",
                                color = Color(0xFF00E5FF), fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }
                }
                }
                DraggableMenuEdges(guideMenu)
                }
            }
        }
    }
}


/**
 * 左上角圆形小地图：OSM 瓦片圆形裁剪，当前位置居中，地图随航向旋转
 * （航向朝上），固定 zoom 16。瓦片走免 key 的 OSM，失败切 CARTO，
 * 结果进 cacheDir 缓存，只在跨瓦片时才重新拉，不刷屏请求。
 * 没定位/没网/瓦片全失败时显示坐标占位，不崩。点圆沿用原卡片的
 * 跳转逻辑：已装的百度/高德/谷歌优先，都没有给网页地图。
 */
@Composable
private fun CircularMiniMap(modifier: Modifier = Modifier) {
    val config = GalState.espConfig.value
    if (!config.mapEnabled) return
    val context = LocalContext.current
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(250)
            tick++
        }
    }
    val heading = if (tick >= 0) SensorFusion.headingDeg else 0f
    val lat = GalState.locationLat.value
    val lon = GalState.locationLon.value
    // 检测到的人（方位角是磁航向+框偏移的估算值，圆边打点并标注估算）
    val persons = GalState.espPersons.value
    val zoom = 16
    // 经纬度 -> 瓦片分数坐标（Web Mercator），整数部分是瓦片号
    val tileCount = (1 shl zoom).toDouble()
    val fracX = if (lon != null) (lon + 180.0) / 360.0 * tileCount else 0.0
    val fracY = if (lat != null) {
        val latRad = Math.toRadians(lat.coerceIn(-85.05, 85.05))
        (1.0 - kotlin.math.ln(kotlin.math.tan(latRad) + 1.0 / kotlin.math.cos(latRad)) /
            Math.PI) / 2.0 * tileCount
    } else 0.0
    val centerTileX = kotlin.math.floor(fracX).toInt()
    val centerTileY = kotlin.math.floor(fracY).toInt()
    var tiles by remember { mutableStateOf<Map<String, Bitmap>>(emptyMap()) }
    var tileFailed by remember { mutableStateOf(false) }
    LaunchedEffect(centerTileX, centerTileY, lat == null) {
        if (lat == null || lon == null) return@LaunchedEffect
        val loaded = withContext(Dispatchers.IO) {
            val result = mutableMapOf<String, Bitmap>()
            val cacheDir = java.io.File(context.cacheDir, "minimap")
            runCatching { cacheDir.mkdirs() }
            for (dx in -1..1) {
                for (dy in -1..1) {
                    val tx = centerTileX + dx
                    val ty = centerTileY + dy
                    if (ty !in 0 until (1 shl zoom)) continue
                    val wrappedX = ((tx % (1 shl zoom)) + (1 shl zoom)) % (1 shl zoom)
                    val key = "$zoom/$wrappedX/$ty"
                    if (tiles.containsKey(key)) continue
                    val cacheFile = java.io.File(cacheDir, "${zoom}_${wrappedX}_$ty.png")
                    var bitmap = runCatching {
                        if (cacheFile.exists()) {
                            android.graphics.BitmapFactory.decodeFile(cacheFile.path)
                        } else null
                    }.getOrNull()
                    if (bitmap == null) {
                        val urls = listOf(
                            "https://tile.openstreetmap.org/$zoom/$wrappedX/$ty.png",
                            "https://basemaps.cartocdn.com/rastertiles/voyager/" +
                                "$zoom/$wrappedX/$ty.png"
                        )
                        for (url in urls) {
                            val bytes = runCatching {
                                val conn = java.net.URL(url).openConnection()
                                    as java.net.HttpURLConnection
                                conn.connectTimeout = 4000
                                conn.readTimeout = 4000
                                conn.setRequestProperty(
                                    "User-Agent",
                                    "LiveGalGame/1.11.5 (Android; personal minimap)"
                                )
                                conn.inputStream.use { it.readBytes() }
                            }.getOrNull()
                            if (bytes != null && bytes.isNotEmpty()) {
                                bitmap = runCatching {
                                    android.graphics.BitmapFactory.decodeByteArray(
                                        bytes, 0, bytes.size
                                    )
                                }.getOrNull()
                                if (bitmap != null) {
                                    runCatching { cacheFile.writeBytes(bytes) }
                                    break
                                }
                            }
                        }
                    }
                    if (bitmap != null) result[key] = bitmap
                }
            }
            // 缓存别无限涨：超过 240 张删最旧的
            runCatching {
                val files = cacheDir.listFiles()?.sortedBy { it.lastModified() }
                if (files != null && files.size > 240) {
                    files.take(files.size - 240).forEach { it.delete() }
                }
            }
            result
        }
        if (loaded.isNotEmpty()) {
            tiles = tiles + loaded
            tileFailed = false
        } else if (tiles.isEmpty()) {
            tileFailed = true
        }
    }
    fun installed(pkg: String): Boolean = runCatching {
        context.packageManager.getPackageInfo(pkg, 0)
        true
    }.getOrDefault(false)
    fun openMap() {
        if (lat == null || lon == null) return
        val (uri, pkg) = when {
            installed("com.baidu.BaiduMap") ->
                "baidumap://map/marker?location=$lat,$lon" +
                    "&title=当前位置&src=LiveGalGame" to "com.baidu.BaiduMap"
            installed("com.autonavi.minimap") ->
                "androidamap://viewMap?sourceApplication=LiveGalGame" +
                    "&poiname=当前位置&lat=$lat&lon=$lon&dev=0" to
                    "com.autonavi.minimap"
            installed("com.google.android.apps.maps") ->
                "geo:$lat,$lon?q=$lat,$lon(当前位置)" to
                    "com.google.android.apps.maps"
            else ->
                "https://www.openstreetmap.org/?mlat=$lat&mlon=$lon" +
                    "#map=16/$lat/$lon" to null
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uri))
        if (pkg != null) intent.setPackage(pkg)
        runCatching { context.startActivity(intent) }
    }
    Box(
        modifier = modifier
            .size(104.dp)
            .clip(androidx.compose.foundation.shape.CircleShape)
            .background(Color(0xE6080E13))
            .border(
                1.5.dp, Color(0xFF35F2A0).copy(alpha = 0.55f),
                androidx.compose.foundation.shape.CircleShape
            )
            .clickable { openMap() },
        contentAlignment = Alignment.Center
    ) {
        if (lat != null && lon != null && tiles.isNotEmpty()) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val center = Offset(size.width / 2, size.height / 2)
                // 一张瓦片画成圆直径的 1.45 倍，zoom 16 下圆内约 350 米
                val tilePx = size.width * 1.45f
                val originX = center.x - (fracX - centerTileX).toFloat() * tilePx
                val originY = center.y - (fracY - centerTileY).toFloat() * tilePx
                // 地图随航向旋转：航向朝上
                withTransform({ rotate(-heading, center) }) {
                    for (dx in -1..1) {
                        for (dy in -1..1) {
                            val tx = centerTileX + dx
                            val ty = centerTileY + dy
                            if (ty !in 0 until (1 shl zoom)) continue
                            val wrappedX =
                                ((tx % (1 shl zoom)) + (1 shl zoom)) % (1 shl zoom)
                            val bitmap = tiles["$zoom/$wrappedX/$ty"] ?: continue
                            drawImage(
                                image = bitmap.asImageBitmap(),
                                dstOffset = IntOffset(
                                    (originX + dx * tilePx).toInt(),
                                    (originY + dy * tilePx).toInt()
                                ),
                                dstSize = androidx.compose.ui.unit.IntSize(
                                    tilePx.toInt() + 1, tilePx.toInt() + 1
                                )
                            )
                        }
                    }
                }
                // 和平精英式：中心视野扇形（朝上，地图随航向转、箭头恒指上）
                val radius = size.minDimension / 2
                val fanR = radius * 0.78f
                drawArc(
                    color = Color.White.copy(alpha = 0.16f),
                    startAngle = -125f, sweepAngle = 70f, useCenter = true,
                    topLeft = Offset(center.x - fanR, center.y - fanR),
                    size = Size(fanR * 2, fanR * 2)
                )
                for (edgeDeg in listOf(-35f, 35f)) {
                    val rad = Math.toRadians((edgeDeg - 90f).toDouble())
                    drawLine(
                        Color.White.copy(alpha = 0.35f), center,
                        Offset(
                            center.x + (cos(rad) * fanR).toFloat(),
                            center.y + (sin(rad) * fanR).toFloat()
                        ),
                        strokeWidth = size.width * 0.008f
                    )
                }
                // 圆边方位刻度：每 15° 一格，随航向转（北在 heading 反方向）
                for (deg in 0 until 360 step 15) {
                    val rad = Math.toRadians((deg - heading - 90f).toDouble())
                    val outer = radius - size.width * 0.012f
                    val inner = outer - size.width *
                        (if (deg % 45 == 0) 0.055f else 0.03f)
                    drawLine(
                        Color.White.copy(alpha = if (deg % 45 == 0) 0.9f else 0.45f),
                        Offset(
                            center.x + (cos(rad) * inner).toFloat(),
                            center.y + (sin(rad) * inner).toFloat()
                        ),
                        Offset(
                            center.x + (cos(rad) * outer).toFloat(),
                            center.y + (sin(rad) * outer).toFloat()
                        ),
                        strokeWidth = size.width * 0.01f
                    )
                }
                // 圆边方位字母 N/E/S/W（N 青色，其余白）
                val labelPaint = android.graphics.Paint().apply {
                    isAntiAlias = true
                    textAlign = android.graphics.Paint.Align.CENTER
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                    textSize = size.width * 0.085f
                    setShadowLayer(3f, 0f, 0f, android.graphics.Color.BLACK)
                }
                for ((label, deg) in listOf("N" to 0f, "E" to 90f, "S" to 180f, "W" to 270f)) {
                    val rad = Math.toRadians((deg - heading - 90f).toDouble())
                    val labelR = radius * 0.84f
                    labelPaint.color = if (label == "N") {
                        android.graphics.Color.rgb(53, 242, 160)
                    } else {
                        android.graphics.Color.WHITE
                    }
                    drawContext.canvas.nativeCanvas.drawText(
                        label,
                        center.x + (cos(rad) * labelR).toFloat(),
                        center.y + (sin(rad) * labelR).toFloat() +
                            labelPaint.textSize * 0.35f,
                        labelPaint
                    )
                }
                // 检测到的人：按估算方位角在圆边打点（颜色与检测框一致，
                // 赛博朋克2077 配色：黄/青/红/绿）
                val personColors = listOf(
                    Color(0xFFFCEE0A), Color(0xFF00F0FF),
                    Color(0xFFFF003C), Color(0xFF00FF9D)
                )
                persons.forEach { person ->
                    val bearing = person.bearingDeg ?: return@forEach
                    val rad = Math.toRadians((bearing - heading - 90f).toDouble())
                    val dotR = radius * 0.88f
                    val dotCenter = Offset(
                        center.x + (cos(rad) * dotR).toFloat(),
                        center.y + (sin(rad) * dotR).toFloat()
                    )
                    drawCircle(Color.White, size.width * 0.032f, dotCenter)
                    drawCircle(
                        personColors[person.colorIndex % personColors.size],
                        size.width * 0.024f, dotCenter
                    )
                }
                // 中心白色朝向箭头（恒指上）
                val markerR = size.width * 0.055f
                val arrow = androidx.compose.ui.graphics.Path().apply {
                    moveTo(center.x, center.y - markerR * 2.8f)
                    lineTo(center.x - markerR * 1.15f, center.y + markerR * 1.5f)
                    lineTo(center.x, center.y + markerR * 0.7f)
                    lineTo(center.x + markerR * 1.15f, center.y + markerR * 1.5f)
                    close()
                }
                drawPath(arrow, Color.White)
                drawPath(
                    arrow, Color.Black.copy(alpha = 0.45f),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(
                        size.width * 0.01f
                    )
                )
            }
            Text(
                if (persons.isNotEmpty()) "© OSM · 方位估算" else "© OSM",
                color = Color.Black.copy(alpha = 0.55f), fontSize = 7.sp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 5.dp)
            )
        } else {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.padding(horizontal = 10.dp)
            ) {
                Text(
                    if (lat == null || lon == null) "坐标定位中…" else "地图加载中",
                    color = Color(0xFF35F2A0), fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace, maxLines = 1
                )
                if (lat != null && lon != null) {
                    Text(
                        String.format("%.4f", lat),
                        color = Color.White, fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace, maxLines = 1
                    )
                    Text(
                        String.format("%.4f", lon),
                        color = Color.White, fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace, maxLines = 1
                    )
                    if (tileFailed) {
                        Text(
                            "无网·点开地图",
                            color = Color(0xFF9FB3C8), fontSize = 9.sp, maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

/**
 * 罗盘刻度条（三角洲行动式）：与圆地图同宽(104dp)整合在圆上方，
 * 当前朝向居中、刻度随航向滚动，中心方括号度数 [243] 信号绿，
 * 切角细边框半透明深底，冷灰蓝刻度、北向信号绿。
 */
@Composable
private fun CompassStrip(heading: Float) {
    val shape = CutCornerShape(topStart = 6.dp, bottomEnd = 6.dp)
    Box(
        modifier = Modifier
            .width(104.dp)
            .height(20.dp)
            .clip(shape)
            .background(Color(0xB3080E13))
            .border(1.dp, Color(0xFF3D5A66).copy(alpha = 0.8f), shape)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val centerX = size.width / 2
            val pxPerDeg = size.width / 70f
            val paint = android.graphics.Paint().apply {
                isAntiAlias = true
                textAlign = android.graphics.Paint.Align.CENTER
                typeface = android.graphics.Typeface.MONOSPACE
                textSize = size.height * 0.46f
                setShadowLayer(2f, 0f, 0f, android.graphics.Color.BLACK)
            }
            for (deg in -180..540 step 5) {
                var delta = (deg - heading) % 360f
                if (delta > 180f) delta -= 360f
                if (delta < -180f) delta += 360f
                val x = centerX + delta * pxPerDeg
                if (x < 0f || x > size.width) continue
                val norm = ((deg % 360) + 360) % 360
                val tickH = when {
                    norm % 45 == 0 -> size.height * 0.4f
                    norm % 15 == 0 -> size.height * 0.28f
                    else -> size.height * 0.16f
                }
                drawLine(
                    Color(0xFFD7E6EE).copy(
                        alpha = if (norm % 45 == 0) 0.95f else 0.45f
                    ),
                    Offset(x, size.height), Offset(x, size.height - tickH),
                    strokeWidth = size.width * 0.006f
                )
                if (norm % 45 == 0) {
                    val label = when (norm) {
                        0 -> "N"; 90 -> "E"; 180 -> "S"; 270 -> "W"
                        else -> norm.toString()
                    }
                    paint.color = if (norm == 0) {
                        android.graphics.Color.rgb(53, 242, 160)
                    } else {
                        android.graphics.Color.rgb(215, 230, 238)
                    }
                    drawContext.canvas.nativeCanvas.drawText(
                        label, x, size.height * 0.5f, paint
                    )
                }
            }
            // 中心朝向三角（信号绿）
            val tri = androidx.compose.ui.graphics.Path().apply {
                moveTo(centerX, size.height * 0.66f)
                lineTo(centerX - size.height * 0.2f, size.height * 0.98f)
                lineTo(centerX + size.height * 0.2f, size.height * 0.98f)
                close()
            }
            drawPath(tri, Color(0xFF35F2A0))
        }
        // 中心方括号度数（三角洲式 [243]），深底盖住刻度保可读
        Text(
            text = String.format("[%03d]", heading.toInt()),
            color = Color(0xFF35F2A0),
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
            modifier = Modifier
                .align(Alignment.Center)
                .background(Color(0xE6080E13))
                .border(
                    1.dp, Color(0xFF35F2A0).copy(alpha = 0.55f),
                    CutCornerShape(topEnd = 4.dp, bottomStart = 4.dp)
                )
                .padding(horizontal = 3.dp, vertical = 1.dp)
        )
    }
}

/** 战术坐标块一行：灰蓝标签 + 等宽读数。 */
@Composable
private fun TacticalRow(
    label: String,
    value: String,
    valueColor: Color,
    valueSize: androidx.compose.ui.unit.TextUnit = 10.sp
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            label, color = Color(0xFF7E97A8), fontSize = 8.sp,
            fontFamily = FontFamily.Monospace, maxLines = 1,
            modifier = Modifier.width(26.dp)
        )
        Text(
            value, color = valueColor, fontSize = valueSize,
            fontFamily = FontFamily.Monospace, maxLines = 1
        )
    }
}

/**
 * 战术坐标读数块（三角洲行动终端风）：圆地图下方，切角细边框
 * 半透明深底，冷灰蓝+信号绿。LAT/LON 等宽小字、方括号朝向、
 * MGRS 风格网格号、海拔/定位精度；无定位显示「坐标定位中…」。
 * 跟随地图开关（MapCompassOverlay 关掉时整组不显示）。
 */
@Composable
private fun TacticalCoordBlock(heading: Float, direction: String) {
    val lat = GalState.locationLat.value
    val lon = GalState.locationLon.value
    val altitudeM = GalState.locationAltitudeM.value
    val accuracyM = GalState.locationAccuracyM.value
    val signal = Color(0xFF35F2A0)
    val valueColor = Color(0xFFD7E6EE)
    val dimColor = valueColor.copy(alpha = 0.45f)
    val shape = CutCornerShape(topEnd = 8.dp, bottomStart = 8.dp)
    Column(
        modifier = Modifier
            .width(124.dp)
            .clip(shape)
            .background(Color(0xB3080E13))
            .border(1.dp, Color(0xFF3D5A66).copy(alpha = 0.8f), shape)
            .padding(horizontal = 5.dp, vertical = 5.dp),
        verticalArrangement = Arrangement.spacedBy(1.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "▸ POS", color = Color(0xFF7E97A8), fontSize = 8.sp,
                fontFamily = FontFamily.Monospace, maxLines = 1
            )
            Text(
                String.format("[%03d°]", heading.toInt()) + " " + direction,
                color = signal, fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace, maxLines = 1
            )
        }
        Box(
            Modifier.fillMaxWidth().height(1.dp)
                .background(Color(0xFF3D5A66).copy(alpha = 0.6f))
        )
        if (lat == null || lon == null) {
            TacticalRow("LAT", "坐标定位中…", signal)
            TacticalRow("LON", "---.----° -", dimColor)
            TacticalRow("GRID", "-- --- ---- ----", dimColor, 9.sp)
        } else {
            TacticalRow(
                "LAT",
                String.format(
                    "%.4f° %s", kotlin.math.abs(lat),
                    if (lat >= 0) "N" else "S"
                ),
                valueColor
            )
            TacticalRow(
                "LON",
                String.format(
                    "%.4f° %s", kotlin.math.abs(lon),
                    if (lon >= 0) "E" else "W"
                ),
                valueColor
            )
            TacticalRow("GRID", mgrsGrid(lat, lon), valueColor, 9.sp)
        }
        TacticalRow(
            "ALT",
            (altitudeM?.let { String.format("%.0fM", it) } ?: "--M") +
                "  ACC " +
                (if (accuracyM >= 0f) {
                    String.format("±%.0fM", accuracyM)
                } else {
                    "--M"
                }),
            valueColor
        )
    }
}

/**
 * MGRS 风格网格号：WGS84 UTM 投影 + 100km 方格字母，
 * 4 位东/北距（10 米精度），如 50S QD 0768 8954。
 * 简化实现：不处理挪威/斯瓦尔巴 UTM 特例区。
 */
private fun mgrsGrid(lat: Double, lon: Double): String {
    val a = 6378137.0
    val f = 1.0 / 298.257223563
    val k0 = 0.9996
    val e2 = f * (2 - f)
    val ep2 = e2 / (1 - e2)
    val zone = (kotlin.math.floor((lon + 180.0) / 6.0).toInt() + 1)
        .coerceIn(1, 60)
    val lon0 = Math.toRadians((zone - 1) * 6.0 - 180.0 + 3.0)
    val phi = Math.toRadians(lat.coerceIn(-80.0, 84.0))
    val lam = Math.toRadians(lon)
    val sinP = kotlin.math.sin(phi)
    val cosP = kotlin.math.cos(phi)
    val tanP = kotlin.math.tan(phi)
    val n = a / kotlin.math.sqrt(1 - e2 * sinP * sinP)
    val t = tanP * tanP
    val c = ep2 * cosP * cosP
    val aa = (lam - lon0) * cosP
    val m = a * (
        (1 - e2 / 4 - 3 * e2 * e2 / 64 - 5 * e2 * e2 * e2 / 256) * phi -
            (3 * e2 / 8 + 3 * e2 * e2 / 32 + 45 * e2 * e2 * e2 / 1024) *
            kotlin.math.sin(2 * phi) +
            (15 * e2 * e2 / 256 + 45 * e2 * e2 * e2 / 1024) *
            kotlin.math.sin(4 * phi) -
            (35 * e2 * e2 * e2 / 3072) * kotlin.math.sin(6 * phi)
        )
    val easting = k0 * n * (
        aa + (1 - t + c) * aa * aa * aa / 6 +
            (5 - 18 * t + t * t + 72 * c - 58 * ep2) *
            aa * aa * aa * aa * aa / 120
        ) + 500000.0
    var northing = k0 * (
        m + n * tanP * (
            aa * aa / 2 +
                (5 - t + 9 * c + 4 * c * c) * aa * aa * aa * aa / 24 +
                (61 - 58 * t + t * t + 600 * c - 330 * ep2) *
                aa * aa * aa * aa * aa * aa / 720
            )
        )
    if (lat < 0) northing += 10000000.0
    val band = "CDEFGHJKLMNPQRSTUVWX"[
        ((lat + 80.0) / 8.0).toInt().coerceIn(0, 19)
    ]
    val colLetters = when (zone % 3) {
        1 -> "ABCDEFGH"
        2 -> "JKLMNPQR"
        else -> "STUVWXYZ"
    }
    val col = colLetters[(easting / 100000.0).toInt().minus(1).coerceIn(0, 7)]
    val row = "ABCDEFGHJKLMNPQRSTUV"[
        ((northing / 100000.0).toInt() + if (zone % 2 == 0) 5 else 0) % 20
    ]
    return String.format(
        "%d%c %c%c %04d %04d", zone, band, col, row,
        ((easting % 100000.0) / 10.0).toInt(),
        ((northing % 100000.0) / 10.0).toInt()
    )
}

/**
 * 左上角战术终端组：罗盘条（方括号度数）+ 圆形地图 + 战术坐标块，
 * 贴左上角。点圆拉起已装的百度/高德/谷歌地图，都没有给网页地图
 * （在 CircularMiniMap 里）。整组跟随地图开关。
 */
@Composable
private fun MapCompassOverlay(modifier: Modifier = Modifier) {
    val config = GalState.espConfig.value
    if (!config.mapEnabled) return
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(250)
            tick++
        }
    }
    val heading = if (tick >= 0) SensorFusion.headingDeg else 0f
    val direction = listOf(
        "北", "东北", "东", "东南", "南", "西南", "西", "西北"
    )[(((heading + 22.5f) % 360f) / 45f).toInt().coerceIn(0, 7)]
    Column(
        modifier = modifier.width(124.dp),
        horizontalAlignment = Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        CompassStrip(heading)
        CircularMiniMap()
        TacticalCoordBlock(heading, direction)
    }
}

/**
 * 人物识别框绘制：钢铁侠智能眼镜（EDITH/JARVIS）全息分析风。
 * 全息青蓝细线框 + 同心刻度圆环准星环绕目标（主目标外环缓慢
 * 旋转、中环弧段反向转）、扫描光圈脉冲扩散、目标旁悬浮半透明
 * 数据面板逐行打字机出现、细连接线、右上角系统状态小字
 * （面部识别中…/分析完成）、屏幕四角全息取景框。原有数据全
 * 保留：名称/距离/年龄/身高/身高差/方位/可信度/自定义字段/
 * 骨骼/好感条（全息青蓝）。多人以青蓝深浅区分，主目标最亮。
 */
@Composable
private fun EspOverlay(affectionLevel: Float) {
    val persons = GalState.espPersons.value
    val config = GalState.espConfig.value
    val imageAspect = GalState.espImageAspect.value
    // 动画时钟：只在识别开着且有人时推进（50ms 一帧）
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(50)
            if (GalState.espConfig.value.enabled &&
                GalState.espPersons.value.isNotEmpty()
            ) {
                tick++
            }
        }
    }
    if (!config.enabled || persons.isEmpty()) return
    val density = LocalDensity.current
    val fontPx = with(density) { config.fontSize.sp.toPx() }
    val nowMs = tick * 50L
    // 每人数据行（面板打字机与状态判定共用）
    val prepared = persons.map { person ->
        person to buildList {
            person.distanceM?.let {
                add("距离" to String.format("%.1f M", it))
            }
            person.ageYears?.let { add("年龄" to "约${it}岁 · 估算") }
            person.heightCm?.let {
                add(
                    "身高" to "约${it.toInt()}CM · " +
                        person.heightMethod.ifBlank { "估算" }
                )
            }
            person.heightDiffCm?.let {
                add(
                    "身高差" to (if (it >= 0) "比你高" else "比你矮") +
                        "${kotlin.math.abs(it).toInt()}CM"
                )
            }
            person.bearingDeg?.let { add("方位" to "${it.toInt()}°") }
            add("可信度" to person.confidence)
            person.fields.forEach { field ->
                val sep = field.indexOfFirst { it == '：' || it == ':' }
                if (sep > 0) {
                    add(
                        field.substring(0, sep).trim() to
                            field.substring(sep + 1).trim()
                    )
                } else {
                    add("" to field)
                }
            }
        }
    }
    // 打字机起点：按「序号+名称」记首次出现，换人重播、消失清掉
    val seenAt = remember { mutableMapOf<String, Long>() }
    val keys = prepared.mapIndexed { i, (person, _) -> "$i:${person.name}" }
    keys.forEach { key -> if (key !in seenAt) seenAt[key] = nowMs }
    seenAt.keys.retainAll(keys.toSet())
    fun elapsedOf(index: Int): Long =
        nowMs - (seenAt[keys[index]] ?: nowMs)
    fun revealDone(index: Int, rowCount: Int): Boolean =
        elapsedOf(index) > 350L + rowCount * 280L + 500L
    val allDone = prepared.indices.all { revealDone(it, prepared[it].second.size) }
    // 全息青蓝配色：主目标最亮，其余蓝/青绿/淡紫区分多人
    val colors = listOf(
        Color(0xFF7FE7FF), Color(0xFF3FA9F5),
        Color(0xFF2EE6C8), Color(0xFF9D8CFF)
    )
    Canvas(modifier = Modifier.fillMaxSize().zIndex(2.5f)) {
        val viewAspect = size.width / size.height
        // PreviewView FILL_CENTER 裁切映射：归一化坐标 -> 屏幕像素
        fun mapX(x: Float): Float {
            val nx = if (viewAspect < imageAspect) {
                0.5f + (x - 0.5f) * (imageAspect / viewAspect)
            } else x
            return nx * size.width
        }
        fun mapY(y: Float): Float {
            val ny = if (viewAspect > imageAspect) {
                0.5f + (y - 0.5f) * (viewAspect / imageAspect)
            } else y
            return ny * size.height
        }
        fun fitText(
            text: String, paint: android.graphics.Paint, maxW: Float
        ): String {
            if (paint.measureText(text) <= maxW) return text
            var trimmed = text
            while (trimmed.length > 1 &&
                paint.measureText(trimmed + "…") > maxW
            ) {
                trimmed = trimmed.dropLast(1)
            }
            return trimmed + "…"
        }
        fun holoPaint(
            sizePx: Float, argb: Int, bold: Boolean = false
        ): android.graphics.Paint = android.graphics.Paint().apply {
            isAntiAlias = true
            textSize = sizePx
            typeface = if (bold) {
                android.graphics.Typeface.create(
                    android.graphics.Typeface.MONOSPACE,
                    android.graphics.Typeface.BOLD
                )
            } else {
                android.graphics.Typeface.MONOSPACE
            }
            color = argb
            setShadowLayer(3f, 0f, 0f, android.graphics.Color.argb(160, 0, 60, 90))
        }
        val holo = Color(0xFF7FE7FF)
        // 屏幕四角全息取景框（眼镜 HUD 感，极淡细线）
        val frameInset = 10f * density.density
        val frameLen = 26f * density.density
        val frameColor = holo.copy(alpha = 0.35f)
        listOf(
            Offset(frameInset, frameInset) to listOf(1f to 0f, 0f to 1f),
            Offset(size.width - frameInset, frameInset) to
                listOf(-1f to 0f, 0f to 1f),
            Offset(frameInset, size.height - frameInset) to
                listOf(1f to 0f, 0f to -1f),
            Offset(size.width - frameInset, size.height - frameInset) to
                listOf(-1f to 0f, 0f to -1f)
        ).forEach { (origin, dirs) ->
            dirs.forEach { (dx, dy) ->
                drawLine(
                    frameColor, origin,
                    Offset(origin.x + dx * frameLen, origin.y + dy * frameLen),
                    strokeWidth = density.density
                )
            }
        }
        // 右上角系统状态小字：识别中闪烁点 / 分析完成
        val statusPaint = holoPaint(
            fontPx * 0.72f, android.graphics.Color.rgb(127, 231, 255)
        ).apply { textAlign = android.graphics.Paint.Align.RIGHT }
        val blink = (nowMs / 500L) % 2L == 0L
        val sysText = if (allDone) {
            "EDITH · 分析完成 ANALYSIS COMPLETE · 目标×${persons.size}"
        } else {
            "EDITH · 面部识别中${if (blink) "…" else "  "} · 目标×${persons.size}"
        }
        drawContext.canvas.nativeCanvas.drawText(
            sysText, size.width - frameInset - 4f * density.density,
            frameInset + fontPx * 0.85f, statusPaint
        )
        prepared.forEachIndexed { index, (person, rows) ->
            val color = if (person.isPrimary) {
                colors[0]
            } else {
                colors[1 + (person.colorIndex % 3)]
            }
            val argb = android.graphics.Color.rgb(
                (color.red * 255).toInt(),
                (color.green * 255).toInt(),
                (color.blue * 255).toInt()
            )
            val left = mapX(person.left)
            val right = mapX(person.right)
            val top = mapY(person.top)
            val bottom = mapY(person.bottom)
            val boxW = right - left
            val boxH = bottom - top
            val midX = (left + right) / 2
            val midY = (top + bottom) / 2
            val stroke = (config.lineWidth * density.density)
                .coerceAtMost(2.2f * density.density)
            val elapsed = elapsedOf(index)
            val done = revealDone(index, rows.size)
            // 淡整框 + 外扩细角标（全息线框，不厚重）
            drawRect(
                color.copy(alpha = 0.18f), Offset(left, top),
                Size(boxW, boxH),
                style = androidx.compose.ui.graphics.drawscope.Stroke(
                    density.density
                )
            )
            val gap = 5f * density.density
            val corner = minOf(boxW, boxH) * 0.16f
            listOf(
                Offset(left - gap, top - gap) to listOf(1f to 0f, 0f to 1f),
                Offset(right + gap, top - gap) to listOf(-1f to 0f, 0f to 1f),
                Offset(left - gap, bottom + gap) to listOf(1f to 0f, 0f to -1f),
                Offset(right + gap, bottom + gap) to
                    listOf(-1f to 0f, 0f to -1f)
            ).forEach { (origin, dirs) ->
                dirs.forEach { (dx, dy) ->
                    drawLine(
                        color.copy(alpha = 0.9f), origin,
                        Offset(origin.x + dx * corner, origin.y + dy * corner),
                        strokeWidth = stroke
                    )
                }
            }
            // 框内扫描横线轻扫（带渐变尾，2 秒一轮）
            val sweep = ((nowMs + index * 500L) % 2000L) / 2000f
            val sweepY = top + boxH * sweep
            val tailH = 34f * density.density
            drawRect(
                Brush.verticalGradient(
                    listOf(Color.Transparent, color.copy(alpha = 0.12f)),
                    startY = sweepY - tailH, endY = sweepY
                ),
                Offset(left, maxOf(top, sweepY - tailH)),
                Size(boxW, sweepY - maxOf(top, sweepY - tailH))
            )
            drawLine(
                color.copy(alpha = 0.55f),
                Offset(left, sweepY), Offset(right, sweepY),
                strokeWidth = density.density
            )
            // 同心刻度圆环准星：环绕头部/上身，主目标缓慢旋转
            val ringCenter = Offset(midX, top + boxH * 0.30f)
            val ringR = maxOf(
                minOf(boxW * 0.44f, boxH * 0.32f),
                20f * density.density
            ) * if (person.isPrimary) 1f else 0.82f
            val ringAlpha = if (person.isPrimary) 0.95f else 0.7f
            // 扫描光圈脉冲扩散（两圈错相）
            for (pulse in 0..1) {
                val phase = ((nowMs + index * 600L + pulse * 1200L) % 2400L) /
                    2400f
                drawCircle(
                    color.copy(alpha = (1f - phase) * 0.30f * ringAlpha),
                    ringR * (0.55f + phase * 1.35f), ringCenter,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(
                        density.density
                    )
                )
            }
            // 外环刻度（每 15° 一格、90° 长格），主目标缓慢旋转
            val rot = if (person.isPrimary) nowMs / 90f else index * 30f
            for (deg in 0 until 360 step 15) {
                val rad = Math.toRadians((deg + rot).toDouble())
                val long = deg % 90 == 0
                val inner = ringR * if (long) 0.92f else 0.96f
                drawLine(
                    color.copy(alpha = ringAlpha * if (long) 0.95f else 0.55f),
                    Offset(
                        ringCenter.x + (cos(rad) * inner).toFloat(),
                        ringCenter.y + (sin(rad) * inner).toFloat()
                    ),
                    Offset(
                        ringCenter.x + (cos(rad) * ringR).toFloat(),
                        ringCenter.y + (sin(rad) * ringR).toFloat()
                    ),
                    strokeWidth = stroke
                )
            }
            drawCircle(
                color.copy(alpha = ringAlpha * 0.5f), ringR, ringCenter,
                style = androidx.compose.ui.graphics.drawscope.Stroke(
                    density.density
                )
            )
            // 中环弧段（反向缓转）
            val arcR = ringR * 0.80f
            val arcRot = if (person.isPrimary) -nowMs / 140f else -index * 45f
            for (seg in 0..2) {
                drawArc(
                    color = color.copy(alpha = ringAlpha * 0.85f),
                    startAngle = arcRot + seg * 120f,
                    sweepAngle = 72f,
                    useCenter = false,
                    topLeft = Offset(ringCenter.x - arcR, ringCenter.y - arcR),
                    size = Size(arcR * 2, arcR * 2),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(stroke)
                )
            }
            // 内环 + 十字准星线 + 中心点
            drawCircle(
                color.copy(alpha = ringAlpha * 0.75f), ringR * 0.58f,
                ringCenter,
                style = androidx.compose.ui.graphics.drawscope.Stroke(
                    density.density
                )
            )
            val crossIn = ringR * 0.18f
            val crossOut = ringR * 0.52f
            listOf(1f to 0f, -1f to 0f, 0f to 1f, 0f to -1f)
                .forEach { (dx, dy) ->
                    drawLine(
                        color.copy(alpha = ringAlpha * 0.8f),
                        Offset(
                            ringCenter.x + dx * crossIn,
                            ringCenter.y + dy * crossIn
                        ),
                        Offset(
                            ringCenter.x + dx * crossOut,
                            ringCenter.y + dy * crossOut
                        ),
                        strokeWidth = density.density
                    )
                }
            drawCircle(
                color.copy(alpha = ringAlpha), stroke * 1.1f, ringCenter
            )
            // 骨骼线（细线 + 小圆环关节）
            if (config.skeleton && person.landmarks.isNotEmpty()) {
                val byType = person.landmarks.associateBy { it.first }
                com.jstone.livegalgame.ai.PersonAnalyzer.SKELETON_PAIRS
                    .forEach { (a, b) ->
                        val pa = byType[a]
                        val pb = byType[b]
                        if (pa != null && pb != null) {
                            drawLine(
                                color.copy(alpha = 0.55f),
                                Offset(mapX(pa.second), mapY(pa.third)),
                                Offset(mapX(pb.second), mapY(pb.third)),
                                strokeWidth = density.density
                            )
                        }
                    }
                person.landmarks.forEach { (_, x, y) ->
                    drawCircle(
                        color.copy(alpha = 0.9f), stroke * 1.7f,
                        Offset(mapX(x), mapY(y)),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(
                            density.density
                        )
                    )
                }
            }
            // 侧边好感度条（主人物）：全息青蓝细条、分段刻度、百分比
            if (person.isPrimary) {
                val barX = right + 10f * density.density
                val barW = 5f * density.density
                drawRect(
                    Color(0xFF04121E).copy(alpha = 0.45f),
                    Offset(barX, top), Size(barW, boxH)
                )
                val fillH = boxH * affectionLevel.coerceIn(0f, 1f)
                drawRect(
                    Brush.verticalGradient(
                        listOf(Color(0xFFBFF3FF), Color(0xFF2FB9F0)),
                        startY = bottom - fillH, endY = bottom
                    ),
                    Offset(barX, bottom - fillH), Size(barW, fillH)
                )
                for (seg in 1..9) {
                    val segY = top + boxH * seg / 10f
                    drawLine(
                        Color(0xFF04121E).copy(alpha = 0.7f),
                        Offset(barX, segY), Offset(barX + barW, segY),
                        strokeWidth = density.density
                    )
                }
                drawRect(
                    holo.copy(alpha = 0.75f),
                    Offset(barX, top), Size(barW, boxH),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(
                        density.density
                    )
                )
                val pctPaint = holoPaint(fontPx * 0.66f, argb)
                drawContext.canvas.nativeCanvas.drawText(
                    "好感${(affectionLevel.coerceIn(0f, 1f) * 100).toInt()}%",
                    barX - 2f * density.density,
                    bottom + fontPx * 1.05f, pctPaint
                )
            }
            // 框上方状态小字（无底色，全息字 + 细下划线）
            val chipPaint = holoPaint(fontPx * 0.72f, argb)
            val chipText = if (done) {
                "◈ 分析完成"
            } else {
                "◈ 面部识别中${if (blink) "…" else ""}"
            }
            val chipW = chipPaint.measureText(chipText)
            val chipX = left.coerceIn(
                4f * density.density,
                maxOf(4f * density.density, size.width - chipW - 4f)
            )
            var chipBaseline = top - gap - 6f * density.density
            if (chipBaseline < fontPx) chipBaseline = top + fontPx * 1.1f
            drawContext.canvas.nativeCanvas.drawText(
                chipText, chipX, chipBaseline, chipPaint
            )
            drawLine(
                color.copy(alpha = 0.6f),
                Offset(chipX, chipBaseline + 3f * density.density),
                Offset(chipX + chipW, chipBaseline + 3f * density.density),
                strokeWidth = density.density
            )
            // 悬浮数据面板：半透明深蓝底、青细边、逐行打字机
            val namePaint = holoPaint(fontPx * 1.05f, argb, bold = true)
            val rowPaint = holoPaint(fontPx * 0.85f, argb)
            val pad = 9f * density.density
            val labelGap = 8f * density.density
            val labelW = rows.maxOfOrNull {
                if (it.first.isEmpty()) 0f else rowPaint.measureText(it.first)
            } ?: 0f
            val valueW = rows.maxOfOrNull { rowPaint.measureText(it.second) }
                ?: 0f
            val panelW = maxOf(
                namePaint.measureText(person.name) + pad * 2 +
                    fontPx * 3.2f,
                pad * 2 + labelW + labelGap + valueW
            ).coerceAtMost(size.width * 0.62f)
            val headerH = fontPx * 1.6f
            val rowH = fontPx * 1.32f
            val panelH = headerH + rows.size * rowH + pad * 0.9f
            val gapX = if (person.isPrimary) {
                24f * density.density
            } else {
                16f * density.density
            }
            var panelX = right + gapX
            if (panelX + panelW > size.width - 4f * density.density) {
                panelX = left - gapX - panelW
            }
            panelX = panelX.coerceIn(
                4f * density.density,
                maxOf(4f * density.density, size.width - panelW - 4f)
            )
            val panelY = top.coerceIn(
                4f * density.density,
                maxOf(4f * density.density, size.height - panelH - 4f)
            )
            // 连接线：圆环边缘节点 -> 面板边缘（细折线）
            val anchorX = if (panelX >= right) {
                ringCenter.x + ringR
            } else {
                ringCenter.x - ringR
            }
            val anchorY = ringCenter.y
            val edgeX = if (panelX >= right) panelX else panelX + panelW
            val edgeY = panelY + headerH / 2
            val elbowX = (anchorX + edgeX) / 2
            drawLine(
                color.copy(alpha = 0.75f), Offset(anchorX, anchorY),
                Offset(elbowX, anchorY), strokeWidth = density.density
            )
            drawLine(
                color.copy(alpha = 0.75f), Offset(elbowX, anchorY),
                Offset(edgeX, edgeY), strokeWidth = density.density
            )
            drawCircle(
                color, 3f * density.density, Offset(anchorX, anchorY),
                style = androidx.compose.ui.graphics.drawscope.Stroke(
                    density.density
                )
            )
            drawCircle(color, 1.4f * density.density, Offset(edgeX, edgeY))
            // 面板体 + 边框 + 四角亮角标
            drawRect(
                Color(0xFF04121E).copy(alpha = 0.52f),
                Offset(panelX, panelY), Size(panelW, panelH)
            )
            drawRect(
                color.copy(alpha = 0.55f),
                Offset(panelX, panelY), Size(panelW, panelH),
                style = androidx.compose.ui.graphics.drawscope.Stroke(
                    density.density
                )
            )
            val pCorner = 9f * density.density
            listOf(
                Offset(panelX, panelY) to listOf(1f to 0f, 0f to 1f),
                Offset(panelX + panelW, panelY) to listOf(-1f to 0f, 0f to 1f),
                Offset(panelX, panelY + panelH) to listOf(1f to 0f, 0f to -1f),
                Offset(panelX + panelW, panelY + panelH) to
                    listOf(-1f to 0f, 0f to -1f)
            ).forEach { (origin, dirs) ->
                dirs.forEach { (dx, dy) ->
                    drawLine(
                        color.copy(alpha = 0.95f), origin,
                        Offset(
                            origin.x + dx * pCorner,
                            origin.y + dy * pCorner
                        ),
                        strokeWidth = stroke
                    )
                }
            }
            // 头部：名称打字机 + 右侧状态 + 分隔细线
            val nameChars = (elapsed / 45L).toInt()
                .coerceIn(0, person.name.length)
            drawContext.canvas.nativeCanvas.drawText(
                fitText(
                    person.name.take(nameChars), namePaint,
                    panelW - pad * 2 - fontPx * 3.2f
                ),
                panelX + pad, panelY + headerH * 0.72f, namePaint
            )
            val headStatusPaint = holoPaint(
                fontPx * 0.6f, argb
            ).apply { textAlign = android.graphics.Paint.Align.RIGHT }
            drawContext.canvas.nativeCanvas.drawText(
                if (done) "COMPLETE" else "ANALYZING",
                panelX + panelW - pad, panelY + headerH * 0.72f,
                headStatusPaint
            )
            drawLine(
                color.copy(alpha = 0.45f),
                Offset(panelX + pad, panelY + headerH),
                Offset(panelX + panelW - pad, panelY + headerH),
                strokeWidth = density.density
            )
            // 数据行逐行打字机：标签淡青、值亮白青，行尾闪烁光标
            rows.forEachIndexed { i, (label, value) ->
                val rowStart = 350L + i * 280L
                if (elapsed < rowStart) return@forEachIndexed
                val baseline = panelY + headerH + (i + 1) * rowH -
                    fontPx * 0.34f
                val chars = ((elapsed - rowStart) / 24L).toInt()
                val labelShown = label.take(chars)
                val valueShown = value.take(
                    (chars - label.length).coerceAtLeast(0)
                )
                if (labelShown.isNotEmpty()) {
                    rowPaint.color = android.graphics.Color.argb(
                        190, (color.red * 255).toInt(),
                        (color.green * 255).toInt(),
                        (color.blue * 255).toInt()
                    )
                    drawContext.canvas.nativeCanvas.drawText(
                        labelShown, panelX + pad, baseline, rowPaint
                    )
                }
                val valueX = if (label.isEmpty()) {
                    panelX + pad
                } else {
                    panelX + pad + labelW + labelGap
                }
                if (valueShown.isNotEmpty()) {
                    rowPaint.color = android.graphics.Color.rgb(225, 248, 255)
                    drawContext.canvas.nativeCanvas.drawText(
                        fitText(
                            valueShown, rowPaint,
                            panelX + panelW - pad - valueX
                        ),
                        valueX, baseline, rowPaint
                    )
                }
                val typing = chars < label.length + value.length
                if ((typing || (i == rows.lastIndex && !done)) && blink) {
                    val cursorX = if (valueShown.isNotEmpty() ||
                        chars > label.length
                    ) {
                        valueX + rowPaint.measureText(valueShown)
                    } else {
                        panelX + pad + rowPaint.measureText(labelShown)
                    }
                    rowPaint.color = argb
                    drawContext.canvas.nativeCanvas.drawText(
                        "▌", cursorX + 2f * density.density, baseline, rowPaint
                    )
                }
            }
        }
    }
}

/** 主界面小按钮：等宽字、按压时轻微缩小的反馈（120ms，不拖沓）。 */
@Composable
private fun CyberTextButton(
    text: String,
    color: Color,
    onClick: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1f,
        animationSpec = tween(120), label = "btnPress"
    )
    TextButton(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interaction,
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
        modifier = modifier.graphicsLayer { scaleX = scale; scaleY = scale }
    ) {
        Text(
            text = text, fontSize = 12.sp, color = color,
            fontFamily = FontFamily.Monospace,
            style = TextStyle(shadow = Shadow(Color.Black, Offset(2f, 2f), 6f))
        )
    }
}

/** 选项情感标签配色：认不出的标签用灰蓝，不报错。 */
private fun optionTagColor(tag: String): Color = when {
    tag.contains("温柔") -> Color(0xFFFF8FAB)
    tag.contains("幽默") -> Color(0xFFFFC857)
    tag.contains("调皮") -> Color(0xFFC792EA)
    tag.contains("直接") -> Color(0xFF00E5FF)
    tag.contains("认真") -> Color(0xFF7BC47F)
    else -> Color(0xFF9FB3C8)
}

@Composable
private fun AffectionBar(
    affectionLevel: Float,
    modifier: Modifier = Modifier,
    barHeight: Dp = 180.dp,
    barWidth: Dp = 6.dp
) {
    val clampedTarget = affectionLevel.coerceIn(0f, 1f)
    val clamped by animateFloatAsState(
        targetValue = clampedTarget,
        animationSpec = tween(300), label = "affection"
    )
    Box(
        modifier = modifier
            .width(barWidth)
            .height(barHeight)
            .clip(RoundedCornerShape(percent = 50))
            .background(Color(0xFF04121E).copy(alpha = 0.45f))
            .border(
                1.dp, Color(0xFF7FE7FF).copy(alpha = 0.6f),
                RoundedCornerShape(percent = 50)
            ),
        contentAlignment = Alignment.BottomCenter
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(1.dp),
            contentAlignment = Alignment.BottomCenter
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(clamped)
                    .clip(RoundedCornerShape(percent = 50))
                    .background(
                        Brush.verticalGradient(
                            listOf(Color(0xFFBFF3FF), Color(0xFF2FB9F0))
                        )
                    )
            )
        }
    }
}

@Preview(
    showBackground = true,
    widthDp = 853,
    heightDp = 480,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    device = "spec:parent=pixel_5,orientation=landscape"
)
@Composable
fun CameraScreenPreview() {
    LiveGG1Theme {
        val placeholderBitmap = Bitmap.createBitmap(853, 480, Bitmap.Config.ARGB_8888).apply {
            eraseColor(android.graphics.Color.BLACK)
        }
        CameraScreenContent(
            isLoading = false,
            imageToShow = placeholderBitmap,
            captionToShow = "这是第一句已经识别完成的字幕。\n这是第二句，仍在识别中...",
            progress = 0.5f,
            timeRemainingSec = 2.5f,
            chapterTitle = "Chapter 1-2",
            previewView = {
                Box(modifier = Modifier.fillMaxSize().background(Color.DarkGray))
            },
            affectionLevel = 0.55f,
            onSaveSnapshot = {},
            onManageTriggers = {},
            flashAlpha = 0f
        )
    }
}

private fun captureViewBitmap(view: View): Bitmap {
    val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bitmap)
    view.draw(canvas)
    return bitmap
}

private fun saveBitmapToGallery(context: Context, bitmap: Bitmap, label: String) {
    val resolver = context.contentResolver
    val timeStamp = System.currentTimeMillis()
    val fileName = "LiveGG_${label}_${timeStamp}.png"
    val imageCollection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    } else {
        MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    }

    val contentValues = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            put(MediaStore.Images.Media.IS_PENDING, 1)
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/LiveGG")
        }
    }

    val imageUri = resolver.insert(imageCollection, contentValues)
    if (imageUri == null) {
        Log.e("CameraScreen", "Failed to insert MediaStore entry")
        return
    }

    resolver.openOutputStream(imageUri)?.use { stream ->
        if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) {
            Log.e("CameraScreen", "Failed to compress bitmap")
            resolver.delete(imageUri, null, null)
            return
        }
    } ?: run {
        Log.e("CameraScreen", "Failed to open output stream for screenshot")
        resolver.delete(imageUri, null, null)
        return
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        contentValues.clear()
        contentValues.put(MediaStore.Images.Media.IS_PENDING, 0)
        resolver.update(imageUri, contentValues, null, null)
    }
}


/** 照读录入的提示词：覆盖四声、翘舌平舌、前后鼻音、数字和日常口语。 */
private val ENROLL_PROMPTS = listOf(
    "今天天气不错，我们一起去吃火锅吧。",
    "三百六十五天，每天都要开开心心的。",
    "张师傅在市场里买了新鲜的蔬菜和水果。",
    "请把窗户打开，让清凉的风吹进房间里。"
)

private data class EnrollmentRecording(
    /** 按停顿切开的每句采样，分别提声纹再平均。 */
    val segments: List<FloatArray>,
    /** 含停顿的整段录音，用来估底噪做质量检查。 */
    val allAudio: FloatArray
)

/**
 * 照读录音：连续录、按停顿切句。念完一句停约 0.7 秒自动推进到下一句
 * 并回调 onSentence(已完成句数)；一句念超过 6 秒没停顿也切开推进，
 * 免得高亮卡住。四句切满、提前结束或 25 秒超时就停。
 */
@SuppressLint("MissingPermission")
private suspend fun recordEnrollmentAudio(
    onSentence: (Int) -> Unit,
    shouldStop: () -> Boolean
): EnrollmentRecording? =
    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val sampleRate = 16000
        val minBuffer = android.media.AudioRecord.getMinBufferSize(
            sampleRate, android.media.AudioFormat.CHANNEL_IN_MONO,
            android.media.AudioFormat.ENCODING_PCM_16BIT
        )
        val recorder = runCatching {
            android.media.AudioRecord(
                android.media.MediaRecorder.AudioSource.VOICE_RECOGNITION,
                sampleRate, android.media.AudioFormat.CHANNEL_IN_MONO,
                android.media.AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuffer, sampleRate)
            )
        }.getOrNull() ?: return@withContext null
        if (recorder.state != android.media.AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            return@withContext null
        }
        try {
            recorder.startRecording()
            val chunkSize = 1600 // 100ms
            val maxChunks = 250 // 最多 25 秒
            val all = ArrayList<Float>()
            val segments = ArrayList<FloatArray>()
            var current = ArrayList<Float>()
            var speechChunks = 0 // 当前句里有声音的块数
            var silenceChunks = 0 // 当前句末尾连续静音块数
            var heardSpeech = false
            val buffer = ShortArray(chunkSize)
            var chunks = 0
            while (chunks < maxChunks && segments.size < ENROLL_PROMPTS.size) {
                if (shouldStop()) break
                val read = recorder.read(buffer, 0, buffer.size)
                if (read <= 0) continue
                chunks++
                var sumSquares = 0.0
                val floats = FloatArray(read)
                for (i in 0 until read) {
                    floats[i] = buffer[i] / 32768.0f
                    sumSquares += floats[i] * floats[i]
                }
                val rms = kotlin.math.sqrt(sumSquares / read)
                floats.forEach { all.add(it) }
                if (rms > 0.012) {
                    heardSpeech = true
                    speechChunks++
                    silenceChunks = 0
                    floats.forEach { current.add(it) }
                    // 一直念不停顿：一句满 6 秒就切开，高亮照常推进
                    if (current.size >= sampleRate * 6) {
                        segments.add(FloatArray(current.size) { current[it] })
                        onSentence(segments.size)
                        current = ArrayList()
                        speechChunks = 0
                        silenceChunks = 0
                        heardSpeech = false
                    }
                } else if (heardSpeech) {
                    silenceChunks++
                    floats.forEach { current.add(it) }
                    val sentenceDone =
                        (silenceChunks >= 7 && speechChunks >= 10) ||
                            current.size >= sampleRate * 6
                    if (sentenceDone) {
                        // 句尾静音只留 0.2 秒，其余裁掉再提声纹
                        val keep = (current.size - silenceChunks * chunkSize +
                            sampleRate / 5).coerceIn(0, current.size)
                        if (keep >= 12000) {
                            segments.add(
                                FloatArray(keep) { current[it] }
                            )
                            onSentence(segments.size)
                        }
                        current = ArrayList()
                        speechChunks = 0
                        silenceChunks = 0
                        heardSpeech = false
                    }
                }
            }
            // 提前结束/超时：当前句够长就也算一句
            if (segments.size < ENROLL_PROMPTS.size && speechChunks >= 10) {
                val keep = (current.size - silenceChunks * chunkSize +
                    sampleRate / 5).coerceIn(0, current.size)
                if (keep >= 12000) {
                    segments.add(FloatArray(keep) { current[it] })
                    onSentence(segments.size)
                }
            }
            if (segments.isEmpty()) null
            else EnrollmentRecording(
                segments,
                FloatArray(all.size) { all[it] }
            )
        } catch (e: Exception) {
            null
        } finally {
            runCatching { recorder.stop() }
            recorder.release()
        }
    }
