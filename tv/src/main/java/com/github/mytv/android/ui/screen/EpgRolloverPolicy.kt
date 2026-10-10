package com.github.mytv.android.ui.screen

internal fun shouldRefreshEpgForRollover(
    epgEnabled: Boolean,
    uiReady: Boolean,
    refreshInProgress: Boolean,
    lastCompletedDate: String?,
    currentDate: String,
    refreshThresholdHour: Int,
    currentHour: Int,
): Boolean = epgEnabled &&
    uiReady &&
    !refreshInProgress &&
    refreshThresholdHour >= 0 &&
    currentHour >= refreshThresholdHour &&
    lastCompletedDate != currentDate
