package com.mochyy.mochymusic.modules.graph

import com.mochyy.mochymusic.modules.web.WebModuleManifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

// the app graph: what's plugged in, what the stacks come to, how new modules find a place, and what templates do
class AppGraphTest {

    private val installed = mapOf(
        Slot.Search to setOf(SlotItems.Catalog, "applemusic"),
        Slot.Home to setOf(SlotItems.Catalog, "applemusic"),
        Slot.Queue to setOf(SlotItems.Catalog, "applemusic", SlotItems.Local),
        Slot.Covers to setOf("essentials.covers"),
        Slot.Info to setOf("essentials.metadata"),
        Slot.Accounts to setOf(SlotItems.Catalog, "applemusic"),
        Slot.Sync to setOf(SlotItems.Catalog, "applemusic"),
        Slot.Import to setOf(SlotItems.Catalog, "applemusic", "spotify"),
        Slot.Share to setOf(SlotItems.Catalog, "spotify"),
        Slot.Fx to emptySet(),
    )

    private fun unplug(graph: AppGraph, slot: Slot) = graph.copy(wires = graph.wires.filterNot { it.to == slot.nodeId })

    @Test
    fun everythingPlacedIsEverythingLive() {
        assertEquals(Slot.entries.toSet(), GraphCompiler.live(GraphRules.everything()))
    }

    @Test
    fun unpluggingASlotTurnsItOffAndItsChildrenWithIt() {
        val lyricsOff = unplug(GraphRules.everything(), Slot.Lyrics)
        assertFalse(Slot.Lyrics in GraphCompiler.live(lyricsOff))
        val accountsOff = unplug(GraphRules.everything(), Slot.Accounts)
        val live = GraphCompiler.live(accountsOff)
        assertFalse(Slot.Accounts in live)
        assertFalse(Slot.Sync in live)
        assertFalse(Slot.Import in live)
        assertTrue(Slot.Search in live)
    }

    @Test
    fun aCompiledPlanEmptiesAnUnpluggedSlot() {
        val graph = unplug(GraphRules.everything().withStack(Slot.Queue, listOf(SlotItems.Catalog)), Slot.Queue)
        val plan = GraphCompiler.compile(graph, installed)
        assertTrue(plan.active(Slot.Queue).isEmpty())
        assertFalse(plan.isLive(Slot.Queue))
    }

    @Test
    fun beforeTheGraphIsReadEverythingStaysPluggedIn() {
        assertTrue(Slot.entries.all { RoutePlan.Unread.isLive(it) })
    }

    @Test
    fun sanitizeKeepsTheFixedNodesAndOnlyWiresThatFit() {
        val messy = AppGraph(
            nodes = listOf(GraphNode(Slot.Lyrics.nodeId, NodeKind.Slot), GraphNode(Slot.Lyrics.nodeId, NodeKind.Slot)),
            wires = listOf(
                GraphWire(GraphRules.PacksId, "lyrics", Slot.Lyrics.nodeId),
                // a search socket can't feed the lyrics node
                GraphWire(GraphRules.PacksId, "search", Slot.Lyrics.nodeId),
            ),
        )
        val clean = GraphRules.sanitize(messy)
        assertEquals(listOf(GraphRules.UserId, GraphRules.ModeId, GraphRules.PacksId, Slot.Lyrics.nodeId), clean.nodes.map { it.id })
        assertTrue(GraphRules.LockedWires.all { it in clean.wires })
        assertEquals(1, clean.wires.count { it.to == Slot.Lyrics.nodeId })
        assertEquals("lyrics", clean.wires.first { it.to == Slot.Lyrics.nodeId }.socket)
    }

    @Test
    fun socketsOnlyFeedTheirOwnSlot() {
        val graph = GraphRules.everything()
        assertTrue(GraphRules.canConnect(graph, GraphRules.PacksId, "stream", Slot.Stream.nodeId))
        assertFalse(GraphRules.canConnect(graph, GraphRules.PacksId, "stream", Slot.Download.nodeId))
        assertTrue(GraphRules.canConnect(graph, Slot.Accounts.nodeId, "sync", Slot.Sync.nodeId))
        assertFalse(GraphRules.canConnect(graph, GraphRules.PacksId, "sync", Slot.Sync.nodeId))
        assertEquals(Slot.Import, GraphRules.slotFor(Slot.Accounts.nodeId, "import"))
    }

    @Test
    fun stacksDropWhatIsNotInstalledAndPausedRowsSitOut() {
        val graph = GraphRules.everything()
            .withStack(Slot.Search, listOf("applemusic", "gone", SlotItems.Catalog))
            .withPaused(Slot.Search, listOf(SlotItems.Catalog))
        val plan = GraphCompiler.compile(graph, installed)
        assertEquals(listOf("applemusic", SlotItems.Catalog), plan.stacks[Slot.Search])
        assertEquals(listOf("applemusic"), plan.active(Slot.Search))
    }

    @Test
    fun arrangeOrdersByTheStackAndLeavesTheRestAfter() {
        val graph = GraphRules.everything().withStack(Slot.Covers, listOf("b", "a"))
        val plan = GraphCompiler.compile(graph, mapOf(Slot.Covers to setOf("a", "b", "c")))
        assertEquals(listOf("b", "a", "c"), plan.arrange(Slot.Covers, listOf("a", "b", "c")) { it })
    }

    @Test
    fun aNewModuleJoinsOnceAndStaysOutAfterBeingTakenOut() {
        val first = GraphCompiler.placeNew(GraphRules.everything(), installed)
        assertEquals(listOf(SlotItems.Catalog, "applemusic"), first.stack(Slot.Search))
        val removedByHand = first.withStack(Slot.Search, listOf(SlotItems.Catalog))
        assertEquals(removedByHand, GraphCompiler.placeNew(removedByHand, installed))
        val forgotten = GraphCompiler.forget(first, "applemusic")
        assertFalse("applemusic" in forgotten.stack(Slot.Search))
        assertFalse("applemusic" in forgotten.seen(Slot.Search))
    }

    @Test
    fun templatesPlugInWhatTheySay() {
        val inputs = GraphTemplates.Inputs(installed, emptyMap(), emptySet(), listOf(GraphTemplates.Pack("essentials", "Mochy essentials", setOf("essentials.covers"))))
        val templates = GraphTemplates.builtIn(GraphRules.everything(), inputs).associateBy { it.id }
        val localOnly = GraphCompiler.live(requireNotNull(templates[GraphTemplates.LocalOnlyId]).graph)
        assertEquals(setOf(Slot.Looks, Slot.Fx), localOnly)
        val light = GraphCompiler.live(requireNotNull(templates[GraphTemplates.LightId]).graph)
        assertFalse(Slot.Canvas in light)
        assertFalse(Slot.Info in light)
        assertTrue(Slot.Stream in light)
        assertNotNull(templates[GraphTemplates.packTemplateId("essentials")])
    }

    @Test
    fun aGraphSurvivesBeingSaved() {
        val graph = GraphRules.everything().withStack(Slot.Home, listOf("applemusic")).withPaused(Slot.Canvas, listOf(SlotItems.CanvasSpotify))
        assertEquals(graph, AppGraph.decode(graph.encode()))
    }

    @Test
    fun aManifestNamesItsCategoryAndFlairs() {
        val manifest = requireNotNull(WebModuleManifest.parse("""{ "id": "x", "name": "X", "category": "theme", "flairs": "hi-res, must have, beta, extra" }"""))
        assertEquals("theme", manifest.categoryName)
        assertEquals(listOf("hi-res", "must have", "beta"), manifest.flairNames)
        val listed = requireNotNull(WebModuleManifest.parse("""{ "id": "y", "flairs": ["Minigame"], "category": ["wrong"] }"""))
        assertEquals(listOf("Minigame"), listed.flairNames)
        assertEquals(null, listed.categoryName)
    }
}
