// the tidy layout: the core spine down the left, then one column per step away from the packs, each node's branch stacked under it in port order so no two cables cross

package com.mochyy.mochymusic.ui.screens.settings.appmanager

import com.mochyy.mochymusic.modules.graph.AppGraph
import com.mochyy.mochymusic.modules.graph.GraphRules
import com.mochyy.mochymusic.modules.graph.NodeKind
import com.mochyy.mochymusic.modules.graph.Slot
import com.mochyy.mochymusic.modules.graph.SlotView
import com.mochyy.mochymusic.modules.graph.Spot
import com.mochyy.mochymusic.modules.graph.SplitNodes

internal object GraphAutoLayout {

    private const val Left = 40f
    private const val FirstColumn = 416f
    private const val ColumnStep = 320f
    private const val Gap = 20f
    private const val PortRow = 26f

    // what a compact slot card measures in dp with this many rows, never shorter than its column of output ports
    private fun slotHeight(slot: Slot, view: SlotView?): Float {
        val rows = view?.rows?.size ?: 0
        val card = when {
            slot.switchOnly -> 112f
            rows <= 0 -> 110f
            rows == 1 -> 114f
            rows == 2 -> 164f
            else -> 196f
        }
        val ports = slot.children.size + if (view?.split == true) rows else 0
        return maxOf(card, ports * PortRow + 8f)
    }

    private fun heightOf(id: String, slots: Map<Slot, SlotView>): Float {
        Slot.fromNodeId(id)?.let { return slotHeight(it, slots[it]) }
        val (slot, source) = SplitNodes.parse(id) ?: return 110f
        if (SplitNodes.isSource(id)) return 64f
        val options = slots[slot]?.qualities?.get(source)?.options?.size ?: 0
        return 72f + options * 42f
    }

    /** [moved] holds the spots people dragged nodes to, which always win */
    fun spots(graph: AppGraph, slots: Map<Slot, SlotView>, moved: Map<String, Spot>, wide: Boolean): Map<String, Spot> {
        val index = graph.nodes.withIndex().associate { it.value.id to it.index }
        val fixed = setOf(NodeKind.User, NodeKind.Mode, NodeKind.Packs)
        // what each node feeds: child slots first in their port order, then a split slot's sources in stack order
        val fed = graph.nodes
            .filter { it.kind !in fixed }
            .groupBy { GraphRules.feederOf(it.id)?.first }
            .mapValues { (_, nodes) -> nodes.sortedWith(compareBy({ it.slot?.ordinal ?: Int.MAX_VALUE }, { index[it.id] })).map { it.id } }

        val out = LinkedHashMap<String, Spot>()
        fun place(id: String, depth: Int, top: Float): Float {
            out[id] = Spot(FirstColumn + (depth - 1) * ColumnStep, top)
            var bottom = top + heightOf(id, slots)
            var childTop = top
            for (child in fed[id].orEmpty()) {
                val childBottom = place(child, depth + 1, childTop)
                childTop = childBottom + Gap
                bottom = maxOf(bottom, childBottom)
            }
            return bottom
        }

        var y = 40f
        for (id in fed[GraphRules.PacksId].orEmpty()) y = place(id, 1, y) + Gap
        // a child left behind when its parent was deleted still gets a spot, under everything else
        for (node in graph.nodes) {
            if (node.kind in fixed || node.id in out) continue
            out[node.id] = Spot(FirstColumn, y)
            y += heightOf(node.id, slots) + Gap
        }

        val totalSlotsHeight = (y - Gap - 40f).coerceAtLeast(520f)
        // on wide screens centre the core spine alongside the slots; on phones keep it at the top
        val spineTop = if (wide) ((totalSlotsHeight - 540f) / 2f).coerceAtLeast(40f) else 40f
        out[GraphRules.UserId] = Spot(Left, spineTop)
        out[GraphRules.ModeId] = Spot(Left, spineTop + 150f)
        out[GraphRules.PacksId] = Spot(Left, spineTop + 296f)

        moved.forEach { (id, spot) -> if (id in out) out[id] = spot }
        return out
    }
}
