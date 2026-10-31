package com.github.mytv.android.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.lifecycle.lifecycleScope
import com.github.mytv.android.R
import com.github.mytv.android.ui.screen.components.AppThemeWrapper
import com.github.mytv.android.ui.screen.components.portrait.PortraitChannelListItem
import com.github.mytv.android.ui.screen.components.portrait.segmentedCorners
import com.github.mytv.android.ui.screen.main.MainUiState
import com.github.mytv.android.ui.screen.main.mainVM
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelList
import com.github.mytv.core.data.entities.epg.EpgList.Companion.recentProgramme
import kotlinx.coroutines.launch

class GuideWidgetConfigureActivity : AppCompatActivity() {
    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        appWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        setResult(
            Activity.RESULT_CANCELED,
            Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId),
        )
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }

        setContent {
            MyTvTheme {
                val viewModel = mainVM
                val uiState by viewModel.uiState.collectAsState()
                AppThemeWrapper(pageBackground = true) {
                    ConfigureContent(
                        state = uiState,
                        onChannelSelected = ::selectChannel,
                    )
                }
            }
        }
    }

    @Composable
    private fun ConfigureContent(state: MainUiState, onChannelSelected: (Channel) -> Unit) {
        Column(modifier = Modifier.fillMaxSize().systemBarsPadding()) {
            Text(
                text = getString(R.string.widget_guide_configure_title),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 20.dp),
                style = MaterialTheme.typography.headlineSmall,
            )
            when (state) {
                is MainUiState.Ready -> {
                    val channels = state.filteredChannelGroupList.channelList
                    if (channels.isEmpty()) {
                        Text(
                            text = getString(R.string.ui_portrait_no_channel),
                            modifier = Modifier.padding(16.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            itemsIndexed(channels) { index, channel ->
                                PortraitChannelListItem(
                                    channelProvider = { channel },
                                    corners = segmentedCorners(index, channels.size),
                                    recentEpgProgrammeProvider = {
                                        state.epgList.recentProgramme(channel, Configs.epgSourceFollowIptv)
                                    },
                                    onClick = { onChannelSelected(channel) },
                                )
                            }
                        }
                    }
                }
                is MainUiState.Error -> Text(
                    text = state.message ?: getString(R.string.ui_portrait_no_channel),
                    modifier = Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                is MainUiState.Loading -> Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            }
        }
    }

    private fun selectChannel(channel: Channel) {
        lifecycleScope.launch {
            val manager = GlanceAppWidgetManager(applicationContext)
            val glanceId = manager.getGlanceIdBy(appWidgetId)
            HomeWidgetRepository.writeGuideChannel(applicationContext, glanceId, channel)
            HomeWidgetUpdater.refreshAsync(applicationContext)
            setResult(
                Activity.RESULT_OK,
                Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId),
            )
            finish()
        }
    }
}
