pluginManagement {
    includeBuild("media/build-logic-settings")
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
plugins {
    id("gradlebuild.media3-settings-logic")
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven { url = uri("https://jitpack.io") }
        maven { url = uri("https://maven.aliyun.com/repository/public") }
        maven { url = uri("https://maven.aliyun.com/nexus/content/repositories/releases/") }
    }
}

rootProject.name = "电视直播"

include(":core:data")
include(":core:util")
include(":core:designsystem")
include(":tv")
include(":ijkplayer-java")
include(":webview")

@Suppress("UNCHECKED_CAST")
val includeMedia3 = extensions.getByName("includeMedia3") as org.gradle.api.Action<java.io.File>
includeMedia3.execute(file("./media"))
