import java.util.Properties
import java.io.FileInputStream

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.jstone.livegalgame"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.jstone.livegalgame"
        minSdk = 24
        targetSdk = 36
        versionCode = 28
        versionName = "1.10.9"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // 只打 arm64：内置 Tailscale 组件和语音模型都按 arm64 出，包体也小一截
        ndk { abiFilters += "arm64-v8a" }
    }

    // 在这里添加 signingConfigs 整个代码块 
    signingConfigs {
        val keystorePropsFile = rootProject.file("signing.properties")
        if (keystorePropsFile.exists()) {
            create("release") {
                val props = Properties().apply {
                    FileInputStream(keystorePropsFile).use { load(it) }
                }
                storeFile = rootProject.file(props.getProperty("keystore.path") ?: "release.keystore")
                storePassword = props.getProperty("keystore.password")
                keyAlias = props.getProperty("key.alias")
                keyPassword = props.getProperty("key.password")
            }
        }
    }

    buildTypes {
        release {
            // 代码压缩 + 资源收缩，减小包体（Vosk/JNA 的 keep 规则见 proguard-rules.pro）
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )

            // 检查 "release" 签名配置是否真的被创建了
            // （只在 "发布" 工作流中才会创建）
            if (signingConfigs.findByName("release") != null) {
                // 如果存在，才去使用它
                signingConfig = signingConfigs.getByName("release")
            }
            // 如果不存在（在 "检查" 工作流中），
            // 这个 if 语句会跳过，构建将继续（生成一个未签名的 release 包）
        }
    }
    // sherpa-onnx 的 AAR 里塞了 Windows/macOS 原生库（resources 下
    // sherpa-onnx/native/**，约 36MB 压缩体积），安卓上永远用不到，剔掉。
    // 安卓用的 lib/arm64-v8a/*.so 不受影响。
    packaging {
        resources {
            excludes += listOf("sherpa-onnx/native/**")
        }
    }
    // 年龄模型要以未压缩方式打包，TFLite 才能 mmap 加载
    androidResources {
        noCompress += "tflite"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions {
        jvmTarget = "11"
    }
    buildFeatures {
        compose = true
    }
    dependenciesInfo {
        // Disables dependency metadata when building APKs.
        includeInApk = false
        // Disables dependency metadata when building Android App Bundles.
        includeInBundle = false
    }
}

dependencies {

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)

    // 人物检测框：ML Kit 姿态（骨骼）+ 人脸（脸框），模型打包进 APK 离线可用
    implementation("com.google.mlkit:pose-detection:18.0.0-beta5")
    implementation("com.google.mlkit:face-detection:16.1.7")
    // 年龄估算 TFLite 运行时（模型 CI 下载，不进仓库）
    implementation("org.tensorflow:tensorflow-lite:2.14.0")

    // 内置离线语音识别 sherpa-onnx
    implementation("com.github.k2-fsa:sherpa-onnx:v1.13.8") {
        exclude(group = "com.github.k2-fsa.sherpa-onnx", module = "sherpa-onnx-jvm")
    }

    // CameraX dependencies
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
