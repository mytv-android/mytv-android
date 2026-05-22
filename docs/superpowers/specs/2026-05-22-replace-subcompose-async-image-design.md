# 用 AsyncImage 替换 SubcomposeAsyncImage

日期：2026-05-22
状态：草案

## 背景

`SubcomposeAsyncImage` 通过子组合（subcomposition）支持 `loading`/`success`/`error` slot API，但子组合在性能敏感场景（列表、频繁重组）下开销较高。本项目其他列表项相关组件（`ChannelItemLogo.kt`、`ChannelsChannelItem.kt`）已迁移到 `AsyncImage` + `onState` 模式。

代码库扫描结果：当前实际调用 `SubcomposeAsyncImage` 的位置只剩 1 处。

## 目标

在不改变功能与视觉效果的前提下，将剩余的 `SubcomposeAsyncImage` 调用替换为 `AsyncImage`。

## 范围

### 需修改文件

- `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/components/AppScreen.kt`
  - 第 53 行：import 由 `coil3.compose.SubcomposeAsyncImage` 改为 `coil3.compose.AsyncImage`
  - 第 289 行：`SubcomposeAsyncImage(...)` 改为 `AsyncImage(...)`

### 不在范围内

- `.claude/skills/ui/coil-compose/SKILL.md` 与 `.github/skills/ui/coil-compose/SKILL.md`：Coil API 文档，不是项目使用代码。
- `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/channel/components/ChannelItemLogo.kt`：已是 `AsyncImage` 实现，文件中只在注释里提到历史的 `SubcomposeAsyncImage`。
- `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/channels/components/ChannelsChannelItem.kt`：同上。

## 设计

### 当前代码（AppScreen.kt:282-318）

```kotlin
@Composable
private fun AppThemeWrapperImage(
    model: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
) {
    if (model.startsWith("http") || model.startsWith("file")) {
        SubcomposeAsyncImage(
            model = ImageRequest.Builder(LocalContext.current)
                .data(model)
                .crossfade(true)
                .diskCachePolicy(CachePolicy.ENABLED)
                .memoryCachePolicy(CachePolicy.ENABLED)
                .build(),
            modifier = modifier,
            contentScale = contentScale,
            contentDescription = null,
        )
    } else {
        // base64 分支不变
    }
}
```

### 变更后代码

```kotlin
@Composable
private fun AppThemeWrapperImage(
    model: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
) {
    if (model.startsWith("http") || model.startsWith("file")) {
        AsyncImage(
            model = ImageRequest.Builder(LocalContext.current)
                .data(model)
                .crossfade(true)
                .diskCachePolicy(CachePolicy.ENABLED)
                .memoryCachePolicy(CachePolicy.ENABLED)
                .build(),
            modifier = modifier,
            contentScale = contentScale,
            contentDescription = null,
        )
    } else {
        // base64 分支不变
    }
}
```

### 等价性论证

- 当前调用未传 `loading`/`success`/`error`/`content` 任何 slot；`SubcomposeAsyncImage` 的子组合特性未被使用。
- `AsyncImage` 与 `SubcomposeAsyncImage` 的 `model`、`modifier`、`contentScale`、`contentDescription` 参数语义完全一致。
- 图像加载行为（crossfade、磁盘/内存缓存）由 `ImageRequest` 决定，与外层 Composable 无关。
- 视觉效果：两者默认成功时绘制图像、未成功时绘制空白，等价。
- 性能：`AsyncImage` 没有子组合开销，性能不劣于（实际优于）`SubcomposeAsyncImage`。

## 验证

按 CLAUDE.md §10 静态检查：

1. 重读 `AppScreen.kt`，确认：
   - import 已替换为 `coil3.compose.AsyncImage`
   - 第 289 行调用为 `AsyncImage(...)`
   - 无遗留 `SubcomposeAsyncImage` 引用
2. 全仓 grep `SubcomposeAsyncImage`，确认结果仅剩文档与历史注释。

## 风险

无。调用未使用 slot API，替换为纯函数等价。
