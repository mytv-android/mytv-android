@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.github.mytv.android.ui.screen.epgguide

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Locale
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.data.entities.epg.EpgList.Companion.match
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.SimplePopup
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.screen.components.portrait.Corners
import com.github.mytv.android.ui.screen.components.portrait.PortraitChannelLogo
import com.github.mytv.android.ui.screen.components.portrait.PortraitChipRow
import com.github.mytv.android.ui.screen.components.portrait.PortraitPressable
import com.github.mytv.android.ui.screen.components.portrait.PortraitProgrammeList
import com.github.mytv.android.ui.screen.components.portrait.emphasized
import com.github.mytv.android.ui.screen.epgguide.components.EpgGuideProgramDetail
import com.github.mytv.android.ui.utils.Configs

/**
 * 竖屏节目指南：筛选条（分组）+ 左侧频道竖条（导航栏指示器形态）+ 右侧日期筛选条与节目分段列表。
 * 点节目弹出现有的 EpgGuideProgramDetail，回看/直播/预约的判断与按钮都在详情里，与横屏一致。
 */
@Composable
fun EpgGuidePortraitScreen(
    channelGroupListProvider: () -> ChannelGroupList,
    epgListProvider: () -> EpgList,
    initialChannelHash: Int?,
    initialPlaybackStartAt: Long?,
    onChannelSelected: (Channel) -> Unit,
    onPlaybackSelected: (Channel, EpgProgramme) -> Unit,
    onReserveSelected: (Channel, EpgProgramme) -> Unit,
    isReservedProvider: (Channel, EpgProgramme) -> Boolean,
    onBackPressed: () -> Unit,
) {
    val groupList = channelGroupListProvider()
    val dateFormat = remember { SimpleDateFormat("E MM-dd", Locale.getDefault()) }

    var groupIndex by remember(groupList) {
        val index = groupList.indexOfFirst { group -> group.channelList.any { it.hash == initialChannelHash } }
        mutableIntStateOf(index.coerceAtLeast(0))
    }
    val channels = groupList.getOrNull(groupIndex)?.channelList.orEmpty()
    var selectedChannel by remember(channels) {
        mutableStateOf(channels.firstOrNull { it.hash == initialChannelHash } ?: channels.firstOrNull())
    }

    val channel = selectedChannel
    val programmes = channel?.let { epgListProvider().match(it, Configs.epgSourceFollowIptv)?.programmeList }.orEmpty()
    val dayGroup = remember(programmes) { programmes.groupBy { dateFormat.format(it.startAt) } }
    val days = dayGroup.keys.toList()
    var currentDay by remember(channel) {
        mutableStateOf(dateFormat.format(initialPlaybackStartAt ?: System.currentTimeMillis()))
    }
    val effectiveDay = if (currentDay in dayGroup) currentDay else days.firstOrNull()
    val dayProgrammes = effectiveDay?.let { dayGroup[it] }.orEmpty()
    val supportPlayback = channel?.lineList?.any { it.playbackType != null } == true

    var detail by remember { mutableStateOf<Pair<Channel, EpgProgramme>?>(null) }

    AppScreen(
        header = { Text(stringResource(R.string.ui_dashboard_module_epg_guide)) },
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        Column(Modifier.fillMaxSize()) {
            PortraitChipRow(
                modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
                labels = groupList.map { it.name },
                selectedIndex = groupIndex,
                onSelect = { groupIndex = it },
            )

            Row(Modifier.weight(1f)) {
                // 竖条左边留 12dp：加上指示胶囊在 80dp 竖条里的 4dp 余量，胶囊与屏幕边缘距离 16dp，与页面其余内容对齐
                LazyColumn(
                    modifier = Modifier
                        .padding(start = 12.dp)
                        .width(80.dp)
                        .fillMaxHeight(),
                    contentPadding = PaddingValues(bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(channels) { item ->
                        ChannelRailItem(
                            channel = item,
                            selected = item.hash == channel?.hash,
                            onClick = { selectedChannel = item },
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                ) {
                    if (days.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(end = 16.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(R.string.ui_portrait_epg_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        return@Column
                    }
                    PortraitChipRow(
                        modifier = Modifier.padding(bottom = 12.dp),
                        labels = days,
                        selectedIndex = days.indexOf(effectiveDay),
                        onSelect = { currentDay = days[it] },
                    )
                    PortraitProgrammeList(
                        modifier = Modifier.weight(1f),
                        programmes = dayProgrammes,
                        supportPlayback = supportPlayback,
                        isReserved = { programme -> channel != null && isReservedProvider(channel, programme) },
                        isWatching = { programme ->
                            if (initialPlaybackStartAt != null && channel?.hash == initialChannelHash) {
                                programme.startAt == initialPlaybackStartAt
                            } else {
                                val now = System.currentTimeMillis()
                                now >= programme.startAt && now < programme.endAt
                            }
                        },
                        onClick = { programme, _ -> if (channel != null) detail = channel to programme },
                    )
                }
            }
        }
    }

    detail?.let { (detailChannel, detailProgramme) ->
        SimplePopup(
            visibleProvider = { detail != null },
            onDismissRequest = { detail = null },
            backgroundAlpha = 0.5f,
        ) {
            EpgGuideProgramDetail(
                modifier = Modifier.align(Alignment.Center),
                channel = detailChannel,
                program = detailProgramme,
                isReserved = isReservedProvider(detailChannel, detailProgramme),
                onPlayback = onPlaybackSelected,
                onReserve = onReserveSelected,
                onWatchLive = { onChannelSelected(it) },
                onDismissRequest = { detail = null },
            )
        }
    }
}

/**
 * 频道竖条的一项：借用导航栏的指示器形态，选中时 secondaryContainer 胶囊（72×44dp）包住台标位。
 * 台标位是 60dp 宽的 16:9 深色小屏，真实台标优先（见 PortraitChannelLogo）。
 */
@Composable
private fun ChannelRailItem(channel: Channel, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    PortraitPressable(
        modifier = Modifier.fillMaxWidth(),
        corners = Corners.all(16.dp),
        pressedCorners = Corners.all(8.dp),
        color = Color.Transparent,
        contentColor = if (selected) colors.onSurface else colors.onSurfaceVariant,
        onClick = onClick,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(width = 72.dp, height = 44.dp)
                    .clip(CircleShape)
                    .background(if (selected) colors.secondaryContainer else Color.Transparent),
                contentAlignment = Alignment.Center,
            ) {
                PortraitChannelLogo(
                    channelProvider = { channel },
                    modifier = Modifier.width(60.dp),
                    numberStyle = MaterialTheme.typography.labelMedium,
                )
            }
            Text(
                text = channel.name,
                style = if (selected) MaterialTheme.typography.labelMedium.emphasized()
                else MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}
