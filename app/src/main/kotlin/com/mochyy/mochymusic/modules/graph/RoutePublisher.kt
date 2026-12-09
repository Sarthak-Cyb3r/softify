// hands each backend the modules the app graph lets it use, in the graph's order; an unplugged slot gets none

package com.mochyy.mochymusic.modules.graph

import com.mochyy.mochymusic.backend.CanvasBackend
import com.mochyy.mochymusic.backend.CatalogBackend
import com.mochyy.mochymusic.backend.CoverBackend
import com.mochyy.mochymusic.backend.ExtendedMetadataBackend
import com.mochyy.mochymusic.backend.ServiceIntegrationBackend
import com.mochyy.mochymusic.lyrics.LyricsProviderRegistry
import com.mochyy.mochymusic.lyrics.ModuleLyricsProvider
import com.mochyy.mochymusic.lyrics.PackLyricsProvider
import com.mochyy.mochymusic.module.CanvasModule
import com.mochyy.mochymusic.module.CatalogModule
import com.mochyy.mochymusic.module.CoverModule
import com.mochyy.mochymusic.module.ExtendedMetadataModule
import com.mochyy.mochymusic.module.LyricsModule
import com.mochyy.mochymusic.module.MetadataModule
import com.mochyy.mochymusic.module.ModuleFeature
import com.mochyy.mochymusic.module.MultiLyricsModule
import com.mochyy.mochymusic.module.bridge.BridgedModule
import com.mochyy.mochymusic.modules.ModuleEntry
import com.mochyy.mochymusic.modules.ModuleMetadata

object RoutePublisher {

    fun publish(list: List<ModuleEntry>, plan: RoutePlan) {
        val active = list.filter { it.active }
        CatalogBackend.setActive(activeCatalog(active, plan))
        publishLyrics(active, plan)
        CoverBackend.setProviders(
            plan.arrange(Slot.Covers, active.filter { SlotCandidates.isCover(it.module) }) { it.id }.mapNotNull { it.module as? CoverModule },
        )
        CanvasBackend.setProviders(
            if (!plan.isLive(Slot.Canvas)) emptyList() else active.filter { SlotCandidates.isCanvas(it.module) }.mapNotNull { it.module as? CanvasModule },
        )
        publishArtist(active, plan)
        val info = plan.arrange(Slot.Info, active.filter { SlotCandidates.isInfo(it.module) }) { it.id }
        ExtendedMetadataBackend.setProviders(
            info.mapNotNull { entry ->
                when (val m = entry.module) {
                    is BridgedModule -> m.takeIf { it.supportsExtendedMetadata }
                    is ExtendedMetadataModule -> m
                    else -> null
                }
            },
        )
        ModuleMetadata.sources = info.filter { it.adds(ModuleFeature.Metadata) }.mapNotNull { it.module as? MetadataModule }
        // an integration that's switched off can't sync, search or show up anywhere; its page finds it through the registry to sign in
        ServiceIntegrationBackend.setModules(list.filter { it.enabled }.mapNotNull { SlotCandidates.integration(it.module) })
    }

    // the catalog stays loaded while anything that leans on it is plugged in, so album and artist pages keep working
    private fun activeCatalog(active: List<ModuleEntry>, plan: RoutePlan): CatalogModule? {
        val needed = listOf(Slot.Search, Slot.Home, Slot.Queue, Slot.Stream, Slot.Download, Slot.Accounts).any(plan::isLive)
        if (!needed) return null
        return active.firstNotNullOfOrNull { entry ->
            when (val m = entry.module) {
                is BridgedModule -> m.takeIf { it.supportsCatalog }
                is CatalogModule -> m
                else -> null
            }
        }
    }

    // the artist page's parts: banner, motion, logo and bio from the artist node's stack, photos and album notes from their own
    private fun publishArtist(active: List<ModuleEntry>, plan: RoutePlan) {
        CanvasBackend.setArtistProviders(
            plan.arrange(Slot.Artist, active.filter { SlotCandidates.isCanvas(it.module) }) { it.id }.mapNotNull { it.module as? CanvasModule },
        )
        CoverBackend.setArtistProviders(
            plan.arrange(Slot.ArtistPhoto, active.filter { SlotCandidates.isCover(it.module) }) { it.id }.mapNotNull { it.module as? CoverModule },
        )
        ExtendedMetadataBackend.setAlbumProviders(
            plan.arrange(Slot.AlbumInfo, active.filter { SlotCandidates.isAlbumInfo(it.module) }) { it.id }.mapNotNull { entry ->
                when (val m = entry.module) {
                    is BridgedModule -> m.takeIf { it.supportsExtendedMetadata }
                    is ExtendedMetadataModule -> m
                    else -> null
                }
            },
        )
    }

    private fun publishLyrics(active: List<ModuleEntry>, plan: RoutePlan) {
        if (!plan.isLive(Slot.Lyrics)) {
            LyricsProviderRegistry.setModuleProviders(emptyList(), emptyList())
            return
        }
        val withLyrics = active.filter { it.adds(ModuleFeature.Lyrics) }
        val single = withLyrics.mapNotNull { entry ->
            when (val m = entry.module) {
                is BridgedModule -> if (!m.supportsMultiLyrics) ModuleLyricsProvider(m) else null
                is MultiLyricsModule -> null
                is LyricsModule -> ModuleLyricsProvider(m)
                else -> null
            }
        }
        val pack = active.flatMap { entry ->
            val multi: MultiLyricsModule = when (val m = entry.module) {
                is BridgedModule -> m.takeIf { it.supportsMultiLyrics }
                is MultiLyricsModule -> m
                else -> null
            } ?: return@flatMap emptyList()
            multi.lyricsProviders.map { desc -> PackLyricsProvider(multi, desc) }
        }
        // paused sources stay listed so the lyrics sheet can show and unpause them; the lyrics helper skips them
        LyricsProviderRegistry.setModuleProviders(single, pack)
    }
}
