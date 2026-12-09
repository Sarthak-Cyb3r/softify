// ready-made setups for the app graph: mochy's default, local only, lossless first, lightweight, and one per installed pack

package com.mochyy.mochymusic.modules.graph

object GraphTemplates {
    const val CustomId = "custom"
    const val DefaultId = "mochy_default"
    const val LocalOnlyId = "local_only"
    const val LosslessId = "lossless_first"
    const val LightId = "lightweight"
    private const val PackPrefix = "pack:"

    fun packTemplateId(packId: String) = PackPrefix + packId

    fun packIdOf(templateId: String): String? = templateId.takeIf { it.startsWith(PackPrefix) }?.removePrefix(PackPrefix)

    /** what a built-in template needs to know about what's installed right now */
    class Inputs(
        val installed: Map<Slot, Set<String>>,
        /** the stream, download, lyrics and canvas orders as they are */
        val orders: Map<Slot, List<String>>,
        /** module ids that play lossless, for the lossless template */
        val lossless: Set<String>,
        /** installed packs: id, name and the module ids each brought */
        val packs: List<Pack>,
    )

    class Pack(val id: String, val name: String, val modules: Set<String>)

    fun builtIn(current: AppGraph, inputs: Inputs): List<GraphTemplate> = buildList {
        add(template(DefaultId, defaultGraph(current, inputs), defaultOrders(inputs)))
        add(template(LocalOnlyId, current.plugOnly(setOf(Slot.Looks, Slot.Fx)).copy(template = LocalOnlyId), emptyMap()))
        add(template(LosslessId, defaultGraph(current, inputs).copy(template = LosslessId), losslessOrders(inputs)))
        add(template(LightId, defaultGraph(current, inputs).unplug(setOf(Slot.Canvas, Slot.Info, Slot.ArtistMotion)).copy(template = LightId), emptyMap()))
        inputs.packs.forEach { pack -> add(packTemplate(current, inputs, pack)) }
    }

    private fun template(id: String, graph: AppGraph, orders: Map<Slot, List<String>>) =
        GraphTemplate(id = id, name = "", graph = graph.copy(template = id), orders = orders.mapKeys { it.key.wire }, builtIn = true)

    // every slot placed and plugged, each stack in its natural order, and anything someone paused kept paused
    private fun defaultGraph(current: AppGraph, inputs: Inputs): AppGraph {
        var graph = GraphRules.everything().copy(seen = current.seen, paused = current.paused)
        for (slot in Slot.entries.filter { it.ownedByGraph }) {
            val present = inputs.installed[slot].orEmpty().toList()
            val natural = when (slot) {
                // the catalog stays first where it always was; services wait below until someone moves them up
                Slot.Search, Slot.Home, Slot.Share -> present.filter { it == SlotItems.Catalog }
                Slot.Queue -> present.filter { it == SlotItems.Catalog || it == SlotItems.Local }
                else -> present
            }
            graph = graph.withStack(slot, natural)
        }
        return graph
    }

    private fun defaultOrders(inputs: Inputs): Map<Slot, List<String>> = mapOf(
        Slot.Stream to losslessFirst(inputs.orders[Slot.Stream].orEmpty(), inputs.lossless),
        Slot.Download to losslessFirst(inputs.orders[Slot.Download].orEmpty(), inputs.lossless),
        Slot.Canvas to SlotItems.CanvasSources,
    )

    private fun losslessOrders(inputs: Inputs): Map<Slot, List<String>> = mapOf(
        Slot.Stream to losslessFirst(inputs.orders[Slot.Stream].orEmpty(), inputs.lossless),
        Slot.Download to losslessFirst(inputs.orders[Slot.Download].orEmpty(), inputs.lossless),
    )

    private fun losslessFirst(order: List<String>, lossless: Set<String>): List<String> {
        val (first, rest) = order.partition { it in lossless }
        return first + rest
    }

    // the pack's own modules go to the top of every stack they sit in, everything else keeps its place under them
    private fun packTemplate(current: AppGraph, inputs: Inputs, pack: Pack): GraphTemplate {
        val id = packTemplateId(pack.id)
        var graph = defaultGraph(current, inputs)
        for (slot in Slot.entries.filter { it.ownedByGraph }) {
            val all = (graph.stack(slot) + inputs.installed[slot].orEmpty()).distinct()
            graph = graph.withStack(slot, all.sortedBy { if (it in pack.modules) 0 else 1 })
        }
        val orders = listOf(Slot.Stream, Slot.Download).associateWith { slot ->
            inputs.orders[slot].orEmpty().sortedBy { if (it in pack.modules) 0 else 1 }
        }
        return GraphTemplate(id = id, name = pack.name, graph = graph.copy(template = id), orders = orders.mapKeys { it.key.wire }, builtIn = true)
    }

    private fun AppGraph.plugOnly(slots: Set<Slot>): AppGraph =
        copy(wires = wires.filter { wire -> Slot.fromNodeId(wire.to)?.let { it in slots || it.parent in slots } ?: true })

    private fun AppGraph.unplug(slots: Set<Slot>): AppGraph =
        copy(wires = wires.filter { wire -> Slot.fromNodeId(wire.to)?.let { it !in slots && it.parent !in slots } ?: true })
}
