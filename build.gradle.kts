import com.android.build.gradle.tasks.PackageAndroidArtifact

// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.compose) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.sentry.android.gradle) apply false
}

allprojects {
    tasks.withType<PackageAndroidArtifact>().configureEach {
        doLast {
            val outputDir = outputDirectory.get().asFile
            val targetDir = outputDir.toPath().resolve("../../release").normalize().toFile()
    
            if (!targetDir.exists()) targetDir.mkdirs()
    
            outputDir.listFiles { file -> file.extension == "apk"}?.forEach { apkFile ->
                apkFile.copyTo(targetDir.resolve(apkFile.name), overwrite = true)
            }
            outputDir.listFiles { file -> file.extension == "json" }?.forEach { jsonFile ->
                jsonFile.copyTo(targetDir.resolve(jsonFile.name), overwrite = true)
            }
        }
    }
}