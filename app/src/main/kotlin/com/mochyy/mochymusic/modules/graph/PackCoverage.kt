// which slots an installed pack can fill, read off the capability bits in its header, so its row can say complete or partial

package com.mochyy.mochymusic.modules.graph

import com.mochyy.mochymusic.pack.PackCapability

object PackCoverage {

    fun slotsOf(capabilities: Long): Set<Slot> = PackCapability.fromMask(capabilities).flatMapTo(LinkedHashSet()) { cap ->
        when (cap) {
            PackCapability.AUDIO_SOURCE -> listOf(Slot.Stream, Slot.Download)
            PackCapability.CATALOG -> listOf(Slot.Search, Slot.Home, Slot.Queue, Slot.Stream, Slot.Download)
            PackCapability.SEARCH -> listOf(Slot.Search)
            PackCapability.HOME -> listOf(Slot.Home)
            PackCapability.RADIO -> listOf(Slot.Queue)
            PackCapability.LYRICS -> listOf(Slot.Lyrics)
            PackCapability.METADATA -> listOf(Slot.Info, Slot.AlbumInfo)
            PackCapability.COVER -> listOf(Slot.Covers)
            PackCapability.ARTIST_IMAGE -> listOf(Slot.Artist, Slot.ArtistPhoto)
            PackCapability.CANVAS -> listOf(Slot.Canvas)
            PackCapability.ARTIST_VIDEO -> listOf(Slot.Artist, Slot.ArtistMotion)
            PackCapability.ACCOUNT_SYNC, PackCapability.INTEGRATION -> listOf(Slot.Accounts, Slot.Sync, Slot.Import)
            PackCapability.LOOK -> listOf(Slot.Looks)
            PackCapability.AUDIO_PROCESSOR -> listOf(Slot.Fx)
            else -> emptyList()
        }
    }

    /** a pack that covers every core slot on its own */
    fun isComplete(capabilities: Long): Boolean = slotsOf(capabilities).containsAll(Slot.Core)
}
