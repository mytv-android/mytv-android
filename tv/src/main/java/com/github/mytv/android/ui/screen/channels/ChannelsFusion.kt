package com.github.mytv.android.ui.screen.channels

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.mytv.android.ui.utils.FusionNavigation
import com.github.mytv.android.ui.utils.withInheritedProxy
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelFusion
import com.github.mytv.core.data.entities.channel.ChannelFusionSource
import com.github.mytv.core.data.entities.channel.ChannelLine
import com.github.mytv.core.data.entities.iptvsource.IptvSource

/**
 * 频道页的频道融合状态（主进程内）：
 * - [pending]：播放器发来的导航（MainActivity 从 Intent 取出放这里，频道页取走）；
 * - [pick]：选择模式。放在页面外面：带导航目标的 Intent 会让导航重建频道页，页面里的状态会丢。
 *   离开频道页（返回、去别的页面）时由页面清掉，见 [owner]。
 */
object ChannelsFusionBridge {
    var pending: FusionNavigation? by mutableStateOf(null)
        private set

    /** 选择模式；null = 普通模式 */
    var pick: FusionPick? by mutableStateOf(null)

    /** 最近一次组合起来的频道页：旧页面晚于新页面销毁时不能清掉新页面的选择模式 */
    var owner: Any? = null

    fun request(navigation: FusionNavigation) {
        pending = navigation
    }

    fun consume(): FusionNavigation? = pending.also { pending = null }
}

enum class FusionPickStage { Video, Audio }

/** 选择模式里按返回键去哪 */
sealed interface FusionPickBack {
    /** 回「选画面」：新建流程里从选画面进来的选声音 */
    data object ToPickVideo : FusionPickBack

    /** 退出选择模式，停在进来前的分组：新建的选画面、播放器「声音」捷径进来的选声音 */
    data object Exit : FusionPickBack

    /** 回「融合频道」分组并重新打开这个融合频道的长按抽屉：从抽屉换来源进来的 */
    data class Drawer(val fusionId: String) : FusionPickBack

    /** 回「融合频道」分组、焦点落在这个融合频道：从校准页换来源进来的 */
    data class Group(val fusionId: String) : FusionPickBack
}

/**
 * 频道页的选择模式（选画面 / 选声音，含换来源）。
 * [previewSource] 为空表示预览当前订阅源；预览别的源只读它的缓存，不切换当前源。
 */
data class FusionPick(
    val stage: FusionPickStage,
    /** 选声音时已定的画面一路 */
    val video: ChannelFusionSource? = null,
    /** 换来源时被替换的融合频道；null = 新建 */
    val replaceId: String? = null,
    val back: FusionPickBack = FusionPickBack.Exit,
    val previewSource: IptvSource? = null,
    /** 预览源里选中的分组 */
    val groupIdx: Int = 0,
    /** 新建：已交给播放器校准的草稿 id，出现在融合列表里就是在播放器里保存了 */
    val draftId: String? = null,
)

/**
 * 选择模式变化的结果：新的选择模式（null = 普通模式）；回到普通模式时要停在「融合频道」分组的哪一个，
 * 要不要顺带打开它的长按抽屉。
 */
data class FusionPickResult(
    val pick: FusionPick?,
    val focusFusionId: String? = null,
    val drawerFusionId: String? = null,
)

/** 线路不能当这一路的原因 */
enum class FusionLineBlock {
    /** 网页类线路（WebView / WebView Video）拿不到可混合的流 */
    Web,

    /** 选声音时，画面那一路正在用的线路 */
    AsVideo,
}

/** 选择模式的纯逻辑：状态迁移、哪些线路 / 台不能选、选中后记下的一路 */
object FusionPickOps {
    fun startNew(): FusionPick = FusionPick(stage = FusionPickStage.Video)

    /** 长按抽屉「换画面来源」：选完替换画面，声音不变；返回回抽屉 */
    fun startReplaceVideo(fusion: ChannelFusion): FusionPick = FusionPick(
        stage = FusionPickStage.Video,
        replaceId = fusion.id,
        back = FusionPickBack.Drawer(fusion.id),
    )

    /** 长按抽屉「换声音来源」：画面就是它现在的画面；返回回抽屉 */
    fun startReplaceAudio(fusion: ChannelFusion): FusionPick = FusionPick(
        stage = FusionPickStage.Audio,
        video = fusion.video,
        replaceId = fusion.id,
        back = FusionPickBack.Drawer(fusion.id),
    )

    /** 新建流程选好了画面：进选声音，预览的源和分组不变，返回回到选画面 */
    fun pickedVideo(pick: FusionPick, video: ChannelFusionSource): FusionPick = pick.copy(
        stage = FusionPickStage.Audio,
        video = video,
        back = FusionPickBack.ToPickVideo,
        draftId = null,
    )

    /**
     * 播放器发来的导航。频道页本来就停在同一个选声音（同一个画面、同一个替换目标）时原地不动：
     * 校准页「换一个声音」、临时模式返回都会再发一次，预览的源、分组和返回去向都保留。
     */
    fun navigate(current: FusionPick?, navigation: FusionNavigation): FusionPickResult = when (navigation) {
        is FusionNavigation.PickAudio -> {
            val video = current?.video
            if (current != null && current.stage == FusionPickStage.Audio &&
                current.replaceId == navigation.replaceId && video != null && sameSide(video, navigation.video)
            ) {
                // 草稿没保存（返回、换一个声音）：下次选声音会生成新的
                FusionPickResult(current.copy(draftId = null))
            } else {
                val replaceId = navigation.replaceId
                FusionPickResult(
                    FusionPick(
                        stage = FusionPickStage.Audio,
                        video = navigation.video,
                        replaceId = replaceId,
                        back = if (replaceId != null) FusionPickBack.Group(replaceId) else FusionPickBack.Exit,
                    )
                )
            }
        }

        is FusionNavigation.PickVideo -> {
            if (current != null && current.stage == FusionPickStage.Video && current.replaceId == navigation.replaceId) {
                FusionPickResult(current)
            } else {
                FusionPickResult(
                    FusionPick(
                        stage = FusionPickStage.Video,
                        replaceId = navigation.replaceId,
                        back = FusionPickBack.Group(navigation.replaceId),
                    )
                )
            }
        }

        is FusionNavigation.FusionGroup -> FusionPickResult(null, focusFusionId = navigation.fusionId)
    }

    fun back(pick: FusionPick): FusionPickResult = when (val back = pick.back) {
        FusionPickBack.ToPickVideo -> FusionPickResult(
            pick.copy(stage = FusionPickStage.Video, video = null, back = FusionPickBack.Exit, draftId = null)
        )

        FusionPickBack.Exit -> FusionPickResult(null)
        is FusionPickBack.Drawer -> FusionPickResult(null, focusFusionId = back.fusionId, drawerFusionId = back.fusionId)
        is FusionPickBack.Group -> FusionPickResult(null, focusFusionId = back.fusionId)
    }

    /** 判断两路是不是同一个选择：同一个源（名 + 地址）、同一个台、同一条线路 */
    fun sameSide(a: ChannelFusionSource, b: ChannelFusionSource): Boolean =
        a.iptvSourceName == b.iptvSourceName && a.iptvSourceUrl == b.iptvSourceUrl &&
            a.channel.name == b.channel.name && a.lineUrl == b.lineUrl

    fun lineBlock(line: ChannelLine, pick: FusionPick): FusionLineBlock? = when {
        line.hybridType == ChannelLine.HybridType.WebView ||
            line.hybridType == ChannelLine.HybridType.WebViewVideo -> FusionLineBlock.Web

        pick.stage == FusionPickStage.Audio && line.url == pick.video?.lineUrl -> FusionLineBlock.AsVideo
        else -> null
    }

    /**
     * 整个台都不能选的原因：没有一条线路能选时才置灰。
     * 正在当画面的台还有别的线路就不置灰（确认后在线路面板里选另一条）；全是网页线路时写网页。
     */
    fun channelBlock(channel: Channel, pick: FusionPick): FusionLineBlock? {
        val blocks = channel.lineList.map { lineBlock(it, pick) }
        if (blocks.isEmpty() || blocks.any { it == null }) return null
        return if (blocks.all { it == FusionLineBlock.Web }) FusionLineBlock.Web else FusionLineBlock.AsVideo
    }

    /** 选声音时这个台含画面在用的那条线路 */
    fun containsVideoLine(channel: Channel, pick: FusionPick): Boolean {
        val videoUrl = pick.video?.lineUrl ?: return false
        return pick.stage == FusionPickStage.Audio && channel.lineList.any { it.url == videoUrl }
    }

    /**
     * 选中的一路：记下被预览的那个源（名 + 地址），钉住选中的线路。
     * 不是当前源时把那个源的代理写进线路（播放端只会回落到当前源的代理）。
     */
    fun sideOf(
        source: IptvSource,
        isCurrentSource: Boolean,
        groupName: String,
        channel: Channel,
        line: ChannelLine,
    ): ChannelFusionSource = ChannelFusionSource(
        iptvSourceName = source.name,
        iptvSourceUrl = source.url,
        groupName = groupName,
        channel = if (isCurrentSource) channel else channel.withInheritedProxy(source.httpProxy),
        lineUrl = line.url,
    )

    /** 换来源：换画面声音不变；换声音偏移归零。两种都要重新对齐，自动对齐标记清掉 */
    fun replaced(stored: ChannelFusion, stage: FusionPickStage, side: ChannelFusionSource): ChannelFusion =
        when (stage) {
            FusionPickStage.Video -> stored.copy(video = side, autoAligned = false)
            FusionPickStage.Audio -> stored.copy(audio = side, audioOffsetMs = 0, autoAligned = false)
        }
}
