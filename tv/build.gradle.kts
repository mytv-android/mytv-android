import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.variant.FilterConfiguration
import com.android.build.api.artifact.SingleArtifact
import org.gradle.api.file.DuplicatesStrategy
// import com.android.build.gradle.AppExtension
// import com.android.build.gradle.internal.api.BaseVariantOutputImpl
import java.io.FileInputStream
import java.util.Properties
import java.util.Locale

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose)
    alias(libs.plugins.kotlin.serialization)
}

val keystorePropertiesFile = rootProject.file("signing.properties")
val keystoreProperties = Properties()
if (keystorePropertiesFile.exists()) {
    keystoreProperties.load(FileInputStream(keystorePropertiesFile))
}


android {
    namespace = "com.github.mytv.android"
    compileSdk = libs.versions.compileSdk.get().toInt()

    signingConfigs {
        val localKeystore = rootProject.file("keystore.jks")
        val userKeystore = project.file(
            System.getenv("KEYSTORE") ?: keystoreProperties.getProperty("storeFile")
            ?: "keystore.jks"
        )

        create("release") {
            storeFile = if (userKeystore.exists()) userKeystore else localKeystore
            storePassword = System.getenv("KEYSTORE_PASSWORD")
                ?: keystoreProperties.getProperty("storePassword")
            keyAlias = System.getenv("KEY_ALIAS") ?: keystoreProperties.getProperty("keyAlias")
            keyPassword =
                System.getenv("KEY_PASSWORD") ?: keystoreProperties.getProperty("keyPassword")
        }
    }

    androidResources {
        generateLocaleConfig = true
    }
    
    defaultConfig {
        applicationId = "com.github.mytv.android"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = "${System.getenv("VERSION_CODE") ?: 1}".toInt()
        versionName = "3.0.0.${System.getenv("VERSION_CODE")}"//.${System.getenv("COMMIT_HASH")}"
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = signingConfigs.getByName("release")
        }
        debug{
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = signingConfigs.getByName("release")
        }
    }
    splits {
        abi {
            isEnable = true
            reset()
            include("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
            isUniversalApk = true
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    kotlin {
        compilerOptions {
            jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        jniLibs {
            keepDebugSymbols += "**/libtbs*.so"
            // sherpa-onnx 原生库改为运行时下载（见 SherpaNativeLoader），不打入 APK
            excludes += listOf(
                "**/libsherpa-onnx-jni.so",
                "**/libsherpa-onnx-c-api.so",
                "**/libsherpa-onnx-cxx-api.so",
            )
            // ONNX Runtime 和 Extensions 原生运行库改为按 ABI 在线下载，不打入 APK。
            excludes += listOf(
                "**/libonnxruntime.so",
                "**/libonnxruntime4j_jni.so",
                "**/libortextensions.so",
                "**/libonnxruntime_extensions4j_jni.so",
            )
            // VLC 原生库改为运行时下载（见 VLCNativeLoader），不打入 APK
            excludes += listOf(
                "**/libvlc.so",
                "**/libvlcjni.so",
            )
            // IJK 原生库改为运行时下载（见 NativeLibraryManager），不打入 APK
            excludes += listOf(
                "**/libijkffmpeg.so",
                "**/libijksdl.so",
                "**/libijkplayer.so",
            )
            // FSPlayer 原生库同样走运行时下载组件
            excludes += "**/libfsplayer.so"
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    lint {
        // 忽略 ASM Instrumentation 相关警告
        disable += setOf("MissingPermission", "GradleCompatible")
        // 允许构建时忽略某些警告
        abortOnError = false
        checkReleaseBuilds = true
    }

    flavorDimensions += listOf("version")
    productFlavors {
        create("original") {
            dimension = "version"
        }

        create("standby") {
            dimension = "version"
            applicationIdSuffix = ".standby"
            versionNameSuffix = "-standby7"
        }

        create("disguised") {
            dimension = "version"
            applicationId = "com.chinablue.tv"
        }

        create("x5offline") {
            dimension = "version"
            applicationId = "com.github.mytv.android.x5offline"
            ndk {
                abiFilters += listOf("armeabi-v7a", "arm64-v8a")
            }
        }
    }

}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.profileinstaller)
    implementation(libs.androidx.metrics.performance)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.compose.foundation.base)
    // implementation(libs.androidx.tv.material)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.android.material)
    implementation(libs.androidx.material3)
    implementation(libs.kotlinx.serialization)
    implementation(libs.kotlinx.collections.immutable)
    // implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.tvprovider)
    implementation(libs.androidx.glance.appwidget)
    // Glance 只把 WorkManager 作为 runtime 依赖传入，编译期心智（MyTVApplication 的
    // Configuration.Provider / 关闭默认初始化处的引用）需要显式声明；版本与 Glance 拉取的一致
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.window)

    // 播放器
    implementation(libs.androidx.media3.common)
    implementation(libs.androidx.media3.datasource.rtmp)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.dash)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.media3.exoplayer.rtsp)
    implementation(libs.androidx.media3.exoplayer.smoothstreaming)
    implementation(libs.androidx.media3.datasource.okhttp)
    implementation(libs.androidx.media3.transformer)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.decoder.ffmpeg)

    // 二维码
    implementation(libs.qrose)

    implementation(libs.coil.compose)
    implementation(libs.coil.okhttp)
    implementation(libs.coil.svg)

    implementation(libs.okhttp)
    implementation(libs.okhttp.urlconnection)
    implementation(libs.androidasync)
    implementation(libs.quickjs.kt)
    implementation(libs.libvlc)
    implementation(libs.tinypinyin)
    implementation(libs.dnsjava)
    implementation(libs.newpipe.extractor)
    implementation(libs.commons.compress)
    // 仅保留 ONNX Runtime Java API 绑定；原生运行库和模型均按需外置下载。
    implementation(libs.onnxruntime.android)
    implementation(libs.sherpa.onnx)
    // Python 服务：JNA 绑定 CPython C API（AAR 内含 libjnidispatch.so）
    implementation("${libs.jna.get()}@aar")
    implementation(libs.dev.chrisbanes.haze)
    implementation(libs.dev.chrisbanes.haze.blur)
    implementation(libs.dev.chrisbanes.hazematerial)

    implementation(project(":core:data"))
    implementation(project(":core:designsystem"))
    implementation(project(":core:util"))
    implementation(project(":ijkplayer-java"))
    // FSPlayer：仅 Java 绑定（已剔除 jni/，libfsplayer.so 走组件下载）
    implementation(files("libs/fsplayer-1.1.3.aar"))
    implementation(project(":webview"))
    // implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.aar"))))
    implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.jar"))))
    implementation(libs.materialKolor)
    add("originalImplementation", fileTree(mapOf("dir" to "libs/tbs_online", "include" to listOf("*.jar"))))
    add("standbyImplementation", fileTree(mapOf("dir" to "libs/tbs_online", "include" to listOf("*.jar"))))
    add("disguisedImplementation", fileTree(mapOf("dir" to "libs/tbs_online", "include" to listOf("*.jar"))))
    // 离线版也用 tbs_online（SDK 4.3.0.386，与内置内核同代），不要换回 libs/tbs_offline：
    // 那个 2017 年的 staticwithdownload 包里 TbsShareManager.getCoreProviderAppList()
    // 返回空数组，isThirdPartyApp() 恒真、isShareTbsCoreAvailable() 恒假，
    // QbSdk.canLoadX5() 第一道门就返回 false——内核铺得再对也永远起不来。
    // 离线版与在线版的差别只在「内核从哪来」，不在 shell：内核随 lib/<abi>/libtbs.*.so 下发，
    // 由 X5CorePreLoadService 铺进 core_share。
    add("x5offlineImplementation", fileTree(mapOf("dir" to "libs/tbs_online", "include" to listOf("*.jar"))))
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
    testImplementation(libs.junit)
    coreLibraryDesugaring(libs.desugar.jdk.libs)
}

androidComponents {
    onVariants { variant ->
        // X5 离线内置内核需要 libtbs.*.so 解压到 nativeLibraryDir（TBS 安装器只认这里）。
        // AGP 9 起不允许在 manifest 声明 android:extractNativeLibs，只能按变体走 DSL；
        // 只给 x5offline 开，其它 flavor 保持 minSdk>=23 的默认「不压缩、不解压」。
        if (variant.flavorName == "x5offline") {
            variant.packaging.jniLibs.useLegacyPackaging.set(true)
        }

        val outputTaskName = "copyAndRename${variant.name.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }}Apk"
        tasks.register<Copy>(outputTaskName) {
            duplicatesStrategy = DuplicatesStrategy.INCLUDE
            val apkDir = variant.artifacts.get(SingleArtifact.APK)
            from(apkDir) {
                include("*.apk")
            }
            into(layout.buildDirectory.dir("outputs/apk/release"))

            // 获取 ApplicationExtension 以正确访问配置
            val appExtension = project.extensions.getByType(ApplicationExtension::class.java)
            val ver = appExtension.defaultConfig.versionName ?: ""
            val minSdk = appExtension.defaultConfig.minSdk ?: 0
            
            val pName = project.name
            val flavor = variant.flavorName ?: ""
            val flavorSuffix = if (flavor.isNotEmpty()) "-$flavor" else ""

            rename { filename ->
                val abi = when {
                    filename.contains("armeabi-v7a") -> "armeabi-v7a"
                    filename.contains("arm64-v8a") -> "arm64-v8a"
                    filename.contains("x86_64") -> "x86_64"
                    filename.contains("x86") -> "x86"
                    else -> "all"
                }
                "mytv-android-${pName}-${ver}-${abi}-sdk${minSdk}${flavorSuffix}.apk"
            }
        }
    }
}
