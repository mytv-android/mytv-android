package com.github.mytv.android.utlis

import com.github.mytv.core.data.utils.Globals
import java.io.File

/**
 * 网页面板文件接口的路径沙箱
 *
 * 路径一律先解析为 canonical 形式，且必须位于 [Globals.fileDir] 或 [Globals.cacheDir] 之内，
 * 显式拒绝 `..` 穿越；沙箱之外的路径一律视为非法（返回 null）。
 */
object FileSandbox {
    /** 沙箱根目录：文件目录与缓存目录 */
    private val roots: List<File>
        get() = listOf(Globals.fileDir.canonicalFile, Globals.cacheDir.canonicalFile)

    /** 空路径（或未传 path）时的默认根目录 */
    private val defaultRoot: File
        get() = Globals.fileDir.canonicalFile

    /**
     * 解析路径，非法路径返回 null
     *
     * @param path 绝对路径，为空时落到 [defaultRoot]
     */
    fun resolve(path: String?): File? {
        val raw = path?.trim().orEmpty()
        if (raw.isEmpty()) return defaultRoot

        // 显式拒绝 .. 穿越
        if (raw.split('/', '\\').any { it == ".." }) return null

        val file = runCatching { File(raw).canonicalFile }.getOrNull() ?: return null
        return file.takeIf { it.isInsideSandbox() }
    }

    private fun File.isInsideSandbox(): Boolean = roots.any { root ->
        path == root.path || path.startsWith(root.path + File.separator)
    }

    /** 是否为沙箱根本身（不可重命名 / 删除 / 作为上传目标） */
    fun isRoot(file: File): Boolean = roots.any { file.path == it.path }

    /** 父目录路径，当前已在沙箱根目录（或其下一级）时返回 null */
    fun parentOf(file: File): String? {
        if (isRoot(file)) return null
        val parent = file.parentFile ?: return null
        return parent.path.takeUnless { isRoot(parent) }
    }
}
