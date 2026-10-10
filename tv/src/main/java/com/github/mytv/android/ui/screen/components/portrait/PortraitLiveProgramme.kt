package com.github.mytv.android.ui.screen.components.portrait

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.delay
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.data.entities.epg.EpgList.Companion.recentProgramme
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.android.ui.utils.Configs

/**
 * 频道当前的直播节目，可观察（英雄卡用）。
 * MainContentState.currentEpgProgramme 是带缓存的普通 getter：节目单比卡片晚加载时缓存下的是 null，
 * 而没有节目时卡片不再读任何会变的状态，于是再也不会刷新，一直显示「暂无节目信息」。
 * 这里取不到就每 2 秒重查一次；取到后在节目结束时重查（最多隔 30 秒），换台后立即重查。
 */
@Composable
fun rememberLiveProgramme(channel: Channel, epgListProvider: () -> EpgList): EpgProgramme? {
    val currentEpgListProvider by rememberUpdatedState(epgListProvider)
    val followIptv = Configs.epgSourceFollowIptv
    val programme by produceState<EpgProgramme?>(initialValue = null, channel, followIptv) {
        while (true) {
            val now = System.currentTimeMillis()
            val found = currentEpgListProvider().recentProgramme(channel, followIptv)?.now
            value = found
            delay(if (found == null) 2_000L else (found.endAt - now).coerceIn(1_000L, 30_000L))
        }
    }
    return programme
}
