// which installed modules could sit in each slot, read off what each one says it can do

package com.mochyy.mochymusic.modules.graph

import com.mochyy.mochymusic.module.CanvasModule
import com.mochyy.mochymusic.module.CatalogModule
import com.mochyy.mochymusic.module.CoverModule
import com.mochyy.mochymusic.module.ExtendedMetadataModule
import com.mochyy.mochymusic.module.IntegrationCapability
import com.mochyy.mochymusic.module.MochyModule
import com.mochyy.mochymusic.module.ModuleFeature
import com.mochyy.mochymusic.module.ServiceIntegrationModule
import com.mochyy.mochymusic.module.bridge.BridgedModule
import com.mochyy.mochymusic.modules.AudioModule
import com.mochyy.mochymusic.modules.ModuleEntry

object SlotCandidates {

    // a bridged module implements every interface, so only its own flags say what it really does
    fun isCatalog(module: MochyModule): Boolean = when (module) {
        is BridgedModule -> module.supportsCatalog
        else -> module is CatalogModule
    }

    fun integration(module: MochyModule): ServiceIntegrationModule? = when (module) {
        is BridgedModule -> module.takeIf { it.supportsServiceIntegration }
        is ServiceIntegrationModule -> module
        else -> null
    }

    fun isCover(module: MochyModule): Boolean = when (module) {
        is BridgedModule -> module.supportsCover
        else -> module is CoverModule
    }

    fun isCanvas(module: MochyModule): Boolean = when (module) {
        is BridgedModule -> module.supportsCanvas
        else -> module is CanvasModule
    }

    fun isInfo(module: MochyModule): Boolean = ModuleFeature.Metadata in module.adds || when (module) {
        is BridgedModule -> module.supportsExtendedMetadata
        else -> module is ExtendedMetadataModule
    }

    // album notes come from the extended metadata modules only, plain song info can't answer them
    fun isAlbumInfo(module: MochyModule): Boolean = when (module) {
        is BridgedModule -> module.supportsExtendedMetadata
        else -> module is ExtendedMetadataModule
    }

    fun isFx(module: MochyModule): Boolean = ModuleFeature.AudioProcessor in module.adds || (module as? AudioModule)?.audio != null

    private fun caps(module: MochyModule): Set<IntegrationCapability> = integration(module)?.integrationCapabilities.orEmpty()

    // what makes an account worth syncing to: something mochy can write back or keep in step
    private val SyncCaps = setOf(IntegrationCapability.WriteLibrary, IntegrationCapability.WritePlaylists, IntegrationCapability.History)

    /** per slot, every id that could sit in it; the provider-order slots read their own settings instead */
    fun installed(entries: List<ModuleEntry>): Map<Slot, Set<String>> {
        val modules = entries.map { it.module }
        val hasCatalog = modules.any(::isCatalog)
        fun ids(filter: (MochyModule) -> Boolean) = modules.filter(filter).map { it.info.id }
        fun withCatalog(list: List<String>) = (if (hasCatalog) listOf(SlotItems.Catalog) else emptyList()) + list
        return mapOf(
            Slot.Search to withCatalog(ids { IntegrationCapability.Search in caps(it) }),
            Slot.Home to withCatalog(ids { IntegrationCapability.MadeForYou in caps(it) }),
            Slot.Queue to withCatalog(ids { caps(it).any { cap -> cap == IntegrationCapability.Radio || cap == IntegrationCapability.Recommendations } }) + SlotItems.Local,
            Slot.Info to ids(::isInfo),
            Slot.Covers to ids(::isCover),
            // an artist's banner, motion, logo and bio come from the canvas modules, their photo from the cover ones
            Slot.Artist to ids(::isCanvas),
            Slot.ArtistPhoto to ids(::isCover),
            Slot.AlbumInfo to ids(::isAlbumInfo),
            Slot.Accounts to withCatalog(ids { integration(it) != null }),
            Slot.Sync to withCatalog(ids { caps(it).any(SyncCaps::contains) }),
            Slot.Import to withCatalog(ids { IntegrationCapability.Playlists in caps(it) }),
            Slot.Share to withCatalog(ids { IntegrationCapability.LinkCopy in caps(it) }),
            Slot.Fx to ids(::isFx),
        ).mapValues { (_, list) -> list.toSet() }
    }
}
