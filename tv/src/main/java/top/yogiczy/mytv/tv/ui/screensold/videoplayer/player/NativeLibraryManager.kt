package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player

import android.os.Build
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import top.yogiczy.mytv.core.data.utils.Globals
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

enum class NativeComponent(
    val displayName: String,
    val version: String,
    val dirName: String,
    val soFiles: List<String>,
    val sha256ByAbi: Map<String, String>,
    val urlPrefix: String,
) {
    VLC(
        displayName = "VLC播放组件",
        version = "3.7.0",
        dirName = "vlc_libs",
        soFiles = listOf("libvlc.so", "libvlcjni.so"),
        sha256ByAbi = mapOf(
            "arm64-v8a" to "a8d8928cd8c4908e0a9a2279ad0199ea5f7f820c0cb82841cc279997e61fc4fc",
            "armeabi-v7a" to "8d65439c439a3a3ede98f5a8bfd8fc5db55284bb4be8dabe0b7f21bf2b73956d",
            "x86" to "0995b12841eb0c8d5bff724dc5b685ded80d58d66dcd59ebf964a12e9a6e61c7",
            "x86_64" to "5865318db587041b7f48e065a4e861aa1e6d0c044981820565e77cd8374c46fc",
        ),
        urlPrefix = "vlc-libs",
    ),
    IJK(
        displayName = "IJK播放组件",
        version = "0.8.8",
        dirName = "ijk_libs",
        soFiles = listOf("libijkffmpeg.so", "libijksdl.so", "libijkplayer.so"),
        sha256ByAbi = mapOf(
            "arm64-v8a" to "1484a6728912597faca7c254f615dc503de8a21d0431668deb1f6d115582c24c",
            "armeabi-v7a" to "1f9dffbe37c71ffe62fb4bbfdc87c6d0215c5cde60aa4357d182039d6c53c9f4",
            "x86" to "3556b9487c00bdaa3361a0085aafbee330d9750b626454bd3c33068c5d51da2b",
            "x86_64" to "7f1c8e6c28a7496866a2a3116b572bd9eb74211f57b2e5e7d74229ede6a11b0e"
        ),
        urlPrefix = "ijk-libs",
    );
}

sealed class ComponentState {
    data object NotDownloaded : ComponentState()
    data class Downloading(val progress: Float) : ComponentState()
    data object Verifying : ComponentState()
    data object Extracting : ComponentState()
    data object Ready : ComponentState()
    data class Error(val message: String) : ComponentState()
}

object NativeLibraryManager {
    private const val TAG = "NativeLibraryManager"

    private val states = mutableMapOf<NativeComponent, MutableStateFlow<ComponentState>>()
    private val mutexes = mutableMapOf<NativeComponent, Mutex>()
    private val loadedFlags = mutableMapOf<NativeComponent, Boolean>()

    private fun stateFlow(component: NativeComponent): MutableStateFlow<ComponentState> =
        states.getOrPut(component) { MutableStateFlow(ComponentState.NotDownloaded) }

    private fun mutex(component: NativeComponent): Mutex =
        mutexes.getOrPut(component) { Mutex() }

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
        "https://gitee.com/mytv-android/mytv_lib/releases/download/" +
            "${component.urlPrefix}-v${component.version}/${component.urlPrefix}-${component.version}-$abi.tar.bz2"

    private fun baseDir(component: NativeComponent): File =
        File(Globals.fileDir, component.dirName)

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
            val allFilesExist = component.soFiles.all { File(abiDir, it).exists() }
            if (!allFilesExist) {
                setState(component, ComponentState.NotDownloaded)
                Log.w(TAG, "${component.displayName} libs missing: $abiDir")
                return@withLock false
            }

            return@withLock try {
                loadSoFiles(component)
                loadedFlags[component] = true
                setState(component, ComponentState.Ready)
                Log.i(TAG, "Loaded ${component.displayName} from $abiDir")
                true
            } catch (e: Throwable) {
                Log.e(TAG, "Failed to load ${component.displayName}: ${e.message}", e)
                setState(component, ComponentState.Error(e.message ?: "Unknown error"))
                false
            }
        }

    suspend fun download(component: NativeComponent): Boolean =
        mutex(component).withLock {
            try {
                val abi = pickAbi(component)
                val abiDir = File(baseDir(component), abi)
                cleanComponentDir(component, abi)
                downloadAndExtract(component, abi, abiDir)
                true
            } catch (e: Throwable) {
                Log.e(TAG, "Failed to download ${component.displayName}: ${e.message}", e)
                try {
                    cleanComponentDir(component, pickAbi(component))
                } catch (_: Exception) {
                    // best effort
                }
                setState(component, ComponentState.Error(e.message ?: "Unknown error"))
                false
            }
        }

    suspend fun delete(component: NativeComponent) = mutex(component).withLock {
        val abi = try {
            pickAbi(component)
        } catch (_: Exception) {
            return@withLock
        }
        cleanComponentDir(component, abi)
        loadedFlags[component] = false
        setState(component, ComponentState.NotDownloaded)
        Log.i(TAG, "Deleted ${component.displayName}")
    }

    fun loadSoFiles(component: NativeComponent): Boolean {
        val abi = pickAbi(component)
        val abiDir = File(baseDir(component), abi)
        return try {
            for (so in component.soFiles) {
                System.load(File(abiDir, so).absolutePath)
            }
            Log.i(TAG, "Loaded ${component.displayName} .so files from $abiDir")
            true
        } catch (e: Throwable) {
            Log.e(TAG, "Failed to load ${component.displayName} .so files: ${e.message}", e)
            setState(component, ComponentState.Error(e.message ?: "Unknown error"))
            false
        }
    }

    fun checkStatus(component: NativeComponent): ComponentState {
        val abi = try {
            pickAbi(component)
        } catch (_: Exception) {
            return ComponentState.Error("No supported ABI")
        }
        val abiDir = File(baseDir(component), abi)
        val allExist = component.soFiles.all { File(abiDir, it).exists() }
        val current = if (allExist) ComponentState.Ready else ComponentState.NotDownloaded
        setState(component, current)
        return current
    }

    private suspend fun downloadAndExtract(
        component: NativeComponent,
        abi: String,
        abiDir: File,
    ) = withContext(Dispatchers.IO) {
        baseDir(component).mkdirs()
        val tmp = File(baseDir(component), "$abi.tar.bz2.tmp")
        try {
            setState(component, ComponentState.Downloading(0f))
            downloadFile(urlFor(component, abi), tmp) { p ->
                setState(component, ComponentState.Downloading(p))
            }

            setState(component, ComponentState.Verifying)
            val expected = component.sha256ByAbi[abi]
                ?: throw IllegalStateException("No SHA256 entry for $abi")
            val actual = sha256(tmp)
            if (!actual.equals(expected, ignoreCase = true)) {
                throw IllegalStateException(
                    "SHA256 mismatch for ${component.displayName} $abi: expected=$expected actual=$actual"
                )
            }

            setState(component, ComponentState.Extracting)
            if (abiDir.exists()) abiDir.deleteRecursively()
            extractTarBz2(tmp, baseDir(component))
        } finally {
            tmp.delete()
        }
    }

    private fun downloadFile(urlStr: String, dest: File, onProgress: (Float) -> Unit) {
        var connection: HttpURLConnection? = null
        var redirectCount = 0
        var currentUrl = urlStr
        while (redirectCount < 5) {
            connection = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 30_000
                readTimeout = 120_000
                instanceFollowRedirects = false
            }
            val code = connection.responseCode
            if (code == HttpURLConnection.HTTP_MOVED_PERM ||
                code == HttpURLConnection.HTTP_MOVED_TEMP ||
                code == 307
            ) {
                val location = connection.getHeaderField("Location") ?: break
                connection.disconnect()
                currentUrl = location
                redirectCount++
                continue
            }
            break
        }
        connection ?: throw Exception("Failed to establish connection")

        val totalSize = connection.contentLengthLong.coerceAtLeast(1L)
        connection.inputStream.use { input ->
            FileOutputStream(dest).use { output ->
                val buf = ByteArray(8192)
                var totalRead = 0L
                var n: Int
                while (input.read(buf).also { n = it } != -1) {
                    output.write(buf, 0, n)
                    totalRead += n
                    onProgress((totalRead.toFloat() / totalSize).coerceIn(0f, 1f))
                }
            }
        }
        connection.disconnect()
    }

    private fun extractTarBz2(archive: File, destDir: File) {
        TarArchiveInputStream(
            BZip2CompressorInputStream(BufferedInputStream(FileInputStream(archive)))
        ).use { tis ->
            var entry = tis.nextTarEntry
            while (entry != null) {
                val outputFile = File(destDir, entry.name)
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
