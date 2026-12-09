// the node cards on the app manager's canvas: rectangular ports, fade-on-focus labels, offline mochy morph, compact stacks and hold-to-delete

package com.mochyy.mochymusic.ui.screens.settings.appmanager

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.modules.graph.GraphRules
import com.mochyy.mochymusic.modules.graph.Slot
import com.mochyy.mochymusic.modules.graph.SplitNodes
import com.mochyy.mochymusic.modules.graph.SlotView
import com.mochyy.mochymusic.modules.graph.StackRow
import com.mochyy.mochymusic.ui.theme.CircleShape
import com.mochyy.mochymusic.ui.theme.InterFontFamily
import com.mochyy.mochymusic.ui.theme.RoundedCornerShape

// shared width for the left spine so user, mode and modulepack/mochy align cleanly
internal val LeftColumnWidth = 256.dp
internal val SlotCardWidth = 236.dp
private const val MaxInlineRows = 2

/** where a node's own corner is, so its ports can report where they sit inside it */
internal class NodeCoords {
    var coords: LayoutCoordinates? = null
}

/** a node on the canvas: tap opens it, hold pops up delete (for removable slots), drag moves it or drops it into delete */
@Composable
internal fun GraphNode(
    id: String,
    state: GraphEditorState,
    deleteZoneBottomPx: Float,
    onTap: (() -> Unit)?,
    onMoved: (Offset) -> Unit,
    onDelete: (() -> Unit)?,
    content: @Composable (header: Modifier, holder: NodeCoords) -> Unit,
) {
    val holder = remember { NodeCoords() }
    val haptic = LocalHapticFeedback.current
    val removable = state.isRemovable(id)
    val slot = SplitNodes.slotOf(id)

    val currentDeleteBottom by rememberUpdatedState(deleteZoneBottomPx)
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnMoved by rememberUpdatedState(onMoved)
    val currentOnDelete by rememberUpdatedState(onDelete)

    // key strictly on id so recompositions while holding or dragging never cancel the active gesture
    val drag = Modifier.pointerInput(id) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val childConsumedDown = down.isConsumed
            val slop = (viewConfiguration.touchSlop / state.zoom).coerceAtLeast(4f)
            var outcome = 0 // 0 held, 1 tapped, 2 dragging, -1 cancelled
            var lastPos = down.position
            withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id }
                    if (change == null || !change.pressed) {
                        outcome = 1
                        return@withTimeoutOrNull
                    }
                    lastPos = change.position
                    if (event.changes.count { it.pressed } > 1) {
                        outcome = -1
                        return@withTimeoutOrNull
                    }
                    if ((change.position - down.position).getDistance() > slop) {
                        change.consume()
                        outcome = 2
                        return@withTimeoutOrNull
                    }
                }
            }
            if (outcome == -1) return@awaitEachGesture
            if (outcome == 1) {
                state.heldNode = null
                state.selectedWire = null
                state.focusedSlot = slot
                // only fire card tap when no child row or button already claimed the press
                if (!childConsumedDown) currentOnTap?.invoke()
                return@awaitEachGesture
            }
            if (outcome == 0) {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                state.selectedWire = null
                state.focusedSlot = slot
                if (removable) state.heldNode = id
                // wait on initial pass so lifting to tap delete never fires a child row's click
                var startedDrag = false
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id }
                    if (change == null || !change.pressed) {
                        change?.consume()
                        break
                    }
                    lastPos = change.position
                    if ((change.position - down.position).getDistance() > slop) {
                        change.consume()
                        startedDrag = true
                        break
                    }
                }
                if (!startedDrag) return@awaitEachGesture
            }
            // dragging the node: apply the initial move past slop immediately so motion tracks cleanly
            state.heldNode = null
            state.selectedWire = null
            state.draggingNode = id
            state.focusedSlot = slot
            var dragSuccess = false
            try {
                val initialDelta = lastPos - down.position
                if (initialDelta != Offset.Zero) {
                    state.nodeSpots[id] = (state.nodeSpots[id] ?: Offset.Zero) + initialDelta
                }
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id }
                    if (change == null || !change.pressed) {
                        change?.consume()
                        dragSuccess = true
                        break
                    }
                    val delta = change.positionChange()
                    change.consume()
                    if (delta != Offset.Zero) {
                        val nextSpot = (state.nodeSpots[id] ?: Offset.Zero) + delta
                        state.nodeSpots[id] = nextSpot
                        if (removable) {
                            val screenY = state.worldToScreen(nextSpot + change.position).y
                            val over = screenY < currentDeleteBottom
                            if (over != state.overDeleteZone) {
                                state.overDeleteZone = over
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        }
                    }
                }
            } finally {
                val dropDelete = dragSuccess && removable && state.overDeleteZone
                val finalSpot = state.nodeSpots[id]
                state.overDeleteZone = false
                if (dropDelete) {
                    state.draggingNode = null
                    currentOnDelete?.invoke()
                } else {
                    if (finalSpot != null) currentOnMoved(finalSpot)
                    state.draggingNode = null
                }
            }
        }
    }

    val isHeldOrDragged = state.draggingNode == id || state.heldNode == id
    val isOverDelete = state.draggingNode == id && state.overDeleteZone
    val wireDrag = state.wireDrag
    val dimForCompat = wireDrag != null && !isCompatibleNode(id, wireDrag)
    val scale by animateFloatAsState(
        when {
            isOverDelete -> 0.90f
            isHeldOrDragged -> 1.03f
            else -> 1f
        },
        spring(dampingRatio = 0.75f, stiffness = 500f),
        label = "nodeScale",
    )
    val nodeAlpha by animateFloatAsState(
        when {
            isOverDelete -> 0.55f
            dimForCompat -> 0.34f
            else -> 1f
        },
        tween(160),
        label = "nodeAlpha",
    )

    Box(
        Modifier
            .onPlaced { holder.coords = it }
            .onSizeChanged { state.nodeSizes[id] = it }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = nodeAlpha
            },
    ) { content(drag, holder) }
}

// true when this node owns or can accept the cable currently being dragged
private fun isCompatibleNode(nodeId: String, drag: WireDrag): Boolean {
    if (nodeId == drag.from) return true
    if (drag.fromInput) return nodeId == GraphRules.feederOf(drag.from)?.first
    return GraphRules.targetOf(drag.from, drag.socket) == nodeId
}

/** a horizontal rectangular spine port connecting user -> mode -> modulepack/mochy */
@Composable
internal fun SpinePort(key: String, holder: NodeCoords, state: GraphEditorState, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(width = 24.dp, height = 6.dp)
            .onPlaced { coords ->
                val node = holder.coords ?: return@onPlaced
                val center = node.localPositionOf(coords, Offset(coords.size.width / 2f, coords.size.height / 2f))
                if (state.sockets[key] != center) state.sockets[key] = center
            }
            .clip(RoundedCornerShape(3.dp))
            .background(GraphColors.Flow),
    )
}

/** a vertical rectangular node port; grows and lights up when a compatible cable is being dragged */
@Composable
internal fun RectPort(
    key: String,
    holder: NodeCoords,
    state: GraphEditorState,
    color: Color,
    compatible: Boolean = false,
    modifier: Modifier = Modifier,
    width: Dp = 8.dp,
    height: Dp = 18.dp,
    touchWidth: Dp = 28.dp,
    touchHeight: Dp = 28.dp,
    contentAlignment: Alignment = Alignment.Center,
    drag: Modifier = Modifier,
) {
    val scale by animateFloatAsState(if (compatible) 1.28f else 1f, spring(dampingRatio = 0.7f, stiffness = 500f), label = "portScale")
    Box(
        modifier
            .size(width = touchWidth, height = touchHeight)
            .then(drag),
        contentAlignment = contentAlignment,
    ) {
        Box(
            Modifier
                .onPlaced { coords ->
                    val node = holder.coords ?: return@onPlaced
                    val center = node.localPositionOf(coords, Offset(coords.size.width / 2f, coords.size.height / 2f))
                    if (state.sockets[key] != center) state.sockets[key] = center
                }
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .size(width = width, height = height)
                .clip(RoundedCornerShape(3.dp))
                .background(color),
        )
    }
}

@Composable
internal fun NodeCard(width: Dp, modifier: Modifier = Modifier, dim: Boolean = false, content: @Composable () -> Unit) {
    Column(
        modifier
            .width(width)
            .graphicsLayer { alpha = if (dim) 0.50f else 1f }
            .clip(RoundedCornerShape(20.dp))
            .background(GraphColors.Card)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

@Composable
internal fun NodeTitle(title: String, caption: String?, modifier: Modifier = Modifier, trailing: @Composable () -> Unit = {}) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (caption != null) Text(caption, fontFamily = InterFontFamily, fontSize = 11.sp, color = GraphColors.Soft, maxLines = 1)
        }
        trailing()
    }
}

/** the + row at the bottom of modulepack or an empty slot */
@Composable
internal fun AddMoreRow(onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(36.dp).clip(RoundedCornerShape(11.dp)).background(GraphColors.Row).clickable(onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("+", fontFamily = InterFontFamily, fontWeight = FontWeight.Light, fontSize = 18.sp, color = GraphColors.Soft)
        Text(
            stringResource(R.string.graph_add_more),
            fontFamily = InterFontFamily, fontSize = 12.sp, color = GraphColors.Soft,
            modifier = Modifier.weight(1f).padding(end = 16.dp),
            textAlign = TextAlign.Center,
        )
    }
}

// borderless matte toggle matching the mode card: dark track, soft grey sliding thumb, white active label
@Composable
private fun ModeSegmented(offline: Boolean, onOffline: (Boolean) -> Unit) {
    val selected = if (offline) 0 else 1
    val options = listOf(stringResource(R.string.graph_mode_offline), stringResource(R.string.graph_mode_online))
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .height(36.dp)
            .clip(CircleShape)
            .background(GraphColors.Row)
            .padding(3.dp),
    ) {
        val segment = maxWidth / 2
        val offset by animateDpAsState(segment * selected, spring(dampingRatio = 0.82f, stiffness = 520f), label = "mode")
        Box(
            Modifier
                .offset(x = offset)
                .width(segment)
                .fillMaxHeight()
                .clip(CircleShape)
                .background(GraphColors.PillThumb),
        )
        Row(Modifier.fillMaxWidth().fillMaxHeight()) {
            options.forEachIndexed { index, label ->
                val ink by animateColorAsState(if (index == selected) Color.White else GraphColors.Soft, tween(160), label = "modeInk")
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .clickable(remember { MutableInteractionSource() }, null) { onOffline(index == 0) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = ink, maxLines = 1)
                }
            }
        }
    }
}

// ---- the nodes themselves ----

@Composable
internal fun UserNodeFace(name: String, avatar: Any?, header: Modifier, holder: NodeCoords, state: GraphEditorState) {
    Column(header.widthIn(min = LeftColumnWidth), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(76.dp).clip(CircleShape).background(GraphColors.Row)) {
                if (avatar != null) AsyncImage(avatar, null, contentScale = ContentScale.Crop, modifier = Modifier.size(76.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column {
                Text(stringResource(R.string.graph_user), fontFamily = InterFontFamily, fontWeight = FontWeight.Black, fontSize = 42.sp, lineHeight = 42.sp, color = Color(0xFF9A9AA0))
                Text(name, fontFamily = InterFontFamily, fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 26.sp, color = Color(0xFF5E5E64), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.height(10.dp))
        SpinePort(state.outKey(GraphRules.UserId, GraphRules.Out), holder, state)
    }
}

@Composable
internal fun ModeNodeFace(offline: Boolean, onOffline: (Boolean) -> Unit, header: Modifier, holder: NodeCoords, state: GraphEditorState) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        SpinePort(state.inKey(GraphRules.ModeId), holder, state)
        NodeCard(LeftColumnWidth, modifier = header) {
            NodeTitle(stringResource(R.string.graph_mode), null) {
                Image(painterResource(R.drawable.ic_mochy_mark), null, modifier = Modifier.size(20.dp))
            }
            ModeSegmented(offline = offline, onOffline = onOffline)
        }
        SpinePort(state.outKey(GraphRules.ModeId, GraphRules.Out), holder, state)
    }
}

/** one installed pack as the packs node lists it */
internal data class PackRowData(val id: String, val name: String, val icon: String?, val summary: String, val complete: Boolean, val on: Boolean)

@Composable
internal fun PacksNodeFace(
    packs: List<PackRowData>,
    looseCount: Int,
    offline: Boolean,
    plugged: Set<String>,
    onAddModules: () -> Unit,
    onOpenPack: (PackRowData) -> Unit,
    onOpenLoose: () -> Unit,
    socketDrag: (String) -> Modifier,
    header: Modifier,
    holder: NodeCoords,
    state: GraphEditorState,
) {
    val ports = Slot.TopLevel.map { slot -> DockPort(slot.wire, stringResource(slot.shortLabel), slot) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            SpinePort(state.inKey(GraphRules.PacksId), holder, state)
            NodeCard(LeftColumnWidth, modifier = header) {
                // switches smoothly from Modulepack to Mochy when Offline mode is active
                AnimatedContent(
                    targetState = offline,
                    transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(150)) },
                    label = "offlineMorph",
                ) { isOffline ->
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (isOffline) {
                            NodeTitle(stringResource(R.string.graph_mochy), stringResource(R.string.graph_mochy_offline_caption)) {
                                Image(painterResource(R.drawable.ic_mochy_mark), null, modifier = Modifier.size(20.dp))
                            }
                            OfflineMochyRow()
                        } else {
                            NodeTitle(stringResource(R.string.graph_packs), null)
                            packs.forEach { pack -> PackRow(pack, onClick = { onOpenPack(pack) }) }
                            if (looseCount > 0) {
                                PackRow(
                                    PackRowData("loose", stringResource(R.string.graph_loose_modules), null, pluralCount(looseCount), complete = false, on = true),
                                    onClick = onOpenLoose,
                                    showStatus = false,
                                )
                            }
                            AddMoreRow(onAddModules)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.width(6.dp))
        PortDock(GraphRules.PacksId, ports, offline, plugged, socketDrag, holder, state, labelGap = 8.dp)
    }
}

/** one output port on a node's dock: the socket it sends down, the word beside it, and the slot its cable belongs to */
internal class DockPort(val socket: String, val label: String, val slot: Slot)

// tidy rectangular port dock: labels stay hidden at rest and smoothly fade in on hold, focus or a cable that fits
@Composable
private fun PortDock(
    owner: String,
    ports: List<DockPort>,
    offline: Boolean,
    plugged: Set<String>,
    socketDrag: (String) -> Modifier,
    holder: NodeCoords,
    state: GraphEditorState,
    labelGap: Dp = 6.dp,
) {
    val activeFocus = state.activeFocusSlot()
    val ownerSlot = SplitNodes.slotOf(owner)
    val wireDrag = state.wireDrag
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(
            Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(GraphColors.PortDock)
                .padding(vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            ports.forEach { port ->
                val target = GraphRules.targetOf(owner, port.socket)
                val compatible = wireDrag?.fitsOutput(owner, port.socket) == true
                val color = GraphColors.of(port.slot)
                RectPort(
                    key = state.outKey(owner, port.socket),
                    holder = holder,
                    state = state,
                    color = when {
                        compatible -> color
                        offline && port.slot.online -> GraphColors.PortIdle.copy(alpha = 0.35f)
                        target in plugged -> color
                        else -> color.copy(alpha = 0.35f)
                    },
                    compatible = compatible,
                    width = 8.dp,
                    height = 14.dp,
                    touchWidth = 28.dp,
                    touchHeight = 26.dp,
                    drag = socketDrag(port.socket),
                )
            }
        }
        Box(Modifier.width(0.dp).wrapContentWidth(Alignment.Start, unbounded = true)) {
            Column(Modifier.padding(start = labelGap)) {
                ports.forEach { port ->
                    val showText = state.holdingPortDock || activeFocus == port.slot || (ownerSlot != null && activeFocus == ownerSlot) || wireDrag?.slot == port.slot
                    PortFadeLabel(port.label, visible = showText, height = 26.dp)
                }
            }
        }
    }
}

// clean fade-only label beside a rectangular port; alpha is read in graphicsLayer so it stays smooth
@Composable
private fun PortFadeLabel(text: String, visible: Boolean, height: Dp) {
    val labelAlpha by animateFloatAsState(if (visible) 1f else 0f, tween(180), label = "portText")
    Box(
        Modifier
            .height(height)
            .graphicsLayer { alpha = labelAlpha },
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            text,
            fontFamily = InterFontFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 10.sp,
            color = Color.White.copy(alpha = 0.85f),
            maxLines = 1,
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(GraphColors.PortDock.copy(alpha = 0.92f))
                .padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun OfflineMochyRow() {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(11.dp)).background(GraphColors.Row).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(28.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF2D2D33)), contentAlignment = Alignment.Center) {
            Image(painterResource(R.drawable.ic_mochy_mark), null, modifier = Modifier.size(16.dp))
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.graph_mochy_local_row), fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(stringResource(R.string.graph_mochy_local_desc), fontFamily = InterFontFamily, fontSize = 10.sp, color = GraphColors.Soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(stringResource(R.string.graph_mochy_local_badge), fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 10.sp, color = GraphColors.Complete)
    }
}

@Composable
private fun pluralCount(count: Int): String = androidx.compose.ui.res.pluralStringResource(R.plurals.graph_loose_count, count, count)

@Composable
private fun PackRow(pack: PackRowData, onClick: () -> Unit, showStatus: Boolean = true) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(11.dp)).background(GraphColors.Row).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        com.mochyy.mochymusic.ui.screens.settings.modules.ModuleLogo(pack.id, pack.name, size = 28, art = pack.icon)
        Spacer(Modifier.width(9.dp))
        Column(Modifier.weight(1f)) {
            Text(pack.name, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(pack.summary, fontFamily = InterFontFamily, fontSize = 10.sp, color = GraphColors.Soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (showStatus) {
            Text(
                stringResource(
                    when {
                        !pack.on -> R.string.stack_off
                        pack.complete -> R.string.graph_pack_complete
                        else -> R.string.graph_pack_partial
                    },
                ),
                fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 10.sp,
                color = when {
                    !pack.on -> GraphColors.Soft
                    pack.complete -> GraphColors.Complete
                    else -> GraphColors.Partial
                },
            )
        }
    }
}

@Composable
internal fun SlotNodeFace(
    view: SlotView,
    offline: Boolean,
    plugged: Set<String>,
    onOpenSheet: () -> Unit,
    onReorder: (List<String>) -> Unit,
    onManage: (StackRow) -> Unit,
    onSplit: (Boolean) -> Unit,
    socketDrag: (String) -> Modifier,
    inputDrag: Modifier,
    header: Modifier,
    holder: NodeCoords,
    state: GraphEditorState,
) {
    val slot = view.slot
    val offlineDim = offline && slot.online
    val caption = when {
        !view.live -> stringResource(R.string.graph_unplugged)
        offlineDim -> stringResource(R.string.graph_offline)
        slot.switchOnly -> stringResource(R.string.graph_on)
        view.split -> pluralStringResource(R.plurals.graph_split_sources, view.rows.size, view.rows.size)
        view.rows.isEmpty() -> stringResource(R.string.graph_empty)
        view.rows.size == 1 -> stringResource(R.string.graph_installed)
        else -> pluralStringResource(R.plurals.graph_stacked, view.rows.size, view.rows.size)
    }
    val wireDrag = state.wireDrag
    val inputCompatible = wireDrag != null && !wireDrag.fromInput && GraphRules.targetOf(wireDrag.from, wireDrag.socket) == slot.nodeId
    val inputColor = when {
        inputCompatible -> GraphColors.of(slot)
        view.live && !offlineDim -> GraphColors.of(slot)
        else -> GraphColors.PortIdle
    }
    // a split slot sends a cable to each source as well as to its child slots
    val ports = slot.children.map { DockPort(it.wire, stringResource(it.socketLabel), it) } +
        if (view.split) view.rows.map { DockPort(it.id, it.name, slot) } else emptyList()

    Row(verticalAlignment = Alignment.CenterVertically) {
        // left rectangular input port docked cleanly against the card with a generous touch target
        RectPort(
            key = state.inKey(slot.nodeId),
            holder = holder,
            state = state,
            color = inputColor,
            compatible = inputCompatible,
            width = 8.dp,
            height = 20.dp,
            touchWidth = 30.dp,
            touchHeight = 44.dp,
            contentAlignment = Alignment.CenterEnd,
            drag = inputDrag,
        )
        Spacer(Modifier.width(4.dp))
        NodeCard(SlotCardWidth, modifier = header, dim = !view.live || offlineDim) {
            NodeTitle(stringResource(slot.title), caption) {
                if (slot.splittable) {
                    SplitToggle(view.split, GraphColors.of(slot)) { onSplit(!view.split) }
                    Spacer(Modifier.width(6.dp))
                }
                if (!slot.switchOnly) AddButton(onOpenSheet)
            }
            if (slot.switchOnly) {
                Text(stringResource(slot.hint), fontFamily = InterFontFamily, fontSize = 11.sp, lineHeight = 14.sp, color = GraphColors.Soft, maxLines = 3, overflow = TextOverflow.Ellipsis)
            } else {
                SlotRowsPreview(view, onOpenSheet, onReorder, onManage)
            }
        }
        if (ports.isNotEmpty()) {
            Spacer(Modifier.width(6.dp))
            PortDock(slot.nodeId, ports, offline, plugged, socketDrag, holder, state)
        }
    }
}

// the round plus on a card's title, opening its sheet
@Composable
private fun AddButton(onClick: () -> Unit) {
    Box(
        Modifier
            .size(26.dp)
            .clip(CircleShape)
            .background(GraphColors.Row)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(R.drawable.add), stringResource(R.string.graph_add_more), tint = GraphColors.Soft, modifier = Modifier.size(14.dp))
    }
}

// the first rows of a slot's stack, a "+n more" pill for the rest, or the add row when it's empty
@Composable
private fun SlotRowsPreview(view: SlotView, onOpenSheet: () -> Unit, onReorder: (List<String>) -> Unit, onManage: (StackRow) -> Unit) {
    val visibleRows = remember(view.rows) { view.rows.take(MaxInlineRows) }
    val hiddenCount = (view.rows.size - visibleRows.size).coerceAtLeast(0)
    if (visibleRows.isEmpty()) {
        AddMoreRow(onOpenSheet)
        return
    }
    StackList(
        rows = visibleRows,
        ordered = view.slot.ordered,
        onReorder = { reordered -> onReorder(reordered + view.rows.drop(MaxInlineRows).map { it.id }) },
        onTap = { onOpenSheet() },
        compact = true,
        trailing = { row ->
            if (row.moduleId != null) {
                Text(
                    stringResource(R.string.graph_manage),
                    fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 10.sp, color = GraphColors.Manage,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { onManage(row) }.padding(horizontal = 6.dp, vertical = 5.dp),
                )
            }
        },
    )
    if (hiddenCount > 0) {
        Text(
            stringResource(R.string.graph_more_rows, hiddenCount),
            fontFamily = InterFontFamily, fontWeight = FontWeight.Medium, fontSize = 11.sp, color = GraphColors.Soft,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(9.dp))
                .background(GraphColors.Row.copy(alpha = 0.65f))
                .clickable(onClick = onOpenSheet)
                .padding(vertical = 5.dp),
            textAlign = TextAlign.Center,
        )
    }
}

// short 1-word label on a port when held or focused, keeping the canvas airy
private val Slot.shortLabel: Int
    get() = when (this) {
        Slot.Home -> R.string.graph_port_home
        Slot.Covers -> R.string.graph_port_covers
        Slot.Artist -> R.string.graph_port_artist
        Slot.Accounts -> R.string.graph_port_accounts
        else -> socketLabel
    }

// the short word on a child port, like sync, import, banner or bio
private val Slot.socketLabel: Int
    get() = when (this) {
        Slot.Sync -> R.string.graph_socket_sync
        Slot.Import -> R.string.graph_socket_import
        Slot.Picks -> R.string.graph_socket_picks
        Slot.ArtistPhoto -> R.string.graph_socket_photos
        Slot.ArtistBanner -> R.string.graph_socket_banner
        Slot.ArtistMotion -> R.string.graph_socket_video
        Slot.ArtistBadge -> R.string.graph_socket_badge
        Slot.ArtistBio -> R.string.graph_socket_bio
        Slot.AlbumInfo -> R.string.graph_socket_album
        else -> title
    }
