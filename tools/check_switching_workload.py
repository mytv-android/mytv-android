"""No-build checks for switching workload invariants and metadata semantics.

Run: python -I tools/check_switching_workload.py
These are source guards plus an executable algorithm model, NOT Kotlin or
Compose runtime tests. Actual Kotlin/Compose tests are checked in separately.
No wall-clock timing is used to claim performance gains.
"""
from collections import Counter
from dataclasses import dataclass, replace
from itertools import product
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
UI = ROOT / 'tv/src/main/java/com/github/mytv/android/ui'
DATA = ROOT / 'core/data/src/main/java/com/github/mytv/core/data/entities/channel'


@dataclass(frozen=True)
class Channel:
    identity_hash: int
    index: int = -1
    channel_number: int | None = None

    def __hash__(self):
        return self.identity_hash

    def __eq__(self, other):
        return isinstance(other, Channel) and self.identity_hash == other.identity_hash


def baseline_metadata(groups):
    work = Counter()
    output = []
    for group in groups:
        flattened = [channel for part in groups for channel in part]
        work['flatten_visits'] += len(flattened)
        work['index_maps'] += 1
        positions = {}
        for index, channel in enumerate(flattened):
            positions[channel] = index
            work['index_assignments'] += 1
        output.append([replace(channel, index=positions[channel]) for channel in group])
    return output, work


def optimized_metadata(groups):
    work = Counter(index_maps=1)
    positions = {}
    index = 0
    for group in groups:
        for channel in group:
            positions[channel] = index
            index += 1
            work['index_assignments'] += 1
    return [[replace(channel, index=positions[channel]) for channel in group] for group in groups], work


def observable(groups):
    return [[(c.identity_hash, c.index, c.channel_number) for c in group] for group in groups]


class SwitchingWorkloadChecks(unittest.TestCase):
    def test_actual_metadata_source_builds_one_index_before_group_copy(self):
        source = (DATA / 'ChannelGroupList.kt').read_text(encoding='utf-8')
        body = source.split('fun withMetadata()', 1)[1]
        index, copy = body.split('return ChannelGroupList', 1)
        self.assertEqual(index.count('HashMap<Channel, Int>()'), 1)
        self.assertIn('channelIndexMap[channel] = index++', index)
        self.assertNotIn('associate', copy)
        self.assertNotIn('channelList.withIndex()', body)
        self.assertIn('channel.copy(index = channelIndexMap[channel] ?: -1)', copy)

    def test_metadata_preserves_duplicate_and_empty_group_semantics(self):
        cases = 0
        for size in range(6):
            for identities in product(range(3), repeat=size):
                channels = [Channel(value, index, 20 + index if index % 2 else None)
                            for index, value in enumerate(identities)]
                for split in range(size + 1):
                    groups = [channels[:split], [], channels[split:]]
                    before, _ = baseline_metadata(groups)
                    after, _ = optimized_metadata(groups)
                    self.assertEqual(observable(before), observable(after))
                    cases += 1
        self.assertEqual(cases, 2005)
        self.assertEqual(optimized_metadata([])[0], [])

    def test_index_work_is_linear_in_total_channels(self):
        for group_count, count in ((15, 300), (50, 5000), (100, 10000)):
            groups = [[Channel(group * (count // group_count) + item)
                       for item in range(count // group_count)] for group in range(group_count)]
            before, old = baseline_metadata(groups)
            after, new = optimized_metadata(groups)
            self.assertEqual(observable(before), observable(after))
            self.assertEqual(old['index_assignments'], group_count * count)
            self.assertEqual(new['index_assignments'], count)
            self.assertEqual(new['index_maps'], 1)
            self.assertEqual(new['flatten_visits'], 0)

    def test_live_focus_is_not_a_scroll_state_lifecycle_key(self):
        source = (UI / 'screensold/classicchannel/components/ClassicChannelItemList.kt').read_text(encoding='utf-8')
        helper = source.split('internal fun rememberClassicChannelListState(', 1)[1]
        helper = helper.split('@OptIn', 1)[0]
        self.assertIn('remember(source, group, channels)', helper)
        self.assertIn('LazyListState(', helper)
        self.assertNotIn('key(source, group, channels)', helper)
        self.assertNotIn('remember(source, group, channels, initialChannelIndex)', helper)
        self.assertNotIn('remember(channelGroup, resolvedInitialChannel)', source)
        self.assertIn('val firstIndexByName = remember(channelList)', source)
        self.assertNotIn('channelList.indexOfFirst', source)

    def test_focus_anchor_is_bring_into_view_not_delayed_reposition(self):
        source = (UI / 'screensold/classicchannel/components/ClassicChannelItemList.kt').read_text(encoding='utf-8')
        helper = source.split('internal fun rememberClassicChannelListState(', 1)[1].split('private val ', 1)[0]
        self.assertEqual(helper.count('LazyListState('), 1)
        self.assertIn('max(0, initialChannelIndex - ClassicChannelAnchorRows)', helper)
        # 防抖回传后不再补位跳行：没有 SideEffect / requestScrollToItem / 焦点模式判定。
        for removed in ('SideEffect', 'requestScrollToItem', 'restoreFocusPosition', 'lastPositionedIndex'):
            self.assertNotIn(removed, source)
        self.assertNotIn('channelListHasFocus', source)
        self.assertNotIn('LocalInputModeManager', source)
        self.assertIn('private const val ClassicChannelAnchorRows = 2', source)
        spec = source.split('private class ClassicChannelAnchorBringIntoViewSpec(', 1)[1]
        self.assertIn('topPaddingPx + ClassicChannelAnchorRows * (size + spacingPx)', spec)
        self.assertIn('.roundToPx().toFloat()', source)
        column = source.split('    LazyColumn(', 1)[1].split(') { _ ->', 1)[0]
        self.assertIn('bringIntoViewSpec = anchorBringIntoViewSpec', column)
        self.assertIn('vertical = ClassicChannelListVerticalPadding', column)
        self.assertIn('Arrangement.spacedBy(ClassicChannelListSpacing)', column)
        lazy = (UI / 'material/LazyColumn.kt').read_text(encoding='utf-8')
        self.assertIn('bringIntoViewSpec: BringIntoViewSpec? = null', lazy)
        self.assertIn('ProvideTvBringIntoViewSpec(bringIntoViewSpec)', lazy)
        tv = (UI / 'material/TvLazy.kt').read_text(encoding='utf-8')
        self.assertIn('LocalBringIntoViewSpec provides (spec ?: bringIntoViewSpec)', tv)

    def test_key_press_does_not_recompose_list_container(self):
        source = (UI / 'screensold/classicchannel/components/ClassicChannelItemList.kt').read_text(encoding='utf-8')
        column = source.split('    LazyColumn(', 1)[1].split(') { _ ->', 1)[0]
        # saveFocusRestorer 在组合期求值，里面不能读每次按键都写的实时焦点 State。
        restorer = column.split('Modifier.saveFocusRestorer {', 1)[1].split('}', 1)[0]
        self.assertNotIn('focusedChannelIndex', restorer)
        self.assertIn('getOrElse(resolvedInitialChannelIndex)', restorer)
        # 列表 DSL 不捕获防抖回传的索引值，回传时只有 initialFocused 翻转的行重组。
        dsl = source.split(') { _ ->', 1)[1].split('ClassicChannelItem(', 1)[0]
        self.assertNotIn('resolvedInitialChannelIndex', dsl)
        self.assertIn('derivedStateOf { index == initialChannelIndexState.value }', dsl)
        self.assertIn('val initialChannelIndexState = rememberUpdatedState(resolvedInitialChannelIndex)', source)

    def test_real_channel_focus_handoff_has_component_regression_coverage(self):
        test = (ROOT / 'tv/src/androidTest/java/com/github/mytv/android/ui/screensold/classicchannel/components/ClassicSwitchingStateTest.kt').read_text(encoding='utf-8')
        body = test.split('fun channelComponentRetainsC15AcrossGroupFocusAndParentUpdates()', 1)[1].split('    @Test', 1)[0]
        self.assertIn('ClassicChannelItemList(', body)
        self.assertIn('if (it.isFocused) parentChannel = channels[0]', body)
        self.assertIn('onChannelFocused = { parentChannel = it }', body)
        self.assertIn('initialChannelProvider = { parentChannel }', body)
        self.assertIn('focusManager.moveFocus(FocusDirection.Left)', body)
        self.assertIn('focusManager.moveFocus(FocusDirection.Right)', body)
        self.assertIn('parentChannel = channels[4]', body)
        self.assertIn('compose.onNode(c15Focused).assertIsFocused()', body)
        self.assertIn('boundsInRoot.top', body)

    def test_debounce_instance_and_observer_survive_recomposition(self):
        source = (UI / 'material/DebounceState.kt').read_text(encoding='utf-8')
        self.assertIn('rememberUpdatedState(func)', source)
        self.assertIn('remember(wait) { DebounceState(wait) { currentFunc() } }', source)
        self.assertIn('LaunchedEffect(state)', source)
        self.assertIn('channel.receiveAsFlow()', source)
        self.assertNotIn('consumeAsFlow', source)
        self.assertRegex(source, r'LaunchedEffect\(state\)\s*\{[\s\S]*?state.send\(\)[\s\S]*?state.observe\(\)')
        self.assertEqual(source.count('state.send()'), 1)

    def test_dense_row_has_no_derived_state_wrappers(self):
        source = (UI / 'material/ListItem.kt').read_text(encoding='utf-8')
        dense = source.split('fun DenseListItem(', 1)[1]
        self.assertNotIn('derivedStateOf', dense)
        self.assertIn('!enabled -> Color.Transparent', dense)
        self.assertIn('!enabled -> contentColor.copy(alpha = 0.8f)', dense)
        self.assertLess(dense.index('isFocused -> focusedContainerColor'), dense.index('selected -> selectedContainerColor'))
        self.assertIn('.defaultMinSize(minHeight = 48.dp)', dense)
        self.assertIn('.padding(horizontal = 12.dp, vertical = 4.dp)', dense)

    def test_multiview_restarts_timeout_on_channel_and_line_changes(self):
        source = (UI / 'screen/multiview/components/MultiViewItem.kt').read_text(encoding='utf-8')
        effect = source.split('LaunchedEffect(channel, currentLineIdx) {', 1)[1].split('LaunchedEffect(isFocused)', 1)[0]
        self.assertIn('channelInfoVisible = true', effect)
        self.assertIn('channelInfoHide.send()', effect)
        self.assertLess(effect.index('channelInfoHide.send()'), effect.index('player.prepare(line)'))
        self.assertIn('player.onReady { channelInfoHide.send() }', source)

    def test_explicit_focus_request_does_not_replace_the_list(self):
        source = (UI / 'screensold/classicchannel/components/ClassicChannelItemList.kt').read_text(encoding='utf-8')
        self.assertIn('if (shouldRequestInitialFocus && resolvedInitialChannelIndex in channelList.indices)', source)
        self.assertIn('listState.layoutInfo.visibleItemsInfo.none { it.index == resolvedInitialChannelIndex }', source)
        self.assertIn('listState.scrollToItem(max(0, resolvedInitialChannelIndex - 2))', source)
        self.assertIn('val currentOnUserAction by rememberUpdatedState(onUserAction)', source)

    def test_preview_request_rejects_stale_success_and_failure(self):
        source = (UI / 'utils/IptvSourcePreview.kt').read_text(encoding='utf-8')
        self.assertIn('if (request == next) return', source)
        self.assertIn('val currentGeneration = ++generation', source)
        self.assertIn('job?.cancel()', source)
        self.assertIn('if (generation == currentGeneration) onLoaded(result)', source)
        self.assertIn('if (generation == currentGeneration) onFailure()', source)
        self.assertIn('catch (ex: CancellationException)', source)
        self.assertGreaterEqual(source.count('currentCoroutineContext().ensureActive()'), 2)

    def test_preview_snapshot_reaches_commit_without_skipping_display_pipeline(self):
        screen = (UI / 'screensold/classicchannel/ClassicChannelScreen.kt').read_text(encoding='utf-8')
        main = (UI / 'screensold/main/components/MainContent.kt').read_text(encoding='utf-8')
        player = (UI / 'screen/player/PlayerScreen.kt').read_text(encoding='utf-8')
        vm = (UI / 'screen/player/PlayerViewModel.kt').read_text(encoding='utf-8')
        loader = (UI / 'utils/IptvSourceLoader.kt').read_text(encoding='utf-8')
        self.assertIn('onIptvSourceChanged(previewIptvSource, preview)', screen)
        self.assertIn('onIptvSourceChangedInPlace(source, preview)', main)
        self.assertIn('viewModel.refreshChannel(source, preview)', player)
        self.assertIn('IptvSourceLoader.loadForCommit(source, Configs.iptvSourceCacheTime, preview)', vm)
        self.assertIn('.map { IptvChannelProcessor.processForDisplay(it) }', vm)
        self.assertIn('preview?.takeSnapshot()', loader)
        self.assertIn('preview.matches(previewRequest(source, cacheTime), Configs.iptvSourceList)', loader)
        self.assertIn('.loadForCommit(cacheTime, snapshot)', loader)
        self.assertIn('): ChannelGroupList = withContext(ioDispatcher)', loader)

    def test_snapshot_contract_is_one_shot_and_fail_closed(self):
        root = ROOT / 'core/data/src/main/java/com/github/mytv/core/data/repositories/iptv'
        snapshot = (root / 'IptvSourceSnapshot.kt').read_text(encoding='utf-8')
        repository = (root / 'IptvRepository.kt').read_text(encoding='utf-8')
        self.assertLess(snapshot.index('channels = null'), snapshot.index('if (this.source != source'))
        self.assertIn('this.cacheVersion != cacheVersion || this.rawVersion != rawVersion', snapshot)
        self.assertIn('line.copy(proceedUrl = null, hosts = line.hosts.toMap())', snapshot)
        self.assertIn('source.sourceType == 0 && source.transformJs.isNullOrBlank()', snapshot)
        self.assertIn('!refreshed && IptvSourceSnapshot.supports(source)', repository)
        self.assertIn('snapshot.discard()', repository)
        self.assertIn('if (readStarted) throw refreshEx', repository)
        self.assertIn('IptvCacheProvenance(version, rawVersion, source)', repository)
        self.assertIn('forceRefresh = cacheTime <= 0L', repository)
        fallback = repository.split('catch (refreshEx: Exception)', 1)[1].split('currentCoroutineContext().ensureActive()\n            log.i', 1)[0]
        self.assertIn('IptvChannelLoad(channels)', fallback)
        self.assertNotIn('IptvSourceSnapshot(', fallback)

    def test_clear_all_preserves_subscription_file_locks(self):
        source = (UI / 'utils/AppCacheCleaner.kt').read_text(encoding='utf-8')
        self.assertIn('IptvRepository.clearAllCache()', source)
        self.assertIn('filter { it.name != IptvSource.cacheDir.name }', source)
        cache = (ROOT / 'core/data/src/main/java/com/github/mytv/core/data/repositories/FileCacheRepository.kt').read_text(encoding='utf-8')
        self.assertIn('if (versioned && !isFullPath) withCacheLock(block)', cache)
        self.assertIn('UUID.fromString(revision)', cache)
        self.assertNotIn('File("${getCacheFile().absolutePath}.lock").writeText', cache)

    def test_source_identity_is_wired_from_parent(self):
        source = (UI / 'screensold/classicchannel/ClassicChannelScreen.kt').read_text(encoding='utf-8')
        # The group list already had this parameter; verify the channel-list call itself.
        channel_call = source.split('ClassicChannelItemList(', 1)[1]
        channel_call = channel_call.split('epgListProvider = epgListProvider', 1)[0]
        self.assertIn('channelSourceProvider = { previewIptvSource }', channel_call)


if __name__ == '__main__':
    result = unittest.TextTestRunner(verbosity=2).run(
        unittest.defaultTestLoader.loadTestsFromTestCase(SwitchingWorkloadChecks)
    )
    if not result.wasSuccessful():
        raise SystemExit(1)
    print('\nOperation-count model, not APK timings:')
    for groups, channels in ((15, 300), (50, 5000), (100, 10000)):
        print(f'groups={groups}, channels={channels}: index assignments {groups * channels} -> {channels}; maps {groups} -> 1')
    print('Kotlin unit tests and Compose instrumentation tests were not executed by this script.')
