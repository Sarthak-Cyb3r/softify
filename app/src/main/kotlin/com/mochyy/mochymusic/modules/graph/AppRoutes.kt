// the compiled app graph as the rest of the app reads it: is a slot plugged in, what's paused, and who answers search, home, up next, links and sync

package com.mochyy.mochymusic.modules.graph

import com.mochyy.mochymusic.backend.CatalogBackend
import com.mochyy.mochymusic.backend.ServiceIntegrationBackend
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object AppRoutes {

    private val _plan = MutableStateFlow(RoutePlan.Unread)

    /** changes whenever the graph or the modules behind it change, so home and search can follow */
    val plan: StateFlow<RoutePlan> = _plan.asStateFlow()

    fun publish(plan: RoutePlan) {
        _plan.value = plan
    }

    fun isLive(slot: Slot): Boolean = _plan.value.isLive(slot)

    fun isPaused(slot: Slot, id: String): Boolean = _plan.value.isPaused(slot, id)

    /** false once a split slot's quality node for [id] is unplugged, when the source falls back to its own default */
    fun usesQuality(slot: Slot, id: String): Boolean = !_plan.value.isQualityOff(slot, id)

    /** the quality [id] saves downloads at when someone picked one on its download quality node */
    fun downloadPick(id: String): String? = _plan.value.downloadPicks[id]

    /** whether a stack row can answer right now: the catalog once a pack has one, a service once it's signed in */
    fun usable(id: String): Boolean = when (id) {
        SlotItems.Catalog -> CatalogBackend.isAvailable.value
        SlotItems.Local -> true
        else -> ServiceIntegrationBackend.isSignedIn(id)
    }

    /** a choice slot's stack in order, only the rows that can answer now */
    fun sources(slot: Slot): List<String> {
        val plan = _plan.value
        // before the graph is read nothing is installed yet anyway, so the catalog answers as it always did
        if (!plan.compiled) return Defaults[slot].orEmpty().filter(::usable)
        return plan.active(slot).filter(::usable)
    }

    /** the service that fills home instead of the catalog, null when the catalog's own home comes first */
    fun homeServiceId(): String? = sources(Slot.Home).firstOrNull()?.takeIf(::isService)

    /** services further down the home stack, whose shelves go under the main feed */
    fun extraHomeServices(): List<String> = sources(Slot.Home).drop(1).filter(::isService)

    /** the service search goes to first, null for the catalog */
    fun searchServiceId(): String? = sources(Slot.Search).firstOrNull()?.takeIf(::isService)

    /** every source search can switch between, the first being the one it opens on */
    fun searchSources(): List<String> = sources(Slot.Search)

    fun queueSources(): List<String> = sources(Slot.Queue)

    /** link sources in order; a service only has to be installed, since matching a song needs no account */
    fun shareSources(): List<String> {
        val plan = _plan.value
        if (!plan.compiled) return listOf(SlotItems.Catalog)
        return plan.active(Slot.Share).filter { it == SlotItems.Catalog || ServiceIntegrationBackend.isInstalled(it) }
    }

    /** the accounts that sync: in sync to and signed in */
    fun syncTargets(): List<String> = sources(Slot.Sync)

    fun syncsTo(id: String): Boolean = _plan.value.let { it.compiled && id in it.active(Slot.Sync) }

    fun importSources(): List<String> = sources(Slot.Import)

    fun isService(id: String): Boolean = id != SlotItems.Catalog && id != SlotItems.Local

    private val Defaults = mapOf(
        Slot.Search to listOf(SlotItems.Catalog),
        Slot.Home to listOf(SlotItems.Catalog),
        Slot.Queue to listOf(SlotItems.Catalog),
        Slot.Share to listOf(SlotItems.Catalog),
    )
}
