package com.github.mytv.android.ui.screensold.videoplayer.fusion

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 融合频道播放中界面要看的状态。同一时间只有播放页一个融合频道在播，放在全局，
 * 免得给信息条（PlayerTags 的四个调用方）一路加参数。
 */
object FusionPlaybackStatus {
    /** 声音一路全部播不出、改用画面源原声的融合频道 id；信息条的「融合」标签换成「原声」 */
    var originalAudioFusionId by mutableStateOf<String?>(null)
        internal set
}
