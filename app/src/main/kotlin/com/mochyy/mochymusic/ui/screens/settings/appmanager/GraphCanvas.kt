// the app manager's canvas: a dot grid that pans and pinches, the world of nodes and cables moving as one layer, bidirectional compatible port dragging, and hold-to-delete

package com.mochyy.mochymusic.ui.screens.settings.appmanager

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.mochyy.mochymusic.modules.graph.AppGraph
import com.mochyy.mochymusic.modules.graph.GraphRules
import com.mochyy.mochymusic.modules.graph.GraphWire
import com.mochyy.mochymusic.modules.graph.NodeKind
import com.mochyy.mochymusic.modules.graph.Slot
import com.mochyy.mochymusic.modules.graph.SplitNodes
import com.mochyy.mochymusic.modules.graph.SlotView
import com.mochyy.mochymusic.modules.graph.Spot
import com.mochyy.mochymusic.modules.graph.StackRow
import com.mochyy.mochymusic.ui.component.damageBoundary
import com.mochyy.mochymusic.ui.theme.CircleShape
import com.mochyy.mochymusic.ui.utils.HighRefreshWhile
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** everything the canvas hands back to the screen */
internal class GraphActions(
    val moveNode: (String, Spot) -> Unit,
    val removeNode: (Slot) -> Unit,
    val openProfile: () -> Unit,
    val setOffline: (Boolean) -> Unit,
    val addModules: () -> Unit,
    val openPack: (PackRowData) -> Unit,
    val openLoose: () -> Unit,
    val openSlot: (Slot) -> Unit,
    val reorder: (Slot, List<String>) -> Unit,
    val manage: (StackRow) -> Unit,
    val connect: (String, String, String) -> Unit,
    val disconnect: (GraphWire) -> Unit,
    /** a cable let go on empty canvas, or a long press there: the add sheet opens at that spot, filtered when a port started it */
    val addAt: (Spot, Slot?) -> Unit,
    /** stream or download folded out into a node per source, or back */
    val setSplit: (Slot, Boolean) -> Unit,
    /** a quality picked on a split slot's quality node: slot, source, option */
    val pickQuality: (Slot, String, String) -> Unit,
)

@Composable
internal fun GraphCanvas(
    state: GraphEditorState,
    graph: AppGraph,
    spots: Map<String, Spot>,
    slots: Map<Slot, SlotView>,
    offline: Boolean,
    packs: List<PackRowData>,
    looseCount: Int,
    userName: String,
    userAvatar: Any?,
    deleteZoneBottomPx: Float,
    actions: GraphActions,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current.density
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val currentGraph by rememberUpdatedState(graph)
    val currentActions by rememberUpdatedState(actions)
    var hiddenWire by remember { mutableStateOf<GraphWire?>(null) }
    val live = remember(slots) { slots.values.filter { it.live }.map { it.slot }.toSet() }
    // every node with a cable coming in, which is what lights a port as plugged
    val plugged = remember(graph.wires) { graph.wires.map { it.to }.toSet() }
    val lastSpots = remember { mutableMapOf<String, Spot>() }

    // nodes follow the layout only when layout actually changes, so dropping a dragged node never snaps back a frame
    SideEffect {
        spots.forEach { (id, spot) ->
            if (id == state.draggingNode) return@forEach
            val px = Offset(spot.x * density, spot.y * density)
            if (id !in state.nodeSpots || lastSpots[id] != spot) {
                lastSpots[id] = spot
                if (state.nodeSpots[id] != px) state.nodeSpots[id] = px
            }
        }
        state.nodeSpots.keys.filter { it !in spots }.forEach { gone ->
            state.nodeSpots.remove(gone)
            state.nodeSizes.remove(gone)
            lastSpots.remove(gone)
        }
    }
    HighRefreshWhile { state.gesturing || state.draggingNode != null || state.wireDrag != null }

    fun toSpot(world: Offset) = Spot(world.x / density, world.y / density)

    // touch/hold reveals port labels; dragging pulls a cable that snaps only into its compatible input port or card
    fun outputDrag(from: String, socket: String): Modifier = Modifier.pointerInput(from, socket) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            down.consume()
            val slot = GraphRules.slotFor(from, socket)
            state.holdingPortDock = true
            state.focusedSlot = slot
            state.heldNode = null
            var dragging = false
            try {
                val slop = (viewConfiguration.touchSlop / state.zoom).coerceIn(4f * density, 18f * density)
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id }
                    if (change == null || !change.pressed) break
                    var justStarted = false
                    if (!dragging && (change.position - down.position).getDistance() > slop) {
                        val start = state.outSocket(from, socket) ?: break
                        dragging = true
                        justStarted = true
                        val finger = start + (change.position - down.position)
                        state.wireDrag = WireDrag(from, socket, start, finger, null)
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    if (dragging) {
                        val delta = if (justStarted) Offset.Zero else change.positionChange()
                        change.consume()
                        val drag = state.wireDrag ?: continue
                        val finger = drag.finger + delta
                        val target = GraphRules.targetOf(from, socket)?.takeIf { currentGraph.node(it) != null }
                        val snap = target?.takeIf { t ->
                            state.inSocket(t)?.let { (it - finger).getDistance() < 64f * density } == true ||
                                state.nodeRect(t)?.inflate(18f * density)?.contains(finger) == true
                        }
                        if (snap != null && snap != drag.snap) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        state.wireDrag = drag.copy(finger = finger, snap = snap)
                    }
                }
                if (dragging) {
                    val drag = state.wireDrag
                    state.wireDrag = null
                    if (drag != null) {
                        val target = GraphRules.targetOf(drag.from, drag.socket)
                        when {
                            drag.snap != null -> currentActions.connect(drag.from, drag.socket, drag.snap)
                            // a source or quality cable only ever fits its own node, there's nothing new to add for it
                            SplitNodes.parse(target) == null -> currentActions.addAt(toSpot(drag.finger), GraphRules.slotFor(drag.from, drag.socket))
                        }
                    }
                }
            } finally {
                state.holdingPortDock = false
                state.wireDrag = null
            }
        }
    }

    // dragging an input port unplugs an active cable, or pulls a live cable toward its compatible output port when unplugged
    fun inputDrag(node: String): Modifier = Modifier.pointerInput(node) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            down.consume()
            val (parentId, socket) = GraphRules.feederOf(node) ?: return@awaitEachGesture
            state.focusedSlot = SplitNodes.slotOf(node)
            state.heldNode = null
            val existing = currentGraph.wires.firstOrNull { it.to == node && !GraphRules.isLocked(it) }
            var dragging = false
            try {
                val slop = (viewConfiguration.touchSlop / state.zoom).coerceIn(4f * density, 18f * density)
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id }
                    if (change == null || !change.pressed) break
                    var justStarted = false
                    if (!dragging && (change.position - down.position).getDistance() > slop) {
                        dragging = true
                        justStarted = true
                        if (existing != null) {
                            val start = state.outSocket(existing.from, existing.socket) ?: break
                            val port = state.inSocket(node) ?: start
                            hiddenWire = existing
                            state.wireDrag = WireDrag(existing.from, existing.socket, start, port + (change.position - down.position), node, fromInput = false)
                        } else {
                            val start = state.inSocket(node) ?: break
                            state.wireDrag = WireDrag(node, socket, start, start + (change.position - down.position), null, fromInput = true)
                        }
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    if (dragging) {
                        val delta = if (justStarted) Offset.Zero else change.positionChange()
                        change.consume()
                        val drag = state.wireDrag ?: continue
                        val finger = drag.finger + delta
                        val snap = if (drag.fromInput) {
                            parentId.takeIf { p ->
                                currentGraph.node(p) != null && (
                                    state.outSocket(p, socket)?.let { (it - finger).getDistance() < 64f * density } == true ||
                                        state.nodeRect(p)?.inflate(18f * density)?.contains(finger) == true
                                    )
                            }
                        } else {
                            node.takeIf { state.inSocket(it)?.let { p -> (p - finger).getDistance() < 46f * density } == true }
                        }
                        if (snap != null && snap != drag.snap) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        state.wireDrag = drag.copy(finger = finger, snap = snap)
                    }
                }
                if (dragging) {
                    val wire = hiddenWire
                    val drag = state.wireDrag
                    hiddenWire = null
                    state.wireDrag = null
                    if (wire != null) {
                        if (drag?.snap == null) currentActions.disconnect(wire)
                    } else if (drag != null && drag.fromInput && drag.snap != null) {
                        currentActions.connect(drag.snap, socket, node)
                    }
                }
            } finally {
                hiddenWire = null
                state.wireDrag = null
            }
        }
    }

    val worldWidth = ((spots.values.maxOfOrNull { it.x } ?: 0f) + 900f).dp
    val worldHeight = ((spots.values.maxOfOrNull { it.y } ?: 0f) + 1500f).dp

    Box(
        modifier
            .fillMaxSize()
            .onSizeChanged { state.viewport = it }
            .damageBoundary()
            .dotGrid(state)
            .pointerInput(Unit) {
                var lastTap = 0L
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    // a node, its rows and its ports handle their own touches
                    if (down.isConsumed || state.hitNode(down.position) != null) return@awaitEachGesture
                    state.gesturing = true
                    try {
                        val slop = viewConfiguration.touchSlop
                        var outcome = 0 // 0 long press, 1 lifted, 2 moving
                        var movePos = down.position
                        var multiTouch = false
                        withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                            while (true) {
                                val event = awaitPointerEvent()
                                val pressed = event.changes.filter { it.pressed }
                                if (pressed.isEmpty()) { outcome = 1; return@withTimeoutOrNull }
                                if (pressed.size > 1) { multiTouch = true; outcome = 2; return@withTimeoutOrNull }
                                movePos = pressed.first().position
                                if ((movePos - down.position).getDistance() > slop) { outcome = 2; return@withTimeoutOrNull }
                            }
                        }
                        when (outcome) {
                            0 -> {
                                state.heldNode = null
                                state.selectedWire = null
                                currentActions.addAt(toSpot(state.screenToWorld(down.position)), null)
                                // the rest of this press belongs to the sheet that just opened
                                while (awaitPointerEvent().changes.any { it.pressed }) Unit
                            }
                            1 -> {
                                val now = down.uptimeMillis
                                if (now - lastTap < 320) {
                                    // a second tap: back to 100 % here, or everything in view if it already is
                                    scope.launch {
                                        if (state.zoom < 0.95f) {
                                            val world = state.screenToWorld(down.position)
                                            state.animateTo(down.position - world, 1f)
                                        } else state.frameAll()
                                    }
                                    lastTap = 0L
                                } else {
                                    lastTap = now
                                    state.heldNode = null
                                    val picked = state.wireAt(state.screenToWorld(down.position), currentGraph.wires, density)
                                    state.selectedWire = picked
                                    state.focusedSlot = picked?.let { Slot.fromNodeId(it.to) }
                                }
                            }
                            else -> {
                                state.selectedWire = null
                                state.heldNode = null
                                if (!multiTouch) state.pan += (movePos - down.position)
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val pressed = event.changes.filter { it.pressed }
                                    if (pressed.isEmpty()) break
                                    if (pressed.size > 1) {
                                        state.zoomAround(event.calculateCentroid(useCurrent = true), event.calculateZoom())
                                        state.pan += event.calculatePan()
                                    } else {
                                        state.pan += pressed.first().positionChange()
                                    }
                                    event.changes.forEach { it.consume() }
                                }
                            }
                        }
                    } finally {
                        state.gesturing = false
                    }
                }
            },
    ) {
        Box(
            Modifier
                .wrapContentSize(Alignment.TopStart, unbounded = true)
                .size(worldWidth, worldHeight)
                .graphicsLayer {
                    transformOrigin = TransformOrigin(0f, 0f)
                    translationX = state.pan.x
                    translationY = state.pan.y
                    scaleX = state.zoom
                    scaleY = state.zoom
                },
        ) {
            Spacer(
                Modifier
                    .matchParentSize()
                    .graphWires(state, { currentGraph.wires.filterNot { it == hiddenWire } }, { live }, { offline }),
            )
            for (node in graph.nodes) {
                key(node.id) {
                    val slot = node.slot
                    Box(
                        Modifier
                            .zIndex(if (state.draggingNode == node.id || state.heldNode == node.id) 10f else 0f)
                            .offset { state.nodeSpots[node.id]?.let { IntOffset(it.x.roundToInt(), it.y.roundToInt()) } ?: IntOffset.Zero },
                    ) {
                        GraphNode(
                            id = node.id,
                            state = state,
                            deleteZoneBottomPx = deleteZoneBottomPx,
                            onTap = when (node.kind) {
                                NodeKind.User -> actions.openProfile
                                NodeKind.Slot -> slot?.let { s -> { actions.openSlot(s) } }
                                NodeKind.Source -> SplitNodes.parse(node.id)?.let { (s, id) ->
                                    {
                                        val row = slots[s]?.rows?.firstOrNull { it.id == id }
                                        if (row?.moduleId != null) actions.manage(row) else actions.openSlot(s)
                                    }
                                }
                                else -> null
                            },
                            onMoved = { world ->
                                val snapped = snapToGrid(toSpot(world))
                                state.nodeSpots[node.id] = Offset(snapped.x * density, snapped.y * density)
                                currentActions.moveNode(node.id, snapped)
                            },
                            onDelete = slot?.let { s -> { actions.removeNode(s) } },
                        ) { header, holder ->
                            when (node.kind) {
                                NodeKind.User -> UserNodeFace(userName, userAvatar, header, holder, state)
                                NodeKind.Mode -> ModeNodeFace(offline, actions.setOffline, header, holder, state)
                                NodeKind.Packs -> PacksNodeFace(
                                    packs, looseCount, offline, plugged, actions.addModules, actions.openPack, actions.openLoose,
                                    socketDrag = { socket -> outputDrag(GraphRules.PacksId, socket) },
                                    header = header, holder = holder, state = state,
                                )
                                NodeKind.Slot -> slot?.let { s ->
                                    slots[s]?.let { view ->
                                        SlotNodeFace(
                                            view, offline, plugged,
                                            onOpenSheet = { actions.openSlot(s) },
                                            onReorder = { actions.reorder(s, it) },
                                            onManage = actions.manage,
                                            onSplit = { on -> actions.setSplit(s, on) },
                                            socketDrag = { socket -> outputDrag(s.nodeId, socket) },
                                            inputDrag = inputDrag(s.nodeId),
                                            header = header, holder = holder, state = state,
                                        )
                                    }
                                }
                                NodeKind.Source -> SplitNodes.parse(node.id)?.let { (s, id) ->
                                    val view = slots[s] ?: return@let
                                    val row = view.rows.firstOrNull { it.id == id } ?: return@let
                                    SourceNodeFace(
                                        node.id, s, row, view.live, offline && s.online, plugged,
                                        hasQuality = id in view.qualities,
                                        inputDrag = inputDrag(node.id),
                                        qualityDrag = outputDrag(node.id, SplitNodes.QualitySocket),
                                        header = header, holder = holder, state = state,
                                    )
                                }
                                NodeKind.Quality -> SplitNodes.parse(node.id)?.let { (s, id) ->
                                    val view = slots[s] ?: return@let
                                    val quality = view.qualities[id] ?: return@let
                                    QualityNodeFace(
                                        node.id, s, view.rows.firstOrNull { it.id == id }?.name ?: id, quality, view.live,
                                        onPick = { option -> actions.pickQuality(s, id, option) },
                                        inputDrag = inputDrag(node.id),
                                        header = header, holder = holder, state = state,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            state.selectedWire?.let { wire -> CutBadge(state, wire, density) { actions.disconnect(wire); state.selectedWire = null } }
        }
    }
}

// the picked cable's cut pill, sitting on the middle of its curve
@Composable
private fun CutBadge(state: GraphEditorState, wire: GraphWire, density: Float, onCut: () -> Unit) {
    Box(
        Modifier
            .offset {
                val from = state.outSocket(wire.from, wire.socket) ?: Offset.Zero
                val to = state.inSocket(wire.to) ?: Offset.Zero
                val mid = wirePoint(from, to, 0.5f, density)
                IntOffset((mid.x - 15f * density).roundToInt(), (mid.y - 15f * density).roundToInt())
            }
            .size(30.dp)
            .clip(CircleShape)
            .background(GraphColors.Delete)
            .clickable(onClick = onCut)
            .drawWithCache {
                val c = GraphColors.DeleteInk
                val s = 6.5.dp.toPx()
                onDrawBehind {
                    drawLine(c, center - Offset(s, s), center + Offset(s, s), 2.dp.toPx(), StrokeCap.Round)
                    drawLine(c, center - Offset(s, -s), center + Offset(s, -s), 2.dp.toPx(), StrokeCap.Round)
                }
            },
    )
}

// node spots land on an 8 dp grid inside the canvas's positive hit-test space so nothing ever drops out of reach
private fun snapToGrid(spot: Spot): Spot = Spot(
    ((spot.x / 8f).roundToInt() * 8f).coerceAtLeast(16f),
    ((spot.y / 8f).roundToInt() * 8f).coerceAtLeast(16f),
)

// the dots: one small tile repeated by a shader, moved and scaled with the camera in draw so panning never recomposes
private fun Modifier.dotGrid(state: GraphEditorState): Modifier = drawWithCache {
    val step = 24.dp.toPx().roundToInt().coerceAtLeast(8)
    val bitmap = android.graphics.Bitmap.createBitmap(step, step, android.graphics.Bitmap.Config.ARGB_8888)
    android.graphics.Canvas(bitmap).drawCircle(
        step / 2f, step / 2f, 1.2.dp.toPx(),
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = GraphColors.Dot.toArgb() },
    )
    val shader = android.graphics.BitmapShader(bitmap, android.graphics.Shader.TileMode.REPEAT, android.graphics.Shader.TileMode.REPEAT)
    val brush = ShaderBrush(shader)
    val matrix = android.graphics.Matrix()
    onDrawBehind {
        drawRect(GraphColors.Canvas)
        matrix.setScale(state.zoom, state.zoom)
        matrix.postTranslate(state.pan.x, state.pan.y)
        shader.setLocalMatrix(matrix)
        drawRect(brush)
    }
}
