package com.github.mytv.android.ui.utils

import android.content.Context
import android.content.Intent
import com.github.mytv.android.MainActivity
import com.github.mytv.android.PlayerActivity
import com.github.mytv.android.ui.screen.Screens
import com.github.mytv.core.data.entities.channel.ChannelFusion
import com.github.mytv.core.data.entities.channel.ChannelFusionSource
import com.github.mytv.core.data.utils.Globals

/**
 * 主进程频道页要播放器打开校准页（[PlayerActivity] 收到后交给播放页）。
 * 播放器总是为它新起或换台：从频道页进来的校准，返回、保存都回频道页（见 [FusionNavigation]）。
 */
data class FusionCalibrationRequest(
    /** 要播、要校准的融合频道：新建的草稿、换了来源待保存的；为 null 时按 [fusionId] 读已保存的 */
    val fusion: ChannelFusion?,
    val fusionId: String,
    /** true：新建（临时模式，保存 = 新增）；false：已保存的（保存 = 按 id 覆盖） */
    val isNew: Boolean,
)

/** 播放器校准页要主进程频道页接着做的事；PlayerActivity 发出 [FusionIntents.channelsIntent] 后关掉自己 */
sealed interface FusionNavigation {
    /** 频道页进「选声音」，画面预设为 [video]；[replaceId] 非空时选完替换这个融合频道的声音 */
    data class PickAudio(val video: ChannelFusionSource, val replaceId: String? = null) : FusionNavigation

    /** 频道页进「选画面」，选完替换融合频道 [replaceId] 的画面（声音不变） */
    data class PickVideo(val replaceId: String) : FusionNavigation

    /** 频道页回到「融合频道」分组，焦点落在 [fusionId]；[saved] 为 true 表示刚在校准页保存过，由频道页提示 */
    data class FusionGroup(val fusionId: String, val saved: Boolean = false) : FusionNavigation
}

/**
 * 频道融合在两个进程之间的 Intent 约定。JSON 都用 [Globals.json]，数据类见 core/data 的 ChannelFusion*。
 *
 * - 频道页 → 播放器（[PlayerActivity]，`:player`）：[calibrateNewIntent] / [calibrateSavedIntent]，
 *   播放器在 onCreate / onNewIntent 用 [parseCalibration] 取出；
 * - 播放器 → 频道页（[MainActivity]）：[channelsIntent]，导航目标是 [Screens.Channels]，
 *   频道页用 [parseNavigation] 取出（取出后移除，配置变更重建时不会再触发）。
 */
object FusionIntents {
    /** 要校准的融合频道（JSON 序列化的 [ChannelFusion]），草稿或换了来源待保存的 */
    const val EXTRA_CALIBRATION_FUSION = "fusion_calibration_fusion"

    /** 要校准的已保存融合频道 id（没带 [EXTRA_CALIBRATION_FUSION] 时按它读存储） */
    const val EXTRA_CALIBRATION_FUSION_ID = "fusion_calibration_fusion_id"

    /** Boolean：true = 新建（临时模式） */
    const val EXTRA_CALIBRATION_NEW = "fusion_calibration_new"

    /** 频道页要进的模式：[PICK_AUDIO] / [PICK_VIDEO] / [FUSION_GROUP] */
    const val EXTRA_CHANNELS_MODE = "fusion_channels_mode"
    const val PICK_AUDIO = "pick_audio"
    const val PICK_VIDEO = "pick_video"
    const val FUSION_GROUP = "fusion_group"

    /** 选声音时已定的画面一路（JSON 序列化的 [ChannelFusionSource]） */
    const val EXTRA_PICK_VIDEO_SOURCE = "fusion_pick_video_source"

    /** 换来源时被替换的融合频道 id；回「融合频道」分组时焦点落在的融合频道 id */
    const val EXTRA_FUSION_ID = "fusion_id"

    /** Boolean：回「融合频道」分组前在校准页保存过 */
    const val EXTRA_FUSION_SAVED = "fusion_saved"

    /** 新建：播放器播这个还没保存的草稿（id 已生成），打开校准页的临时模式，进页先自动对齐一次 */
    fun calibrateNewIntent(context: Context, draft: ChannelFusion): Intent =
        PlayerActivity.intent(context).apply {
            putExtra(EXTRA_CALIBRATION_FUSION, Globals.json.encodeToString(ChannelFusion.serializer(), draft))
            putExtra(EXTRA_CALIBRATION_FUSION_ID, draft.id)
            putExtra(EXTRA_CALIBRATION_NEW, true)
        }

    /**
     * 已保存的融合频道：长按「校准声音」时 [replaced] 为 null，播存储里那个；
     * 换了画面 / 声音来源后再对一次时传换好的（id 不变），保存才覆盖存储，返回则原样不动。
     */
    fun calibrateSavedIntent(context: Context, fusionId: String, replaced: ChannelFusion? = null): Intent =
        PlayerActivity.intent(context).apply {
            replaced?.let {
                putExtra(EXTRA_CALIBRATION_FUSION, Globals.json.encodeToString(ChannelFusion.serializer(), it))
            }
            putExtra(EXTRA_CALIBRATION_FUSION_ID, fusionId)
            putExtra(EXTRA_CALIBRATION_NEW, false)
        }

    /** 取出校准请求并移除这几个 extra；没有或解析失败返回 null */
    fun parseCalibration(intent: Intent?): FusionCalibrationRequest? {
        intent ?: return null
        val fusionId = intent.getStringExtra(EXTRA_CALIBRATION_FUSION_ID)?.takeIf { it.isNotBlank() }
        val json = intent.getStringExtra(EXTRA_CALIBRATION_FUSION)?.takeIf { it.isNotBlank() }
        val isNew = intent.getBooleanExtra(EXTRA_CALIBRATION_NEW, false)
        intent.removeExtra(EXTRA_CALIBRATION_FUSION_ID)
        intent.removeExtra(EXTRA_CALIBRATION_FUSION)
        intent.removeExtra(EXTRA_CALIBRATION_NEW)
        val fusion = json?.let {
            runCatching { Globals.json.decodeFromString(ChannelFusion.serializer(), it) }.getOrNull()
        }
        val id = fusion?.id ?: fusionId ?: return null
        // 新建的一定带着草稿：草稿解析失败就没有可播的
        if (isNew && fusion == null) return null
        return FusionCalibrationRequest(fusion = fusion, fusionId = id, isNew = isNew)
    }

    /** 回主进程频道页（REORDER_TO_FRONT：复用底下的 MainActivity，不再叠一个） */
    fun channelsIntent(context: Context, navigation: FusionNavigation): Intent =
        Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(MainActivity.EXTRA_NAV_TARGET, Screens.Channels.name)
            when (navigation) {
                is FusionNavigation.PickAudio -> {
                    putExtra(EXTRA_CHANNELS_MODE, PICK_AUDIO)
                    putExtra(
                        EXTRA_PICK_VIDEO_SOURCE,
                        Globals.json.encodeToString(ChannelFusionSource.serializer(), navigation.video),
                    )
                    navigation.replaceId?.let { putExtra(EXTRA_FUSION_ID, it) }
                }

                is FusionNavigation.PickVideo -> {
                    putExtra(EXTRA_CHANNELS_MODE, PICK_VIDEO)
                    putExtra(EXTRA_FUSION_ID, navigation.replaceId)
                }

                is FusionNavigation.FusionGroup -> {
                    putExtra(EXTRA_CHANNELS_MODE, FUSION_GROUP)
                    putExtra(EXTRA_FUSION_ID, navigation.fusionId)
                    putExtra(EXTRA_FUSION_SAVED, navigation.saved)
                }
            }
        }

    /** 频道页取出要进的模式并移除这几个 extra；没有或解析失败返回 null */
    fun parseNavigation(intent: Intent?): FusionNavigation? {
        intent ?: return null
        val mode = intent.getStringExtra(EXTRA_CHANNELS_MODE) ?: return null
        val fusionId = intent.getStringExtra(EXTRA_FUSION_ID)?.takeIf { it.isNotBlank() }
        val videoJson = intent.getStringExtra(EXTRA_PICK_VIDEO_SOURCE)
        val saved = intent.getBooleanExtra(EXTRA_FUSION_SAVED, false)
        intent.removeExtra(EXTRA_CHANNELS_MODE)
        intent.removeExtra(EXTRA_FUSION_ID)
        intent.removeExtra(EXTRA_PICK_VIDEO_SOURCE)
        intent.removeExtra(EXTRA_FUSION_SAVED)
        return when (mode) {
            PICK_AUDIO -> videoJson
                ?.let { runCatching { Globals.json.decodeFromString(ChannelFusionSource.serializer(), it) }.getOrNull() }
                ?.let { FusionNavigation.PickAudio(it, fusionId) }

            PICK_VIDEO -> fusionId?.let { FusionNavigation.PickVideo(it) }
            FUSION_GROUP -> fusionId?.let { FusionNavigation.FusionGroup(it, saved) }
            else -> null
        }
    }
}
