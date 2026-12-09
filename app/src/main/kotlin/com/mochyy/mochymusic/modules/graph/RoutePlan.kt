// what the app graph comes to once compiled: which slots are plugged in, what's paused, and each stack the graph owns

package com.mochyy.mochymusic.modules.graph

data class RoutePlan(
    /** false until the graph has been read once, when every reader keeps doing what it did before the graph existed */
    val compiled: Boolean,
    val live: Set<Slot>,
    val paused: Map<Slot, Set<String>>,
    /** the graph's own stacks, ids in order, with modules that aren't installed left out */
    val stacks: Map<Slot, List<String>>,
    /** sources on a split stream or download whose quality node is unplugged, so they use their own default */
    val qualityOff: Map<Slot, Set<String>> = emptyMap(),
    /** the quality each module saves downloads at, by module id, when someone picked one */
    val downloadPicks: Map<String, String> = emptyMap(),
) {
    fun isLive(slot: Slot): Boolean = !compiled || slot in live

    fun isPaused(slot: Slot, id: String): Boolean = paused[slot]?.contains(id) == true

    fun isQualityOff(slot: Slot, id: String): Boolean = qualityOff[slot]?.contains(id) == true

    /** a slot's stack without its paused rows, empty when it isn't plugged in */
    fun active(slot: Slot): List<String> =
        if (!isLive(slot)) emptyList() else stacks[slot].orEmpty().filterNot { isPaused(slot, it) }

    /** a list of providers put in the slot's order: the ones in the stack first, in its order, the rest after; paused ones dropped */
    fun <T> arrange(slot: Slot, items: List<T>, idOf: (T) -> String): List<T> {
        if (!isLive(slot)) return emptyList()
        val kept = items.filterNot { isPaused(slot, idOf(it)) }
        val order = stacks[slot] ?: return kept
        return kept.sortedBy { item -> order.indexOf(idOf(item)).let { if (it < 0) Int.MAX_VALUE else it } }
    }

    companion object {
        /** before the graph is read: everything plugged in, nothing paused */
        val Unread = RoutePlan(compiled = false, live = Slot.entries.toSet(), paused = emptyMap(), stacks = emptyMap())
    }
}

object GraphCompiler {

    /** the slots a wire path reaches from the packs node, children only through a live parent */
    fun live(graph: AppGraph): Set<Slot> {
        val reached = mutableSetOf<Slot>()
        for (slot in Slot.TopLevel) {
            if (graph.has(slot) && graph.wires.any { it.from == GraphRules.PacksId && it.to == slot.nodeId }) reached += slot
        }
        for (slot in Slot.entries.filter { it.parent != null }) {
            val parent = slot.parent ?: continue
            if (parent in reached && graph.has(slot) && graph.wires.any { it.from == parent.nodeId && it.to == slot.nodeId }) reached += slot
        }
        return reached
    }

    /** [installed] is, per slot, every id that could sit in it right now; ids no longer installed stay saved but drop out here */
    fun compile(graph: AppGraph, installed: Map<Slot, Set<String>>): RoutePlan {
        val stacks = Slot.entries.filter { it.ownedByGraph }.associateWith { slot ->
            val present = installed[slot].orEmpty()
            graph.stack(slot).filter { it in present }
        }
        return RoutePlan(
            compiled = true,
            live = live(graph),
            paused = Slot.entries.associateWith { graph.paused(it) }.filterValues { it.isNotEmpty() },
            stacks = stacks,
            // an unplugged quality only counts while its node is on the canvas, folded back the source plays as set everywhere else
            qualityOff = Slot.entries.filter(graph::isSplit).associateWith { graph.qualityOff(it) }.filterValues { it.isNotEmpty() },
            downloadPicks = graph.downloadPicks,
        )
    }

    /** new ids a slot hasn't offered a place to yet join the end of its stack once, so a module added later works without opening the graph */
    fun placeNew(graph: AppGraph, installed: Map<Slot, Set<String>>): AppGraph {
        var out = graph
        for (slot in Slot.entries.filter { it.ownedByGraph }) {
            val present = installed[slot].orEmpty()
            val seen = out.seen(slot)
            val fresh = present.filter { it !in seen }
            if (fresh.isEmpty()) continue
            out = out.withStack(slot, out.stack(slot) + fresh).withSeen(slot, seen + fresh)
        }
        return out
    }

    /** a module that was removed leaves every stack, its pauses, the seen lists and its download quality, so adding it again starts fresh */
    fun forget(graph: AppGraph, id: String): AppGraph = graph.copy(
        stacks = graph.stacks.mapValues { (_, ids) -> ids - id },
        paused = graph.paused.mapValues { (_, ids) -> ids - id },
        seen = graph.seen.mapValues { (_, ids) -> ids - id },
        qualityOff = graph.qualityOff.mapValues { (_, ids) -> ids - id },
        downloadPicks = graph.downloadPicks - id,
    )
}
