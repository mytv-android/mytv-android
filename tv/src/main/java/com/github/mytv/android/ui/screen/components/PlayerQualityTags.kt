package com.github.mytv.android.ui.screen.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import com.github.mytv.android.ui.material.Tag
import com.github.mytv.android.ui.material.TagColors
import com.github.mytv.android.ui.material.TagDefaults
import com.github.mytv.android.ui.material.TagSize
import com.github.mytv.android.ui.screensold.videoplayer.player.VideoPlayer
import com.github.mytv.core.designsystem.Icon.Logo
import com.github.mytv.core.designsystem.Icon.Outlined
import com.github.mytv.core.util.utils.humanizeAudioChannels

/** 画质/音轨 Tag 的内容：文字、单色图标，或 Dolby/HDR10 这类带品牌形的 Logo。 */
sealed interface PlayerQualityTag {
    data class Text(val value: String) : PlayerQualityTag
    data class Icon(val imageVector: ImageVector) : PlayerQualityTag
    data class Logo(val painter: Painter) : PlayerQualityTag
}

/**
 * 播放器元数据里的画质与音轨 Tag：分辨率、扫描方式、HDR/杜比视界、声道、杜比全景声/杜比数字。
 * 横屏频道信息面板与竖屏「正在播放」卡共用同一份判定，两处不再各写一套亮度/声道规则。
 */
@Composable
fun playerQualityTags(metadata: VideoPlayer.Metadata): List<PlayerQualityTag> {
    val tags = mutableListOf<PlayerQualityTag>()

    metadata.video?.let { video ->
        val height = video.height ?: 0
        if (height > 0) {
            tags += when (height) {
                720 -> PlayerQualityTag.Icon(Outlined.Hd)
                1080 -> PlayerQualityTag.Icon(Outlined.FullHd)
                2160 -> PlayerQualityTag.Icon(Outlined.FourK)
                4320 -> PlayerQualityTag.Icon(Outlined.EightK)
                240 -> PlayerQualityTag.Text("240P")
                360 -> PlayerQualityTag.Text("360P")
                480 -> PlayerQualityTag.Text("480P")
                1440 -> PlayerQualityTag.Text("QHD")
                else -> PlayerQualityTag.Text("${video.width}x${video.height}")
            }
            if (height < 720) {
                tags += PlayerQualityTag.Icon(Outlined.Sd)
            }
        }

        video.scanRateLabel?.let { tags += PlayerQualityTag.Text(it) }

        // Dolby Vision / HDR10+ / HDR10 优先，其次 HLG / HDR+ / HDR
        when {
            video.isDolbyVision -> tags += PlayerQualityTag.Logo(Logo.DolbyVision)
            video.isHdr10Plus -> tags += PlayerQualityTag.Logo(Logo.Hdr10Plus)
            video.isHdr10 -> tags += PlayerQualityTag.Logo(Logo.Hdr10)
            video.isHlg -> tags += PlayerQualityTag.Text("HLG")
            video.isHdrPlus -> tags += PlayerQualityTag.Icon(Outlined.HdrPlus)
            video.isHdr -> tags += PlayerQualityTag.Icon(Outlined.HdrOn)
        }
    }

    metadata.audio?.let { audio ->
        audio.channels?.takeIf { it > 0 }?.let { channels ->
            tags += PlayerQualityTag.Text(audio.channelsLabel ?: channels.humanizeAudioChannels())
        }

        // Dolby Atmos 优先，其次 Dolby Digital
        when {
            audio.isDolbyAtmos -> tags += PlayerQualityTag.Logo(Logo.DolbyAtmos)
            audio.isDolbyDigital -> tags += PlayerQualityTag.Logo(Logo.DolbyDigital)
        }
    }

    return tags
}

/** 画成一个 [Tag]；字号与配色由调用方给：横屏频道信息用大号，竖屏卡片用小号。 */
@Composable
fun PlayerQualityTagView(
    tag: PlayerQualityTag,
    modifier: Modifier = Modifier,
    size: TagSize = TagSize.Default,
    colors: TagColors = TagDefaults.colors(),
) {
    when (tag) {
        is PlayerQualityTag.Text -> Tag(tag.value, modifier, size = size, colors = colors)
        is PlayerQualityTag.Icon -> Tag(tag.imageVector, modifier, size = size, colors = colors)
        is PlayerQualityTag.Logo -> Tag(tag.painter, modifier, size = size, colors = colors)
    }
}
