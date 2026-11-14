package com.github.mytv.android.utlis

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import androidx.core.content.ContextCompat
import com.github.mytv.android.R
import com.github.mytv.core.data.utils.Globals
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/** 与网页面板文件列表共用的条目形状；这里只读取元数据，不读取文件内容。 */
@Serializable
internal data class FileEntry(
    val name: String,
    val isDir: Boolean,
    val size: Long,
    val mtime: Long,
)

@Serializable
internal data class FileListData(
    val path: String,
    val parent: String?,
    val entries: List<FileEntry>,
)

@Serializable
internal data class DeviceFileRoot(
    val name: String,
    val path: String,
)

@Serializable
internal data class DeviceFileRoots(
    val externalStorageGranted: Boolean,
    val roots: List<DeviceFileRoot>,
)

/** 保留真实类型，调用方不能把目录名里是否带点当成目录判断依据。 */
@Serializable
data class DeviceFileSelection(
    val path: String,
    val isDirectory: Boolean,
)

internal enum class DeviceFileError { INVALID_PATH, NOT_DIRECTORY }

internal class DeviceFileBrowserException(val error: DeviceFileError) : Exception()

/**
 * 应用与 HttpServer 共用的只读设备路径浏览核心。
 *
 * 每次调用都重新计算权限和挂载状态；路径先 canonical 再校验必须位于某个允许根内。
 * 与 [FileSandbox] 无关，不改变后者对上传、重命名、删除和 mkdir 的限制。
 */
internal object DeviceFileBrowser {
    suspend fun roots(
        dispatcher: CoroutineDispatcher = Dispatchers.IO,
    ): DeviceFileRoots = withContext(dispatcher) { rootsNow() }

    /** 定位到已存在的目录；初始值是文件或尚不存在的路径时向上找最近父目录。 */
    suspend fun initialDirectory(
        initialPath: String?,
        dispatcher: CoroutineDispatcher = Dispatchers.IO,
    ): File = withContext(dispatcher) {
        val roots = rootsNow().roots
        val fallback = File(roots.first().path)
        val raw = initialPath?.trim().orEmpty()
        if (raw.isEmpty() || hasParentTraversal(raw)) return@withContext fallback

        val candidate = runCatching { File(raw).canonicalFile }.getOrNull()
            ?: return@withContext fallback
        val root = candidate.mostSpecificRoot(roots) ?: return@withContext fallback
        val rootFile = File(root.path)
        var current = candidate

        while (current.isInside(rootFile)) {
            if (current.isDirectory && current.canRead()) return@withContext current
            if (current.path == rootFile.path) break
            current = current.parentFile ?: break
        }
        rootFile
    }

    suspend fun list(
        path: String?,
        dispatcher: CoroutineDispatcher = Dispatchers.IO,
    ): FileListData = withContext(dispatcher) {
        val roots = rootsNow().roots
        val dir = resolve(path, roots)
            ?: throw DeviceFileBrowserException(DeviceFileError.INVALID_PATH)
        if (!dir.isDirectory || !dir.canRead()) {
            throw DeviceFileBrowserException(DeviceFileError.NOT_DIRECTORY)
        }
        val root = dir.mostSpecificRoot(roots)
            ?: throw DeviceFileBrowserException(DeviceFileError.INVALID_PATH)
        val rootFile = File(root.path)
        val files = dir.listFiles()
            ?: throw DeviceFileBrowserException(DeviceFileError.NOT_DIRECTORY)
        val entries = files
            .sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name })
            .map {
                val isDirectory = it.isDirectory
                FileEntry(
                    name = it.name,
                    isDir = isDirectory,
                    size = if (isDirectory) 0 else it.length(),
                    mtime = it.lastModified(),
                )
            }
        val parent = if (dir.path == rootFile.path) {
            null
        } else {
            dir.parentFile?.takeIf { it.isInside(rootFile) }?.path
        }

        FileListData(path = dir.path, parent = parent, entries = entries)
    }

    /** 选择前再次 canonical 校验，阻止通过目录里的 symlink 选出允许根之外的目标。 */
    suspend fun select(
        path: String?,
        dispatcher: CoroutineDispatcher = Dispatchers.IO,
    ): DeviceFileSelection? = withContext(dispatcher) {
        val file = resolve(path, rootsNow().roots) ?: return@withContext null
        if (!file.exists() || !file.canRead() || (!file.isFile && !file.isDirectory)) {
            return@withContext null
        }
        DeviceFileSelection(path = file.path, isDirectory = file.isDirectory)
    }

    private fun rootsNow(): DeviceFileRoots {
        val context = Globals.context
        val granted = hasExternalStoragePermission(context)
        val roots = mutableListOf<DeviceFileRoot>()

        fun addPrivateRoot(name: String, file: File) {
            val canonical = runCatching { file.canonicalFile }.getOrNull() ?: return
            if (roots.none { it.path == canonical.path }) {
                roots += DeviceFileRoot(name = name, path = canonical.path)
            }
        }

        addPrivateRoot(context.getString(R.string.ui_file_picker_root_files), Globals.fileDir)
        addPrivateRoot(context.getString(R.string.ui_file_picker_root_cache), Globals.cacheDir)

        if (granted) {
            val primary = runCatching { Environment.getExternalStorageDirectory().canonicalFile }.getOrNull()
            val volumes = mountedVolumes(context)

            fun addExternalRoot(file: File, name: String) {
                val canonical = runCatching { file.canonicalFile }.getOrNull() ?: return
                if (canonical.path == "/" || canonical.path == "/storage" ||
                    canonical.path == "/storage/emulated" || canonical.path == "/storage/self" ||
                    canonical.path.startsWith("/storage/self/") ||
                    !canonical.isDirectory || !canonical.canRead() ||
                    !isMounted(canonical, primary, volumes) || roots.any { it.path == canonical.path }
                ) {
                    return
                }
                roots += DeviceFileRoot(name = name, path = canonical.path)
            }

            if (primary != null) {
                addExternalRoot(
                    primary,
                    context.getString(R.string.ui_file_picker_root_internal),
                )
            }

            val candidates = mutableListOf<File>()
            context.getExternalFilesDirs(null).forEach { dir ->
                val path = dir?.absolutePath ?: return@forEach
                val marker = path.indexOf("/Android/")
                if (marker > 0) candidates += File(path.substring(0, marker))
            }
            runCatching { File("/storage").listFiles() }.getOrNull().orEmpty()
                .filter { it.name.lowercase() !in setOf("emulated", "self") }
                .forEach(candidates::add)

            candidates.forEach { candidate ->
                val path = runCatching { candidate.canonicalPath }.getOrNull() ?: return@forEach
                addExternalRoot(
                    candidate,
                    context.getString(R.string.ui_file_picker_root_removable, File(path).name),
                )
            }
        }

        return DeviceFileRoots(externalStorageGranted = granted, roots = roots)
    }

    private fun hasExternalStoragePermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            arrayOf(
                Manifest.permission.READ_EXTERNAL_STORAGE,
                Manifest.permission.WRITE_EXTERNAL_STORAGE,
            ).all {
                ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
            }
        } else {
            true
        }
    }

    private fun mountedVolumes(context: Context): List<StorageVolume> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return emptyList()
        return runCatching {
            context.getSystemService(StorageManager::class.java)?.storageVolumes.orEmpty()
        }.getOrDefault(emptyList())
    }

    private fun isMounted(
        file: File,
        primary: File?,
        volumes: List<StorageVolume>,
    ): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val volume = volumes.firstOrNull {
                (it.isPrimary && file == primary) ||
                    (!it.uuid.isNullOrBlank() && it.uuid.equals(file.name, ignoreCase = true))
            }
            if (volume != null) return volume.state.isMountedState()
        }
        return runCatching { Environment.getExternalStorageState(file) }
            .getOrNull()
            .isMountedState()
    }

    private fun String?.isMountedState(): Boolean =
        this == Environment.MEDIA_MOUNTED || this == Environment.MEDIA_MOUNTED_READ_ONLY

    private fun resolve(path: String?, roots: List<DeviceFileRoot>): File? {
        val raw = path?.trim().orEmpty()
        if (raw.isEmpty() || hasParentTraversal(raw)) return null
        val input = File(raw)
        if (!input.isAbsolute) return null
        val file = runCatching { input.canonicalFile }.getOrNull() ?: return null
        return file.takeIf { it.mostSpecificRoot(roots) != null }
    }

    private fun hasParentTraversal(path: String): Boolean = path.split('/', '\\').any { it == ".." }

    private fun File.mostSpecificRoot(roots: List<DeviceFileRoot>): DeviceFileRoot? = roots
        .filter { isInside(File(it.path)) }
        .maxByOrNull { it.path.length }

    private fun File.isInside(root: File): Boolean =
        path == root.path || path.startsWith(root.path + File.separator)
}
