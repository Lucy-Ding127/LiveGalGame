package com.jstone.livegalgame.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.util.Log
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.pose.PoseDetection
import com.google.mlkit.vision.pose.PoseLandmark
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * 人物检测框（学游戏 ESP 的绘制方式，只做相机端侧检测与标注）：
 * ML Kit 姿态检测给 33 个骨骼点、人脸检测给脸框，年龄用 UTKFace
 * 训练的 TFLite lite 模型（CI 下载进 assets，MIT 许可的开源模型）。
 * 全部本地推理，不上传任何画面。
 *
 * 距离/身高用传感器几何算：加速度计+陀螺仪互补滤波得相机光轴俯仰角，
 * 框顶/框底像素经相机 FOV 换成相对光轴的俯仰角，结合手机离地高度与
 * 地面平面假设三角解算；脚不可见时退化为框高/脸宽比例估算并标注可信度。
 */

data class EspConfig(
    val enabled: Boolean = true,
    val skeleton: Boolean = true,
    val lineWidth: Float = 2f,
    val fontSize: Float = 13f,
    val profileName: String = "",
    val profileRelation: String = "",
    val profileNote: String = "",
    /** 自定义档案字段，一行一个「字段：值」，增删就是改这段文本。 */
    val customFields: String = "",
    /** 手机离地高度（米），身高/距离三角解算用，可在设置校准。 */
    val phoneHeightM: Float = 1.5f,
    /** 用户自己身高（厘米），算相对高度差用。 */
    val userHeightCm: Float = 170f,
    /** 俯仰角校准偏移（度），水平举手机时一键校准写入。 */
    val pitchOffsetDeg: Float = 0f,
    /** 左上角小地图/指南针/位置区开关。 */
    val mapEnabled: Boolean = true
)

data class EspPerson(
    /** 归一化坐标（0~1，竖直校正后的画面），绘制时按 FILL_CENTER 映射。 */
    val left: Float, val top: Float, val right: Float, val bottom: Float,
    val landmarks: List<Triple<Int, Float, Float>>,
    val name: String,
    val distanceM: Float?,
    val heightCm: Float?,
    val ageYears: Int?,
    val bearingDeg: Float?,
    val heightDiffCm: Float?,
    /** 可信度：高/中/低，几何解算条件越全越高。 */
    val confidence: String,
    val fields: List<String>,
    val isPrimary: Boolean,
    val colorIndex: Int
)

/** 加速度计+陀螺仪互补滤波：相机光轴俯仰角；磁力计给航向角。 */
object SensorFusion : SensorEventListener {
    @Volatile var cameraElevationDeg: Float = 0f
        private set
    @Volatile var headingDeg: Float = 0f
        private set
    @Volatile private var started = false
    private var manager: SensorManager? = null
    private var gravity = floatArrayOf(0f, 0f, 9.8f)
    private var magnetic: FloatArray? = null
    private var lastGyroNs: Long = 0

    fun start(context: Context) {
        if (started) return
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            ?: return
        manager = sm
        listOf(
            Sensor.TYPE_ACCELEROMETER, Sensor.TYPE_GYROSCOPE,
            Sensor.TYPE_MAGNETIC_FIELD
        ).forEach { type ->
            sm.getDefaultSensor(type)?.let {
                sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
            }
        }
        started = true
    }

    fun stop() {
        manager?.unregisterListener(this)
        manager = null
        started = false
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> {
                // 低通滤波取重力方向（静止时加速度计读数指向「上」）
                for (i in 0..2) {
                    gravity[i] += (event.values[i] - gravity[i]) * 0.12f
                }
                val norm = sqrt(
                    gravity[0] * gravity[0] + gravity[1] * gravity[1] +
                        gravity[2] * gravity[2]
                )
                if (norm > 1f) {
                    // 后置相机光轴 = 设备 -Z；俯仰角 sin = 光轴 · 上方向
                    val sinEl = (-gravity[2] / norm).coerceIn(-1f, 1f)
                    val accelEl = Math.toDegrees(
                        kotlin.math.asin(sinEl.toDouble())
                    ).toFloat()
                    // 互补滤波：陀螺积分主导短时，加速度计慢慢拉回真值
                    cameraElevationDeg += (accelEl - cameraElevationDeg) * 0.08f
                }
                updateHeading()
            }
            Sensor.TYPE_GYROSCOPE -> {
                val now = event.timestamp
                if (lastGyroNs != 0L) {
                    val dt = (now - lastGyroNs) / 1e9f
                    if (dt in 0.001f..0.1f) {
                        // 光轴 a=(0,0,-1)，da/dt = ω×a = (-ωy, ωx, 0)
                        // d(sinEl)/dt = (da/dt)·上方向，近似换成角度增量
                        val norm = sqrt(
                            gravity[0] * gravity[0] + gravity[1] * gravity[1] +
                                gravity[2] * gravity[2]
                        ).coerceAtLeast(1f)
                        val upX = gravity[0] / norm
                        val upY = gravity[1] / norm
                        val dSin = (-event.values[1] * upX + event.values[0] * upY) * dt
                        val cosEl = cos(
                            Math.toRadians(cameraElevationDeg.toDouble())
                        ).toFloat().coerceAtLeast(0.3f)
                        cameraElevationDeg += Math.toDegrees(
                            (dSin / cosEl).toDouble()
                        ).toFloat()
                    }
                }
                lastGyroNs = now
            }
            Sensor.TYPE_MAGNETIC_FIELD -> {
                magnetic = event.values.clone()
                updateHeading()
            }
        }
    }

    private fun updateHeading() {
        val mag = magnetic ?: return
        val rotation = FloatArray(9)
        if (SensorManager.getRotationMatrix(rotation, null, gravity, mag)) {
            val orientation = FloatArray(3)
            SensorManager.getOrientation(rotation, orientation)
            var heading = Math.toDegrees(orientation[0].toDouble()).toFloat()
            if (heading < 0) heading += 360f
            headingDeg = heading
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}

class PersonAnalyzer(private val context: Context) : ImageAnalysis.Analyzer {
    private val poseDetector = PoseDetection.getClient(
        PoseDetectorOptions.Builder()
            .setDetectorMode(PoseDetectorOptions.STREAM_MODE)
            .build()
    )
    private val faceDetector = FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setMinFaceSize(0.08f)
            .build()
    )
    @Volatile private var busy = false
    @Volatile private var lastRunMs = 0L
    @Volatile private var lastAgeMs = 0L
    @Volatile private var cachedAge: Int? = null
    private var ageInterpreter: Interpreter? = null
    private var ageFailed = false

    override fun analyze(imageProxy: ImageProxy) {
        val config = GalState.espConfig.value
        val now = System.currentTimeMillis()
        // 节流：最多约 5fps 检测，不拖预览和语音识别
        if (!config.enabled || busy || now - lastRunMs < 180) {
            if (!config.enabled && GalState.espPersons.value.isNotEmpty()) {
                GalState.espPersons.value = emptyList()
            }
            imageProxy.close()
            return
        }
        val mediaImage = imageProxy.image
        if (mediaImage == null) {
            imageProxy.close()
            return
        }
        busy = true
        lastRunMs = now
        val rotation = imageProxy.imageInfo.rotationDegrees
        val uprightW = if (rotation % 180 == 0) imageProxy.width else imageProxy.height
        val uprightH = if (rotation % 180 == 0) imageProxy.height else imageProxy.width
        val input = InputImage.fromMediaImage(mediaImage, rotation)
        // 年龄估算要人脸裁剪图，节流到约 1fps 先备好位图
        val wantAge = now - lastAgeMs > 1000
        val bitmap = if (wantAge) {
            runCatching {
                val raw = imageProxy.toBitmap()
                if (rotation == 0) raw else {
                    val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
                    Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
                }
            }.getOrNull()
        } else null

        poseDetector.process(input)
            .addOnSuccessListener { pose ->
                faceDetector.process(input)
                    .addOnSuccessListener { faces ->
                        runCatching {
                            publish(pose, faces, uprightW, uprightH, bitmap, config)
                        }.onFailure { Log.e("PersonEsp", "publish failed", it) }
                    }
                    .addOnCompleteListener {
                        bitmap?.recycle()
                        busy = false
                        imageProxy.close()
                    }
            }
            .addOnFailureListener {
                bitmap?.recycle()
                busy = false
                imageProxy.close()
            }
    }

    private fun publish(
        pose: com.google.mlkit.vision.pose.Pose,
        faces: List<com.google.mlkit.vision.face.Face>,
        uprightW: Int, uprightH: Int,
        bitmap: Bitmap?, config: EspConfig
    ) {
        GalState.espImageAspect.value = uprightW.toFloat() / uprightH.toFloat()
        val landmarks = pose.allPoseLandmarks
            .filter { it.inFrameLikelihood > 0.5f }
        val persons = mutableListOf<EspPerson>()
        if (landmarks.size >= 8) {
            val xs = landmarks.map { it.position.x / uprightW }
            val ys = landmarks.map { it.position.y / uprightH }
            val boxH = (ys.max() - ys.min()).coerceAtLeast(0.05f)
            val padX = (xs.max() - xs.min()) * 0.10f
            val left = (xs.min() - padX).coerceIn(0f, 1f)
            val right = (xs.max() + padX).coerceIn(0f, 1f)
            // 框顶抬到头顶上方一点（鼻子点在脸中部）
            val top = (ys.min() - boxH * 0.10f).coerceIn(0f, 1f)
            val bottom = ys.max().coerceIn(0f, 1f)
            val ankleVisible = listOf(
                PoseLandmark.LEFT_ANKLE, PoseLandmark.RIGHT_ANKLE
            ).any { type ->
                pose.getPoseLandmark(type)?.inFrameLikelihood?.let { it > 0.5f } == true
            }
            val face = faces.maxByOrNull { it.boundingBox.width() }
            val age = if (bitmap != null && face != null) {
                estimateAge(bitmap, face.boundingBox)?.also {
                    cachedAge = it
                    lastAgeMs = System.currentTimeMillis()
                } ?: cachedAge
            } else cachedAge
            persons.add(
                buildPerson(
                    left, top, right, bottom,
                    landmarks.map {
                        Triple(
                            it.landmarkType,
                            it.position.x / uprightW, it.position.y / uprightH
                        )
                    },
                    ankleVisible,
                    face?.boundingBox?.width()?.toFloat()?.div(uprightW),
                    age, config, isPrimary = true, index = 0,
                    aspect = uprightW.toFloat() / uprightH.toFloat()
                )
            )
        }
        // 姿态没检出但有人脸：用人脸框兜底出框（多人脸逐个出）
        if (persons.isEmpty()) {
            faces.sortedByDescending { it.boundingBox.width() }
                .forEachIndexed { index, face ->
                    val b = face.boundingBox
                    val fw = b.width().toFloat() / uprightW
                    val fh = b.height().toFloat() / uprightH
                    val age = if (index == 0 && bitmap != null) {
                        estimateAge(bitmap, b)?.also {
                            cachedAge = it
                            lastAgeMs = System.currentTimeMillis()
                        } ?: cachedAge
                    } else null
                    persons.add(
                        buildPerson(
                            (b.left.toFloat() / uprightW - fw * 0.6f).coerceIn(0f, 1f),
                            (b.top.toFloat() / uprightH - fh * 0.35f).coerceIn(0f, 1f),
                            (b.right.toFloat() / uprightW + fw * 0.6f).coerceIn(0f, 1f),
                            (b.bottom.toFloat() / uprightH + fh * 2.2f).coerceIn(0f, 1f),
                            emptyList(), ankleVisible = false,
                            faceWidthFraction = fw, age = age, config = config,
                            isPrimary = index == 0, index = index,
                            aspect = uprightW.toFloat() / uprightH.toFloat()
                        )
                    )
                }
        }
        GalState.espPersons.value = persons
    }

    /**
     * 传感器几何解算距离与身高：
     * 脚点射线俯角 δ → 距离 = 手机离地高 / tan(δ)
     * 头顶射线仰角 θ → 身高 = 手机离地高 + 距离 × tan(θ)
     * 脚不可见/俯角太小时退化为脸宽、框高比例估算。
     */
    private fun buildPerson(
        left: Float, top: Float, right: Float, bottom: Float,
        landmarks: List<Triple<Int, Float, Float>>,
        ankleVisible: Boolean,
        faceWidthFraction: Float?,
        age: Int?, config: EspConfig,
        isPrimary: Boolean, index: Int, aspect: Float
    ): EspPerson {
        val hfovDeg = 66.0
        val tanHalfH = tan(Math.toRadians(hfovDeg / 2))
        val tanHalfV = tanHalfH / aspect
        val cameraEl = SensorFusion.cameraElevationDeg + config.pitchOffsetDeg
        fun rayElevationDeg(normalizedY: Float): Double {
            val alpha = Math.toDegrees(
                atan(((0.5 - normalizedY) * 2 * tanHalfV).toDouble())
            )
            return cameraEl + alpha
        }
        val feetDepression = -rayElevationDeg(bottom)
        val headElevation = rayElevationDeg(top)
        var distance: Float? = null
        var height: Float? = null
        var confidence = "低"
        if (ankleVisible && feetDepression > 3.0) {
            val dist = config.phoneHeightM / tan(Math.toRadians(feetDepression))
            if (dist in 0.4..30.0) {
                distance = dist.toFloat()
                val h = (config.phoneHeightM +
                    dist * tan(Math.toRadians(headElevation))) * 100
                if (h in 80.0..230.0) height = h.toFloat()
                confidence = if (feetDepression > 8.0 &&
                    kotlin.math.abs(cameraEl) < 35f
                ) "高" else "中"
            }
        }
        if (distance == null) {
            // 退化估算：脸宽约 15cm / 全身框高按 170cm 反推
            distance = when {
                faceWidthFraction != null && faceWidthFraction > 0.01f ->
                    (0.15 / (2 * faceWidthFraction * tanHalfH)).toFloat()
                bottom - top > 0.1f ->
                    (1.70 / (2 * (bottom - top) * tanHalfV)).toFloat()
                else -> null
            }?.coerceIn(0.3f, 30f)
            if (distance != null && ankleVisible) {
                val h = (config.phoneHeightM + distance *
                    tan(Math.toRadians(headElevation))) * 100
                if (h in 80.0..230.0) {
                    height = h.toFloat()
                    confidence = "中"
                }
            }
        }
        // 方位角：磁航向 + 框中心相对光轴的水平偏移角
        val centerX = (left + right) / 2
        val offsetDeg = Math.toDegrees(
            atan(((centerX - 0.5) * 2 * tanHalfH).toDouble())
        ).toFloat()
        var bearing = SensorFusion.headingDeg + offsetDeg
        bearing = ((bearing % 360f) + 360f) % 360f
        val fields = if (isPrimary) {
            buildList {
                if (config.profileRelation.isNotBlank()) {
                    add("关系：${config.profileRelation}")
                }
                if (config.profileNote.isNotBlank()) add(config.profileNote)
                config.customFields.lines().map { it.trim() }
                    .filter { it.isNotBlank() }.forEach { add(it) }
            }
        } else emptyList()
        return EspPerson(
            left = left, top = top, right = right, bottom = bottom,
            landmarks = landmarks,
            name = if (isPrimary && config.profileName.isNotBlank()) {
                config.profileName
            } else "人物${index + 1}",
            distanceM = distance,
            heightCm = height,
            ageYears = age,
            bearingDeg = bearing,
            heightDiffCm = height?.let { it - config.userHeightCm },
            confidence = confidence,
            fields = fields,
            isPrimary = isPrimary,
            colorIndex = index
        )
    }

    /** UTKFace lite 年龄模型：200×200 输入、归一化 /255、输出 ×116。 */
    private fun estimateAge(bitmap: Bitmap, faceBox: android.graphics.Rect): Int? {
        val interpreter = ageInterpreter() ?: return null
        return runCatching {
            val padX = (faceBox.width() * 0.25f).toInt()
            val padY = (faceBox.height() * 0.25f).toInt()
            val x = max(0, faceBox.left - padX)
            val y = max(0, faceBox.top - padY)
            val w = min(bitmap.width - x, faceBox.width() + padX * 2)
            val h = min(bitmap.height - y, faceBox.height() + padY * 2)
            if (w <= 0 || h <= 0) return null
            val crop = Bitmap.createBitmap(bitmap, x, y, w, h)
            val scaled = Bitmap.createScaledBitmap(crop, 200, 200, true)
            val input = ByteBuffer.allocateDirect(200 * 200 * 3 * 4)
                .order(ByteOrder.nativeOrder())
            val pixels = IntArray(200 * 200)
            scaled.getPixels(pixels, 0, 200, 0, 0, 200, 200)
            for (pixel in pixels) {
                input.putFloat(((pixel shr 16) and 0xFF) / 255f)
                input.putFloat(((pixel shr 8) and 0xFF) / 255f)
                input.putFloat((pixel and 0xFF) / 255f)
            }
            input.rewind()
            val output = Array(1) { FloatArray(1) }
            synchronized(interpreter) { interpreter.run(input, output) }
            (output[0][0] * 116f).toInt().coerceIn(1, 100)
        }.onFailure { Log.e("PersonEsp", "age failed", it) }.getOrNull()
    }

    private fun ageInterpreter(): Interpreter? {
        if (ageFailed) return null
        if (ageInterpreter == null) {
            ageInterpreter = runCatching {
                val fd = context.assets.openFd("age/model_lite_age_q.tflite")
                val buffer = FileInputStream(fd.fileDescriptor).channel.map(
                    FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength
                )
                Interpreter(buffer, Interpreter.Options().setNumThreads(2))
            }.onFailure {
                Log.e("PersonEsp", "age model load failed", it)
                ageFailed = true
            }.getOrNull()
        }
        return ageInterpreter
    }

    companion object {
        /** 骨骼连线（ML Kit 33 点里的主要关节对）。 */
        val SKELETON_PAIRS: List<Pair<Int, Int>> = listOf(
            PoseLandmark.LEFT_SHOULDER to PoseLandmark.RIGHT_SHOULDER,
            PoseLandmark.LEFT_SHOULDER to PoseLandmark.LEFT_ELBOW,
            PoseLandmark.LEFT_ELBOW to PoseLandmark.LEFT_WRIST,
            PoseLandmark.RIGHT_SHOULDER to PoseLandmark.RIGHT_ELBOW,
            PoseLandmark.RIGHT_ELBOW to PoseLandmark.RIGHT_WRIST,
            PoseLandmark.LEFT_SHOULDER to PoseLandmark.LEFT_HIP,
            PoseLandmark.RIGHT_SHOULDER to PoseLandmark.RIGHT_HIP,
            PoseLandmark.LEFT_HIP to PoseLandmark.RIGHT_HIP,
            PoseLandmark.LEFT_HIP to PoseLandmark.LEFT_KNEE,
            PoseLandmark.LEFT_KNEE to PoseLandmark.LEFT_ANKLE,
            PoseLandmark.RIGHT_HIP to PoseLandmark.RIGHT_KNEE,
            PoseLandmark.RIGHT_KNEE to PoseLandmark.RIGHT_ANKLE,
            PoseLandmark.NOSE to PoseLandmark.LEFT_SHOULDER,
            PoseLandmark.NOSE to PoseLandmark.RIGHT_SHOULDER
        )
    }
}
