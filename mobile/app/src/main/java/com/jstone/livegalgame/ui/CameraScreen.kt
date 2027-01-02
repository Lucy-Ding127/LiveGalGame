package com.jstone.livegalgame.ui

import android.content.ContentValues
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.compose.runtime.mutableStateListOf
import android.util.Log
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.TextButton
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
// CompositionLocalProvider / LocalMinimumTouchTargetEnforcement removed to avoid dependency on material
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.res.painterResource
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
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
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
import com.jstone.livegalgame.R
import kotlin.math.roundToInt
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
            aiErrorState.value = "等绑定的 Agent 回选项…（确认远程已开、Agent 已绑定）"
            return
        }
        aiLoadingState.value = true
        aiErrorState.value = null
        aiAwaitingReplyState.value = true
        val generation = ++aiGenerationState.value
        coroutineScope.launch {
            try {
                val options = AiAnalyzer.analyze(
                    config = config,
                    sentences = contextSentences,
                    affectionPercent = (affectionState.value * 100).roundToInt()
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
            try {
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(lifecycleOwner, cameraSelector, preview, imageCapture)
            } catch (exc: Exception) {
                Log.e("CameraScreen", "Use case binding failed", exc)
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

    if (isIntervalDialogVisible) {
        AlertDialog(
            onDismissRequest = { isIntervalDialogVisible = false },
            title = { Text("调整CG更新间隔") },
            text = {
                Column {
                    Text("拖动滑块来设定画面更新的间隔时间")
                    Spacer(modifier = Modifier.height(16.dp))
                    Slider(
                        value = pendingIntervalSec,
                        onValueChange = { pendingIntervalSec = it.coerceIn(minIntervalSec, maxIntervalSec) },
                        valueRange = minIntervalSec..maxIntervalSec
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(String.format("%.1f 秒", pendingIntervalSec))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val clamped = pendingIntervalSec.coerceIn(minIntervalSec, maxIntervalSec)
                    val newIntervalMs = (clamped * 1000f).roundToInt().toLong()
                    updateIntervalMs = newIntervalMs
                    progress = 0f
                    timeRemainingSec = newIntervalMs / 1000f
                    isIntervalDialogVisible = false
                }) {
                    Text("确定")
                }
            },
            dismissButton = {
                TextButton(onClick = { isIntervalDialogVisible = false }) {
                    Text("取消")
                }
            }
        )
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
        var fetchedModels by remember { mutableStateOf<List<String>>(emptyList()) }
        var fetchError by remember { mutableStateOf<String?>(null) }
        val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
        val dialogScope = rememberCoroutineScope()

        fun currentConfig() = AiConfig(
            protocol, baseUrl.trim(), modelName.trim(), apiKey.trim(),
            autoAnalyze, saved.asrModel
        )

        // 全屏可滚动设置页：横屏下小弹窗会把字段挤出屏幕，根本没法填
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { showAiSettings = false },
            properties = androidx.compose.ui.window.DialogProperties(
                usePlatformDefaultWidth = false
            )
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xF2141A22))
                    .padding(horizontal = 32.dp, vertical = 16.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(if (analysisMode == "agent") "绑定 Agent（内置 Tailscale）" else "添加 AI 渠道", color = Color.White, fontSize = 22.sp)
                    Text(
                        "分析方案（二选一，切换立即生效）当前生效：" +
                            if (analysisMode == "agent") "绑定 Agent" else "第三方 AI 渠道",
                        color = Color(0xFF9FB3C8), fontSize = 14.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            "api" to "第三方 AI 渠道（填 Key）",
                            "agent" to "绑定 Agent（不用 Key）"
                        ).forEach { (value, label) ->
                            TextButton(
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
                                modifier = Modifier.background(
                                    if (analysisMode == value) Color(0xFF3A4A5E)
                                    else Color(0xFF232D3A),
                                    RoundedCornerShape(20.dp)
                                )
                            ) {
                                Text(label, color = Color.White, fontSize = 15.sp)
                            }
                        }
                    }
                    if (analysisMode == "agent") {
                        Text(
                            "绑定步骤：1) 下面打开「开启远程接口」并登录 Tailscale；" +
                                "2) 点「复制 Agent 接入说明」发给你的 Agent；" +
                                "3) 保存。之后每句话 Agent 拉走分析、回填选项，" +
                                "不用填任何 API Key。",
                            color = Color(0xFF9FB3C8), fontSize = 13.sp
                        )
                        TextButton(onClick = {
                            val ip = GalState.remoteIp.value ?: "<手机的 Tailscale 地址>"
                            // 复制内容带完整 Token 明文，整段粘给 Agent 就能直接用；
                            // 设置页界面上仍只掩码显示
                            val token = GalSettings.remoteToken(context)
                            val guide = "LiveGalGame Agent 绑定接入说明\n" +
                                "地址：http://$ip:18766\n" +
                                "Token：$token\n" +
                                "每个请求头带 Authorization: Bearer $token\n" +
                                "循环长轮询 GET /pending?wait=25 拿待分析句子" +
                                "（含 id、sentences、affectionPercent）；" +
                                "给出 3 个回复选项后 POST /options 回填 " +
                                "{\"id\":<id>,\"options\":[{\"text\":\"选项\"," +
                                "\"delta\":好感度增量-10到10}]}。\n" +
                                "GET /status 看状态，GET /history 看对话记录。"
                            clipboard.setText(
                                androidx.compose.ui.text.AnnotatedString(guide)
                            )
                            android.widget.Toast.makeText(
                                context, "接入说明已复制（含完整 Token），直接粘给 Agent",
                                android.widget.Toast.LENGTH_SHORT
                            ).show()
                        }) {
                            Text("复制 Agent 接入说明（含 Token）", color = Color(0xFF8AB4F8))
                        }
                    }
                    if (analysisMode == "agent") {
                    Text("远程（内置 Tailscale）", color = Color(0xFF9FB3C8), fontSize = 14.sp)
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
                        color = Color.White, fontSize = 14.sp
                    )
                    var tokenTick by remember { mutableStateOf(0) }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // 掩码显示，别整串明文常驻（截图会暴露）
                        Text(
                            "Token：••••••••（已隐藏，旧 Token 已自动轮换）",
                            color = Color(0xFF9FB3C8), fontSize = 13.sp
                        )
                        TextButton(onClick = {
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
                        TextButton(onClick = {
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
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(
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
                                TextButton(onClick = {
                                    clipboard.setText(
                                        androidx.compose.ui.text.AnnotatedString(authUrl)
                                    )
                                }) {
                                    Text("复制登录链接", color = Color(0xFF8AB4F8))
                                }
                            }
                            TextButton(onClick = {
                                RemoteServer.restartTsBridge(context)
                            }) {
                                Text("重新获取登录链接", color = Color.White)
                            }
                        }
                        authUrl?.let {
                            Text(it, color = Color(0xFF9FB3C8), fontSize = 12.sp)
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
                        color = Color(0xFF9FB3C8), fontSize = 13.sp
                    )
                    TextButton(onClick = {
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
                    Text("远程日志（卡住时截图这块）", color = Color(0xFF9FB3C8), fontSize = 14.sp)
                    Text(
                        "进程状态：" + GalState.remoteStatus.value +
                            "；登录链接：" +
                            (GalState.remoteAuthUrl.value ?: "还没拿到") +
                            "；地址：" + (GalState.remoteIp.value ?: "未连上"),
                        color = Color.White, fontSize = 13.sp
                    )
                    GalState.remoteLog.takeLast(15).forEach { logLine ->
                        Text(logLine, color = Color(0xFF9FB3C8), fontSize = 12.sp)
                    }
                    TextButton(onClick = {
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
                    Text("兼容协议", color = Color(0xFF9FB3C8), fontSize = 14.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            "openai" to "OpenAI",
                            "anthropic" to "Anthropic",
                            "responses" to "Responses"
                        ).forEach { (value, label) ->
                            TextButton(
                                onClick = { protocol = value },
                                modifier = Modifier.background(
                                    if (protocol == value) Color(0xFF3A4A5E)
                                    else Color(0xFF232D3A),
                                    RoundedCornerShape(20.dp)
                                )
                            ) {
                                Text(label, color = Color.White, fontSize = 15.sp)
                            }
                        }
                    }
                    Text("常用预设（选完只填 Key）", color = Color(0xFF9FB3C8), fontSize = 14.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            "DeepSeek" to ("https://api.deepseek.com/v1" to "deepseek-chat"),
                            "硅基流动" to ("https://api.siliconflow.cn/v1" to
                                "deepseek-ai/DeepSeek-V3"),
                            "智谱" to ("https://open.bigmodel.cn/api/paas/v4" to "glm-4-flash"),
                            "OpenAI" to ("https://api.openai.com/v1" to "gpt-4o-mini")
                        ).forEach { (name, preset) ->
                            TextButton(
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
                                Text(name, color = Color.White, fontSize = 15.sp)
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
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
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
                        TextButton(onClick = {
                            clipboard.getText()?.text?.let { apiKey = it.trim() }
                        }) { Text("粘贴", color = Color(0xFF8AB4F8)) }
                        TextButton(onClick = { showKey = !showKey }) {
                            Text(if (showKey) "隐藏" else "显示", color = Color(0xFF8AB4F8))
                        }
                    }
                    Text(
                        "Key 只存本机，只发往上面填的地址。",
                        color = Color(0xFF9FB3C8), fontSize = 13.sp
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = modelName, onValueChange = { modelName = it },
                            label = { Text("模型（可手动填）") }, singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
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
                        Text(it, color = Color(0xFFFF8A80), fontSize = 13.sp)
                    }
                    fetchedModels.forEach { fetched ->
                        TextButton(
                            onClick = { modelName = fetched },
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (modelName == fetched) Color(0xFF3A4A5E)
                                    else Color(0xFF232D3A),
                                    RoundedCornerShape(10.dp)
                                )
                        ) {
                            Text(fetched, color = Color.White, fontSize = 15.sp)
                        }
                    }
                    Text(
                        "语音识别是内置离线引擎，不用联网、不用 Key。" +
                            "这里填的渠道只负责 AI 分析。",
                        color = Color(0xFF9FB3C8), fontSize = 13.sp
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = autoAnalyze,
                            onCheckedChange = { autoAnalyze = it }
                        )
                        Text("每句说完自动分析", color = Color.White)
                    }
                    }
                    Text("通用设置", color = Color(0xFF9FB3C8), fontSize = 14.sp)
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
                    Text("热词（人名、地名，一行一个）", color = Color(0xFF9FB3C8), fontSize = 14.sp)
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
                    Text("声纹分人", color = Color(0xFF9FB3C8), fontSize = 14.sp)
                    Text(enrollStatus, color = Color.White, fontSize = 14.sp)
                    Text(
                        "点开始后照着念下面四句，念完一句停一下会自动跳下一句。" +
                            "安静环境、离手机一臂远、正常音量，四句念完最准（约 15 秒）。" +
                            "旧声纹在新录成功前不会被覆盖。",
                        color = Color(0xFF9FB3C8), fontSize = 13.sp
                    )
                    ENROLL_PROMPTS.forEachIndexed { index, prompt ->
                        val isCurrent = enrolling && enrollStep == index
                        val isDone = enrollStep > index || enrollStep == ENROLL_PROMPTS.size
                        Text(
                            (if (isDone) "✓ " else if (isCurrent) "▶ " else "${index + 1}. ") + prompt,
                            color = if (isCurrent) Color(0xFF8AB4F8)
                            else if (isDone) Color(0xFF7BC47F) else Color.White,
                            fontSize = if (isCurrent) 18.sp else 16.sp,
                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (isCurrent) Color(0xFF2A3A4F) else Color(0xFF232D3A),
                                    RoundedCornerShape(10.dp)
                                )
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(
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
                                                    context, result.embedding
                                                )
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
                            TextButton(onClick = { enrollStop = true }) {
                                Text("提前结束并保存", color = Color(0xFFFFCC80))
                            }
                        }
                        TextButton(
                            enabled = !enrolling,
                            onClick = {
                                GalSettings.clearEmbedding(context)
                                enrollStep = -1
                                lastSimilarity = -1f
                                enrollStatus = "已清除声纹，不再标【我/对方】"
                            }
                        ) { Text("清除声纹", color = Color.White) }
                    }
                    Text(
                        "判定阈值 " + String.format("%.2f", speakerThreshold) +
                            "：相似度达到它才判【我】。自己常被判【对方】就调宽松，" +
                            "别人常被判【我】就调严格。",
                        color = Color(0xFF9FB3C8), fontSize = 13.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0.45f to "宽松 0.45", 0.55f to "标准 0.55", 0.65f to "严格 0.65")
                            .forEach { (value, label) ->
                                TextButton(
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
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            if (lastSimilarity < 0f) "上次识别相似度：还没识别过"
                            else "上次识别相似度：" +
                                String.format("%.2f", lastSimilarity) +
                                if (lastSimilarity >= speakerThreshold) "（判为【我】）"
                                else "（判为【对方】）",
                            color = Color.White, fontSize = 14.sp
                        )
                        TextButton(onClick = {
                            lastSimilarity = GalSettings.lastSimilarity(context)
                        }) { Text("刷新", color = Color(0xFF8AB4F8)) }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = { showAiSettings = false }) {
                            Text("取消", color = Color.White)
                        }
                        TextButton(onClick = {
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
                            showAiSettings = false
                        }) {
                            Text("保存", color = Color(0xFF8AB4F8), fontSize = 17.sp)
                        }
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
    rectOffsetX: Dp = 4.dp,
    rectOffsetY: Dp = 10.dp,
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
    aiError: String? = null,
    onAiAnalyze: () -> Unit = {},
    onAiSettings: () -> Unit = {},
    onOverlay: () -> Unit = {},
    onAiOptionSelected: (AiOption) -> Unit = {}
) {
    val context = LocalContext.current
    val hasChapterDrawable = remember(context) {
        context.resources.getIdentifier("chapter", "drawable", context.packageName) != 0
    }
    val configuration = LocalConfiguration.current
    val referenceWidth = 853f
    val referenceHeight = 480f
    val widthRatio = configuration.screenWidthDp.toFloat() / referenceWidth
    val heightRatio = configuration.screenHeightDp.toFloat() / referenceHeight
    val scaleBase = min(widthRatio, heightRatio)
    val scaleFactor = (scaleBase * 1.25f).coerceIn(0.85f, 1.75f)

    val density = LocalDensity.current
    val chapterBottomOffset = 24.dp + 68.dp
    val heartSize = (40f * scaleFactor).dp
    val spacerHeight = (4f * scaleFactor).dp
    val affectionBarWidth = (24f * scaleFactor).dp

    val fallbackGradientTop = (configuration.screenHeightDp.toFloat() * 0.6f).dp
    val fallbackBarHeight = (fallbackGradientTop - chapterBottomOffset - heartSize - spacerHeight).coerceAtLeast(0.dp)

    var captionTopPx by remember { mutableStateOf<Float?>(null) }

    val heartSizePx = with(density) { heartSize.toPx() }
    val spacerHeightPx = with(density) { spacerHeight.toPx() }
    val columnTopOffsetPx = with(density) { chapterBottomOffset.toPx() }
    val computedBarHeightPx = captionTopPx?.let { top ->
        max(0f, top - columnTopOffsetPx - heartSizePx - spacerHeightPx)
    }
    val affectionBarHeight = computedBarHeightPx?.let { px -> with(density) { px.toDp() } } ?: fallbackBarHeight

    val columnTopOffset = chapterBottomOffset

    Box(modifier = Modifier.fillMaxSize()) {
        // 1. 摄像头预览或占位图一直在最底层
        previewView()

        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 32.dp)
                .offset(x = 30.dp, y = columnTopOffset)
                .zIndex(3f),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            HeartIcon(
                modifier = Modifier
                    .size(heartSize)
                    .zIndex(1f)
            )
            Spacer(modifier = Modifier.height(spacerHeight))
            AffectionBar(
                affectionLevel = affectionLevel,
                modifier = Modifier.zIndex(0f),
                barHeight = affectionBarHeight,
                barWidth = affectionBarWidth
            )
        }

        // 左上角章节标签背景
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(top = 24.dp)
                .zIndex(2f)
        ) {
            val baseModifier = Modifier.width(180.dp).height(68.dp)
            if (hasChapterDrawable) {
                Image(
                    painter = painterResource(id = R.drawable.chapter),
                    contentDescription = "Chapter background",
                    contentScale = ContentScale.FillBounds,
                    modifier = baseModifier
                )
            } else {
                Box(
                    modifier = baseModifier
                        .background(
                            color = Color(0xAA0F3D35),
                            shape = RoundedCornerShape(topEnd = 20.dp, bottomEnd = 20.dp)
                        )
                )
            }

            Box(
                modifier = Modifier
                    .matchParentSize()
                    .padding(start = 24.dp, end = 16.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    text = chapterTitle,
                    color = Color.White,
                    fontSize = 18.sp,
                    maxLines = 1
                )
            }
        }

        // 2. 图像或加载指示器
        when {
            isLoading -> {
                Box(
                    modifier = Modifier.fillMaxSize().background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = Color.White)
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

        // 将渐变背景和字幕包裹在一个父 Box 中
        Box(modifier = Modifier.align(Alignment.BottomCenter)) {
            // 渐变背景层
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.4f)
                    .background(
                        brush = Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to Color.Transparent,
                                0.5f to Color(0xCCFFC0CB)
                            )
                        )
                    )
            ) {}

            // 进度条 + 倒计时（右下角，宽度为屏幕的 1/6）
            val screenWidthDp = configuration.screenWidthDp.dp
            val progressWidth = (screenWidthDp / 8)
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 24.dp, bottom = 40.dp)
                    .zIndex(3f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.strbcake),
                    contentDescription = "Progress icon",
                    modifier = Modifier
                        .offset(x = 16.dp, y = 6.dp)
                        .width(48.dp)
                        .height(48.dp)
                )

                Column(
                    horizontalAlignment = Alignment.End
                ) {
//                Text(
//                    text = String.format("下次更新: %.1f s", timeRemainingSec),
//                    color = Color.White,
//                    modifier = Modifier.padding(bottom = 6.dp)
//                )
                // 在进度条下方绘制一个不透明的墨绿色圆角条，作为描边背景
                val borderExtra = 8.dp
                val borderHeight = 14.dp
                val borderWidth = progressWidth + borderExtra

                // 使用 Canvas 绘制：先画外部实心圆角矩形，然后抠出中间的透明区域
                val outerRadius = 8.dp
                val innerRadius = 6.dp
                val innerPadding = 4.dp

                val density = LocalDensity.current
                Canvas(modifier = Modifier
                    .width(borderWidth)
                    .height(borderHeight)
                    .offset(x = rectOffsetX, y = rectOffsetY)
                ) {
                    val w = size.width
                    val h = size.height

                    // 外矩形（实心）
                    drawRoundRect(
                        color = Color(0xFF083E2C),
                        size = Size(w, h),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(outerRadius.toPx(), outerRadius.toPx())
                    )

                    // 中间抠空矩形：使用 BlendMode.Clear 清除中间区域，产生透明孔
                    val innerLeft = innerPadding.toPx()
                    val innerTop = innerPadding.toPx()
                    val innerW = w - innerPadding.toPx() * 2
                    val innerH = h - innerPadding.toPx() * 2
                    drawRoundRect(
                        color = Color.Transparent,
                        topLeft = Offset(innerLeft, innerTop),
                        size = Size(innerW, innerH),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(innerRadius.toPx(), innerRadius.toPx()),
                        //blendMode = BlendMode.Clear
                    )
                }

                    // 进度条位于上层，宽度小一些以露出背景作为描边
                    LinearProgressIndicator(
                        progress = progress,
                        modifier = Modifier
                            .width(progressWidth)
                            .height(6.dp)
                    )
                }
            }

            // 字幕层
            if (captionToShow.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 100.dp, bottom = 70.dp, end = 24.dp)
                        .onGloballyPositioned { coordinates ->
                            if (captionTopPx == null) {
                                captionTopPx = coordinates.positionInRoot().y
                            }
                        }
                ) {
                    val shadow = Shadow(color = Color.Black, offset = Offset(4f, 4f), blurRadius = 8f)
                    Text(
                        text = captionToShow,
                        color = Color.White,
                        fontSize = 20.sp,
                        textAlign = TextAlign.Start,
                        style = TextStyle(shadow = shadow)
                    )
                }
            }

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
                    TextButton(onClick = { onSaveSnapshot("save") }, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp), modifier = Modifier.height(btnHeight)) {
                        Text(text = "截图", fontSize = 12.sp, color = Color.White)
                    }
                    TextButton(onClick = onAiAnalyze, enabled = !aiLoading, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp), modifier = Modifier.height(btnHeight)) {
                        Text(text = if (aiLoading) "AI分析中" else "AI分析", fontSize = 12.sp, color = Color(0xFFFFC857))
                    }
                    TextButton(onClick = onAiSettings, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp), modifier = Modifier.height(btnHeight)) {
                        Text(text = "AI设置", fontSize = 12.sp, color = Color.White)
                    }
                    TextButton(onClick = onOverlay, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp), modifier = Modifier.height(btnHeight)) {
                        Text(text = "悬浮窗", fontSize = 12.sp, color = Color(0xFFFFC857))
                    }
                    TextButton(onClick = { onAdjustInterval() }, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp), modifier = Modifier.height(btnHeight)) {
                        Text(text = "CG间隔", fontSize = 12.sp, color = Color.White)
                    }
                    TextButton(onClick = { onTogglePreviewMode() }, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp), modifier = Modifier.height(btnHeight)) {
                        Text(
                            text = if (isRealtimePreview) "实时画面" else "定时CG",
                            fontSize = 12.sp,
                            color = if (isRealtimePreview) Color(0xFFFFC857) else Color.White
                        )
                    }
            }
        }

        // AI 回复选项（右侧竖排，点选后按预测值增减好感度）
        if (aiOptions.isNotEmpty() || aiError != null) {
            Column(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 24.dp)
                    .fillMaxWidth(0.45f)
                    .zIndex(4f),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                aiError?.let { error ->
                    Text(
                        text = error,
                        color = Color.White,
                        fontSize = 14.sp,
                        modifier = Modifier
                            .background(Color(0xCC8B1E1E), RoundedCornerShape(12.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    )
                }
                aiOptions.forEach { option ->
                    TextButton(
                        onClick = { onAiOptionSelected(option) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xCC083E2C), RoundedCornerShape(12.dp))
                    ) {
                        Text(
                            text = option.text + "  (" +
                                (if (option.delta >= 0) "+" else "") + option.delta + ")",
                            color = Color.White,
                            fontSize = 16.sp
                        )
                    }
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
private fun HeartIcon(modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(id = R.drawable.heart),
        contentDescription = "Affection heart",
        modifier = modifier
    )
}

@Composable
private fun AffectionBar(
    affectionLevel: Float,
    modifier: Modifier = Modifier,
    barHeight: Dp = 180.dp,
    barWidth: Dp = 24.dp
) {
    val clamped = affectionLevel.coerceIn(0f, 1f)
    Box(
        modifier = modifier
            .width(barWidth)
            .height(barHeight)
            .clip(RoundedCornerShape(percent = 50))
            .background(Color.White.copy(alpha = 0.3f)),
        contentAlignment = Alignment.BottomCenter
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(4.dp),
            contentAlignment = Alignment.BottomCenter
        ) {
            val fillColor = when {
                clamped >= 0.85f -> Color(0xFF7030A0)
                clamped <= 0.2f -> Color(0xFFA21011)
                else -> Color(0xFFFF6FA5)
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(clamped)
                    .clip(RoundedCornerShape(percent = 50))
                    .background(fillColor)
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
