// what the app graph allows: which socket feeds which node, the three nodes that always stay, and the wires between them that can't be cut

package com.mochyy.mochymusic.modules.graph

object GraphRules {
    const val UserId = "user"
    const val ModeId = "mode"
    const val PacksId = "packs"

    /** the one socket user and mode have */
    const val Out = "out"

    /** what saved graphs are written as; older ones get the slots added since, once */
    const val Version = 2

    val FixedNodes = listOf(UserId, ModeId, PacksId)

    /** user into mode into packs: always there, offline is the mode pill's job */
    val LockedWires = listOf(GraphWire(UserId, Out, ModeId), GraphWire(ModeId, Out, PacksId))

    fun isLocked(wire: GraphWire): Boolean = wire in LockedWires

    /** the node a socket feeds, by kind: a pack socket only fits the slot with its name, a split slot's socket only its own source */
    fun targetOf(fromId: String, socket: String): String? {
        when (fromId) {
            UserId -> return ModeId.takeIf { socket == Out }
            ModeId -> return PacksId.takeIf { socket == Out }
            PacksId -> return Slot.fromWire(socket)?.takeIf { it.parent == null }?.nodeId
        }
        if (SplitNodes.isSource(fromId)) {
            val (slot, id) = SplitNodes.parse(fromId) ?: return null
            return SplitNodes.qualityId(slot, id).takeIf { socket == SplitNodes.QualitySocket }
        }
        val slot = Slot.fromNodeId(fromId) ?: return null
        slot.children.firstOrNull { it.wire == socket }?.let { return it.nodeId }
        return if (slot.splittable) SplitNodes.sourceId(slot, socket) else null
    }

    /** the node whose output plugs into [nodeId], and the socket it uses */
    fun feederOf(nodeId: String): Pair<String, String>? {
        SplitNodes.parse(nodeId)?.let { (slot, id) ->
            return if (SplitNodes.isQuality(nodeId)) SplitNodes.sourceId(slot, id) to SplitNodes.QualitySocket else slot.nodeId to id
        }
        val slot = Slot.fromNodeId(nodeId) ?: return null
        return (slot.parent?.nodeId ?: PacksId) to slot.wire
    }

    fun canConnect(graph: AppGraph, fromId: String, socket: String, toId: String): Boolean =
        graph.node(fromId) != null && graph.node(toId) != null && targetOf(fromId, socket) == toId

    /** the slot a dragged socket belongs to, for focus and for the add sheet when a wire is dropped on empty canvas */
    fun slotFor(fromId: String, socket: String): Slot? = SplitNodes.slotOf(targetOf(fromId, socket))

    /** keeps a graph sound whatever came in: the fixed nodes and their wires, one node per slot, only wires that fit, one wire into each node */
    fun sanitize(graph: AppGraph): AppGraph {
        val fixed = FixedNodes.map { id -> graph.node(id) ?: GraphNode(id, kindOf(id)) }
        val slots = graph.nodes.filter { it.kind == NodeKind.Slot && it.slot != null }.distinctBy { it.id }
        val nodes = fixed + slots
        val ids = nodes.map { it.id }.toSet()
        val wires = (LockedWires + graph.wires)
            .filter { it.from in ids && it.to in ids && targetOf(it.from, it.socket) == it.to }
            .distinctBy { it.to }
        return graph.copy(nodes = nodes, wires = wires)
    }

    private fun kindOf(id: String): NodeKind = when (id) {
        UserId -> NodeKind.User
        ModeId -> NodeKind.Mode
        else -> NodeKind.Packs
    }

    /** the wire that plugs [slot] into whatever feeds it */
    fun plugOf(slot: Slot): GraphWire = GraphWire(slot.parent?.nodeId ?: PacksId, slot.wire, slot.nodeId)

    /** a graph with every slot placed and plugged in, what migration and the default template start from */
    fun everything(): AppGraph = AppGraph(
        version = Version,
        nodes = FixedNodes.map { GraphNode(it, kindOf(it)) } + Slot.entries.map { GraphNode(it.nodeId, NodeKind.Slot) },
        wires = LockedWires + Slot.entries.map(::plugOf),
    )

    // slots that came with a version, placed and plugged in once so an update never quietly switches something off
    private val AddedIn = mapOf(
        2 to listOf(Slot.Picks, Slot.Artist, Slot.ArtistPhoto, Slot.ArtistBanner, Slot.ArtistMotion, Slot.ArtistBadge, Slot.ArtistBio, Slot.AlbumInfo),
    )

    /** a graph saved by an older mochy, with the slots added since put in place; a child only joins a parent that's still there */
    fun upgrade(graph: AppGraph): AppGraph {
        if (graph.version >= Version) return graph
        var out = graph
        for ((version, added) in AddedIn.toSortedMap()) {
            if (graph.version >= version) continue
            for (slot in added) {
                if (out.has(slot)) continue
                val parent = slot.parent
                if (parent != null && !out.has(parent)) continue
                out = out.copy(nodes = out.nodes + GraphNode(slot.nodeId, NodeKind.Slot), wires = out.wires + plugOf(slot))
            }
        }
        return out.copy(version = Version)
    }
}
