// the canvas's view tools: preview, fit-all and tidy bottom left, the minimap bottom right, the top delete popup on hold/drag, and the undo pill

package com.mochyy.mochymusic.ui.screens.settings.appmanager

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.modules.graph.Slot
import com.mochyy.mochymusic.modules.graph.SplitNodes
import com.mochyy.mochymusic.ui.component.damageBoundary
import com.mochyy.mochymusic.ui.theme.CircleShape
import com.mochyy.mochymusic.ui.theme.InterFontFamily
import com.mochyy.mochymusic.ui.theme.RoundedCornerShape

/** pops down from the top when holding or dragging a removable slot node: drop on it or tap to delete */
@Composable
internal fun TopDeleteBar(
    state: GraphEditorState,
    onDelete: (Slot) -> Unit,
    modifier: Modifier = Modifier,
) {
    val targetId = state.deletableNode()
    val slot = Slot.fromNodeId(targetId)
    val dragging = state.draggingNode != null && targetId == state.draggingNode
    val hot = dragging && state.overDeleteZone
    val fill by animateColorAsState(if (hot) GraphColors.DeleteHot else GraphColors.Delete, tween(150), label = "delBg")
    val ink by animateColorAsState(if (hot) Color.White else GraphColors.DeleteInk, tween(150), label = "delInk")
    val scale by animateFloatAsState(if (hot) 1.08f else 1f, spring(dampingRatio = 0.7f, stiffness = 500f), label = "delScale")

    AnimatedVisibility(
        visible = slot != null,
        enter = slideInVertically(spring(dampingRatio = 0.8f, stiffness = 480f)) { -it * 2 } + fadeIn(tween(150)),
        exit = slideOutVertically(tween(180)) { -it * 2 } + fadeOut(tween(140)),
        modifier = modifier,
    ) {
        val label = when {
            dragging -> stringResource(R.string.graph_drop_to_delete)
            slot != null -> stringResource(R.string.graph_delete_node, stringResource(slot.title))
            else -> stringResource(R.string.graph_delete)
        }
        Row(
            Modifier
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .height(46.dp)
                .clip(CircleShape)
                .background(fill)
                .clickable(enabled = !dragging && slot != null) { slot?.let(onDelete) }
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(R.drawable.delete), stringResource(R.string.graph_delete), tint = ink, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(label, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = ink, maxLines = 1)
        }
    }
}

/** preview toggles the minimap, square frames every node, tidy snaps nodes back into clean columns */
@Composable
internal fun ViewToolButtons(state: GraphEditorState, onFrameAll: () -> Unit, onTidy: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier) {
        ToolButton(stringResource(R.string.graph_preview), lit = state.showMinimap, onClick = { state.showMinimap = !state.showMinimap }) {
            // a small map: a frame with a lit window inside
            val s = 2.dp.toPx()
            drawRoundRect(Color.White, Offset(s, s * 2), Size(size.width - s * 2, size.height - s * 4), CornerRadius(4.dp.toPx()), style = Stroke(s))
            drawRoundRect(Color.White, Offset(size.width * 0.42f, size.height * 0.4f), Size(size.width * 0.34f, size.height * 0.26f), CornerRadius(2.dp.toPx()))
        }
        Box(Modifier.width(10.dp))
        ToolButton(stringResource(R.string.graph_frame_all), lit = false, onClick = onFrameAll) {
            // a square: four corners framing everything
            val s = 2.dp.toPx()
            val l = size.width * 0.3f
            val w = size.width
            val h = size.height
            listOf(Offset(0f, 0f) to Offset(1f, 1f), Offset(w, 0f) to Offset(-1f, 1f), Offset(0f, h) to Offset(1f, -1f), Offset(w, h) to Offset(-1f, -1f)).forEach { (c, dir) ->
                val corner = Offset(c.x + dir.x * s, c.y + dir.y * s)
                drawLine(Color.White, corner, Offset(corner.x + dir.x * l, corner.y), s, StrokeCap.Round)
                drawLine(Color.White, corner, Offset(corner.x, corner.y + dir.y * l), s, StrokeCap.Round)
            }
        }
        Box(Modifier.width(10.dp))
        ToolButton(stringResource(R.string.graph_tidy_layout), lit = false, onClick = onTidy) {
            // two neat columns of rounded blocks representing a tidy layout
            val r = CornerRadius(2.dp.toPx())
            val w = size.width * 0.36f
            drawRoundRect(Color.White, Offset(size.width * 0.08f, size.height * 0.14f), Size(w, size.height * 0.72f), r)
            drawRoundRect(Color.White, Offset(size.width * 0.56f, size.height * 0.14f), Size(w, size.height * 0.30f), r)
            drawRoundRect(Color.White, Offset(size.width * 0.56f, size.height * 0.56f), Size(w, size.height * 0.30f), r)
        }
    }
}

@Composable
private fun ToolButton(label: String, lit: Boolean, onClick: () -> Unit, icon: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit) {
    Box(
        Modifier
            .size(46.dp)
            .clip(CircleShape)
            .background(if (lit) Color(0xFF303036) else Color(0xFF1A1A1E))
            .clickable(onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(19.dp), onDraw = icon)
    }
}

/** the whole graph small, with the part on screen framed; it stays where it is, and a drag inside it pans the canvas */
@Composable
internal fun GraphMinimap(state: GraphEditorState, wide: Boolean, modifier: Modifier = Modifier) {
    AnimatedVisibility(
        visible = state.showMinimap,
        enter = fadeIn(tween(180)) + scaleIn(tween(220), initialScale = 0.9f, transformOrigin = androidx.compose.ui.graphics.TransformOrigin(1f, 1f)),
        exit = fadeOut(tween(160)) + scaleOut(tween(180), targetScale = 0.9f, transformOrigin = androidx.compose.ui.graphics.TransformOrigin(1f, 1f)),
        modifier = modifier,
    ) {
        Box(
            Modifier
                .size(if (wide) 200.dp else 150.dp, if (wide) 132.dp else 100.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(Color(0xFF141416))
                .damageBoundary()
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        state.gesturing = true
                        try {
                            var position = down.position
                            centerOnMinimap(state, position, size.width.toFloat(), size.height.toFloat())
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break
                                position = change.position
                                centerOnMinimap(state, position, size.width.toFloat(), size.height.toFloat())
                                change.consume()
                            }
                        } finally {
                            state.gesturing = false
                        }
                    }
                }
                .drawBehind {
                    val bounds = minimapBounds(state) ?: return@drawBehind
                    val scale = minOf(size.width / bounds.width, size.height / bounds.height)
                    val ox = (size.width - bounds.width * scale) / 2f - bounds.left * scale
                    val oy = (size.height - bounds.height * scale) / 2f - bounds.top * scale
                    state.nodeSpots.forEach { (id, spot) ->
                        val s = state.nodeSizes[id] ?: return@forEach
                        val color = SplitNodes.slotOf(id)?.let(GraphColors::of)?.copy(alpha = 0.42f) ?: Color(0xFF2C2C30)
                        drawRoundRect(color, Offset(ox + spot.x * scale, oy + spot.y * scale), Size(s.width * scale, s.height * scale), CornerRadius(3.dp.toPx()))
                    }
                    // the window onto the canvas
                    val topLeft = state.screenToWorld(Offset.Zero)
                    val bottomRight = state.screenToWorld(Offset(state.viewport.width.toFloat(), state.viewport.height.toFloat()))
                    drawRoundRect(
                        Color.White.copy(alpha = 0.34f),
                        Offset(ox + topLeft.x * scale, oy + topLeft.y * scale),
                        Size((bottomRight.x - topLeft.x) * scale, (bottomRight.y - topLeft.y) * scale),
                        CornerRadius(6.dp.toPx()),
                        style = Stroke(1.dp.toPx()),
                    )
                },
        )
    }
}

// the graph's bounds with some air, so the window can be drawn past its edges
private fun minimapBounds(state: GraphEditorState) = state.worldBounds()?.let { it.inflate(maxOf(it.width, it.height) * 0.08f) }

// a touch at a point of the minimap puts that point of the graph in the middle of the screen
private fun centerOnMinimap(state: GraphEditorState, point: Offset, width: Float, height: Float) {
    val bounds = minimapBounds(state) ?: return
    val scale = minOf(width / bounds.width, height / bounds.height)
    val ox = (width - bounds.width * scale) / 2f - bounds.left * scale
    val oy = (height - bounds.height * scale) / 2f - bounds.top * scale
    val world = Offset((point.x - ox) / scale, (point.y - oy) / scale)
    state.pan = Offset(state.viewport.width / 2f, state.viewport.height / 2f) - world * state.zoom
}

/** a few seconds after a cut, a removed node or a template, a way back */
@Composable
internal fun UndoPill(visible: Boolean, onUndo: () -> Unit, modifier: Modifier = Modifier) {
    AnimatedVisibility(visible, enter = fadeIn() + scaleIn(initialScale = 0.9f), exit = fadeOut() + scaleOut(targetScale = 0.9f), modifier = modifier) {
        Box(
            Modifier
                .height(44.dp)
                .clip(CircleShape)
                .background(Color(0xFFE9E9EC))
                .clickable(onClick = onUndo)
                .padding(horizontal = 22.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(stringResource(R.string.graph_undo), fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = Color.Black)
        }
    }
}
