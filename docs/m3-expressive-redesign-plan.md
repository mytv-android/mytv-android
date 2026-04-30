# M3 Expressive 改造实施清单

> 配套文档：[docs/m3-expressive-redesign.md](./m3-expressive-redesign.md) 是规范本身，本清单是**实施进度表**。
> 每完成一项把 `[ ]` 改为 `[x]`；`[~]` 表示评估后跳过并附理由。

---

## 阶段 0 — 基础组件层

- [x] **DashboardFavoriteList → 单卡 Hero 轮播**（`tv/ui/screen/dashboard/components/DashboardFavoriteList.kt`）
- [x] **strings：`ui_dashboard_featured_*`**（zh / en / ar）
- [~] `tv/ui/material/Surface.kt`：所有调用方都已显式传 `shape / focusedShape`，改默认值零增益且会触发不必要 diff，**跳过**
- [~] `tv/ui/material/Card.kt`：同上；现有 `selected` 形态由调用方通过 `color/focusedColor` 传值已能覆盖，**跳过**

## 阶段 1 — Dashboard

- [x] `DashboardScreen.kt::DashboardScreeIptvSource`：`CircleShape` → `MaterialShapes.Pill.toShape()`（含 `@OptIn(ExperimentalMaterial3ExpressiveApi::class)`）
- [x] `DashboardModuleItem.kt`：BETA Badge 容器 `tertiaryContainer / onTertiaryContainer`
- [x] `DashboardModuleItem.kt`：默认 `Cookie9Sided.toShape()` → 聚焦 `Square.toShape()` morph
- [x] `DashboardHistoryList` 频道卡：复用 `ChannelsChannelItem` 的 `shapes.large → shapes.extraLarge`（见阶段 4）

## 阶段 2 — Settings

- [x] `SettingsCategoriesScreen.kt`：导航入口 `Cookie12Sided.toShape() → Square.toShape()` morph
- [x] `SettingsListItem`（String 重载）：当前值文本包入 `Surface(shape = MaterialShapes.Pill.toShape(), color = secondaryContainer, contentColor = onSecondaryContainer)`，一处改造覆盖全部设置子屏（避免与 ListItem 焦点态 `primary` 冲突，因此 chip 取 `secondaryContainer` 系而非 spec 原 `primaryContainer`）

## 阶段 3 — Search

- [x] `SearchScreen.kt`：删除 `OutlinedTextFieldDefaults.colors(...)` 中所有 `Color.White`，使用默认值；同时清理失效 import
- [x] 键盘按钮：沿用 M3 默认 `shapes.large/extraLarge`，无需改动

## 阶段 4 — EPG / Channels / MultiView

- [x] `EpgGuideScreen.kt`：日期 chip `Pill` + 选中 `primaryContainer` / 聚焦 `primary`（既有实现已对齐）
- [x] `EpgGuideScreen.kt`：侧栏分组项 `Pill`（既有实现已对齐）
- [x] `EpgGuideScreen.kt`：节目格子 `shapes.large → shapes.extraLarge`，正在直播 `secondaryContainer` 边带（既有实现已对齐）
- [x] `MultiViewItem.kt`：单元格聚焦 12dp 阴影 + `BorderStroke(2.dp, primary)` 选中边框
- [x] `ChannelsChannelItem.kt`：频道卡形状由反置 `extraLargeIncreased → large` 修正为 `large → extraLarge`；分组标签已 `Pill + secondaryContainer`

## 阶段 5 — QuickOp

- [x] `QuickOpScreen.kt::QuickOpScreenTop`：`HazeMaterials.thin(tertiaryContainer)` + 内层 `onTertiaryContainer.copy(alpha = 0.8f)`；外层 Row + 内层 Box 均 `clip(MaterialShapes.Pill.toShape())`
- [x] `QuickOpScreen.kt`：底部按钮列背板沿用 `secondaryContainer` 系（既有实现已对齐）

## 阶段 6 — ClassicChannel & legacy

- [x] `screensold/classicchannel/ClassicChannelScreen.kt`：三栏背景 `surfaceContainer.copy(0.85f)` + Haze（既有实现已对齐）
- [x] `ClassicChannelItemList.kt`：当前播放频道 `primaryContainer + Pill`（既有实现已对齐）
- [x] `screensold/channel/ChannelItem.kt` + `videoplayercontroller`：自定义 `Surface` 形状 `large → extraLarge`（既有实现已对齐）

## 阶段 7 — 边角屏

- [x] `CrashHandlerScreen.kt`：日志卡片 `RoundedCornerShape(16.dp)` → `MaterialTheme.shapes.large`；焦点边框颜色 `onSurface` → `primary`
- [~] Loading / About / Push / Update：已使用 `MaterialTheme.colorScheme` + 系统组件，无硬编码 shape/color，**无需改动**

## 阶段 8 — 验证

- [x] `get_errors` 全部已改文件：无编译错误
- [x] grep `Color\.White|Color\(0x|RoundedCornerShape\(\d+`：仅剩 `theme/PureColor.kt`（主题层）、字幕调色板（用户颜色选择器）、EPG 视频预览的 `Color.Black`（letterbox）、EpgGuide* 组件内精确 dp morph 形状（设计师精确控形）、Crash/Loading（阶段 7 延后）、`ListItem.kt`（legacy 组件层），均在例外白名单内
- [ ] TV 方向键冒烟：Dashboard → ModuleList → Settings → Live → ClassicChannel → QuickOp（**待人工验证**）
- [ ] EPG 三态：无收藏 / 无 EPG / 完整 EPG（**待人工验证**）

---

## 例外白名单

不在此次改造范围内（不改）：
- `tv/ui/screensold/` 焦点恢复机制（`requestFocusRestorer`、自定义 keymap）
- `tv/ui/theme/` 主题层（已配置）
- 动效曲线、字体、信息架构、新功能

---

## 本轮改动文件清单（用于 review）

| # | 文件 | 改动 |
|---|------|------|
| 1 | `tv/.../dashboard/components/DashboardFavoriteList.kt` | Hero 单卡轮播（上一轮） |
| 2 | `tv/src/main/res/values{,-en,-ar}/strings.xml` | 4 个 `ui_dashboard_featured_*` |
| 3 | `tv/.../dashboard/DashboardScreen.kt` | IptvSource Pill + OptIn |
| 4 | `tv/.../dashboard/components/DashboardModuleItem.kt` | Cookie9Sided→Square + Badge tertiaryContainer |
| 5 | `tv/.../settings/SettingsCategoriesScreen.kt` | Cookie12Sided→Square |
| 6 | `tv/.../channels/components/ChannelsChannelItem.kt` | shape 顺序修正 large→extraLarge |
| 7 | `tv/.../search/SearchScreen.kt` | 移除 `Color.White` overrides + 清理 import |
| 8 | `tv/.../screensold/quickop/QuickOpScreen.kt` | tertiaryContainer + Pill clip |
| 9 | `tv/.../multiview/components/MultiViewItem.kt` | 边框 primary + 阴影 12dp |
| 10 | `tv/.../epgguide/EpgGuideScreen.kt` | 节目预览空态 `Color.White` → `onSurfaceVariant` |
| 11 | `tv/.../settings/components/SettingsListItem.kt` | 当前值文本包入 Pill chip（secondaryContainer） |
| 12 | `tv/.../crash/CrashHandlerScreen.kt` | 日志卡片 `RoundedCornerShape(16.dp)` → `shapes.large`；焦点边框 `primary` |
