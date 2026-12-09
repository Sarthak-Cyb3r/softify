// the first app graph, built from the settings people already had, so nothing they set changes until they edit the graph

package com.mochyy.mochymusic.modules.graph

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.mochyy.mochymusic.constants.AppleMusicAutoSyncKey
import com.mochyy.mochymusic.constants.CanvasOrder
import com.mochyy.mochymusic.constants.CanvasOrderKey
import com.mochyy.mochymusic.constants.CanvasSource
import com.mochyy.mochymusic.constants.CanvasSourcesKey
import com.mochyy.mochymusic.constants.HomeSearchProviderKey
import com.mochyy.mochymusic.constants.NavidromeAutoSyncKey
import com.mochyy.mochymusic.constants.PreferredShareLinkSourceKey
import com.mochyy.mochymusic.constants.SpotifyCanvasKey
import com.mochyy.mochymusic.constants.SpotifyClientModeKey
import com.mochyy.mochymusic.constants.YtmSyncKey
import com.mochyy.mochymusic.module.ServiceIds
import com.mochyy.mochymusic.utils.dataStore
import kotlinx.coroutines.flow.first

object GraphMigration {

    suspend fun build(context: Context, installed: Map<Slot, Set<String>>): AppGraph {
        val prefs = context.dataStore.data.first()
        fun present(slot: Slot) = installed[slot].orEmpty()
        fun catalogIn(slot: Slot) = listOf(SlotItems.Catalog).filter { it in present(slot) }

        // the one service that used to replace home and search; spotify no longer does either
        val replacing = prefs[HomeSearchProviderKey].orEmpty()
            .ifBlank { if (prefs[SpotifyClientModeKey] == true) ServiceIds.SPOTIFY else "" }
            .takeIf { it.isNotBlank() && it != ServiceIds.SPOTIFY }

        var graph = GraphRules.everything()
        graph = graph.withStack(Slot.Search, listOfNotNull(replacing?.takeIf { it in present(Slot.Search) }) + catalogIn(Slot.Search))
        graph = graph.withStack(Slot.Home, listOfNotNull(replacing?.takeIf { it in present(Slot.Home) }) + catalogIn(Slot.Home))
        // autoplay always came from the catalog's radio; mochy's own picks only step in when it has nothing
        graph = graph.withStack(Slot.Queue, catalogIn(Slot.Queue) + SlotItems.Local)
        graph = graph.withStack(Slot.Share, shareStack(prefs, replacing, present(Slot.Share)))
        graph = graph.withStack(Slot.Sync, present(Slot.Sync).filter { syncsToday(prefs, it) })
        for (slot in listOf(Slot.Info, Slot.Covers, Slot.Accounts, Slot.Import, Slot.Fx)) {
            graph = graph.withStack(slot, present(slot).toList())
        }
        // everything installed now has had its chance, so an update doesn't push old modules into new places
        for (slot in Slot.entries.filter { it.ownedByGraph }) graph = graph.withSeen(slot, present(slot))
        // the old spotify canvas switch becomes its canvas row, paused while it was off
        if (prefs[SpotifyCanvasKey] != true) graph = graph.withPaused(Slot.Canvas, listOf(SlotItems.CanvasSpotify))
        migrateCanvasOrder(context, prefs)
        return graph.copy(template = GraphTemplates.CustomId)
    }

    private fun shareStack(prefs: Preferences, replacing: String?, present: Set<String>): List<String> {
        val chosen = when (prefs[PreferredShareLinkSourceKey]) {
            "spotify" -> ServiceIds.SPOTIFY
            "applemusic" -> ServiceIds.APPLE_MUSIC
            "youtube" -> SlotItems.Catalog
            // auto followed whichever service replaced home
            else -> replacing ?: SlotItems.Catalog
        }
        return listOf(chosen, SlotItems.Catalog).filter { it in present || it == SlotItems.Catalog }.distinct()
    }

    // each service's old auto sync switch, on unless someone turned it off
    private fun syncsToday(prefs: Preferences, id: String): Boolean = when (id) {
        SlotItems.Catalog -> prefs[YtmSyncKey] ?: true
        ServiceIds.APPLE_MUSIC -> prefs[AppleMusicAutoSyncKey] ?: true
        ServiceIds.NAVIDROME -> prefs[NavidromeAutoSyncKey] ?: true
        else -> true
    }

    // the six fixed orders become one list people can drag
    private suspend fun migrateCanvasOrder(context: Context, prefs: Preferences) {
        if (prefs[CanvasSourcesKey] != null) return
        val order = prefs[CanvasOrderKey]?.let { name -> CanvasOrder.entries.firstOrNull { it.name == name } } ?: CanvasOrder.APPLE_TIDAL_SPOTIFY
        val list = order.sources.map(::canvasKeyOf)
        context.dataStore.edit { it[CanvasSourcesKey] = list.joinToString(",") }
    }

    fun canvasKeyOf(source: CanvasSource): String = when (source) {
        CanvasSource.APPLE_MUSIC -> SlotItems.CanvasApple
        CanvasSource.TIDAL -> SlotItems.CanvasTidal
        CanvasSource.SPOTIFY -> SlotItems.CanvasSpotify
    }
}
