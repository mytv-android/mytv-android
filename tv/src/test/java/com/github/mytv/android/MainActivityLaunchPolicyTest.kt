package com.github.mytv.android

import android.content.Intent
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import com.github.mytv.android.ui.screen.Screens

class MainActivityLaunchPolicyTest {
    @Test
    fun launcherIntentStartsConfiguredLiveScreen() {
        assertTrue(isAppLaunchIntent(Intent.ACTION_MAIN, explicitAppLaunch = false))
        assertTrue(
            shouldStartLivePlayer(
                startupScreen = Screens.Live.name,
                isAppLaunchIntent = true,
                startupPlayerAlreadyLaunched = false,
                navTarget = null,
            ),
        )
    }

    @Test
    fun bootIntentWithoutActionStartsConfiguredLiveScreen() {
        assertTrue(isAppLaunchIntent(action = null, explicitAppLaunch = true))
        assertTrue(
            shouldStartLivePlayer(
                startupScreen = Screens.Live.name,
                isAppLaunchIntent = true,
                startupPlayerAlreadyLaunched = false,
                navTarget = null,
            ),
        )
    }

    @Test
    fun launcherReentryStartsConfiguredLiveScreen() {
        assertTrue(
            shouldStartLivePlayer(
                startupScreen = Screens.Live.name,
                isAppLaunchIntent = true,
                startupPlayerAlreadyLaunched = false,
                navTarget = null,
            ),
        )
    }

    @Test
    fun navigationCommandNeverReopensPlayer() {
        assertFalse(
            shouldStartLivePlayer(
                startupScreen = Screens.Live.name,
                isAppLaunchIntent = true,
                startupPlayerAlreadyLaunched = false,
                navTarget = MainActivity.NAV_DASHBOARD,
            ),
        )
    }

    @Test
    fun duplicateStartupIntentDoesNotLaunchASecondPlayer() {
        assertFalse(
            shouldStartLivePlayer(
                startupScreen = Screens.Live.name,
                isAppLaunchIntent = true,
                startupPlayerAlreadyLaunched = true,
                navTarget = null,
            ),
        )
    }

    @Test
    fun unrelatedExplicitIntentIsNotAnAppLaunch() {
        assertFalse(isAppLaunchIntent(action = null, explicitAppLaunch = false))
    }

    @Test
    fun dashboardStartupNeverOpensPlayer() {
        assertFalse(
            shouldStartLivePlayer(
                startupScreen = Screens.Dashboard.name,
                isAppLaunchIntent = true,
                startupPlayerAlreadyLaunched = false,
                navTarget = null,
            ),
        )
    }
}
