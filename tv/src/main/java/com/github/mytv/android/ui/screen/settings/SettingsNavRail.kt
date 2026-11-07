package com.github.mytv.android.ui.screen.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.ProvideScrollFadingEdgesBringIntoViewSpec
import com.github.mytv.android.ui.material.Surface
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.screen.components.LocalPageBackdrop
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.tryRequestFocus
import com.github.mytv.core.designsystem.Icon.Outlined
import com.github.mytv.core.designsystem.Icon.asImageVector
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 导航内容宽度（不含左侧安全边距）；右侧分类页从导航右缘开始，列表再留 [SettingsNavPaneGap] */
internal val SettingsNavRailWidth = 212.dp

/** 导航与右侧分类页内容之间的距离 */
internal val SettingsNavPaneGap = 24.dp

/** 焦点在导航项上停留多久才切换右侧分类页：快速上下翻过的分类不加载 */
private const val SettingsNavSwitchDelayMillis = 150L

/**
 * 电视 / 横屏设置左侧导航与右侧分类页之间的焦点协调。
 * 只在回调与副作用里读写，不参与重组。
 */
class SettingsNavRailState {
    private val itemRequesters = mutableMapOf<SettingsCategories, FocusRequester>()
    private val paneRequesters = mutableMapOf<SettingsCategories, FocusRequester>()

    /** 导航项的焦点请求器 */
    fun itemRequester(category: SettingsCategories): FocusRequester =
        itemRequesters.getOrPut(category) { FocusRequester() }

    /** 右侧分类页（整页焦点组）的焦点请求器 */
    fun paneRequester(category: SettingsCategories): FocusRequester =
        paneRequesters.getOrPut(category) { FocusRequester() }

    /** 焦点在导航里 */
    var navHasFocus = false

    /** 焦点在右侧分类页里 */
    var paneHasFocus = false

    /**
     * true：右侧分类页不接收焦点。焦点停在导航上时按停留切换分类，新页面不能把焦点抢过去；
     * 确认 / 右键进入列表、触摸右侧页面、从搜索结果打开分类时置 false。
     */
    var paneLocked = true

    /** 焦点回到导航的 [category] 项 */
    fun focusNav(category: SettingsCategories) {
        paneLocked = true
        itemRequester(category).tryRequestFocus()
    }
}

/** 右侧分类页所在的导航；竖屏（含大屏左右两栏）为 null，分类页照旧整页显示 */
val LocalSettingsNavRail = compositionLocalOf<SettingsNavRailState?> { null }

/**
 * 电视 / 横屏设置的左侧导航：浮动面板里放标题「设置」、搜索栏、11 个分类（按组留间距，不写组名）。
 * 面板按 M3E 展开式导航条：surfaceContainer 92% 容器、全圆胶囊指示器、已选项换实心图标；不加装饰形状，选中和聚焦都不变形。
 * - 焦点停留 150ms 切换右侧分类页，焦点仍留在导航；
 * - 确认 / 点按 / 右键：立即切换并进入右侧列表；
 * - 上下到头不出导航。
 */
@Composable
fun SettingsNavRail(
    state: SettingsNavRailState,
    current: SettingsCategories,
    onSelectCategory: (SettingsCategories) -> Unit,
    onOpenSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val childPadding = rememberChildPadding()
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val colorScheme = MaterialTheme.colorScheme
    val labelStyle = MaterialTheme.typography.labelLarge
    val currentState = rememberUpdatedState(current)
    val onSelectCategoryState = rememberUpdatedState(onSelectCategory)
    var focusedCategory by remember { mutableStateOf<SettingsCategories?>(null) }

    LaunchedEffect(focusedCategory) {
        val category = focusedCategory ?: return@LaunchedEffect
        delay(SettingsNavSwitchDelayMillis)
        if (state.navHasFocus && category != currentState.value) {
            state.paneLocked = true
            onSelectCategoryState.value(category)
        }
    }

    // 打开设置、从搜索 / 子页回来且焦点不该在右侧时，焦点落到当前分类
    LaunchedEffect(Unit) {
        if (state.paneLocked) {
            withFrameNanos { }
            state.itemRequester(currentState.value).tryRequestFocus()
        }
    }

    val enter: (SettingsCategories) -> Unit = { category ->
        state.paneLocked = false
        if (category != currentState.value) {
            // 新页面组合后自己把焦点接过去（见 SettingsNavPage）
            onSelectCategoryState.value(category)
        } else {
            state.paneRequester(category).tryRequestFocus()
        }
    }

    // 焦点滚动时聚焦项离面板边缘至少留 12dp（与面板内边距一致），放大后也不会被面板裁到
    ProvideScrollFadingEdgesBringIntoViewSpec(length = SettingsNavPanelPadding) {
        Column(
            modifier = modifier
                .width(childPadding.start + SettingsNavRailWidth)
                .fillMaxHeight()
                .onFocusChanged {
                    state.navHasFocus = it.hasFocus
                    if (it.hasFocus) state.paneLocked = true else focusedCategory = null
                }
                .focusProperties {
                    onExit = {
                        val direction = requestedFocusDirection
                        if (direction == FocusDirection.Up || direction == FocusDirection.Down) {
                            cancelFocusChange()
                        }
                    }
                }
                .focusGroup()
                // 浮动面板：左缘在安全区，上下各留 16dp，右缘仍在 childPadding.start + 212dp；
                // 面板本身不接收焦点，内容整列滚动
                .padding(start = childPadding.start, top = 16.dp, bottom = 16.dp)
                .clip(dynamicCinema.shapes.panel)
                .background(dynamicCinema.surfaces.content.copy(alpha = dynamicCinema.alpha.panel))
                .verticalScroll(rememberScrollState())
                .padding(SettingsNavPanelPadding),
        ) {
            Text(
                text = stringResource(R.string.ui_dashboard_module_settings),
                modifier = Modifier.padding(start = 16.dp, top = 4.dp, bottom = 8.dp),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = colorScheme.onSurface,
                maxLines = 1,
            )

            // 搜索栏：M3 搜索栏样式的胶囊（surfaceContainerHighest），确认打开搜索页
            SettingsNavItem(
                icon = Outlined.Search,
                label = stringResource(R.string.ui_settings_search_hint),
                color = colorScheme.surfaceContainerHighest,
                contentColor = colorScheme.onSurfaceVariant,
                textStyle = MaterialTheme.typography.bodyLarge,
                onFocused = { focusedCategory = null },
                onSelect = {
                    state.paneLocked = true
                    onOpenSearch()
                },
                // 右键与分类项一致：进入右侧当前分类的列表
                onRight = { enter(currentState.value) },
            )

            PortraitSettingsGroups.forEach { (_, categories) ->
                // 组间 12dp，搜索栏与第一组之间同样 12dp；组内项距 0
                Spacer(modifier = Modifier.height(12.dp))
                categories.forEach { category ->
                    val selected = category == current
                    SettingsNavItem(
                        modifier = Modifier.focusRequester(state.itemRequester(category)),
                        // 已选项换实心图标，聚焦时也保持实心
                        icon = (if (selected) category.selectedIcon else category.icon).asImageVector(),
                        label = stringResource(category.title),
                        color = if (selected) dynamicCinema.state.selected else Color.Transparent,
                        contentColor = if (selected) dynamicCinema.state.onSelected else colorScheme.onSurfaceVariant,
                        textStyle = if (selected) labelStyle.copy(fontWeight = FontWeight.SemiBold) else labelStyle,
                        onFocused = { focusedCategory = category },
                        onSelect = { enter(category) },
                        onRight = { enter(category) },
                    )
                }
            }
        }
    }
}

/** 导航面板内边距 */
private val SettingsNavPanelPadding = 12.dp

/**
 * 导航面板里的一项（搜索栏与分类项共用）：48dp 全圆胶囊、左右 16dp、24dp 图标 + 一行文字。
 * 静止态用调用方给的 [color] / [contentColor]；聚焦走焦点令牌（反色）并放大，盖过已选。
 */
@Composable
private fun SettingsNavItem(
    icon: ImageVector,
    label: String,
    color: Color,
    contentColor: Color,
    textStyle: TextStyle,
    onFocused: () -> Unit,
    onSelect: () -> Unit,
    onRight: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .onFocusChanged { if (it.isFocused) onFocused() }
            .handleKeyEvents(onSelect = onSelect, onRight = onRight),
        isFocusable = true,
        shape = dynamicCinema.shapes.pill,
        color = color,
        contentColor = contentColor,
        focusedColor = dynamicCinema.focus.container,
        focusedContentColor = dynamicCinema.focus.content,
        focusedScale = dynamicCinema.focus.scale,
    ) {
        Row(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp))
            Text(
                text = label,
                style = textStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * 分类页外壳。各形态都是同一个调用点，切换横竖屏时页面状态不丢。
 * - [navRail] 为 null（竖屏）：原样显示 [content]；
 * - 否则：[content] 让出左侧导航宽度，不再画整页背景（与外层背景在导航边界错开），
 *   整页是一个焦点组——[SettingsNavRailState.paneLocked] 时不接收焦点，左键出列表回到导航上的当前分类，上下到头不出页。
 */
@Composable
fun SettingsNavPage(
    category: SettingsCategories,
    navRail: SettingsNavRailState?,
    content: @Composable () -> Unit,
) {
    val coroutineScope = rememberCoroutineScope()
    val paneStart = rememberChildPadding().start + SettingsNavRailWidth

    CompositionLocalProvider(
        LocalSettingsNavRail provides navRail,
        LocalPageBackdrop provides (navRail == null),
    ) {
        Box(
            modifier = if (navRail == null) Modifier else Modifier
                .fillMaxSize()
                .absolutePadding(left = paneStart)
                // 触摸右侧页面即解锁，点开的行能拿到焦点
                .pointerInput(navRail) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        navRail.paneLocked = false
                    }
                }
                .onFocusChanged { navRail.paneHasFocus = it.hasFocus }
                .focusRequester(navRail.paneRequester(category))
                .focusProperties {
                    onEnter = {
                        if (navRail.paneLocked) cancelFocusChange()
                    }
                    onExit = {
                        when (requestedFocusDirection) {
                            FocusDirection.Left -> {
                                cancelFocusChange()
                                coroutineScope.launch { navRail.focusNav(category) }
                            }

                            FocusDirection.Up, FocusDirection.Down -> cancelFocusChange()

                            else -> Unit
                        }
                    }
                }
                .focusGroup(),
        ) {
            content()
        }
    }

    // 从导航确认进入、从子页返回、从搜索结果打开时，焦点进入列表（恢复到上次的行）
    LaunchedEffect(navRail) {
        if (navRail == null || navRail.paneLocked) return@LaunchedEffect
        withFrameNanos { }
        val requester = navRail.paneRequester(category)
        if (!runCatching { requester.requestFocus() }.getOrDefault(false)) {
            withFrameNanos { }
            requester.tryRequestFocus()
        }
    }
}
