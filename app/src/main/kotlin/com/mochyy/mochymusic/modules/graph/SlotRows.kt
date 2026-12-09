// each slot as the sheets and the graph's nodes show it: its stack in order with names, icons, pauses and hit rates, and what could still join

package com.mochyy.mochymusic.modules.graph

import androidx.annotation.DrawableRes
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.module.AccountState
import com.mochyy.mochymusic.module.ModuleFeature
import com.mochyy.mochymusic.module.ServiceIds
import com.mochyy.mochymusic.module.monochrome.MonochromeModule
import com.mochyy.mochymusic.modules.ModuleEntry
import com.mochyy.mochymusic.modules.SourceModules

sealed interface StackIcon {
    data class Drawable(@param:DrawableRes val res: Int) : StackIcon

    /** a module's own picture, or its built-in logo, through ModuleLogo */
    data class Module(val id: String, val art: String?) : StackIcon

    /** a first letter on a tile */
    data object Letter : StackIcon
}

data class StackRow(
    val id: String,
    val name: String,
    val icon: StackIcon,
    /** can answer right now: switched on, signed in, the catalog loaded */
    val usable: Boolean,
    val paused: Boolean,
    /** how often it answered in this slot, null until it's been asked a few times */
    val rate: Float?,
    /** the module behind the row, for its page or its manage page */
    val moduleId: String?,
    val needsSignIn: Boolean = false,
)

/** one quality a source offers */
data class QualityPick(val id: String, val label: String, val description: String)

/** a source's quality node on a split stream or download: what it offers, what's picked, and whether it's plugged in */
data class QualityView(
    val sourceId: String,
    val options: List<QualityPick>,
    val picked: String,
    val plugged: Boolean,
)

data class SlotView(
    val slot: Slot,
    val placed: Boolean,
    val live: Boolean,
    val rows: List<StackRow>,
    /** modules that could join the stack but aren't in it */
    val addable: List<StackRow>,
    /** lyrics only: the order decides instead of the lyrics with the most features */
    val orderDecides: Boolean = false,
    /** stream and download folded out into a node per source */
    val split: Boolean = false,
    /** each source's quality node, by source id, for the ones that offer a choice */
    val qualities: Map<String, QualityView> = emptyMap(),
)

/** everything the builder reads, gathered by the view model so building stays plain and quick */
class SlotInputs(
    val graph: AppGraph,
    val entries: List<ModuleEntry>,
    val streamOrder: List<String>,
    val downloadOrder: List<String>,
    val lyricsOrder: List<String>,
    val lyricsOrderDecides: Boolean,
    val canvasOrder: List<String>,
    val catalogName: String,
    val localName: String,
    val canvasNames: Map<String, String>,
    val lyricsName: (String) -> String,
    val usable: (String) -> Boolean,
    val usableForStream: (String) -> Boolean,
    val usableForDownload: (String) -> Boolean,
    val hasCanvas: Boolean,
    /** the catalog's own tiers and the one picked, for streaming and for downloads */
    val catalogStream: List<QualityPick>,
    val catalogStreamPicked: String,
    val catalogDownload: List<QualityPick>,
    val catalogDownloadPicked: String,
)

object SlotRows {

    fun build(inputs: SlotInputs): Map<Slot, SlotView> {
        val graph = inputs.graph
        val live = GraphCompiler.live(graph)
        val installed = SlotCandidates.installed(inputs.entries)
        val byId = inputs.entries.associateBy { it.id }
        return Slot.entries.associateWith { slot ->
            val paused = graph.paused(slot)
            fun row(id: String, usable: Boolean): StackRow = rowFor(slot, id, byId[id], usable, id in paused, inputs)
            val (rows, addable) = if (slot.switchOnly) emptyList<StackRow>() to emptyList() else when (slot) {
                Slot.Stream -> streamRows(inputs.streamOrder, byId).map { row(it, inputs.usableForStream(it)) } to emptyList()
                Slot.Download -> streamRows(inputs.downloadOrder, byId).map { row(it, inputs.usableForDownload(it)) } to emptyList()
                Slot.Lyrics -> inputs.lyricsOrder.map { row(it, true) } to emptyList()
                Slot.Canvas -> inputs.canvasOrder.map { row(it, inputs.hasCanvas) } to emptyList()
                Slot.Looks -> inputs.entries.filter { it.adds(ModuleFeature.Look) }.map { row(it.id, it.active) } to emptyList()
                else -> {
                    val present = installed[slot].orEmpty()
                    val stack = graph.stack(slot).filter { it in present }
                    val usable = { id: String -> if (slot in ChoiceSlots) inputs.usable(id) else byId[id]?.active == true }
                    stack.map { row(it, usable(it)) } to present.filter { it !in stack }.map { row(it, usable(it)) }
                }
            }
            SlotView(
                slot = slot,
                placed = graph.has(slot),
                live = slot in live,
                rows = rows,
                addable = addable,
                orderDecides = slot == Slot.Lyrics && inputs.lyricsOrderDecides,
                split = graph.isSplit(slot),
                qualities = if (slot.splittable) qualities(slot, rows, byId, inputs) else emptyMap(),
            )
        }
    }

    // the catalog's tiers come from the inputs, a module's from its own quality choice; a source with no choice gets no quality node
    private fun qualities(slot: Slot, rows: List<StackRow>, byId: Map<String, ModuleEntry>, inputs: SlotInputs): Map<String, QualityView> {
        val off = inputs.graph.qualityOff(slot)
        return rows.mapNotNull { row ->
            val (options, picked) = if (row.id == SourceModules.YouTubeId) {
                if (slot == Slot.Download) inputs.catalogDownload to inputs.catalogDownloadPicked
                else inputs.catalogStream to inputs.catalogStreamPicked
            } else {
                val entry = byId[row.id] ?: return@mapNotNull null
                val choice = entry.module.choices.firstOrNull { it.id == SourceModules.QualityChoice } ?: return@mapNotNull null
                val options = choice.options.map { QualityPick(it.id, it.label, it.description) }
                fun known(id: String?) = id?.takeIf { picked -> options.any { it.id == picked } }
                // a download follows what streams until someone picks a download quality of its own
                val streamPick = known(entry.picks[choice.id])
                val pick = if (slot == Slot.Download) known(inputs.graph.downloadPicks[row.id]) ?: streamPick else streamPick
                options to (pick ?: options.firstOrNull()?.id.orEmpty())
            }
            if (options.isEmpty()) null else row.id to QualityView(row.id, options, picked, plugged = row.id !in off)
        }.toMap()
    }

    private val ChoiceSlots = setOf(Slot.Search, Slot.Home, Slot.Queue, Slot.Share, Slot.Sync, Slot.Import, Slot.Accounts)

    // the catalog and the audio modules that are on, in the order songs are asked
    private fun streamRows(order: List<String>, byId: Map<String, ModuleEntry>): List<String> =
        order.filter { id -> id == SourceModules.YouTubeId || byId[id]?.let { it.enabled && it.adds(ModuleFeature.AudioSource) } == true }

    private fun rowFor(slot: Slot, id: String, entry: ModuleEntry?, usable: Boolean, paused: Boolean, inputs: SlotInputs): StackRow {
        val name = when {
            id == SlotItems.Catalog -> inputs.catalogName
            id == SlotItems.Local -> inputs.localName
            slot == Slot.Canvas -> inputs.canvasNames[id] ?: id
            slot == Slot.Lyrics -> inputs.lyricsName(id)
            else -> entry?.module?.info?.name ?: id
        }
        val icon = when {
            id == SlotItems.Catalog -> StackIcon.Drawable(R.drawable.provider_youtube_music)
            id == SlotItems.Local -> StackIcon.Drawable(R.drawable.ic_mochy_mark)
            slot == Slot.Canvas -> canvasLogo(id)?.let(StackIcon::Drawable) ?: StackIcon.Letter
            slot == Slot.Lyrics -> StackIcon.Letter
            entry != null -> builtInLogo(id)?.let(StackIcon::Drawable) ?: StackIcon.Module(id, entry.icon)
            else -> StackIcon.Letter
        }
        return StackRow(
            id = id,
            name = name,
            icon = icon,
            usable = usable,
            paused = paused,
            rate = ProviderStats.rate(slot, id),
            moduleId = entry?.id,
            needsSignIn = entry?.module?.signIn != null && entry.account !is AccountState.SignedIn,
        )
    }

    private fun canvasLogo(id: String): Int? = when (id) {
        SlotItems.CanvasApple -> R.drawable.provider_apple_music
        SlotItems.CanvasTidal -> R.drawable.provider_tidal
        SlotItems.CanvasSpotify -> R.drawable.provider_spotify
        else -> null
    }

    fun builtInLogo(id: String): Int? = when (id) {
        ServiceIds.APPLE_MUSIC -> R.drawable.provider_apple_music
        ServiceIds.SPOTIFY -> R.drawable.provider_spotify
        ServiceIds.NAVIDROME -> R.drawable.provider_navidrome
        MonochromeModule.Id -> R.drawable.provider_monochrome
        SourceModules.YouTubeId -> R.drawable.provider_youtube_music
        else -> null
    }
}
