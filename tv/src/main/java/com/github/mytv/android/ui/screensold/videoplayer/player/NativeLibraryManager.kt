package com.github.mytv.android.ui.screensold.videoplayer.player

import android.os.Build
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import com.github.mytv.android.utlis.NativeLibReadOnly
import com.github.mytv.core.data.network.GithubReleaseDownloader
import com.github.mytv.core.data.utils.Globals
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

enum class NativeComponent(
    val displayName: String,
    val version: String,
    val dirName: String,
    val soFiles: List<String>,
    val sha256ByAbi: Map<String, String>,
    val urlPrefix: String,
    val requiredFiles: List<String> = soFiles,
    val archiveIntoAbiDirectory: Boolean = false,
    val releaseTag: String = "$urlPrefix-v$version",
    /** 组件的发布地址前缀；留空用 GitHub 的 mytv-lib，填了按各自仓库取 */
    val releaseBaseUrl: String = "https://github.com/mytv-android/mytv-lib/releases/download/",
    /**
     * 起播时发现组件缺失或版本过期是否自动补下。
     * 所有播放内核都开启；其余组件仍由设置页显式下载。
     */
    val autoDownload: Boolean = false,
) {
    VLC(
        displayName = "VLC播放组件",
        version = "3.7.7",
        dirName = "vlc_libs",
        soFiles = listOf("libvlc.so", "libvlcjni.so"),
        sha256ByAbi = mapOf(
            "arm64-v8a" to "8245188ebc6cca1a660719e6d15a2aee8b9ca58691ea23d96ef2925a1db50178",
            "armeabi-v7a" to "7c20d2fec2edc8c4fdf0f6361a89e09a2cf661e847517f14b3a95e93be77260f",
            "x86" to "3da6e7ff855b0986b1654db97e82282e045404ad0b03435bc4388fb83c19d3d7",
            "x86_64" to "1c8abbbff1573353b6c1966c91cff94eeb0c2eb1473eb1a22609b2f7cea93ec6",
        ),
        urlPrefix = "vlc-libs",
        autoDownload = true,
    ),
    IJK(
        displayName = "IJK播放组件",
        version = "0.9.6",
        dirName = "ijk_libs",
        soFiles = listOf("libijkffmpeg.so", "libijksdl.so", "libijkplayer.so"),
        sha256ByAbi = mapOf(
            "arm64-v8a" to "911fa6ba0927a4e27ba4c3e7000dc4ca013391131ece3083b8dd6372c3063f37",
            "armeabi-v7a" to "d8967b8ae02213b4f1fe1f01c6c052282c3fbb35c795afe807c8f48e30ac8492",
            "x86" to "531a087f74fc99ba01c4c07170ff9d959a7e2442af1a4ec9a5b63a560beaea22",
            "x86_64" to "caee59f090cc920576c302337d9242a8191f7a56fabf3eebee922d96213b4479",
        ),
        urlPrefix = "ijk-libs",
        releaseBaseUrl = "https://github.com/mytv-android/mytv-lib/releases/download/",
        autoDownload = true,
    ),
    FSPLAYER(
        displayName = "FSPlayer播放组件",
        version = "1.1.3-asr12",
        dirName = "fsplayer_libs",
        soFiles = listOf("libfsplayer.so"),
        sha256ByAbi = mapOf(
            "arm64-v8a" to "d36368a73a873627d462560571f9add48b6377751150ddf33bebba37dd42bfa6",
            "armeabi-v7a" to "f62aaa06fbf58611ae4794461c4c776491f6699d429bb6332d0752ee3f1f3d1e",
            "x86" to "bbbb51095ea63c9e2369bac905c5c2e0efe4d9442e2306d680437f989ea95503",
            "x86_64" to "4cfb42838f0af277baa91245c1812e031dd33365a4a15bd00085476e1b94a9cf",
        ),
        urlPrefix = "fsplayer-libs",
        // 线上包是根目录直放的 libfsplayer.so（没有 <abi>/ 前缀），解包时直接落进 ABI 目录
        archiveIntoAbiDirectory = true,
        autoDownload = true,
    ),
    MPV(
        displayName = "MPV播放组件",
        version = "0.41.0-av3a-ff9-094a2f8-r9",
        dirName = "mpv_libs",
        // 依赖顺序加载：c++ 运行库 → FFmpeg → libmpv → JNI 包装层
        soFiles = listOf(
            "libc++_shared.so",
            "libavutil.so",
            "libswresample.so",
            "libswscale.so",
            "libavcodec.so",
            "libavformat.so",
            "libavfilter.so",
            "libavdevice.so",
            "libmpv.so",
            "libplayer.so",
        ),
        sha256ByAbi = mapOf(
            "arm64-v8a" to "e5a7033ac7793687e0b97f8391c08b7c5f76959835dd767739d36d05ca683e54",
            "armeabi-v7a" to "4ff0a192ff746e10a70849f5bcecfafd2c86d066caf915213c05b4c07ff80b4e",
            "x86" to "63517b6c554f1607f25f4b8a860924e2c4b3b6d99e460ba61a41018cca0503ab",
            "x86_64" to "9be380cf96a98e4c94d05b412aa8e8504f88df038ad25c3b0a45b3d6992cbde0",
        ),
        urlPrefix = "mpv-libs",
        // 线上包根目录直放各 .so，解包时直接落进 ABI 目录
        archiveIntoAbiDirectory = true,
        releaseBaseUrl = "https://github.com/mytv-android/mytv-lib/releases/download/",
        // 版本随 APK 一起升级后旧目录会被清掉，起播时自动补下，别让用户卡在“组件未就绪”
        autoDownload = true,
    ),
    TVBUS(
        displayName = "TVBus P2P引擎",
        version = "0.6.51",
        dirName = "tvbus_libs",
        soFiles = listOf("libtvcore.so"),
        sha256ByAbi = mapOf(
            "arm64-v8a" to "86fe98ce3dbfb55cad580cbf5d987452c7a2abca54a470347d24a4135f6e3fcb",
            "armeabi-v7a" to "3029fa374b02ae3fb4d44eb8fe975bf864934175537b4c7848da6b61d8db2c5f",
            "x86" to "07d29ca2494b3633072c334e41472a276145b59981378eca343311175bda0f45",
            "x86_64" to "fb0ec102512ffcfe4e5e9acea472a950643222d542d2ae2ffd5f0e3700ebbc84",
        ),
        urlPrefix = "tvbus-libs",
        // 线上包根目录直放 libtvcore.so（没有 <abi>/ 前缀），解包时直接落进 ABI 目录
        archiveIntoAbiDirectory = true,
        // 上游 binstreamio/tvbus.android tag V0.6.51（libtvcore build 651）四 ABI 原样转包
        autoDownload = true,
    ),
    ONNX_RUNTIME_AI(
        displayName = "AI Lite ONNX运行库",
        version = "1.20.0-0.13.0",
        dirName = "onnxruntime_ai_lite",
        soFiles = listOf(
            "libonnxruntime.so",
            "libonnxruntime4j_jni.so",
            "libortextensions.so",
            "libonnxruntime_extensions4j_jni.so",
        ),
        requiredFiles = listOf(
            "libonnxruntime.so",
            "libonnxruntime4j_jni.so",
            "libortextensions.so",
            "libonnxruntime_extensions4j_jni.so",
        ),
        sha256ByAbi = mapOf(
            "arm64-v8a" to "8164e0921a6fb93c0d420fcc2f6e9e100dff7c3e3b0bc8607aa73bd33762512c",
            "armeabi-v7a" to "783e56631fb102f6dd10d99dbfcb26fa3d62f052971b103d1e313358fd38f743",
            "x86" to "a81a612d9392be26feee9f586e50465d2d3288759230f006ba766c2ae766a088",
            "x86_64" to "700e888d24a4e059b0bb753550a5fbc8637318c42b36b8a8777bbb83cbd86337",
        ),
        urlPrefix = "onnxruntime-ai",
        // 线上包根目录直放四个 .so，解包时直接落进 ABI 目录
        archiveIntoAbiDirectory = true,
    ),
    RIFE_VULKAN(
        displayName = "RIFE Vulkan运行库",
        version = "0.1.1",
        dirName = "realtime_vulkan_enhancement/rife-vulkan",
        soFiles = listOf(
            "libc++_shared.so",
            "libncnn.so",
            "libmytv_rife_vulkan.so",
        ),
        requiredFiles = listOf(
            "libc++_shared.so",
            "libncnn.so",
            "libmytv_rife_vulkan.so",
            "models/rife/flownet.bin",
            "models/rife/flownet.param",
        ),
        sha256ByAbi = mapOf(
            "arm64-v8a" to "59e96ebaf6f0059f9b57cf78340ea6527297ee75276a54b830a270632e80bc68",
            "armeabi-v7a" to "0bb52c33bd23a49aa7d37b0bf1166e5d8f0548748b0e3df35ec02d7ced356e94",
            "x86" to "b5a44d5eb7f18eefbee12c0f89f3c80ce484ffa1ccc0f1cc3b1191e3b380c1d7",
            "x86_64" to "187f9c247555eeba93d7133975977c01d3e78b6a725b8ff39abdbcd058a5a600",
        ),
        urlPrefix = "rife-vulkan",
        archiveIntoAbiDirectory = true,
        releaseTag = "realtime-enhancement-v0.1.1",
    ),
    REAL_ESRGAN_VULKAN(
        displayName = "Real-ESRGAN Vulkan运行库",
        version = "0.1.1",
        dirName = "realtime_vulkan_enhancement/real-esrgan-vulkan",
        soFiles = listOf(
            "libc++_shared.so",
            "libncnn.so",
            "libmytv_real_esrgan_vulkan.so",
        ),
        requiredFiles = listOf(
            "libc++_shared.so",
            "libncnn.so",
            "libmytv_real_esrgan_vulkan.so",
            "models/real-esrgan/x4.bin",
            "models/real-esrgan/x4.param",
        ),
        sha256ByAbi = mapOf(
            "arm64-v8a" to "c0ec5e1e725a3923aef525303bec0e14fe52d412a40864d655332f096fd148df",
            "armeabi-v7a" to "bd5341008102e6cbe62c04b33a0ae24f2fc4fe001f710bc5483fb5462b4d27cf",
            "x86" to "a8e3742d14a3c5e883623a168b64571c6f904b6b5b9202d8ad8fc4ed05a56db6",
            "x86_64" to "ba5917cfb3fd08efe8cfba294e7d6857cb7172664230a85e6459d622c10e8c90",
        ),
        urlPrefix = "real-esrgan-vulkan",
        archiveIntoAbiDirectory = true,
        releaseTag = "realtime-enhancement-v0.1.1",
    );
}

sealed class ComponentState {
    data object NotDownloaded : ComponentState()
    data class Downloading(val progress: Float) : ComponentState()
    data object Verifying : ComponentState()
    data object Extracting : ComponentState()
    data object Loading : ComponentState()
    data object Ready : ComponentState()
    data class Error(val message: String) : ComponentState()
}

private data class ComponentArchive(
    val url: String,
    val sha256: String,
)

object NativeLibraryManager {
    private const val TAG = "NativeLibraryManager"

    private val managerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val states = ConcurrentHashMap<NativeComponent, MutableStateFlow<ComponentState>>()
    private val mutexes = ConcurrentHashMap<NativeComponent, Mutex>()
    private val loadedFlags = ConcurrentHashMap<NativeComponent, Boolean>()
    private val autoDownloadJobs = ConcurrentHashMap<NativeComponent, Job>()

    /**
     * [ConcurrentHashMap] 上的 `getOrPut` 并不原子：并发调用会各自创建实例，后 put 的覆盖先 put 的，
     * 先到的调用方拿到一个已不在 map 中的孤儿实例——对 StateFlow 而言就是订阅者永远收不到后续更新。
     * 用 [ConcurrentHashMap.putIfAbsent] 保证所有调用方拿到同一实例（多余的实例直接丢弃）。
     */
    private fun <V : Any> ConcurrentHashMap<NativeComponent, V>.getOrCreate(
        component: NativeComponent,
        create: () -> V,
    ): V = get(component) ?: create().let { putIfAbsent(component, it) ?: it }

    private fun stateFlow(component: NativeComponent): MutableStateFlow<ComponentState> =
        states.getOrCreate(component) { MutableStateFlow(initialStateFromDisk(component)) }

    private fun initialStateFromDisk(component: NativeComponent): ComponentState {
        val abi = try {
            pickAbi(component)
        } catch (_: Exception) {
            return ComponentState.Error("No supported ABI")
        }
        val abiDir = File(baseDir(component), abi)
        val allExist = component.requiredFiles.all { File(abiDir, it).exists() }
        if (!allExist) return ComponentState.NotDownloaded
        val vf = versionFile(component)
        val storedVersion = if (vf.exists()) vf.readText().trim() else ""
        return if (storedVersion == component.version) ComponentState.Ready else ComponentState.NotDownloaded
    }

    private fun mutex(component: NativeComponent): Mutex =
        mutexes.getOrCreate(component) { Mutex() }

    fun isLoaded(component: NativeComponent): Boolean =
        loadedFlags[component] == true

    fun state(component: NativeComponent): StateFlow<ComponentState> =
        stateFlow(component).asStateFlow()

    fun currentState(component: NativeComponent): ComponentState =
        stateFlow(component).value

    private fun setState(component: NativeComponent, s: ComponentState) {
        stateFlow(component).value = s
    }

    private fun pickAbi(component: NativeComponent): String {
        for (abi in Build.SUPPORTED_ABIS.orEmpty()) {
            if (abi in component.sha256ByAbi) return abi
        }
        error("No supported ABI for ${component.name}: ${Build.SUPPORTED_ABIS?.joinToString()}")
    }

    private fun urlFor(component: NativeComponent, abi: String): String =
        component.releaseBaseUrl.ifBlank {
            "https://github.com/mytv-android/mytv-lib/releases/download/"
        } +
            "${component.releaseTag}/${component.urlPrefix}-${component.version}-$abi.tar.bz2"

    private fun baseDir(component: NativeComponent): File =
        File(Globals.fileDir, component.dirName)

    private fun versionFile(component: NativeComponent): File =
        File(baseDir(component), ".version")

    private fun cleanComponentDir(component: NativeComponent, abi: String) {
        val abiDir = File(baseDir(component), abi)
        if (abiDir.exists()) {
            abiDir.deleteRecursively()
            Log.w(TAG, "Cleaned ${component.displayName} dir: $abiDir")
        }
    }

    suspend fun ensureLoaded(component: NativeComponent): Boolean =
        mutex(component).withLock {
            if (isLoaded(component)) return@withLock true

            val abi = try {
                pickAbi(component)
            } catch (e: Throwable) {
                Log.e(TAG, "Failed to resolve ABI for ${component.displayName}: ${e.message}", e)
                setState(component, ComponentState.Error(e.message ?: "No supported ABI"))
                return@withLock false
            }

            val abiDir = File(baseDir(component), abi)
            val allFilesExist = component.requiredFiles.all { File(abiDir, it).exists() }
            if (!allFilesExist) {
                setState(component, ComponentState.NotDownloaded)
                Log.w(TAG, "${component.displayName} libs missing: $abiDir")
                // 组件版本升级后旧目录会被清掉，用户升级 APK 后不该停在“组件未就绪”等手动下载
                requestAutoDownload(component)
                return@withLock false
            }

            val vf = versionFile(component)
            val storedVersion = if (vf.exists()) vf.readText().trim() else ""
            if (storedVersion != component.version) {
                cleanComponentDir(component, abi)
                vf.delete()
                setState(component, ComponentState.NotDownloaded)
                Log.w(TAG, "${component.displayName} version mismatch: stored=$storedVersion expected=${component.version}")
                requestAutoDownload(component)
                return@withLock false
            }

            setState(component, ComponentState.Loading)
            val loaded = loadSoFiles(component)
            if (loaded) {
                loadedFlags[component] = true
                setState(component, ComponentState.Ready)
                Log.i(TAG, "Loaded ${component.displayName} from $abiDir")
            }
            return@withLock loaded
        }

    /**
     * 起播时发现组件缺失或版本过期，丢到 [managerScope] 后台补下。
     *
     * 调用方此时已持有该组件的 [mutex]，所以这里只投递不等待：下载本身要拿同一把锁，
     * 在锁内挂起会自锁。下载完成后状态转为 Ready，播放器的
     * watchComponentReadyForRetry 会捕获并自动重新起播。
     */
    private fun requestAutoDownload(component: NativeComponent) {
        if (!component.autoDownload) return
        if (autoDownloadJobs[component]?.isActive == true) return
        Log.i(TAG, "${component.displayName} 缺失或版本过期，自动开始下载")
        autoDownloadJobs[component] = managerScope.launch {
            downloadAndWait(component, force = true)
        }
    }

    /**
     * 启动组件下载。下载运行在 [managerScope] 中，与调用方的协程作用域解耦：
     * 即便调用方（例如某个 Compose 页面）被销毁，下载仍会继续，进度通过 [state] 持续更新。
     * 若同一组件的下载已在进行中，重复调用只会触发一次实际下载。
     */
    fun download(component: NativeComponent) {
        managerScope.launch { downloadAndWait(component, force = true) }
    }

    /**
     * 与 [download] 使用同一套安装流程，但由调用方等待结果。
     *
     * RIFE/Real-ESRGAN 需要在下载完成后继续加载 JNI 和模型，所以实时增强管理器使用这个
     * 挂起入口；设置页和播放器组件仍然使用不阻塞调用方的 [download]。
     */
    suspend fun downloadAndWait(
        component: NativeComponent,
        force: Boolean = false,
    ): ComponentState =
        mutex(component).withLock {
            try {
                val current = checkStatus(component)
                if (!force && current is ComponentState.Ready) return@withLock current

                val abi = pickAbi(component)
                val abiDir = File(baseDir(component), abi)
                cleanComponentDir(component, abi)
                downloadAndExtract(component, abi, abiDir)
                checkStatus(component)
            } catch (e: Throwable) {
                Log.e(TAG, "Failed to download ${component.displayName}: ${e.message}", e)
                runCatching { cleanComponentDir(component, pickAbi(component)) }
                val error = ComponentState.Error(e.message ?: "Unknown error")
                setState(component, error)
                error
            }
        }

    /** 下载并加载一个外置原生组件，供播放器的异步增强线程使用。 */
    suspend fun ensureDownloadedAndLoaded(component: NativeComponent): Boolean {
        val downloaded = downloadAndWait(component, force = false)
        if (downloaded !is ComponentState.Ready) return false
        return ensureLoaded(component)
    }

    suspend fun delete(component: NativeComponent) = mutex(component).withLock {
        val abi = try {
            pickAbi(component)
        } catch (_: Exception) {
            return@withLock
        }
        cleanComponentDir(component, abi)
        versionFile(component).delete()
        loadedFlags[component] = false
        setState(component, ComponentState.NotDownloaded)
        Log.i(TAG, "Deleted ${component.displayName}")
    }

    /** 返回已安装组件当前 ABI 的目录，供需要读取模型文件的运行库使用。 */
    fun installedAbiDirectory(component: NativeComponent): File =
        File(baseDir(component), pickAbi(component))

    fun installedFile(component: NativeComponent, relativePath: String): File =
        File(installedAbiDirectory(component), relativePath)

    fun markError(component: NativeComponent, message: String) {
        setState(component, ComponentState.Error(message))
    }

    fun markLoading(component: NativeComponent) {
        setState(component, ComponentState.Loading)
    }

    fun markReady(component: NativeComponent) {
        setState(component, ComponentState.Ready)
    }

    fun loadSoFiles(component: NativeComponent): Boolean {
        val abi = pickAbi(component)
        val abiDir = File(baseDir(component), abi)
        return try {
            SherpaNativeLoader.prepareNativeLibraryPath(abiDir)
            for (so in component.soFiles) {
                val soFile = File(abiDir, so)
                // Android 17 起 System.load 的文件必须只读，否则 UnsatisfiedLinkError
                NativeLibReadOnly.mark(soFile)
                try {
                    System.load(soFile.absolutePath)
                } catch (e: UnsatisfiedLinkError) {
                    // 进程里可能已由 APK 或其他组件加载过同名 C++ 运行库；继续加载其余依赖。
                    val alreadyLoaded = e.message
                        ?.contains("already", ignoreCase = true) == true
                    if (so.startsWith("libc++_shared") && alreadyLoaded) {
                        Log.w(TAG, "libc++_shared already loaded, skipping: ${e.message}")
                        continue
                    }
                    throw e
                }
            }
            Log.i(TAG, "Loaded ${component.displayName} .so files from $abiDir")
            if (component == NativeComponent.VLC) {
                markLibVlcLoaded()
            }
            true
        } catch (e: Throwable) {
            Log.e(TAG, "Failed to load ${component.displayName} .so files: ${e.message}", e)
            setState(component, ComponentState.Error(e.message ?: "Unknown error"))
            false
        }
    }

    fun markLibVlcLoaded() {
        try {
            val clazz = Class.forName("org.videolan.libvlc.LibVLC")
            val field = clazz.getDeclaredField("sLoaded")
            field.isAccessible = true
            field.setBoolean(null, true)
            Log.i(TAG, "Marked LibVLC.sLoaded = true")
        } catch (e: Throwable) {
            Log.w(TAG, "Failed to mark LibVLC.sLoaded: ${e.message}")
        }
    }

    fun checkStatus(component: NativeComponent): ComponentState {
        val abi = try {
            pickAbi(component)
        } catch (_: Exception) {
            return ComponentState.Error("No supported ABI")
        }
        val abiDir = File(baseDir(component), abi)
        val allExist = component.requiredFiles.all { File(abiDir, it).exists() }
        if (!allExist) {
            setState(component, ComponentState.NotDownloaded)
            return ComponentState.NotDownloaded
        }
        val vf = versionFile(component)
        val storedVersion = if (vf.exists()) vf.readText().trim() else ""
        val current = if (storedVersion == component.version) ComponentState.Ready else ComponentState.NotDownloaded
        setState(component, current)
        return current
    }

    private suspend fun downloadAndExtract(
        component: NativeComponent,
        abi: String,
        abiDir: File,
    ) = withContext(Dispatchers.IO) {
        baseDir(component).mkdirs()
        if (abiDir.exists()) abiDir.deleteRecursively()
        val archives = archiveSpecs(component, abi)
        archives.forEachIndexed { index, archive ->
            val tmp = File(baseDir(component), "$abi-${component.version}-$index.download")
            try {
                setState(component, ComponentState.Downloading(index.toFloat() / archives.size))
                GithubReleaseDownloader.download(archive.url, tmp, archive.sha256) { progress ->
                    setState(
                        component,
                        ComponentState.Downloading(
                            ((index + progress) / archives.size).coerceIn(0f, 1f),
                        ),
                    )
                }

                setState(component, ComponentState.Verifying)
                val actual = sha256(tmp)
                if (!actual.equals(archive.sha256, ignoreCase = true)) {
                    throw IllegalStateException(
                        "SHA256 mismatch for ${component.displayName} $abi: " +
                            "expected=${archive.sha256} actual=$actual",
                    )
                }

                setState(component, ComponentState.Extracting)
                val extractDirectory = if (component.archiveIntoAbiDirectory) {
                    abiDir
                } else {
                    baseDir(component)
                }
                extractTarBz2(tmp, extractDirectory)
            } finally {
                tmp.delete()
            }
        }
        versionFile(component).writeText(component.version)
    }

    private fun archiveSpecs(component: NativeComponent, abi: String): List<ComponentArchive> =
        listOf(
            ComponentArchive(
                url = urlFor(component, abi),
                sha256 = component.sha256ByAbi[abi]
                    ?: throw IllegalStateException("No SHA256 entry for $abi"),
            ),
        )

    private fun extractTarBz2(archive: File, destDir: File) {
        val canonicalDestination = destDir.canonicalFile
        TarArchiveInputStream(
            BZip2CompressorInputStream(BufferedInputStream(FileInputStream(archive)))
        ).use { tis ->
            var entry = tis.nextTarEntry
            while (entry != null) {
                val outputFile = File(destDir, entry.name).canonicalFile
                check(
                    outputFile == canonicalDestination ||
                        outputFile.path.startsWith(canonicalDestination.path + File.separator),
                ) {
                    "Component archive entry escapes destination: ${entry.name}"
                }
                if (entry.isDirectory) {
                    outputFile.mkdirs()
                } else {
                    outputFile.parentFile?.mkdirs()
                    FileOutputStream(outputFile).use { fos ->
                        val buf = ByteArray(8192)
                        var n: Int
                        while (tis.read(buf).also { n = it } != -1) {
                            fos.write(buf, 0, n)
                        }
                    }
                }
                entry = tis.nextTarEntry
            }
        }
    }

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { fis ->
            val buf = ByteArray(1 shl 16)
            var n: Int
            while (fis.read(buf).also { n = it } != -1) md.update(buf, 0, n)
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
