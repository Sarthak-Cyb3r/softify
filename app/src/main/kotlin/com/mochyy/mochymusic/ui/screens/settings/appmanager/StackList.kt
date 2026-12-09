// a slot's stack as rows you drag into order: the held row lifts, the others slide, the priority numbers roll, and each row can be paused

package com.mochyy.mochymusic.ui.screens.settings.appmanager

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.modules.graph.StackIcon
import com.mochyy.mochymusic.modules.graph.StackRow
import com.mochyy.mochymusic.ui.component.AppSwitch
import com.mochyy.mochymusic.ui.component.rememberLogoPainter
import com.mochyy.mochymusic.ui.screens.audiolab.LabColors
import com.mochyy.mochymusic.ui.screens.settings.modules.ModuleLogo
import com.mochyy.mochymusic.ui.theme.CircleShape
import com.mochyy.mochymusic.ui.theme.InterFontFamily
import com.mochyy.mochymusic.ui.theme.RoundedCornerShape
import kotlin.math.roundToInt

private val RowGap = 8.dp

@Composable
fun StackList(
    rows: List<StackRow>,
    ordered: Boolean,
    onReorder: (List<String>) -> Unit,
    modifier: Modifier = Modifier,
    onPause: ((StackRow, Boolean) -> Unit)? = null,
    onTap: (StackRow) -> Unit = {},
    onRemove: ((StackRow) -> Unit)? = null,
    /** the slimmer preview rows a node on the canvas uses; full reordering lives in the slot sheet */
    compact: Boolean = false,
    trailing: (@Composable (StackRow) -> Unit)? = null,
) {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    // rows sit on fixed slots so they can slide; a big system font makes the slots taller
    val rowHeight = (if (compact) 44.dp else 64.dp) + 22.dp * (density.fontScale - 1f).coerceAtLeast(0f)
    val gap = if (compact) 6.dp else RowGap
    val slotPx = with(density) { (rowHeight + gap).toPx() }
    var items by remember { mutableStateOf(rows) }
    var dragging by remember { mutableStateOf<String?>(null) }
    var before by remember { mutableStateOf<List<String>?>(null) }
    // a saved order coming back in mustn't yank the list while a row is held
    LaunchedEffect(rows) { if (dragging == null) items = rows }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val current by rememberUpdatedState(items)
    val currentOnReorder by rememberUpdatedState(onReorder)

    fun startDrag(id: String) {
        dragging = id
        before = current.map { it.id }
        dragOffset = 0f
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    fun dragBy(id: String, dy: Float) {
        dragOffset += dy
        val list = current
        val from = list.indexOfFirst { it.id == id }
        if (from < 0) return
        val to = (from + (dragOffset / slotPx).roundToInt()).coerceIn(0, list.size - 1)
        if (to != from) {
            items = list.toMutableList().apply { add(to, removeAt(from)) }
            dragOffset -= (to - from) * slotPx
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    fun endDrag() {
        val was = before
        dragging = null
        before = null
        dragOffset = 0f
        val now = current.map { it.id }
        if (was != null && now != was) currentOnReorder(now)
    }

    Box(modifier.fillMaxWidth().height(rowHeight * items.size + gap * (items.size - 1).coerceAtLeast(0))) {
        items.forEachIndexed { index, row ->
            key(row.id) {
                val isDragged = dragging == row.id
                // one position per row: it follows the finger while held and springs to its slot after
                val y = remember { Animatable(index * slotPx) }
                val held = remember { floatArrayOf(index * slotPx) }
                LaunchedEffect(isDragged, index) {
                    if (!isDragged) {
                        y.snapTo(held[0])
                        y.animateTo(index * slotPx, spring(dampingRatio = 0.8f, stiffness = 500f))
                    }
                }
                val lift by animateFloatAsState(if (isDragged) 1f else 0f, spring(dampingRatio = 0.7f, stiffness = 600f), label = "lift")
                StackRowView(
                    row = row,
                    position = index + 1,
                    ordered = ordered,
                    height = rowHeight,
                    lifted = { lift },
                    onPause = onPause,
                    onTap = { onTap(row) },
                    onRemove = onRemove,
                    compact = compact,
                    trailing = trailing,
                    dragHandle = if (!ordered || compact) null else Modifier
                        .pointerInput(Unit) { detectTapGestures {} }
                        .pointerInput(row.id) {
                            detectDragGestures(
                                onDragStart = { startDrag(row.id) },
                                onDrag = { change, amount -> change.consume(); dragBy(row.id, amount.y) },
                                onDragEnd = ::endDrag,
                                onDragCancel = ::endDrag,
                            )
                        },
                    modifier = Modifier
                        .zIndex(if (isDragged) 1f else 0f)
                        .offset {
                            if (isDragged) held[0] = index * slotPx + dragOffset
                            IntOffset(0, (if (isDragged) held[0] else y.value).roundToInt())
                        }
                        .then(
                            if (!ordered || compact) Modifier else Modifier.pointerInput(row.id) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = { startDrag(row.id) },
                                    onDrag = { change, amount -> change.consume(); dragBy(row.id, amount.y) },
                                    onDragEnd = ::endDrag,
                                    onDragCancel = ::endDrag,
                                )
                            },
                        ),
                )
            }
        }
    }
}

@Composable
private fun StackRowView(
    row: StackRow,
    position: Int,
    ordered: Boolean,
    height: Dp,
    lifted: () -> Float,
    onPause: ((StackRow, Boolean) -> Unit)?,
    onTap: () -> Unit,
    onRemove: ((StackRow) -> Unit)?,
    compact: Boolean,
    trailing: (@Composable (StackRow) -> Unit)?,
    dragHandle: Modifier?,
    modifier: Modifier = Modifier,
) {
    val dim = row.paused || !row.usable
    val corner = if (compact) 12.dp else 20.dp
    Row(
        modifier = modifier
            .graphicsLayer {
                val l = lifted()
                scaleX = 1f + 0.03f * l
                scaleY = 1f + 0.03f * l
                shadowElevation = 18f * l
                shape = RoundedCornerShape(corner)
                clip = true
            }
            .fillMaxWidth()
            .height(height)
            .background(if (compact) StackColors.CompactRow else StackColors.Row)
            .clickable(onClick = onTap)
            .padding(start = if (compact) 8.dp else 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (ordered) {
            PriorityBadge(position, dim, if (compact) 18.dp else 22.dp)
            Spacer(Modifier.width(if (compact) 8.dp else 10.dp))
        }
        Box(Modifier.graphicsLayer { alpha = if (dim) 0.45f else 1f }) { StackIconView(row.icon, row.name, if (compact) 26 else 36) }
        Spacer(Modifier.width(if (compact) 9.dp else 12.dp))
        Column(Modifier.weight(1f).graphicsLayer { alpha = if (dim) 0.55f else 1f }) {
            Text(row.name, fontFamily = InterFontFamily, fontWeight = FontWeight.Bold, fontSize = if (compact) 13.sp else 15.sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val caption = when {
                row.paused -> stringResource(R.string.stack_paused)
                row.needsSignIn -> stringResource(R.string.flair_sign_in)
                !row.usable -> stringResource(R.string.stack_off)
                else -> null
            }
            if (caption != null) {
                Text(caption, fontFamily = InterFontFamily, fontSize = if (compact) 10.sp else 11.sp, color = LabColors.Secondary, maxLines = 1)
            }
            if (!compact) row.rate?.let { HitRateBar(it) }
        }
        trailing?.invoke(row)
        if (onRemove != null) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).clickable { onRemove(row) },
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.size(14.dp)) {
                    drawLine(StackColors.Soft, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 2.dp.toPx(), StrokeCap.Round)
                }
            }
        }
        if (onPause != null) {
            AppSwitch(checked = !row.paused, onCheckedChange = { on -> onPause(row, !on) }, modifier = Modifier.padding(horizontal = 6.dp))
        }
        if (dragHandle != null) {
            Canvas(Modifier.size(44.dp).then(dragHandle)) {
                val w = 22.dp.toPx()
                val x0 = (size.width - w) / 2
                val c = Color.White.copy(alpha = 0.85f)
                drawLine(c, Offset(x0, size.height / 2 - 4.dp.toPx()), Offset(x0 + w, size.height / 2 - 4.dp.toPx()), 2.dp.toPx(), StrokeCap.Round)
                drawLine(c, Offset(x0, size.height / 2 + 4.dp.toPx()), Offset(x0 + w, size.height / 2 + 4.dp.toPx()), 2.dp.toPx(), StrokeCap.Round)
            }
        }
    }
}

// the row's place in the stack; the number rolls up or down when the row moves
@Composable
private fun PriorityBadge(position: Int, dim: Boolean, size: Dp) {
    Box(
        Modifier.size(size).clip(CircleShape).background(if (dim) StackColors.BadgeOff else StackColors.Badge),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = position,
            transitionSpec = {
                val up = targetState < initialState
                (slideInVertically(tween(220)) { if (up) it else -it } + fadeIn(tween(220))) togetherWith
                    (slideOutVertically(tween(220)) { if (up) -it else it } + fadeOut(tween(160)))
            },
            label = "priority",
        ) { n ->
            Text("$n", fontFamily = InterFontFamily, fontWeight = FontWeight.Bold, fontSize = 11.sp, color = Color.Black)
        }
    }
}

// how often this row answered here, a thin line under its name
@Composable
private fun HitRateBar(rate: Float) {
    Box(
        Modifier
            .padding(top = 4.dp)
            .width(72.dp)
            .height(3.dp)
            .drawBehind {
                val r = CornerRadius(size.height / 2)
                drawRoundRect(StackColors.Track, cornerRadius = r)
                drawRoundRect(StackColors.Hit, size = Size(size.width * rate.coerceIn(0f, 1f), size.height), cornerRadius = r)
            },
    )
}

@Composable
fun StackIconView(icon: StackIcon, name: String, size: Int) {
    when (icon) {
        is StackIcon.Module -> ModuleLogo(icon.id, name, size = size, art = icon.art)
        is StackIcon.Drawable -> Image(
            rememberLogoPainter(icon.res), null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(size.dp).clip(RoundedCornerShape((size * 0.26f).dp)),
        )
        StackIcon.Letter -> Box(
            Modifier.size(size.dp).clip(RoundedCornerShape((size * 0.26f).dp)).background(LabColors.node(name.hashCode())),
            contentAlignment = Alignment.Center,
        ) {
            Text(name.trim().take(1).uppercase(), fontFamily = InterFontFamily, fontWeight = FontWeight.Bold, fontSize = (size * 0.44f).sp, color = Color.Black.copy(alpha = 0.72f))
        }
    }
}

internal object StackColors {
    val Row = Color(0xFF161618)
    val CompactRow = Color(0xFF262628)
    val Badge = Color(0xFFE9E9EC)
    val BadgeOff = Color(0xFF5C5C63)
    val Soft = Color(0xFF8A8A8E)
    val Track = Color(0xFF2A2A2E)
    val Hit = Color(0xFF7ADFA0)
}
