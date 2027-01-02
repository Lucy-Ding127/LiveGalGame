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
 * 距离/身高用传感器几何算：旋转矢量融合姿态（优先）得相机光轴俯仰角，
 * 框顶/框底像素经相机 FOV 换成相对光轴的俯仰角，结合手机离地高度与
 * 地面平面假设三角解算；脚被挡住时用肩/髋/膝关键点比例推全身高，
 * 标注方法（几何/比例/头比例）与可信度，多帧中值滤波防跳变。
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
    /** 身高算法：几何/比例/头比例，空=没算出来。 */
    val heightMethod: String = "",
    val ageYears: Int?,
    val bearingDeg: Float?,
    val heightDiffCm: Float?,
    /** 可信度：高/中/低，几何解算条件越全越高。 */
    val confidence: String,
    val fields: List<String>,
    val isPrimary: Boolean,
    val colorIndex: Int
)

/**
 * 姿态融合：优先 ROTATION_VECTOR（系统融合陀螺+加速度+磁力，最稳），
 * 没有就用 GAME_ROTATION_VECTOR 算俯仰（航向仍走磁力计），
 * 再没有退回加速度计+陀螺仪互补滤波 + 磁力计航向。
 * 这类运动传感器系统不设运行时权限，不用授权；
 * 步数检测（TYPE_STEP_DETECTOR）走 ACTIVITY_RECOGNITION，
 * 只用来判断走动中降低身高可信度，不记步数历史。
 */
object SensorFusion : SensorEventListener {
    @Volatile var cameraElevationDeg: Float = 0f
        private set
    @Volatile var headingDeg: Float = 0f
        private set
    @Volatile var hasGyroscope = false
        private set
    @Volatile var hasAccelerometer = false
        private set
    @Volatile var hasMagneticField = false
        private set
    @Volatile var hasRotationVector = false
        private set
    @Volatile var hasGameRotationVector = false
        private set
    @Volatile var hasPressure = false
        private set
    @Volatile var hasStepDetector = false
        private set
    /** 当前姿态是不是旋转矢量在供数（true=融合姿态，false=互补滤波）。 */
    @Volatile var usingRotationVector = false
        private set
    @Volatile var pressureHpa: Float? = null
        private set
    @Volatile private var lastStepMs: Long = 0
    @Volatile private var lastRotationMs: Long = 0
    @Volatile private var started = false
    private var manager: SensorManager? = null
    private var gravity = floatArrayOf(0f, 0f, 9.8f)
    private var magnetic: FloatArray? = null
    private var lastGyroNs: Long = 0

    /** 只查本机有哪些传感器（不注册监听），设置/权限引导显示状态用。 */
    fun probe(context: Context): String {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            ?: return "传感器：读不到 SensorManager"
        hasGyroscope = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null
        hasAccelerometer = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null
        hasMagneticField = sm.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD) != null
        hasRotationVector = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) != null
        hasGameRotationVector =
            sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) != null
        hasPressure = sm.getDefaultSensor(Sensor.TYPE_PRESSURE) != null
        hasStepDetector = sm.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR) != null
        return statusText()
    }

    fun statusText(): String {
        fun mark(has: Boolean) = if (has) "✓" else "✗无"
        val source = when {
            usingRotationVector && hasRotationVector -> "旋转矢量融合"
            usingRotationVector -> "游戏旋转矢量（俯仰）"
            else -> "加速度+陀螺互补滤波"
        }
        val pressure = pressureHpa?.let { " 气压${it.toInt()}hPa" } ?: ""
        return "传感器 陀螺${mark(hasGyroscope)} 加速度${mark(hasAccelerometer)} " +
            "磁力${mark(hasMagneticField)} 旋转矢量${mark(hasRotationVector)} " +
            "气压计${mark(hasPressure)} 步数${mark(hasStepDetector)}；" +
            "姿态源：$source；俯仰${cameraElevationDeg.toInt()}° " +
            "航向${headingDeg.toInt()}°$pressure"
    }

    fun isWalking(): Boolean =
        lastStepMs > 0 && System.currentTimeMillis() - lastStepMs < 1600

    private fun rotationFresh(): Boolean =
        usingRotationVector && System.currentTimeMillis() - lastRotationMs < 1000

    fun start(context: Context) {
        if (started) return
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            ?: return
        manager = sm
        probe(context)
        listOf(
            Sensor.TYPE_ROTATION_VECTOR, Sensor.TYPE_GAME_ROTATION_VECTOR,
            Sensor.TYPE_ACCELEROMETER, Sensor.TYPE_GYROSCOPE,
            Sensor.TYPE_MAGNETIC_FIELD
        ).forEach { type ->
            sm.getDefaultSensor(type)?.let {
                sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
            }
        }
        sm.getDefaultSensor(Sensor.TYPE_PRESSURE)?.let {
            sm.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
        }
        // 步数检测要 ACTIVITY_RECOGNITION（API29+），没授予注册会失败，
        // 失败就只是没有走动判断，不影响姿态和身高
        runCatching {
            sm.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)?.let {
                sm.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
            }
        }
        started = true
        Log.i("PersonEsp", statusText())
        GalState.logRemote(statusText())
    }

    fun stop() {
        manager?.unregisterListener(this)
        manager = null
        started = false
        usingRotationVector = false
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_ROTATION_VECTOR, Sensor.TYPE_GAME_ROTATION_VECTOR -> {
                val r = FloatArray(9)
                SensorManager.getRotationMatrixFromVector(r, event.values)
                // 后置相机光轴 = 设备 -Z，世界系 z 分量 = -R[8] = sin(俯仰角)
                val sinEl = (-r[8]).coerceIn(-1f, 1f)
                val el = Math.toDegrees(
                    kotlin.math.asin(sinEl.toDouble())
                ).toFloat()
                cameraElevationDeg += (el - cameraElevationDeg) * 0.4f
                if (event.sensor.type == Sensor.TYPE_ROTATION_VECTOR) {
                    // 航向沿用 getOrientation 的设备 Y 轴方位定义，
                    // 和旧磁力计算法同口径，罗盘/方位角不跳变
                    val orientation = FloatArray(3)
                    SensorManager.getOrientation(r, orientation)
                    var heading = Math.toDegrees(
                        orientation[0].toDouble()
                    ).toFloat()
                    if (heading < 0) heading += 360f
                    var diff = heading - headingDeg
                    while (diff > 180f) diff -= 360f
                    while (diff < -180f) diff += 360f
                    headingDeg = ((headingDeg + diff * 0.4f) % 360f + 360f) % 360f
                }
                usingRotationVector = true
                lastRotationMs = System.currentTimeMillis()
            }
            Sensor.TYPE_ACCELEROMETER -> {
                // 低通滤波取重力方向（静止时加速度计读数指向「上」）
                for (i in 0..2) {
                    gravity[i] += (event.values[i] - gravity[i]) * 0.12f
                }
                if (!rotationFresh()) {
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
                        cameraElevationDeg +=
                            (accelEl - cameraElevationDeg) * 0.08f
                    }
                    updateHeading()
                }
            }
            Sensor.TYPE_GYROSCOPE -> {
                val now = event.timestamp
                if (!rotationFresh() && lastGyroNs != 0L) {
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
                if (!rotationFresh()) updateHeading()
            }
            Sensor.TYPE_PRESSURE -> pressureHpa = event.values.firstOrNull()
            Sensor.TYPE_STEP_DETECTOR -> lastStepMs = System.currentTimeMillis()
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
                    face?.boundingBox?.top?.toFloat()?.div(uprightH),
                    face?.boundingBox?.bottom?.toFloat()?.div(uprightH),
                    pose.allPoseLandmarks.associate {
                        it.landmarkType to Triple(
                            it.position.x / uprightW,
                            it.position.y / uprightH,
                            it.inFrameLikelihood
                        )
                    },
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
                            faceWidthFraction = fw,
                            faceTopFraction = b.top.toFloat() / uprightH,
                            faceBottomFraction = b.bottom.toFloat() / uprightH,
                            points = emptyMap(),
                            age = age, config = config,
                            isPrimary = index == 0, index = index,
                            aspect = uprightW.toFloat() / uprightH.toFloat()
                        )
                    )
                }
        }
        GalState.espPersons.value = persons
    }

    /**
     * 距离与身高解算，三档方法（显示时标明用的哪档）：
     * 几何：脚踝可见，脚点射线俯角 δ → 距离 = 手机离地高 / tan(δ)，
     *       头顶射线仰角 θ → 身高 = 手机离地高 + 距离 × tan(θ)。
     * 比例：脚被挡住时，距离由脸宽（约15cm）/肩宽（约41cm）反推，
     *       再用鼻/肩/髋/膝/踝关键点之间的人体比例段长推全身高
     *       （肩约0.818H、髋0.53H、膝0.285H、踝0.04H、鼻0.936H）。
     * 头比例：只有脸时，脸高约0.11H（头高约身高1/7.5）兜底。
     * 身高/距离多帧中值滤波，单帧跳变不直接上屏。
     */
    private fun buildPerson(
        left: Float, top: Float, right: Float, bottom: Float,
        landmarks: List<Triple<Int, Float, Float>>,
        ankleVisible: Boolean,
        faceWidthFraction: Float?,
        faceTopFraction: Float?,
        faceBottomFraction: Float?,
        points: Map<Int, Triple<Float, Float, Float>>,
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
        // 某归一化 y 处、距离 dist 米的点，相对手机的高度（米）
        fun heightAbovePhone(normalizedY: Float, dist: Double): Double =
            dist * tan(Math.toRadians(rayElevationDeg(normalizedY)))
        val feetDepression = -rayElevationDeg(bottom)
        val headElevation = rayElevationDeg(top)
        var distance: Float? = null
        var height: Float? = null
        var method = ""
        var confidence = "低"

        // 距离候选：脸宽 / 肩宽，两个都有且接近就取平均
        val faceDist = faceWidthFraction?.takeIf { it > 0.01f }?.let {
            0.15 / (2 * it * tanHalfH)
        }
        val shoulderDist = run {
            val l = points[PoseLandmark.LEFT_SHOULDER]
            val r = points[PoseLandmark.RIGHT_SHOULDER]
            if (l != null && r != null && l.third > 0.5f && r.third > 0.5f) {
                val dx = kotlin.math.abs(l.first - r.first)
                if (dx > 0.02f) 0.41 / (2 * dx * tanHalfH) else null
            } else null
        }
        val proportionDist: Double? = when {
            faceDist != null && shoulderDist != null &&
                kotlin.math.abs(faceDist - shoulderDist) /
                max(faceDist, shoulderDist) < 0.4 ->
                (faceDist + shoulderDist) / 2
            faceDist != null -> faceDist
            else -> shoulderDist
        }?.takeIf { it in 0.3..30.0 }

        // 1) 几何：脚踝可见且俯角够大
        if (ankleVisible && feetDepression > 3.0) {
            val dist = config.phoneHeightM / tan(Math.toRadians(feetDepression))
            if (dist in 0.4..30.0) {
                distance = dist.toFloat()
                val h = (config.phoneHeightM +
                    dist * tan(Math.toRadians(headElevation))) * 100
                if (h in 80.0..230.0) {
                    height = h.toFloat()
                    method = "几何"
                    confidence = if (feetDepression > 8.0 &&
                        kotlin.math.abs(cameraEl) < 35f
                    ) "高" else "中"
                }
            }
        }
        // 2) 脚踝可见但俯角太小：脸宽/肩宽定距离，头顶仰角定身高
        if (height == null && ankleVisible && proportionDist != null) {
            val h = (config.phoneHeightM +
                proportionDist * tan(Math.toRadians(headElevation))) * 100
            if (h in 80.0..230.0) {
                distance = proportionDist.toFloat()
                height = h.toFloat()
                method = "几何"
                confidence = "中"
            }
        }
        // 3) 比例：脚被挡住，用关键点段长比例推全身高
        if (height == null && proportionDist != null) {
            fun avgY(types: List<Int>): Float? {
                val ys = types.mapNotNull { points[it] }
                    .filter { it.third > 0.45f }.map { it.second }
                return if (ys.isEmpty()) null else ys.average().toFloat()
            }
            // (画面 y, 该点离地高度占身高比例)，从上到下
            val anchors = listOfNotNull(
                points[PoseLandmark.NOSE]?.takeIf { it.third > 0.45f }
                    ?.let { it.second to 0.936f },
                avgY(listOf(
                    PoseLandmark.LEFT_SHOULDER, PoseLandmark.RIGHT_SHOULDER
                ))?.let { it to 0.818f },
                avgY(listOf(
                    PoseLandmark.LEFT_HIP, PoseLandmark.RIGHT_HIP
                ))?.let { it to 0.53f },
                avgY(listOf(
                    PoseLandmark.LEFT_KNEE, PoseLandmark.RIGHT_KNEE
                ))?.let { it to 0.285f },
                avgY(listOf(
                    PoseLandmark.LEFT_ANKLE, PoseLandmark.RIGHT_ANKLE
                ))?.let { it to 0.04f }
            )
            val estimates = mutableListOf<Pair<Double, Double>>()
            for (i in anchors.indices) {
                for (j in i + 1 until anchors.size) {
                    val (yTop, ratioTop) = anchors[i]
                    val (yBottom, ratioBottom) = anchors[j]
                    val ratioDiff = (ratioTop - ratioBottom).toDouble()
                    if (ratioDiff < 0.20 || yBottom <= yTop) continue
                    val segment = heightAbovePhone(yTop, proportionDist) -
                        heightAbovePhone(yBottom, proportionDist)
                    if (segment <= 0) continue
                    val h = segment / ratioDiff * 100
                    if (h in 110.0..215.0) {
                        // 段越长权重越大（短段像素误差占比高）
                        estimates.add(h to ratioDiff * ratioDiff)
                    }
                }
            }
            if (estimates.isNotEmpty()) {
                val med = median(estimates.map { it.first.toFloat() }).toDouble()
                val kept = estimates.filter {
                    kotlin.math.abs(it.first - med) / med <= 0.12
                }.ifEmpty { estimates }
                val weightSum = kept.sumOf { it.second }
                val h = kept.sumOf { it.first * it.second } / weightSum
                distance = proportionDist.toFloat()
                height = h.toFloat()
                method = "比例"
                confidence = "低"
            }
        }
        // 4) 头比例兜底：只有脸（脸高约 0.11H）
        if (height == null && proportionDist != null &&
            faceTopFraction != null && faceBottomFraction != null &&
            faceBottomFraction > faceTopFraction
        ) {
            val facePhysical = heightAbovePhone(faceTopFraction, proportionDist) -
                heightAbovePhone(faceBottomFraction, proportionDist)
            val h = facePhysical / 0.11 * 100
            if (h in 120.0..210.0) {
                distance = proportionDist.toFloat()
                height = h.toFloat()
                method = "头比例"
                confidence = "低"
            }
        }
        // 5) 还没有距离：框高按 170cm 反推距离（身高不硬编）
        if (distance == null) {
            distance = when {
                proportionDist != null -> proportionDist.toFloat()
                bottom - top > 0.1f ->
                    (1.70 / (2 * (bottom - top) * tanHalfV)).toFloat()
                else -> null
            }?.coerceIn(0.3f, 30f)
        }
        // 走动中手机离地高在晃，可信度降一档
        if (SensorFusion.isWalking() && confidence == "高") confidence = "中"

        // 多帧中值滤波（只对主人物，防单帧跳变）
        val centerX = (left + right) / 2
        val centerY = (top + bottom) / 2
        if (isPrimary) {
            val smoothed = smoothHeightDistance(height, distance, centerX, centerY)
            height = smoothed.first
            distance = smoothed.second
        }

        // 脚不可见时框底延长到预测脚点（站立假设，最多延长 0.35 画面高）
        var drawBottom = bottom
        if (!ankleVisible && distance != null && distance > 0.3f) {
            val feetEl = Math.toDegrees(
                atan((-config.phoneHeightM / distance).toDouble())
            )
            val alpha = Math.toRadians(feetEl - cameraEl)
            val yFeet = (0.5 - tan(alpha) / (2 * tanHalfV)).toFloat()
            if (yFeet > bottom) {
                drawBottom = min(yFeet, bottom + 0.35f).coerceIn(0f, 1f)
            }
        }

        // 方位角：磁航向 + 框中心相对光轴的水平偏移角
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
            left = left, top = top, right = right, bottom = drawBottom,
            landmarks = landmarks,
            name = if (isPrimary && config.profileName.isNotBlank()) {
                config.profileName
            } else "人物${index + 1}",
            distanceM = distance,
            heightCm = height,
            heightMethod = method,
            ageYears = age,
            bearingDeg = bearing,
            heightDiffCm = height?.let { it - config.userHeightCm },
            confidence = confidence,
            fields = fields,
            isPrimary = isPrimary,
            colorIndex = index
        )
    }

    // ---- 身高/距离多帧中值滤波状态（主人物）----
    private val heightSamples = ArrayDeque<Pair<Long, Float>>()
    private val distanceSamples = ArrayDeque<Pair<Long, Float>>()
    private var smoothCenterX = -1f
    private var smoothCenterY = -1f
    private var lastSmoothMs = 0L
    private var heightOutlierStreak = 0
    private var distanceOutlierStreak = 0

    private fun median(values: List<Float>): Float {
        val sorted = values.sorted()
        return if (sorted.size % 2 == 1) sorted[sorted.size / 2]
        else (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2
    }

    private fun smoothHeightDistance(
        rawHeight: Float?, rawDistance: Float?,
        centerX: Float, centerY: Float
    ): Pair<Float?, Float?> {
        val now = System.currentTimeMillis()
        // 换了人（框中心大跳）或断了太久，旧样本作废
        if (lastSmoothMs > 0 && (now - lastSmoothMs > 2500 ||
                kotlin.math.abs(centerX - smoothCenterX) > 0.30f ||
                kotlin.math.abs(centerY - smoothCenterY) > 0.30f)
        ) {
            heightSamples.clear()
            distanceSamples.clear()
            heightOutlierStreak = 0
            distanceOutlierStreak = 0
        }
        smoothCenterX = centerX
        smoothCenterY = centerY
        lastSmoothMs = now
        fun smoothOne(
            samples: ArrayDeque<Pair<Long, Float>>, raw: Float?,
            outlierRatio: Float, streak: Int
        ): Pair<Float?, Int> {
            while (samples.isNotEmpty() && now - samples.first().first > 4000) {
                samples.removeFirst()
            }
            var newStreak = streak
            if (raw != null) {
                if (samples.size >= 4) {
                    val med = median(samples.map { it.second })
                    if (med > 0 && kotlin.math.abs(raw - med) / med > outlierRatio) {
                        newStreak++
                        // 连续 3 帧都偏离：多半真换了人/距离真变了，接受新值
                        if (newStreak >= 3) {
                            samples.clear()
                            newStreak = 0
                        } else {
                            return med to newStreak
                        }
                    } else newStreak = 0
                }
                samples.addLast(now to raw)
                while (samples.size > 9) samples.removeFirst()
            }
            val result = if (samples.isEmpty()) raw
            else median(samples.map { it.second })
            return result to newStreak
        }
        val (h, hStreak) = smoothOne(heightSamples, rawHeight, 0.18f, heightOutlierStreak)
        heightOutlierStreak = hStreak
        val (d, dStreak) = smoothOne(distanceSamples, rawDistance, 0.35f, distanceOutlierStreak)
        distanceOutlierStreak = dStreak
        return h to d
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
