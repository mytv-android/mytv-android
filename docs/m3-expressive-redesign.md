# Material 3 Expressive 全界面改造规范

> 最后更新：2026-04-29
> 适用范围：`tv/` 模块所有用户可见屏幕及其底层组件 (`tv/ui/material/`)。
> 主题层 (`tv/ui/theme/`) 已经启用 `MaterialExpressiveTheme + MotionScheme.expressive() + Typography`，本文档不再调整主题层，只规范"颜色角色 / 形状 / 焦点 / 布局"。

---

## 0. 设计目标

1. **颜色角色一致**：使用 `MaterialTheme.colorScheme` 的语义角色，不再出现 `Color.White`、`Color(0x...)` 等硬编码。
2. **形状有层级**：用 `MaterialShapes` 区分"导航入口 / 持续选中 / 内容卡片 / 悬浮层"，并控制同行最多两种形状家族。
3. **焦点反馈统一**：聚焦走 `primary` 实心、选中走 `primaryContainer` Pill；不混用透明度叠加表达状态。
4. **不破坏既有焦点逻辑**：legacy `screensold/` 自定义 focus 容器、`requestFocusRestorer`、`focusOnLaunched` 不动。
5. **Dashboard 顶部"收藏"改造为单卡 Hero 轮播**（精选 Featured），与设计参考截图一致。

---

## 1. 颜色角色矩阵

| 角色 | 用途 |
| --- | --- |
| `primary` / `onPrimary` | **聚焦实心**：当前焦点项的填充背景与前景。仅此一处使用。 |
| `primaryContainer` / `onPrimaryContainer` | **持续选中态**：当前播放频道、当前 EPG 日期、Settings 子项的当前值；不带焦点时仍保留视觉强调。 |
| `secondary` / `secondaryContainer` | 辅助 Chip / 次级按钮 / 分隔背板。**不再用作焦点色**。 |
| `tertiary` / `tertiaryContainer` | 装饰性徽标：Dashboard `BETA` Badge、QuickOp 顶部频道号气泡。修正当前 QuickOpScreenTop 中 `tertiary` 与 `onTertiary` 反置。 |
| `surface` / `onSurface` | 全屏内容容器。 |
| `surfaceContainerLow` | 二级区块背板（History 列表、Settings 内容区）。 |
| `surfaceContainer` | **卡片正常态背景**（默认 `Surface.color`）。 |
| `surfaceContainerHigh` | Haze 半透明面板底色 / 列表项聚焦邻居。 |
| `surfaceContainerHighest` | Sticky 顶栏、CTA 默认态、Popup。 |
| `outline` / `outlineVariant` | 描边：Hero 卡片细边、分割线。 |
| `error` / `errorContainer` | 错误态、未连接状态。 |

### 1.1 已知硬编码替换清单

| 文件 | 当前 | 改为 |
| --- | --- | --- |
| `tv/ui/screen/search/SearchScreen.kt` | `OutlinedTextFieldDefaults.colors(focusedTextColor=Color.White, …)` 全套 `Color.White` | 删除自定义颜色，使用 `OutlinedTextFieldDefaults.colors()` 默认值 |
| `tv/ui/screen/dashboard/DashboardScreen.kt::DashboardScreeIptvSource` | `shape = androidx.compose.foundation.shape.CircleShape` | `shape = MaterialShapes.Pill.toShape()` |
| `tv/ui/screensold/quickop/QuickOpScreen.kt::QuickOpScreenTop` | Haze `tertiary`，内层 `onTertiary` 作背景 | Haze `tertiaryContainer`，内层 `onTertiaryContainer` 作背景；外层 `Pill` 形状 |
| 各处 `RoundedCornerShape(任意 dp)` | — | 统一切换到 `MaterialTheme.shapes.*` 或 `MaterialShapes.*` |

---

## 2. 形状语言（MaterialShapes / MaterialTheme.shapes）

### 2.1 分级

| 层级 | 默认形状 | 聚焦 morph | 适用场景 |
| --- | --- | --- | --- |
| **导航入口（Dashboard）** | `MaterialShapes.Cookie9Sided` | `MaterialShapes.Square` | DashboardModuleItem |
| **导航入口（Settings）** | `MaterialShapes.Cookie12Sided` | `MaterialShapes.Square` | SettingsCategoryItem |
| **持续选中态** | `MaterialShapes.Pill` | 不 morph，仅切色 | 频道分组项 / EPG 日期 chip / Settings 子项当前值 / IptvSource 顶部胶囊 |
| **内容卡片** | `MaterialTheme.shapes.large` | `MaterialTheme.shapes.extraLarge` + 8dp shadow | 频道卡 / 历史卡 / 搜索结果 / Multi-View 单元格 |
| **大型容器 / 悬浮层** | `MaterialTheme.shapes.extraLargeIncreased` | — | Hero Featured 卡片、Popup、Dialog |

### 2.2 同行搭配规则

- 同一 Row / Column 内**最多两种形状家族**并存。
- 允许的搭配：`Pill + large`、`Pill + extraLarge`、`large + extraLarge`、`Cookie* + Square`（仅 morph 内部）。
- 禁止：`Cookie*` 与 `extraLarge` 同行；任何 `RoundedCornerShape(自定义 dp)` 的零散值。

### 2.3 阴影

- 卡片聚焦：`focusedShadowElevation = 8.dp`
- Multi-View 单元格聚焦：`focusedShadowElevation = 12.dp`
- 其它非聚焦元素：阴影 0。

---

## 3. 状态语义

| 状态 | 颜色 | 形状 | 阴影 | scale |
| --- | --- | --- | --- | --- |
| 普通 | `surfaceContainer` + `onSurface` | 默认 | 0 | 1.0 |
| 聚焦 | `primary` + `onPrimary` | morph 到 focused 形状 | 8 / 12dp | 1.05 |
| 持续选中 | `primaryContainer` + `onPrimaryContainer` | `Pill`（或本层级默认） | 0 | 1.0 |
| 聚焦 + 选中 | 走聚焦态 | 走聚焦态 | 走聚焦态 | 1.05 |
| 禁用 | `onSurface.copy(alpha = 0.38f)` | 默认 | 0 | 1.0 |

### 3.1 基础组件最小变更

- `tv/ui/material/Surface.kt`：默认形参修改为 `shape = MaterialTheme.shapes.large`、`focusedShape = MaterialTheme.shapes.extraLarge`；对显式传 shape 的调用零影响。
- `tv/ui/material/Card.kt`：新增 `selected: Boolean = false` 形参；`selected = true` 时走 `primaryContainer + onPrimaryContainer + Pill`。
- 不新增颜色 token / 不新增主题文件。

---

## 4. Dashboard 顶部 — Featured Hero Carousel（精选轮播）

替换当前 `DashboardFavoriteList` 内部使用的 `HorizontalCenteredHeroCarousel + ChannelsChannelImmersiveItem` 多卡布局，改造为**单卡 Hero**：

### 4.1 视觉

- 外层容器：`Surface(shape = MaterialTheme.shapes.extraLargeIncreased, color = surfaceContainer, border = BorderStroke(1.dp, outlineVariant.copy(alpha = 0.6f)))`。
- 卡片宽度填满父容器（由 `DashboardImmersiveFavoriteList` 的 `padding(start, top=30, end)` 决定）。
- **不改变图片自身比例**：右半视觉区使用 `ChannelsChannelItemImage` 自带的 `aspectRatio(16/9)`，由它决定卡片整体高度（约占父宽度 45% × 9/16）。整卡因此呈现"扁横"形态，与设计参考截图一致。
- 左半内容区（约 55% 宽，padding `start = 32.dp, end = 24.dp, top = 24.dp, bottom = 24.dp`）：
  1. **元信息行** `labelLarge` + `onSurfaceVariant`：`分组 · 频道号 · 正在播放时段`，例如 `综合 · 03 · 21:00–22:00`。无 EPG 时降级为 `分组 · 频道号`。
  2. **频道名** `headlineLargeEmphasized` + `onSurface`，加粗。
  3. **节目描述** `bodyMedium` + `onSurfaceVariant`，最多 2 行 `TextOverflow.Ellipsis`：`正在：{now.title}　接下来：{next.title}`。
  4. **CTA 按钮 "立即观看"**：`Surface(shape = MaterialShapes.Pill.toShape(), color = surfaceContainerHighest, focusedColor = primary, focusedContentColor = onPrimary, focusedShadowElevation = 8.dp)`，左 `Filled.PlayArrow` + 文本 `titleMedium`。
- 右半视觉区（约 45% 宽）：
  - 复用 `ChannelsChannelItemImage`（预览首帧 → Logo 兜底，已有逻辑）。
  - 横向渐变蒙版：`Brush.horizontalGradient(0f to surfaceContainer, 0.55f to Color.Transparent)`，确保左侧文本对比度 ≥ 4.5:1。
  - 底部叠 `Brush.verticalGradient(0f to Transparent, 1f to surfaceContainer.copy(0.4f))` 增强景深。
- 页码圆点（右下角，距底 16dp、距右 24dp）：
  - 8dp 圆点；当前页 `primary`，宽度 morph 到 20dp（M3 Expressive 活动指示器）；非当前 `onSurface.copy(alpha = 0.24f)`。
  - `count > 7` 时压缩为 7 点窗口（首末固定，中间滑动窗口）。
  - `count == 1` 时不显示。

### 4.2 交互

- 整卡只暴露 1 个 focusable = CTA，方向键左右 = 切换上一项/下一项 + `state.animateScrollToPage`。
- `handleKeyEvents(onSelect = onChannelSelected, onLongSelect = onChannelUnFavorite, onLeft = ..., onRight = ...)`。
- 自动轮播 `autoSwitchIntervalMillis = 4000L`：CTA 聚焦或正在滚动时暂停。
- 内部使用 `androidx.compose.foundation.pager.HorizontalPager` + `PageSize.Fill`，每页 = 1 个 Hero 卡片。

### 4.3 文件落点

- 重写：`tv/ui/screen/dashboard/components/DashboardFavoriteList.kt`，保留外部 API（`DashboardFavoriteList(...)` 签名），不改动 `DashboardImmersiveFavoriteList` 的调用方。
- 复用：`tv/ui/screen/channels/components/ChannelsChannelItem.kt::ChannelsChannelItemImage`、`rememberEpgProgrammeRecent`。
- 新增 string：`ui_dashboard_featured_watch_now`（zh = `立即观看` / en = `Watch now` / ar = `شاهد الآن`）。

---

## 5. 各屏幕落点清单

| 屏幕 | 改动要点 |
| --- | --- |
| **DashboardScreen** | 顶部收藏 → Hero（§4）；`DashboardScreeIptvSource` shape → `Pill`；`DashboardModuleItem` `Cookie9Sided→Square`；Badge 用 `tertiaryContainer`；History 卡 `large→extraLarge`。 |
| **SettingsCategoriesScreen** | `Cookie12Sided→Square`；保留主题项的渐变背景。 |
| **SettingsCategoryScreen / SettingsListItem** | 当前值 chip 用 `Pill + primaryContainer`。 |
| **SearchScreen** | 删除 OutlinedTextField 的所有 `Color.White`；键盘按钮 `large→extraLarge`。 |
| **EpgGuideScreen** | 顶部日期 chip `Pill`，选中 `primaryContainer`、聚焦 `primary`；侧栏分组项 `Pill`；节目格子 `large→extraLarge`，正在直播 `secondaryContainer` 边带。 |
| **MultiViewScreen** | 单元格 `large→extraLarge` + 12dp 阴影；选中边框 `BorderStroke(2.dp, primary)`。 |
| **FavoritesScreen / ChannelsScreen** | 频道卡 `large→extraLarge`；分组标签 `Pill + secondaryContainer`。 |
| **QuickOpScreen** | 顶部 `tertiary/onTertiary` 反置修正 → `tertiaryContainer/onTertiaryContainer`；外层 `Pill`；底部按钮列 `secondaryContainer` 背板。 |
| **ClassicChannelScreen** | 三栏背景 `surfaceContainer.copy(0.85f)` + Haze；当前播放频道项 `primaryContainer + Pill`；不动 offset 动画与焦点逻辑。 |
| **screensold/channel + videoplayercontroller** | `Surface` 形状统一 `large→extraLarge`，颜色按矩阵替换；不动 `handleKeyEvents` / `requestFocus`。 |
| **Loading / Crash / About / Push / Update** | 容器 `surfaceContainer + extraLargeIncreased`；主按钮 `primary`，次按钮 `secondaryContainer`。 |

---

## 6. 验证

1. **静态扫描**：`grep -E "Color\.White|Color\(0x|RoundedCornerShape\(\d+"` 应仅在第三方库文件中命中。
2. **TV 焦点冒烟**：Dashboard → ModuleList → Settings → Live → ClassicChannel → QuickOp 用方向键巡检无抖动。
3. **EPG 三态**：无收藏（不渲染 Hero）、无 EPG（元信息行降级）、有完整 EPG（显示当前+下一档）。
4. **截图回归**：`tv/screenshots/` Light / Dark 各出 5 屏对照（Dashboard、Settings、ClassicChannel、QuickOp、EPG Guide）。

---

## 7. 范围与不做项

**包含**：颜色 / 形状 / 焦点 / 布局规范，基础组件默认值微调，Dashboard Hero 改造。
**不做**：动效曲线（已用 `MotionScheme.expressive()`）、字体（已用 expressive typography）、信息架构调整、主题种子色机制、新增功能、legacy overlay 焦点逻辑重写。
