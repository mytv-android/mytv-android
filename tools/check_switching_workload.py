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


def focus_scroll_target(previous, committed, count, keyboard, first, offset=0):
    """Model the one-shot positioning decision, not Compose layout or timing."""
    if previous == committed:
        return previous, None
    if not keyboard or not 0 <= committed < count:
        return committed, None
    target = max(0, committed - 2)
    return committed, target if (first, offset) != (target, 0) else None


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

    def test_committed_focus_repositions_existing_state_once(self):
        source = (UI / 'screensold/classicchannel/components/ClassicChannelItemList.kt').read_text(encoding='utf-8')
        helper = source.split('internal fun rememberClassicChannelListState(', 1)[1].split('@OptIn', 1)[0]
        self.assertEqual(helper.count('LazyListState('), 1)
        self.assertIn('remember(state) { mutableIntStateOf(initialChannelIndex) }', helper)
        self.assertIn('SideEffect {', helper)
        self.assertIn('if (lastPositionedIndex.intValue != initialChannelIndex)', helper)
        self.assertLess(helper.index('lastPositionedIndex.intValue = initialChannelIndex'),
                        helper.index('if (restoreFocusPosition'))
        self.assertIn('restoreFocusPosition && initialChannelIndex in channels.indices', helper)
        self.assertIn('val target = max(0, initialChannelIndex - 2)', helper)
        self.assertIn('state.firstVisibleItemIndex != target || state.firstVisibleItemScrollOffset != 0', helper)
        self.assertEqual(helper.count('state.requestScrollToItem(target)'), 1)
        self.assertNotIn('LaunchedEffect', helper)
        self.assertNotIn('snapshotFlow', helper)
        self.assertNotIn('channels.forEach', helper)
        self.assertRegex(source, r'restoreFocusPosition = channelListHasFocus &&\s+LocalInputModeManager.current.inputMode == InputMode.Keyboard')
        column = source.split('    LazyColumn(', 1)[1].split('state = listState', 1)[0]
        self.assertIn('.onFocusChanged { channelListHasFocus = it.hasFocus }', column)
        self.assertIn('var channelListHasFocus by remember { mutableStateOf(false) }', source)

    def test_focus_position_model_preserves_anchor_and_has_no_feedback(self):
        previous, first = 0, 0
        for committed in list(range(30)) + list(range(29, -1, -1)) + [29, 0]:
            previous, target = focus_scroll_target(previous, committed, 30, True, first)
            if target is not None:
                first = target
            self.assertEqual(first, max(0, committed - 2))
            for _ in range(3):
                previous, repeated = focus_scroll_target(previous, committed, 30, True, first)
                self.assertIsNone(repeated)
        self.assertEqual(focus_scroll_target(7, 8, 30, True, 3), (8, 6))
        self.assertEqual(focus_scroll_target(13, 14, 30, True, 9), (14, 12))
        self.assertEqual(focus_scroll_target(13, 14, 30, True, 12, 9), (14, 12))
        self.assertEqual(focus_scroll_target(13, 14, 30, True, 12), (14, None))

    def test_focus_position_model_leaves_touch_and_invalid_indices_alone(self):
        # Consume touch focus changes so switching back to keyboard cannot replay them.
        previous, target = focus_scroll_target(8, 12, 30, False, 16, 7)
        self.assertEqual((previous, target), (12, None))
        self.assertEqual(focus_scroll_target(previous, 12, 30, True, 16, 7), (12, None))
        self.assertEqual(focus_scroll_target(previous, 13, 30, True, 16, 7), (13, 11))
        # Manual scrolling and unrelated recomposition do not change the committed index.
        self.assertEqual(focus_scroll_target(8, 8, 30, True, 16, 7), (8, None))
        for count, index in [(0, 0), (4, -1), (4, 4)]:
            self.assertEqual(focus_scroll_target(3, index, count, True, 1), (index, None))

    def test_other_column_parent_updates_are_consumed_without_scroll_or_replay(self):
        # C15 -> group (parent selects playing C01) -> another programmatic parent index.
        previous, target = focus_scroll_target(14, 0, 30, False, 12)
        self.assertEqual((previous, target), (0, None))
        previous, target = focus_scroll_target(previous, 4, 30, False, 12)
        self.assertEqual((previous, target), (4, None))
        # Regaining channel focus alone must not replay the parent-selected C05.
        self.assertEqual(focus_scroll_target(previous, 4, 30, True, 12), (4, None))
        previous, target = focus_scroll_target(previous, 14, 30, True, 12)
        self.assertEqual((previous, target), (14, None))
        self.assertEqual(focus_scroll_target(previous, 15, 30, True, 12), (15, 13))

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
