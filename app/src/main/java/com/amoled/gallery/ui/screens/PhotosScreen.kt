package com.amoled.gallery.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.lazy.LazyListState
import com.amoled.gallery.data.MediaDateGroup
import com.amoled.gallery.data.MediaFilter
import com.amoled.gallery.data.MediaItem
import com.amoled.gallery.ui.GalleryUiState
import com.amoled.gallery.ui.components.EmptyGalleryState
import com.amoled.gallery.ui.components.MediaGridTile
import com.amoled.gallery.ui.theme.AmoledPalette
import com.amoled.gallery.ui.theme.AmoledSpacing
import com.amoled.gallery.ui.theme.MonoSmTextStyle
import com.amoled.gallery.util.DevicePerfGuard
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Pure-Kotlin timeline scrubber index & Month-Year formatter (unit-testable on JVM).
 */
data class MonthScrubAnchor(
    val label: String,
    val listIndex: Int,
)

object TimelineScrubberMath {
    private val monthYearFmt = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault())

    fun monthLabelForGroupKey(groupKey: String): String {
        val date = runCatching { LocalDate.parse(groupKey) }.getOrNull() ?: return "Earlier"
        if (date == LocalDate.EPOCH) return "Earlier"
        return date.format(monthYearFmt)
    }

    fun buildRowsAndAnchors(
        groups: List<MediaDateGroup>,
        columns: Int,
    ): Pair<List<PhotoFeedRow>, List<MonthScrubAnchor>> {
        val safeCols = columns.coerceIn(3, 5)
        val rows = ArrayList<PhotoFeedRow>(groups.size * 3)
        val anchors = ArrayList<MonthScrubAnchor>()
        val seenMonths = HashSet<String>()

        for (group in groups) {
            val monthLabel = monthLabelForGroupKey(group.key)
            val headerIdx = rows.size
            if (seenMonths.add(monthLabel)) {
                anchors.add(MonthScrubAnchor(label = monthLabel, listIndex = headerIdx))
            }
            rows.add(PhotoFeedRow.Header(group.key, group.title, group.subtitle, monthLabel))
            val chunks = group.items.chunked(safeCols)
            for (chunk in chunks) {
                rows.add(
                    PhotoFeedRow.GridRow(
                        key = "${group.key}_${chunk.first().id}",
                        items = chunk,
                        monthLabel = monthLabel,
                    )
                )
            }
        }
        return rows to anchors
    }

    fun anchorForFraction(anchors: List<MonthScrubAnchor>, fraction: Float): MonthScrubAnchor? {
        if (anchors.isEmpty()) return null
        val idx = (fraction.coerceIn(0f, 1f) * (anchors.size - 1)).roundToInt()
            .coerceIn(0, anchors.lastIndex)
        return anchors[idx]
    }
}

sealed interface PhotoFeedRow {
    val key: String
    val monthLabel: String

    data class Header(
        override val key: String,
        val title: String,
        val subtitle: String,
        override val monthLabel: String,
    ) : PhotoFeedRow

    data class GridRow(
        override val key: String,
        val items: List<MediaItem>,
        override val monthLabel: String,
    ) : PhotoFeedRow
}

@Composable
fun PhotosScreen(
    state: GalleryUiState,
    initialScrollIndex: Int = 0,
    initialScrollOffset: Int = 0,
    onSaveScrollPosition: (index: Int, offset: Int) -> Unit = { _, _ -> },
    onSelectFilter: (MediaFilter) -> Unit,
    onRequestPermission: () -> Unit,
    onTapItem: (MediaItem) -> Unit,
    onLongPressItem: (MediaItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val columns = state.settings.gridColumns.coerceIn(3, 5)
    val countFormatted = remember(state.filteredPhotos.size) {
        NumberFormat.getIntegerInstance().format(state.filteredPhotos.size)
    }

    val (feedRows, monthAnchors) = remember(state.photoDateGroups, columns) {
        TimelineScrubberMath.buildRowsAndAnchors(state.photoDateGroups, columns)
    }

    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = initialScrollIndex.coerceAtLeast(0),
        initialFirstVisibleItemScrollOffset = initialScrollOffset.coerceAtLeast(0),
    )

    // Save exact scroll offset and clear scrolling lock whenever Photos leaves composition
    DisposableEffect(listState) {
        onDispose {
            DevicePerfGuard.setScrolling(false)
            onSaveScrollPosition(
                listState.firstVisibleItemIndex,
                listState.firstVisibleItemScrollOffset,
            )
        }
    }

    // Pause heavy background AI work automatically while user flings/scrolls (zero composition reads!)
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }
            .distinctUntilChanged()
            .collect { scrolling ->
                DevicePerfGuard.setScrolling(scrolling)
                if (!scrolling) {
                    onSaveScrollPosition(
                        listState.firstVisibleItemIndex,
                        listState.firstVisibleItemScrollOffset,
                    )
                }
            }
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Filter pills ("All" / "Camera") + item count
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = AmoledSpacing.PageMargin, vertical = AmoledSpacing.GutterSm),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(AmoledPalette.SurfaceContainer)
                    .border(1.dp, AmoledPalette.OutlineVariant, CircleShape)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                FilterPill(
                    label = "All",
                    selected = state.filter == MediaFilter.ALL,
                    onClick = { onSelectFilter(MediaFilter.ALL) },
                )
                FilterPill(
                    label = "Camera",
                    selected = state.filter == MediaFilter.CAMERA,
                    onClick = { onSelectFilter(MediaFilter.CAMERA) },
                )
            }
            Text(
                text = "$countFormatted items",
                style = MonoSmTextStyle,
                color = AmoledPalette.OnSurfaceVariant,
            )
        }

        when {
            !state.hasMediaPermission -> {
                EmptyGalleryState(
                    title = "Grant media access",
                    description = "Allow access to photos and videos so Gallary can load your MediaStore library locally.",
                    actionLabel = "Allow Photos & Videos",
                    onAction = onRequestPermission,
                )
            }
            state.isLoading && state.allMedia.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = AmoledPalette.Primary)
                }
            }
            feedRows.isEmpty() -> {
                EmptyGalleryState(
                    title = if (state.searchFilters.hasActiveFilters) "No matches found" else "No photos or videos yet",
                    description = if (state.searchFilters.hasActiveFilters) {
                        "Try clearing your search filters or switching back to the All filter."
                    } else {
                        "Captured photos and videos from your device will appear here grouped by date."
                    },
                )
            }
            else -> {
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val density = LocalDensity.current
                    val pageMarginPx = with(density) { (AmoledSpacing.PageMargin * 2).toPx() }
                    val gutterPx = with(density) { (AmoledSpacing.GutterXs * (columns - 1)).toPx() }
                    val maxWidthPx = with(density) { maxWidth.toPx() }
                    val cellSizePx = remember(maxWidthPx, columns) {
                        ((maxWidthPx - pageMarginPx - gutterPx) / columns).toInt().coerceIn(140, 384)
                    }

                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = AmoledSpacing.PageMargin,
                            end = AmoledSpacing.PageMargin + 10.dp,
                            top = AmoledSpacing.GutterSm,
                            bottom = 112.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(AmoledSpacing.GutterXs),
                    ) {
                        items(
                            items = feedRows,
                            key = { it.key },
                            contentType = { if (it is PhotoFeedRow.Header) "header" else "grid_row" },
                        ) { row ->
                            when (row) {
                                is PhotoFeedRow.Header -> {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = AmoledSpacing.GutterSm, bottom = AmoledSpacing.GutterXs),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.Bottom,
                                    ) {
                                        Text(
                                            text = row.title,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = AmoledPalette.OnSurface,
                                        )
                                        Text(
                                            text = row.subtitle,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = AmoledPalette.OnSurfaceVariant,
                                        )
                                    }
                                }

                                is PhotoFeedRow.GridRow -> {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(AmoledSpacing.GutterXs),
                                    ) {
                                        row.items.forEach { item ->
                                            MediaGridTile(
                                                item = item,
                                                isSelected = state.selectedUris.contains(item.uriString),
                                                selectMode = state.selectMode,
                                                cellSizePx = cellSizePx,
                                                onTap = {
                                                    onSaveScrollPosition(
                                                        listState.firstVisibleItemIndex,
                                                        listState.firstVisibleItemScrollOffset,
                                                    )
                                                    onTapItem(item)
                                                },
                                                onLongPress = { onLongPressItem(item) },
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                        repeat(columns - row.items.size) {
                                            Spacer(modifier = Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Isolated scrubber composable: dragging only recomposes the thumb & bubble,
                    // never the entire LazyColumn grid!
                    if (feedRows.size > 6 && monthAnchors.isNotEmpty()) {
                        TimelineScrubberOverlay(
                            listState = listState,
                            feedRows = feedRows,
                            monthAnchors = monthAnchors,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TimelineScrubberOverlay(
    listState: LazyListState,
    feedRows: List<PhotoFeedRow>,
    monthAnchors: List<MonthScrubAnchor>,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    var isDraggingThumb by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var showOverlayBubble by remember { mutableStateOf(false) }
    var trackHeightPx by remember { mutableFloatStateOf(1f) }
    var lastJumpedIndex by remember { mutableIntStateOf(-1) }

    // Conflated channel drops intermediate drag frames so scrollToItem never piles up
    val jumpChannel = remember { Channel<Int>(Channel.CONFLATED) }

    LaunchedEffect(listState) {
        for (targetIdx in jumpChannel) {
            listState.scrollToItem(targetIdx)
            delay(28L)
        }
    }

    val currentScrollFraction by remember(feedRows.size) {
        derivedStateOf {
            if (feedRows.size <= 1) 0f
            else (listState.firstVisibleItemIndex.toFloat() / (feedRows.size - 1).coerceAtLeast(1))
                .coerceIn(0f, 1f)
        }
    }

    val activeMonthLabel by remember(feedRows, monthAnchors) {
        derivedStateOf {
            if (isDraggingThumb) {
                TimelineScrubberMath.anchorForFraction(monthAnchors, dragFraction)?.label.orEmpty()
            } else {
                feedRows.getOrNull(listState.firstVisibleItemIndex)?.monthLabel.orEmpty()
            }
        }
    }

    LaunchedEffect(listState, isDraggingThumb) {
        snapshotFlow { listState.isScrollInProgress || isDraggingThumb }
            .distinctUntilChanged()
            .collect { active ->
                if (active) {
                    showOverlayBubble = true
                } else {
                    delay(1100L)
                    showOverlayBubble = false
                }
            }
    }

    val thumbFrac = if (isDraggingThumb) dragFraction else currentScrollFraction
    val thumbHeightPx = with(density) { 44.dp.toPx() }
    val usableTrackPx = (trackHeightPx - thumbHeightPx).coerceAtLeast(1f)
    val thumbOffsetY = (thumbFrac * usableTrackPx).roundToInt()

    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .padding(top = 12.dp, bottom = 104.dp, end = 2.dp)
                .width(30.dp)
                .onSizeChanged { trackHeightPx = it.height.toFloat().coerceAtLeast(1f) }
                .pointerInput(monthAnchors) {
                    detectVerticalDragGestures(
                        onDragStart = { offset ->
                            isDraggingThumb = true
                            showOverlayBubble = true
                            lastJumpedIndex = -1
                            dragFraction = (offset.y / trackHeightPx).coerceIn(0f, 1f)
                            TimelineScrubberMath.anchorForFraction(monthAnchors, dragFraction)?.let { anchor ->
                                if (anchor.listIndex != lastJumpedIndex) {
                                    lastJumpedIndex = anchor.listIndex
                                    jumpChannel.trySend(anchor.listIndex)
                                }
                            }
                        },
                        onVerticalDrag = { change, _ ->
                            change.consume()
                            dragFraction = (change.position.y / trackHeightPx).coerceIn(0f, 1f)
                            TimelineScrubberMath.anchorForFraction(monthAnchors, dragFraction)?.let { anchor ->
                                if (anchor.listIndex != lastJumpedIndex) {
                                    lastJumpedIndex = anchor.listIndex
                                    jumpChannel.trySend(anchor.listIndex)
                                }
                            }
                        },
                        onDragEnd = {
                            val target = TimelineScrubberMath.anchorForFraction(monthAnchors, dragFraction)
                            isDraggingThumb = false
                            if (target != null) {
                                lastJumpedIndex = target.listIndex
                                jumpChannel.trySend(target.listIndex)
                            }
                        },
                        onDragCancel = { isDraggingThumb = false },
                    )
                },
        ) {
            // Hairline track shown while active
            androidx.compose.animation.AnimatedVisibility(
                visible = showOverlayBubble,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .width(2.dp)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(AmoledPalette.OutlineVariant.copy(alpha = 0.65f)),
                )
            }

            // Draggable accent thumb pill
            Box(
                modifier = Modifier
                    .offset { IntOffset(0, thumbOffsetY) }
                    .align(Alignment.TopEnd)
                    .padding(end = 2.dp)
                    .width(if (isDraggingThumb) 12.dp else 8.dp)
                    .height(44.dp)
                    .clip(CircleShape)
                    .background(
                        if (isDraggingThumb || showOverlayBubble) AmoledPalette.Primary
                        else AmoledPalette.Outline.copy(alpha = 0.45f)
                    )
                    .border(
                        width = 1.dp,
                        color = AmoledPalette.Scrim.copy(alpha = 0.45f),
                        shape = CircleShape,
                    ),
            )
        }

        // Floating Month & Year Bubble next to the thumb
        androidx.compose.animation.AnimatedVisibility(
            visible = showOverlayBubble && activeMonthLabel.isNotEmpty(),
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 12.dp, end = 36.dp)
                .offset { IntOffset(0, thumbOffsetY) },
        ) {
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(AmoledPalette.SurfaceContainerHigh.copy(alpha = 0.96f))
                    .border(1.dp, AmoledPalette.Primary.copy(alpha = 0.6f), CircleShape)
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = activeMonthLabel,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = AmoledPalette.Primary,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun FilterPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (selected) AmoledPalette.Primary else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) AmoledPalette.OnPrimary else AmoledPalette.OnSurfaceVariant,
        )
    }
}
