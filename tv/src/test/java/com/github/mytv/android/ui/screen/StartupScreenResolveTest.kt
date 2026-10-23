package com.github.mytv.android.ui.screen

import org.junit.Assert.assertEquals
import org.junit.Test

class StartupScreenResolveTest {
    @Test
    fun selectableStartupScreensStaySelectable() {
        Screens.startupScreens.forEach { screen ->
            assertEquals(screen, Screens.resolveStartupScreen(screen.name))
        }
    }

    @Test
    fun screensOutsideTheStartupChoicesFallBackToDashboard() {
        // 关于/推送只能从主页主动进入，不是启动页选项；当作启动页导航会先 popUpTo
        // 一个返回栈上不存在的路由，导航被忽略后停在主页。
        listOf(Screens.About, Screens.Push, Screens.Update, Screens.Settings).forEach { screen ->
            assertEquals(Screens.Dashboard, Screens.resolveStartupScreen(screen.name))
        }
    }

    @Test
    fun unknownPersistedValueFallsBackToDashboard() {
        assertEquals(Screens.Dashboard, Screens.resolveStartupScreen(""))
        assertEquals(Screens.Dashboard, Screens.resolveStartupScreen("not-a-screen"))
    }
}
