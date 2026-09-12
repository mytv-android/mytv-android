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
    alias(libs.plugins.sentry.android.gradle)
}

val keystorePropertiesFile = rootProject.file("signing.properties")
val keystoreProperties = Properties()
if (keystorePropertiesFile.exists()) {
    keystoreProperties.load(FileInputStream(keystorePropertiesFile))
}


android {
    namespace = "top.yogiczy.mytv.tv"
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
        versionCode = "${System.getenv("VERSION_CODE") ?: 1}".toInt()
        versionName = "3.0.0.${System.getenv("VERSION_CODE")}"//.${System.getenv("COMMIT_HASH")}"
        vectorDrawables {
            useSupportLibrary = true
        }

        buildConfigField("String", "SENTRY_DSN", "\"${getProperty("sentry.dsn") ?: System.getenv("SENTRY_DSN")}\"")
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
    
    // 播放器
    val mediaSettingsFile = file("../media/core_settings.gradle") //file("../media/core_settings.gradle")
    if (mediaSettingsFile.exists()) {
        implementation(project(":media3-lib-common"))
        implementation(project(":media3-lib-datasource-rtmp"))
        implementation(project(":media3-lib-exoplayer"))
        implementation(project(":media3-lib-exoplayer-dash"))
        implementation(project(":media3-lib-exoplayer-hls"))
        implementation(project(":media3-lib-exoplayer-rtsp"))
        implementation(project(":media3-lib-exoplayer-smoothstreaming"))
        implementation(project(":media3-lib-datasource-okhttp"))
        implementation(project(":media3-lib-transformer"))
        implementation(project(":media3-lib-ui"))
        implementation(project(":media3-lib-session"))
        implementation(project(":media3-lib-decoder-ffmpeg"))
    } else {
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
    }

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
    implementation(libs.dev.chrisbanes.haze)
    implementation(libs.dev.chrisbanes.hazematerial)

    implementation(project(":core:data"))
    implementation(project(":core:designsystem"))
    implementation(project(":core:util"))
    implementation(project(":ijkplayer-java"))
    implementation(project(":webview"))
    // implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.aar"))))
    implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.jar"))))
    implementation(libs.materialKolor)
    add("originalImplementation", fileTree(mapOf("dir" to "libs/tbs_online", "include" to listOf("*.jar"))))
    add("disguisedImplementation", fileTree(mapOf("dir" to "libs/tbs_online", "include" to listOf("*.jar"))))
    add("x5offlineImplementation", fileTree(mapOf("dir" to "libs/tbs_offline", "include" to listOf("*.jar"))))
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
    testImplementation(libs.junit)
    coreLibraryDesugaring(libs.desugar.jdk.libs)
}

sentry {
    org.set("mytv-android")
    projectName.set("mytv")
    authToken.set(getProperty("sentry.auth_token") ?: System.getenv("SENTRY_AUTH_TOKEN"))
    // autoUploadProguardMapping = false
    includeSourceContext.set(true)

    tracingInstrumentation {
        features.set(
            io.sentry.android.gradle.extensions.InstrumentationFeature.values()
                .filter { it != io.sentry.android.gradle.extensions.InstrumentationFeature.OKHTTP }
        )
    }
}

fun getProperty(key: String): String? {
    val propertiesFile = rootProject.file("local.properties")
    if (propertiesFile.exists()) {
        val properties = Properties()
        properties.load(FileInputStream(propertiesFile))

        return properties.getProperty(key)
    }

    return null
}

androidComponents {
    onVariants { variant ->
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
