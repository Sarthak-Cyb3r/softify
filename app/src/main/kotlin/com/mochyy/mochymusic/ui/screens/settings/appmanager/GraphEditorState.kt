// the node editor's live state: the camera, where every node and port is, the cable under the finger, the held node and the delete target; read in layout or draw

package com.mochyy.mochymusic.ui.screens.settings.appmanager

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.util.lerp
import com.mochyy.mochymusic.modules.graph.GraphRules
import com.mochyy.mochymusic.modules.graph.GraphWire
import com.mochyy.mochymusic.modules.graph.Slot
import com.mochyy.mochymusic.modules.graph.SplitNodes

/** a cable being dragged out of a port: either from an output toward [snap] input, or from an input ([fromInput]) back to its compatible output */
internal data class WireDrag(
    val from: String,
    val socket: String,
    val start: Offset,
    val finger: Offset,
    val snap: String?,
    val fromInput: Boolean = false,
) {
    /** the slot whose port type this cable belongs to */
    val slot: Slot? get() = SplitNodes.slotOf(if (fromInput) from else GraphRules.targetOf(from, socket))

    /** whether the output port [socket] on [owner] is where this cable, pulled back from an input, can plug in */
    fun fitsOutput(owner: String, socket: String): Boolean = fromInput && GraphRules.targetOf(owner, socket) == from
}

@Stable
internal class GraphEditorState(private val density: Float) {
    // the world's corner on screen and how big it's drawn
    var pan by mutableStateOf(Offset.Zero)
    var zoom by mutableFloatStateOf(1f)
    var viewport by mutableStateOf(IntSize.Zero)

    /** each node's corner in world px: from the layout, or under the finger while it's dragged */
    val nodeSpots = mutableStateMapOf<String, Offset>()
    val nodeSizes = mutableStateMapOf<String, IntSize>()

    /** each port's centre from its node's corner */
    val sockets = mutableStateMapOf<String, Offset>()

    var draggingNode by mutableStateOf<String?>(null)
    var heldNode by mutableStateOf<String?>(null)
    var overDeleteZone by mutableStateOf(false)
    var focusedSlot by mutableStateOf<Slot?>(null)
    var holdingPortDock by mutableStateOf(false)
    var wireDrag by mutableStateOf<WireDrag?>(null)
    var selectedWire by mutableStateOf<GraphWire?>(null)
    var gesturing by mutableStateOf(false)
    var showMinimap by mutableStateOf(true)

    fun isRemovable(nodeId: String?): Boolean = Slot.fromNodeId(nodeId) != null

    /** the slot currently highlighted by a wire drag, selected wire, held/dragged node or initial focus */
    fun activeFocusSlot(): Slot? =
        wireDrag?.slot
            ?: selectedWire?.let { SplitNodes.slotOf(it.to) }
            ?: SplitNodes.slotOf(draggingNode)
            ?: SplitNodes.slotOf(heldNode)
            ?: focusedSlot

    /** the one removable node targeted by the top delete popup, if any */
    fun deletableNode(): String? =
        draggingNode?.takeIf(::isRemovable) ?: heldNode?.takeIf(::isRemovable)

    fun outKey(node: String, socket: String) = "$node|$socket"
    fun inKey(node: String) = "$node|in"

    fun outSocket(node: String, socket: String): Offset? = nodeSpots[node]?.let { spot -> sockets[outKey(node, socket)]?.let { spot + it } }
    fun inSocket(node: String): Offset? = nodeSpots[node]?.let { spot -> sockets[inKey(node)]?.let { spot + it } }

    fun screenToWorld(p: Offset): Offset = (p - pan) / zoom
    fun worldToScreen(p: Offset): Offset = p * zoom + pan

    /** zooms keeping the world point under [screenPoint] where it is, the way a pinch feels */
    fun zoomAround(screenPoint: Offset, factor: Float) {
        val next = (zoom * factor).coerceIn(MinZoom, MaxZoom)
        val world = screenToWorld(screenPoint)
        zoom = next
        pan = screenPoint - world * next
    }

    /** a node's bounding box in world px, if placed and measured */
    fun nodeRect(id: String): Rect? {
        val spot = nodeSpots[id] ?: return null
        val size = nodeSizes[id] ?: return null
        return Rect(spot, androidx.compose.ui.geometry.Size(size.width.toFloat(), size.height.toFloat()))
    }

    /** the node under a screen point, for gestures that only belong to empty canvas */
    fun hitNode(screen: Offset): String? {
        val world = screenToWorld(screen)
        return nodeSpots.keys.firstOrNull { id ->
            nodeRect(id)?.inflate(8f * density)?.contains(world) == true
        }
    }

    /** every node together, in world px */
    fun worldBounds(): Rect? {
        if (nodeSpots.isEmpty()) return null
        var left = Float.MAX_VALUE
        var top = Float.MAX_VALUE
        var right = -Float.MAX_VALUE
        var bottom = -Float.MAX_VALUE
        nodeSpots.forEach { (id, spot) ->
            val size = nodeSizes[id] ?: IntSize(0, 0)
            left = minOf(left, spot.x)
            top = minOf(top, spot.y)
            right = maxOf(right, spot.x + size.width)
            bottom = maxOf(bottom, spot.y + size.height)
        }
        return Rect(left, top, right, bottom)
    }

    /** the pan and zoom that show [rect] whole, with room around it, never past 100 % */
    fun framing(rect: Rect, margin: Float = 36f * density, topRoom: Float = 96f * density): Pair<Offset, Float> {
        val w = viewport.width.toFloat().coerceAtLeast(1f)
        val h = (viewport.height - topRoom).coerceAtLeast(1f)
        val z = minOf((w - margin * 2) / rect.width.coerceAtLeast(1f), (h - margin * 2) / rect.height.coerceAtLeast(1f)).coerceIn(MinZoom, 1f)
        val center = rect.center
        val target = Offset(w / 2f, topRoom + h / 2f) - center * z
        return target to z
    }

    suspend fun animateTo(targetPan: Offset, targetZoom: Float) {
        val fromPan = pan
        val fromZoom = zoom
        animate(0f, 1f, animationSpec = spring(dampingRatio = 0.9f, stiffness = 260f)) { v, _ ->
            pan = Offset(lerp(fromPan.x, targetPan.x, v), lerp(fromPan.y, targetPan.y, v))
            zoom = lerp(fromZoom, targetZoom, v)
        }
    }

    suspend fun frameAll() {
        val bounds = worldBounds() ?: return
        val (p, z) = framing(bounds)
        animateTo(p, z)
    }

    // a node opened from a setting: centred, and never so small it can't be read
    suspend fun focus(node: String) {
        val spot = nodeSpots[node] ?: return
        val size = nodeSizes[node] ?: IntSize(0, 0)
        val rect = Rect(spot, androidx.compose.ui.geometry.Size(size.width.toFloat(), size.height.toFloat())).inflate(120f * density)
        val z = framing(rect).second.coerceAtLeast(0.8f)
        val topRoom = 96f * density
        val center = Offset(viewport.width / 2f, topRoom + (viewport.height - topRoom) / 2f)
        animateTo(center - rect.center * z, z)
    }

    companion object {
        const val MinZoom = 0.4f
        const val MaxZoom = 1.6f
    }
}
