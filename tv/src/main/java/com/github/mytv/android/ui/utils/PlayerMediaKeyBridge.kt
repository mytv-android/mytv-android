package com.github.mytv.android.ui.utils

/**
 * 把播放器页面注册到 [com.github.mytv.android.PlayerActivity] 的媒体键入口。
 *
 * 播放页包含原生 SurfaceView/WebView 时，媒体键不一定能进入 Compose 的
 * onPreviewKeyEvent，因此由 Activity 先接收，再转发到当前 MainContent。
 * 所有访问都发生在播放器主线程。
 */
object PlayerMediaKeyBridge {
    private var owner: Any? = null
    private var handler: ((Int) -> Boolean)? = null

    fun attach(owner: Any, handler: (Int) -> Boolean) {
        this.owner = owner
        this.handler = handler
    }

    fun detach(owner: Any) {
        if (this.owner === owner) {
            this.owner = null
            this.handler = null
        }
    }

    fun dispatch(keyCode: Int): Boolean = handler?.invoke(keyCode) == true

    fun isAttached(): Boolean = handler != null
}
