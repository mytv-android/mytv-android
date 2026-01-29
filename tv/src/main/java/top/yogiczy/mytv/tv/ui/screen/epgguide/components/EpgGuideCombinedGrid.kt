package top.yogiczy.mytv.tv.ui.screen.epgguide.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelList
import top.yogiczy.mytv.core.data.entities.epg.EpgList
import top.yogiczy.mytv.core.data.entities.epg.EpgList.Companion.match
import top.yogiczy.mytv.core.data.entities.epg.EpgProgramme
import top.yogiczy.mytv.tv.R
import top.yogiczy.mytv.tv.ui.material.Surface
import top.yogiczy.mytv.tv.ui.rememberChildPadding
import top.yogiczy.mytv.tv.ui.screen.components.AppScreen
import top.yogiczy.mytv.tv.ui.screen.settings.settingsVM
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.utils.focusOnLaunched
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.max

@Composable
fun EpgGuideCombinedGrid(
    modifier: Modifier = Modifier,
    channelGroupListProvider: () -> ChannelGroupList = { ChannelGroupList() },
    epgListProvider: () -> EpgList = { EpgList() },
    selectedDateProvider: () -> Long = { System.currentTimeMillis() },
    onChannelSelected: (Channel) -> Unit = {},
    onProgramFocused: (EpgProgramme?) -> Unit = {},
    updateTopBarVisibility: (() -> Unit)? = null,
) {
    val childPadding = rememberChildPadding()
    val listState = rememberLazyListState()
    val scrollState = rememberScrollState()
    var focusedChannelIndex by remember { mutableIntStateOf(0) }
    
    val channelList = channelGroupListProvider().channelList
    val epgList = epgListProvider()
    val selectedDate = selectedDateProvider()

    val hourWidth = 260.dp
    val startPadding = 200.dp
    val rowHeight = 48.dp
    
    // Calculate day start and end
    val (dayStart, dayEnd) = remember(selectedDate) {
        val calendar = Calendar.getInstance().apply {
            timeInMillis = selectedDate
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val start = calendar.timeInMillis
        val end = start + 24 * 60 * 60 * 1000L
        start to end
    }

    LaunchedEffect(focusedChannelIndex) {
        listState.animateScrollToItem(focusedChannelIndex)
    }

    Column(
        modifier = modifier,
    ) {
        BoxWithConstraints(modifier = Modifier.weight(1f)) {
            val screenWidth = maxWidth
            
            // Scroll to current time initially
            LaunchedEffect(dayStart, screenWidth) {
                val now = System.currentTimeMillis()
                if (now in dayStart..dayEnd) {
                    val totalWidth = 24 * hourWidth.value // in dp
                    val progress = (now - dayStart).toFloat() / (dayEnd - dayStart)
                    
                    // Calculate pixel offset
                    // We need density to convert dp to px for scrollState
                    // scrollState uses pixels.
                    // hourWidth is Dp.
                    // We can't easily get density here without LocalDensity.
                }
            }
            
            // We need LocalDensity to calculate scroll offset in pixels
            val density = androidx.compose.ui.platform.LocalDensity.current
            
            LaunchedEffect(dayStart, screenWidth) {
                val now = System.currentTimeMillis()
                if (now in dayStart..dayEnd) {
                    val totalWidthPx = with(density) { (24 * hourWidth.toPx()) }
                    val progress = (now - dayStart).toFloat() / (dayEnd - dayStart)
                    val currentX = totalWidthPx * progress
                    val halfScreen = with(density) { (screenWidth - startPadding - 24.dp).toPx() / 2 }
                    
                    val targetScroll = (currentX - halfScreen).coerceAtLeast(0f)
                    scrollState.scrollTo(targetScroll.toInt())
                }
            }

            Column {
                // Time Header
                TimeHeader(
                    scrollState = scrollState,
                    dayStart = dayStart,
                    hourWidth = hourWidth,
                    startPadding = startPadding + 24.dp, // Channel name width + screen padding
                )

                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(
                        start = 24.dp,
                        end = 24.dp,
                        bottom = childPadding.bottom,
                    ),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(
                        items = channelList,
                        key = { index, channel -> channel.hash * 31 + index },
                    ) { index, channel ->
                        val channelEpg = epgList.match(channel)
                        
                        CombinedChannelRow(
                            modifier = Modifier
                                .let { m ->
                                    if (index == 0) m.focusOnLaunched()
                                    else m
                                }
                                .onFocusChanged { focusState ->
                                    if (focusState.isFocused || focusState.hasFocus) {
                                        focusedChannelIndex = index
                                        updateTopBarVisibility?.invoke()
                                    }
                                },
                            channel = channel,
                            programs = channelEpg?.programmeList ?: emptyList(),
                            dayStart = dayStart,
                            dayEnd = dayEnd,
                            hourWidth = hourWidth,
                            rowHeight = rowHeight,
                            scrollState = scrollState,
                            onChannelSelected = onChannelSelected,
                            onProgramFocused = onProgramFocused,
                            startPadding = startPadding,
                        )
                    }
                }
            }

            // Red Line Indicator
            val now = System.currentTimeMillis()
            if (now in dayStart..dayEnd) {
                val progress = (now - dayStart).toFloat() / (dayEnd - dayStart)
                
                Canvas(modifier = Modifier.fillMaxHeight().fillMaxWidth()) {
                    val totalWidth = 24 * hourWidth.toPx()
                    val startOffset = (startPadding + 24.dp).toPx()
                    val x = startOffset + (totalWidth * progress) - scrollState.value
                    
                    if (x >= startOffset && x <= size.width) {
                        drawLine(
                            color = Color.Red,
                            start = Offset(x, 0f),
                            end = Offset(x, size.height),
                            strokeWidth = 2.dp.toPx()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TimeHeader(
    scrollState: androidx.compose.foundation.ScrollState,
    dayStart: Long,
    hourWidth: Dp,
    startPadding: Dp,
) {
    val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
    
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp),
    ) {
        Box(modifier = Modifier.width(startPadding))
        
        Row(
            modifier = Modifier.horizontalScroll(scrollState)
        ) {
            (0..23).forEach { hour ->
                val time = dayStart + hour * 3600000L
                Box(
                    modifier = Modifier.width(hourWidth),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(
                        text = timeFormat.format(time),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun CombinedChannelRow(
    modifier: Modifier = Modifier,
    channel: Channel,
    programs: List<EpgProgramme>,
    dayStart: Long,
    dayEnd: Long,
    hourWidth: Dp,
    rowHeight: Dp,
    scrollState: androidx.compose.foundation.ScrollState,
    onChannelSelected: (Channel) -> Unit = {},
    onProgramFocused: (EpgProgramme?) -> Unit = {},
    startPadding: Dp,
) {
    // Generate UI blocks
    val uiBlocks = remember(programs, dayStart, dayEnd) {
        val blocks = mutableListOf<EpgGridItem>()
        var currentTime = dayStart
        
        val sortedPrograms = programs.filter { it.endAt > dayStart && it.startAt < dayEnd }
            .sortedBy { it.startAt }

        sortedPrograms.forEach { program ->
            // Gap before program
            if (program.startAt > currentTime) {
                blocks.add(EpgGridItem.Gap(currentTime, program.startAt))
            }
            
            // Program
            val start = max(program.startAt, dayStart)
            val end = kotlin.math.min(program.endAt, dayEnd)
            if (end > start) {
                blocks.add(EpgGridItem.Program(program, start, end))
            }
            currentTime = end
        }
        
        // Gap after last program
        if (currentTime < dayEnd) {
            blocks.add(EpgGridItem.Gap(currentTime, dayEnd))
        }
        blocks
    }

    Row(
        modifier = modifier.height(rowHeight),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        ChannelNameBlock(
            modifier = Modifier
                .width(startPadding)
                .height(rowHeight)
                .handleKeyEvents(onSelect = { onChannelSelected(channel) }),
            channel = channel,
        )
        
        Row(
            modifier = Modifier.horizontalScroll(scrollState)
        ) {
            uiBlocks.forEach { block ->
                val durationMillis = block.end - block.start
                val width = (durationMillis.toFloat() / 3600000f) * hourWidth.value
                
                when (block) {
                    is EpgGridItem.Program -> {
                        ProgramBlock(
                            modifier = Modifier
                                .width(width.dp)
                                .height(rowHeight)
                                .padding(end = 2.dp)
                                .onFocusChanged { if (it.isFocused) onProgramFocused(block.program) }
                                .handleKeyEvents(onSelect = { onProgramFocused(block.program) }),
                            program = block.program,
                        )
                    }
                    is EpgGridItem.Gap -> {
                        Box(modifier = Modifier.width(width.dp).height(rowHeight))
                    }
                }
            }
        }
    }
}

sealed class EpgGridItem(val start: Long, val end: Long) {
    class Program(val program: EpgProgramme, start: Long, end: Long) : EpgGridItem(start, end)
    class Gap(start: Long, end: Long) : EpgGridItem(start, end)
}

@Composable
private fun ChannelNameBlock(
    modifier: Modifier = Modifier,
    channel: Channel,
) {
    val interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val logo = if (settingsVM.iptvChannelLogoOverride || channel.logo.isNullOrBlank()) {
        settingsVM.iptvChannelLogoProvider
            .replace("{name}", channel.standardName)
            .replace("{name|lowercase}", channel.standardName.lowercase())
            .replace("{name|uppercase}", channel.standardName.uppercase())
    } else channel.logo
    Surface(
        modifier = modifier,
        isFocusable = true,
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.8f),
        focusedColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(8.dp),
        focusedScale = 1.05f,
        interactionSource = interactionSource,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SubcomposeAsyncImage(
                model = logo,
                contentDescription = channel.name,
                modifier = Modifier
                    .fillMaxHeight()
                    .aspectRatio(16/9f),
                contentScale = ContentScale.Fit,
                loading = {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = channel.name.take(1),
                            style = MaterialTheme.typography.labelMedium,
                            textAlign = TextAlign.Center,
                        )
                    }
                },
                error = {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        // Fallback to text if image fails
                        Text(
                            text = channel.name.take(1),
                            style = MaterialTheme.typography.labelMedium,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            )
            
            Text(
                text = channel.name,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (isFocused) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ProgramBlock(
    modifier: Modifier = Modifier,
    program: EpgProgramme?,
) {    
    Surface(
        modifier = modifier,
        isFocusable = true,
        color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.6f),
        focusedColor = MaterialTheme.colorScheme.primaryContainer,
        shape = RoundedCornerShape(8.dp),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                text = program?.title ?: stringResource(R.string.ui_no_program),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (program != null) MaterialTheme.colorScheme.onSurface 
                       else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Preview(device = "id:Android TV (720p)")
@Composable
private fun EpgGuideCombinedGridPreview() {
    MyTvTheme {
        AppScreen {
            EpgGuideCombinedGrid(
                channelGroupListProvider = { ChannelGroupList.EXAMPLE },
                epgListProvider = { EpgList.example(ChannelGroupList.EXAMPLE.channelList) },
            )
        }
    }
}