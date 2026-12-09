// MoodAndGenresViewModel.kt

package com.mochyy.mochymusic.viewmodels

import com.mochyy.mochymusic.modules.graph.AppRoutes

import android.content.Context
import androidx.compose.runtime.mutableStateMapOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mochyy.mochymusic.backend.CatalogBackend
import com.mochyy.mochymusic.backend.ServiceIntegrationBackend
import com.mochyy.mochymusic.module.catalog.BrowseEndpoint
import com.mochyy.mochymusic.module.catalog.CatalogItem
import com.mochyy.mochymusic.module.catalog.MoodAndGenres
import com.mochyy.mochymusic.utils.reportException
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import javax.inject.Inject

private object MoodCoverCache {
    val covers = mutableStateMapOf<String, List<String>>()
    val requested = java.util.Collections.synchronizedSet(mutableSetOf<String>())
}

/** BrowseId prefix identifying categories supplied by an active ServiceIntegrationModule (Apple Music, Spotify, Navidrome). */
const val SERVICE_CATEGORY_PREFIX = "svc_cat:"

fun coverKey(browseId: String, params: String?): String = "$browseId|${params.orEmpty()}"

fun parseServiceCategoryQuery(browseId: String, fallbackTitle: String): String {
    val rest = browseId.removePrefix(SERVICE_CATEGORY_PREFIX)
    return rest.substringAfter(':', "").ifBlank { fallbackTitle }
}

private val DefaultCategoryPalette = longArrayOf(
    0xFFFA233BL, 0xFF5856D6L, 0xFF00C7BEL, 0xFFFF9500L,
    0xFFAF52DEL, 0xFF3478F6L, 0xFF30D158L, 0xFFFF2D55L,
)

@HiltViewModel
class MoodAndGenresViewModel
@Inject
constructor(
    @ApplicationContext private val context: Context,
) : ViewModel() {
    val moodAndGenres = MutableStateFlow<List<MoodAndGenres>?>(null)

    val covers = MoodCoverCache.covers

    private val gate = Semaphore(3)

    init {
        // browse follows the service search opens on, from the app graph's search stack
        val providerPrefFlow = AppRoutes.plan.map { AppRoutes.searchServiceId() }.distinctUntilChanged()

        viewModelScope.launch(Dispatchers.IO) {
            combine(
                providerPrefFlow,
                ServiceIntegrationBackend.stateVersion,
                CatalogBackend.isAvailable,
            ) { pref, ver, avail -> Triple(pref, ver, avail) }
                .collectLatest { (_, _, catalogAvailable) ->
                    val activeMod = ServiceHomeProvider.activeSearchModule()
                    if (activeMod != null) {
                        val rawCategories = runCatching { activeMod.categories() }.getOrDefault(emptyList())
                        if (rawCategories.isNotEmpty()) {
                            val grouped = LinkedHashMap<String, MutableList<MoodAndGenres.Item>>()
                            rawCategories.forEachIndexed { idx, cat ->
                                val sectionTitle = cat.subtitle?.takeIf { it.isNotBlank() } ?: "${activeMod.info.name} Categories"
                                val query = cat.query?.takeIf { it.isNotBlank() } ?: cat.title
                                val browseId = "$SERVICE_CATEGORY_PREFIX${activeMod.serviceId}:$query"
                                val color = cat.colorHex ?: DefaultCategoryPalette[idx % DefaultCategoryPalette.size]
                                val item = MoodAndGenres.Item(
                                    title = cat.title,
                                    stripeColor = color,
                                    endpoint = BrowseEndpoint(browseId = browseId),
                                )
                                grouped.getOrPut(sectionTitle) { mutableListOf() } += item
                                cat.artworkUrl?.takeIf { it.isNotBlank() }?.let { art ->
                                    MoodCoverCache.covers[coverKey(browseId, null)] = listOf(art)
                                }
                            }
                            moodAndGenres.value = grouped.map { (title, items) ->
                                MoodAndGenres(title = title, items = items)
                            }
                        } else {
                            moodAndGenres.value = emptyList()
                        }
                        return@collectLatest
                    }

                    if (!catalogAvailable) {
                        moodAndGenres.value = emptyList()
                        return@collectLatest
                    }

                    CatalogBackend
                        .moodAndGenres()
                        .onSuccess {
                            moodAndGenres.value = it
                        }.onFailure {
                            reportException(it)
                        }
                }
        }
    }

    fun requestCovers(browseId: String, params: String?) {
        val key = coverKey(browseId, params)
        if (MoodCoverCache.covers.containsKey(key)) return
        if (!MoodCoverCache.requested.add(key)) return

        if (browseId.startsWith(SERVICE_CATEGORY_PREFIX)) {
            val rest = browseId.removePrefix(SERVICE_CATEGORY_PREFIX)
            val serviceId = rest.substringBefore(':', "")
            val query = rest.substringAfter(':', "")
            if (serviceId.isBlank() || query.isBlank()) return
            viewModelScope.launch(Dispatchers.IO) {
                gate.withPermit {
                    val result = runCatching { ServiceIntegrationBackend.search(serviceId, query, limit = 6) }.getOrNull()
                    val urls = buildList {
                        result?.playlists.orEmpty().mapNotNullTo(this) { it.artworkUrl }
                        result?.albums.orEmpty().mapNotNullTo(this) { it.artworkUrl }
                        result?.tracks.orEmpty().mapNotNullTo(this) { it.artworkUrl }
                    }.filter { it.isNotBlank() }.distinct().take(2)
                    if (urls.isNotEmpty()) {
                        MoodCoverCache.covers[key] = urls
                    } else {
                        MoodCoverCache.requested.remove(key)
                    }
                }
            }
            return
        }

        viewModelScope.launch(Dispatchers.IO) {
            gate.withPermit {
                CatalogBackend.browse(browseId, params)
                    .onSuccess { result ->
                        val urls = result.items
                            .asSequence()
                            .flatMap { it.items.asSequence() }
                            .mapNotNull(CatalogItem::thumbnail)
                            .distinct()
                            .take(2)
                            .toList()
                        if (urls.isNotEmpty()) {
                            MoodCoverCache.covers[key] = urls
                        }
                    }
                    .onFailure {
                        MoodCoverCache.requested.remove(key)
                    }
            }
        }
    }
}
