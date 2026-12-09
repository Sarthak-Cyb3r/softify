// every job a module can do in mochy, the one list the app graph, its sheets, templates and settings rows read

package com.mochyy.mochymusic.modules.graph

enum class Slot(
    val wire: String,
    /** a slot fed by another slot's output instead of the packs, like sync to under accounts */
    val parent: Slot? = null,
    /** its stack lives in the graph file; the others keep the setting they always had */
    val ownedByGraph: Boolean,
    /** the order means something (first that answers wins); false for a plain set like audio fx */
    val ordered: Boolean = true,
    /** a part of its parent with nothing to stack: plugged in it shows, unplugged it's gone */
    val switchOnly: Boolean = false,
) {
    Search("search", ownedByGraph = true),
    Home("home", ownedByGraph = true),
    Picks("picks", parent = Home, ownedByGraph = false, switchOnly = true),
    Queue("queue", ownedByGraph = true),
    Stream("stream", ownedByGraph = false),
    Download("download", ownedByGraph = false),
    Lyrics("lyrics", ownedByGraph = false),
    Info("info", ownedByGraph = true),
    Covers("covers", ownedByGraph = true),
    Canvas("canvas", ownedByGraph = false),
    Artist("artist", ownedByGraph = true),
    ArtistPhoto("artist_photo", parent = Artist, ownedByGraph = true),
    ArtistBanner("artist_banner", parent = Artist, ownedByGraph = false, switchOnly = true),
    ArtistMotion("artist_motion", parent = Artist, ownedByGraph = false, switchOnly = true),
    ArtistBadge("artist_badge", parent = Artist, ownedByGraph = false, switchOnly = true),
    ArtistBio("artist_bio", parent = Artist, ownedByGraph = false, switchOnly = true),
    AlbumInfo("album_info", parent = Artist, ownedByGraph = true),
    Accounts("accounts", ownedByGraph = true, ordered = false),
    Sync("sync", parent = Accounts, ownedByGraph = true, ordered = false),
    Import("import", parent = Accounts, ownedByGraph = true, ordered = false),
    Share("share", ownedByGraph = true),
    Looks("looks", ownedByGraph = false),
    Fx("fx", ownedByGraph = true, ordered = false),
    ;

    val nodeId: String get() = "slot:$wire"

    val children: List<Slot> get() = entries.filter { it.parent == this }

    /** stream and download can fold out into a node per source, each with its quality behind it */
    val splittable: Boolean get() = this == Stream || this == Download

    companion object {
        /** the slots the packs node feeds directly, in the order its sockets run down its edge */
        val TopLevel: List<Slot> = entries.filter { it.parent == null }

        /** what a pack has to cover to show as complete */
        val Core: Set<Slot> = setOf(Search, Home, Queue, Stream, Download, Lyrics, Info, Covers, Canvas)

        fun fromWire(wire: String?): Slot? = entries.firstOrNull { it.wire == wire }

        fun fromNodeId(id: String?): Slot? {
            if (id == null || !id.startsWith("slot:")) return null
            return fromWire(id.removePrefix("slot:"))
        }
    }
}

/** stack items that aren't a module id */
object SlotItems {
    /** the active catalog pack, the same id the provider order has always used for it */
    const val Catalog = "youtube"

    /** mochy's own picks from your library and listening */
    const val Local = "local"

    /** the canvas sources inside the canvas provider, in the names it already understands */
    const val CanvasApple = "apple_music"
    const val CanvasTidal = "tidal"
    const val CanvasSpotify = "spotify"
    val CanvasSources = listOf(CanvasApple, CanvasTidal, CanvasSpotify)
}

/** the nodes a split stream or download shows, one per source with its quality behind it; built from the stack, never saved */
object SplitNodes {
    const val QualitySocket = "quality"
    private const val SourcePrefix = "src:"
    private const val QualityPrefix = "qual:"

    fun sourceId(slot: Slot, id: String) = "$SourcePrefix${slot.wire}:$id"

    fun qualityId(slot: Slot, id: String) = "$QualityPrefix${slot.wire}:$id"

    fun isSource(nodeId: String?) = nodeId?.startsWith(SourcePrefix) == true

    fun isQuality(nodeId: String?) = nodeId?.startsWith(QualityPrefix) == true

    /** the slot and the source a sub-node belongs to, null for every other node */
    fun parse(nodeId: String?): Pair<Slot, String>? {
        val rest = when {
            isSource(nodeId) -> nodeId!!.removePrefix(SourcePrefix)
            isQuality(nodeId) -> nodeId!!.removePrefix(QualityPrefix)
            else -> return null
        }
        val slot = Slot.fromWire(rest.substringBefore(':')) ?: return null
        val id = rest.substringAfter(':', "").takeIf { it.isNotEmpty() } ?: return null
        return slot to id
    }

    /** the slot any node on the canvas colours and focuses with */
    fun slotOf(nodeId: String?): Slot? = Slot.fromNodeId(nodeId) ?: parse(nodeId)?.first
}
