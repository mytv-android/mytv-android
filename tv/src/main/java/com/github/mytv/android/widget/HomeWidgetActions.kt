package com.github.mytv.android.widget

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import com.github.mytv.android.EpgGuideActivity
import com.github.mytv.android.MainActivity
import com.github.mytv.android.ui.screen.Screens
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.epg.EpgProgrammeReserve
import com.github.mytv.core.data.entities.epg.EpgProgrammeReserveList

internal object HomeWidgetIntents {
    private fun mainActivity(context: Context) = Intent(context, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

    fun continueWatching(context: Context): Intent {
        val channel = Configs.iptvChannelLastPlay
        if (channel.name.isBlank()) return openScreen(context, Screens.Channels)
        val data = Uri.Builder()
            .scheme("mytv")
            .authority("android.watchnext")
            .appendQueryParameter("watchnext_id", channel.hash.toString())
            .build()
        return mainActivity(context).setData(data)
    }

    fun playChannel(context: Context, channel: Channel): Intent {
        val data = Uri.Builder()
            .scheme("mytv")
            .authority("android.widget")
            .appendQueryParameter("channel_hash", channel.hash.toString())
            .build()
        return mainActivity(context).setData(data)
    }

    fun openApp(context: Context): Intent = mainActivity(context)
        .putExtra(MainActivity.EXTRA_NAV_TARGET, MainActivity.NAV_DASHBOARD)

    fun openScreen(context: Context, screen: Screens): Intent = mainActivity(context)
        .putExtra(MainActivity.EXTRA_NAV_TARGET, screen.name)

    fun openSettings(context: Context): Intent = mainActivity(context)
        .putExtra(MainActivity.EXTRA_NAV_TARGET, MainActivity.NAV_SETTINGS)

    fun openGuide(context: Context, channel: Channel? = null): Intent =
        EpgGuideActivity.intent(context, initialChannelHash = channel?.hash)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
}

internal object ReserveParameters {
    val channel = ActionParameters.Key<String>("reserve_channel")
    val title = ActionParameters.Key<String>("reserve_title")
    val startAt = ActionParameters.Key<Long>("reserve_start")
    val endAt = ActionParameters.Key<Long>("reserve_end")
}

class ToggleProgrammeReserveAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val channel = parameters[ReserveParameters.channel] ?: return
        val title = parameters[ReserveParameters.title] ?: return
        val startAt = parameters[ReserveParameters.startAt] ?: return
        val endAt = parameters[ReserveParameters.endAt] ?: return
        val current = Configs.epgChannelReserveList
        val existing = current.firstOrNull {
            it.channel == channel && it.programme == title &&
                it.startAt == startAt && it.endAt == endAt
        }
        Configs.epgChannelReserveList = if (existing != null) {
            EpgProgrammeReserveList(current - existing)
        } else {
            EpgProgrammeReserveList(
                current + EpgProgrammeReserve(channel, title, startAt, endAt)
            )
        }
        GuideWidget().update(context, glanceId)
    }
}
