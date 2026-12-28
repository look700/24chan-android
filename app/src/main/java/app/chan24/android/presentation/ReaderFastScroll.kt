package app.chan24.android.presentation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * Draggable scroll thumb on the right edge (counterpart of the iOS scrubber).
 * [label] returns the text shown in the bubble for a given item index.
 */
@Composable
fun BoxScope.FastScrollThumb(
    listState: LazyListState,
    itemCount: Int,
    label: (Int) -> String,
    modifier: Modifier = Modifier
) {
    if (itemCount <= 25) return
    var dragging by remember { mutableStateOf(false) }
    var visible by remember { mutableStateOf(false) }
    var trackHeightPx by remember { mutableIntStateOf(0) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    val thumbHeight = 56.dp
    val thumbHeightPx = with(LocalDensity.current) { thumbHeight.toPx() }
    val bubbleOffsetPx = with(LocalDensity.current) { 28.dp.roundToPx() }

    LaunchedEffect(listState.isScrollInProgress, dragging) {
        if (listState.isScrollInProgress || dragging) visible = true
        else { delay(1400); visible = false }
    }

    val scrollFraction by remember(itemCount) {
        derivedStateOf {
            val last = (itemCount - 1).coerceAtLeast(1)
            (listState.firstVisibleItemIndex.toFloat() / last).coerceIn(0f, 1f)
        }
    }
    val fraction = if (dragging) dragFraction else scrollFraction
    val travel = (trackHeightPx - thumbHeightPx).coerceAtLeast(0f)

    Box(
        modifier
            .align(Alignment.CenterEnd)
            .fillMaxHeight()
            .width(36.dp)
            .onSizeChanged { trackHeightPx = it.height }
            .alpha(if (visible) 1f else 0f)
            // Keep the hit area active while the thumb is visually hidden, so users can
            // start a fast-scroll drag without first having to scroll the list.
            .pointerInput(itemCount, trackHeightPx) {
                detectVerticalDragGestures(
                    onDragStart = { offset ->
                        dragging = true
                        visible = true
                        dragFraction = ((offset.y - thumbHeightPx / 2) / travel.coerceAtLeast(1f)).coerceIn(0f, 1f)
                    },
                    onDragEnd = { dragging = false },
                    onDragCancel = { dragging = false },
                    onVerticalDrag = { change, _ ->
                        change.consume()
                        dragFraction = ((change.position.y - thumbHeightPx / 2) / travel.coerceAtLeast(1f)).coerceIn(0f, 1f)
                        val index = (dragFraction * (itemCount - 1)).roundToInt().coerceIn(0, itemCount - 1)
                        listState.requestScrollToItem(index)
                    }
                )
            }
    ) {
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .offset { IntOffset(0, (fraction * travel).roundToInt()) }
                .padding(end = 3.dp)
                .width(if (dragging) 8.dp else 5.dp)
                .height(thumbHeight)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = if (dragging) 0.95f else 0.6f), RoundedCornerShape(4.dp))
        )
        if (dragging) {
            val index = (dragFraction * (itemCount - 1)).roundToInt().coerceIn(0, itemCount - 1)
            Surface(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset { IntOffset(-bubbleOffsetPx, (fraction * travel).roundToInt() + (thumbHeightPx / 2).roundToInt() - 18) },
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.inverseSurface,
                contentColor = MaterialTheme.colorScheme.inverseOnSurface
            ) {
                Text(label(index), Modifier.padding(horizontal = 10.dp, vertical = 6.dp), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}


/** Small jump controls appear briefly while the user scrolls. */
@Composable
private fun BoxScope.FastScrollArrowControls(
    canGoUp: Boolean,
    canGoDown: Boolean,
    isScrolling: Boolean,
    modifier: Modifier,
    onTop: () -> Unit,
    onBottom: () -> Unit
) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(isScrolling, canGoUp, canGoDown) {
        if (isScrolling && (canGoUp || canGoDown)) {
            visible = true
        } else if (visible) {
            delay(1_600)
            visible = false
        }
    }
    AnimatedVisibility(
        visible = visible && (canGoUp || canGoDown),
        modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp).then(modifier),
        enter = fadeIn() + scaleIn(initialScale = 0.92f),
        exit = fadeOut() + scaleOut(targetScale = 0.92f)
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
            contentColor = MaterialTheme.colorScheme.onSurface,
            tonalElevation = 2.dp,
            shadowElevation = 4.dp
        ) {
            Column(
                modifier = Modifier.padding(2.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (canGoUp) {
                    IconButton(onClick = onTop, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.Filled.ArrowUpward, contentDescription = "В начало списка", modifier = Modifier.size(19.dp))
                    }
                }
                if (canGoDown) {
                    IconButton(onClick = onBottom, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.Filled.ArrowDownward, contentDescription = "В конец списка", modifier = Modifier.size(19.dp))
                    }
                }
            }
        }
    }
}

@Composable
fun BoxScope.FastScrollArrows(listState: LazyListState, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val canGoUp by remember { derivedStateOf { listState.canScrollBackward } }
    val canGoDown by remember { derivedStateOf { listState.canScrollForward } }
    FastScrollArrowControls(
        canGoUp = canGoUp,
        canGoDown = canGoDown,
        isScrolling = listState.isScrollInProgress,
        modifier = modifier,
        onTop = { scope.launch { listState.animateScrollToItem(0) } },
        onBottom = {
            scope.launch {
                listState.animateScrollToItem((listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0))
            }
        }
    )
}

@Composable
fun BoxScope.FastScrollArrows(gridState: LazyGridState, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val canGoUp by remember { derivedStateOf { gridState.canScrollBackward } }
    val canGoDown by remember { derivedStateOf { gridState.canScrollForward } }
    FastScrollArrowControls(
        canGoUp = canGoUp,
        canGoDown = canGoDown,
        isScrolling = gridState.isScrollInProgress,
        modifier = modifier,
        onTop = { scope.launch { gridState.animateScrollToItem(0) } },
        onBottom = {
            scope.launch {
                gridState.animateScrollToItem((gridState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0))
            }
        }
    )
}
