package com.github.mytv.android.utlis

import android.os.Build
import android.util.Log
import java.io.File

/**
 * Android 17（API 37）起，Safer Dynamic Code Loading 从 DEX/JAR 扩展到原生库：
 * 经 System.load() 加载的文件必须标记只读，否则抛 UnsatisfiedLinkError。
 * targetSdk 37 起，所有按需下载或经面板侧载进来的 .so 都要先标记只读再加载。
 *
 * 只读不影响删除（unlink 只要求父目录可写），各安装流程的「先删再解压」照旧；
 * 但覆盖写会失败，所以写文件的入口必须先删再写（见 HttpServer 的上传处理）。
 */
object NativeLibReadOnly {

    private const val TAG = "NativeLibReadOnly"

    /** Safer DCL 生效的 API：Android 17。更低版本没有这个限制，不做任何改动。 */
    private const val MIN_API = 37

    /** 标记为只读。已只读、文件不存在或标记失败都只记日志，不阻断加载。 */
    fun mark(file: File) {
        if (Build.VERSION.SDK_INT < MIN_API) return
        if (!file.exists()) return
        if (!file.canWrite()) return
        if (!file.setReadOnly()) {
            Log.w(TAG, "标记只读失败: ${file.absolutePath}")
        }
    }

    /**
     * 解释器/运行时会自行 dlopen 扩展模块，那些文件不经过本进程的 System.load，
     * 只能连目录一起标记。只处理 .so，其余文件照常可写。
     */
    fun markTree(root: File) {
        if (Build.VERSION.SDK_INT < MIN_API) return
        val children = root.listFiles() ?: return
        for (child in children) {
            if (child.isDirectory) {
                markTree(child)
            } else if (child.name.endsWith(".so")) {
                mark(child)
            }
        }
    }
}
