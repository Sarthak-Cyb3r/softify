// the app graph as it's saved: which nodes exist, how they're wired, and the stacks the graph owns; positions and templates live apart

package com.mochyy.mochymusic.modules.graph

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** source and quality only ever appear on the canvas, built from a split slot's stack */
@Serializable
enum class NodeKind { User, Mode, Packs, Slot, Source, Quality }

@Serializable
data class GraphNode(
    val id: String,
    val kind: NodeKind,
    /** stream or download folded out into a node per source */
    val split: Boolean = false,
) {
    val slot: Slot? get() = if (kind == NodeKind.Slot) Slot.fromNodeId(id) else null
}

/** an output socket of [from] wired into [to]; every node has one input, so the socket name is all a wire needs */
@Serializable
data class GraphWire(val from: String, val socket: String, val to: String)

@Serializable
data class AppGraph(
    // left at 1 when missing, since graphs saved before versions never wrote it
    val version: Int = 1,
    /** the template it came from, or custom once anything changed */
    val template: String = GraphTemplates.CustomId,
    val nodes: List<GraphNode> = emptyList(),
    val wires: List<GraphWire> = emptyList(),
    /** stacks for the slots the graph owns, by slot wire name */
    val stacks: Map<String, List<String>> = emptyMap(),
    /** rows kept in place but skipped, by slot wire name */
    val paused: Map<String, List<String>> = emptyMap(),
    /** every module a slot has offered a place to, so a new one joins once and a removed one stays out */
    val seen: Map<String, List<String>> = emptyMap(),
    /** sources whose quality node is unplugged on a split slot, by slot wire name: they use their own default */
    val qualityOff: Map<String, List<String>> = emptyMap(),
    /** what each module saves downloads at, by module id, once someone picked it on a download quality node */
    val downloadPicks: Map<String, String> = emptyMap(),
) {
    fun node(id: String): GraphNode? = nodes.firstOrNull { it.id == id }

    fun has(slot: Slot): Boolean = nodes.any { it.id == slot.nodeId }

    fun isSplit(slot: Slot): Boolean = slot.splittable && node(slot.nodeId)?.split == true

    fun stack(slot: Slot): List<String> = stacks[slot.wire].orEmpty()

    fun paused(slot: Slot): Set<String> = paused[slot.wire].orEmpty().toSet()

    fun seen(slot: Slot): Set<String> = seen[slot.wire].orEmpty().toSet()

    fun qualityOff(slot: Slot): Set<String> = qualityOff[slot.wire].orEmpty().toSet()

    fun withStack(slot: Slot, ids: List<String>): AppGraph = copy(stacks = stacks + (slot.wire to ids.distinct()))

    fun withPaused(slot: Slot, ids: Collection<String>): AppGraph = copy(paused = paused + (slot.wire to ids.distinct()))

    fun withSeen(slot: Slot, ids: Collection<String>): AppGraph = copy(seen = seen + (slot.wire to ids.distinct()))

    fun withQualityOff(slot: Slot, ids: Collection<String>): AppGraph = copy(qualityOff = qualityOff + (slot.wire to ids.distinct()))

    fun withSplit(slot: Slot, on: Boolean): AppGraph = copy(nodes = nodes.map { if (it.id == slot.nodeId) it.copy(split = on) else it })

    fun encode(): String = GraphJson.encodeToString(serializer(), this)

    companion object {
        fun decode(text: String?): AppGraph? =
            text?.takeIf { it.isNotBlank() }?.let { runCatching { GraphJson.decodeFromString(serializer(), it) }.getOrNull() }
    }
}

/** where a node sits, in dp from the canvas's corner */
@Serializable
data class Spot(val x: Float, val y: Float)

/** nodes someone moved by hand, kept apart for phones and wide screens so one never squeezes the other */
@Serializable
data class GraphLayout(
    val phone: Map<String, Spot> = emptyMap(),
    val wide: Map<String, Spot> = emptyMap(),
) {
    fun of(wide: Boolean): Map<String, Spot> = if (wide) this.wide else phone

    fun with(wide: Boolean, id: String, spot: Spot): GraphLayout =
        if (wide) copy(wide = this.wide + (id to spot)) else copy(phone = phone + (id to spot))

    fun without(id: String): GraphLayout = copy(phone = phone - id, wide = wide - id)

    fun encode(): String = GraphJson.encodeToString(serializer(), this)

    companion object {
        fun decode(text: String?): GraphLayout =
            text?.takeIf { it.isNotBlank() }?.let { runCatching { GraphJson.decodeFromString(serializer(), it) }.getOrNull() } ?: GraphLayout()
    }
}

/** a saved setup: the graph plus the orders that live in their own settings, so applying it brings everything back */
@Serializable
data class GraphTemplate(
    val id: String,
    val name: String,
    val graph: AppGraph,
    /** stream, download, lyrics, canvas and looks orders, by slot wire name */
    val orders: Map<String, List<String>> = emptyMap(),
    val builtIn: Boolean = false,
)

internal val GraphJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = false
    isLenient = true
}
