package com.github.mytv.android.ui.screen

import com.github.mytv.android.ui.screen.settings.SettingsScreen

enum class Screens(
    private val args: List<String>? = null,
) {
    Agreement,
    Loading,
    Dashboard,
    EpgGuide,
    Live,
    Channels,
    Favorites,
    Search,
    Push,
    Settings(listOf(SettingsScreen.START_DESTINATION)),
    About,
    Update,
    MultiView,
    ;

    operator fun invoke(): String {
        val argList = StringBuilder()
        args?.let { nnArgs ->
            nnArgs.forEach { arg -> argList.append("/{$arg}") }
        }
        return name + argList
    }

    fun withArgs(vararg args: Any): String {
        val destination = StringBuilder()
        args.forEach { arg -> destination.append("/$arg") }
        return name + destination
    }

    companion object {
        /**
         * 设置里「启动页面」可选、且 Loading 结束后能作为着陆页导航到的页面。
         * [About]、[Push]、[Update]、[Settings] 不在其中：它们只能从主页主动进入，
         * 作为启动页导航会先 popUpTo 一个返回栈上不存在的路由，导航被忽略后停在主页。
         */
        val startupScreens = listOf(Dashboard, Live, EpgGuide, Channels, Favorites, Search, MultiView)

        /** 把持久化的启动页面值收敛到 [startupScreens]；无法识别时回退主页。 */
        fun resolveStartupScreen(value: String): Screens =
            startupScreens.firstOrNull { it.name == value } ?: Dashboard
    }
}
