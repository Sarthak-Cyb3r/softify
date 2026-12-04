package com.softify.shared.network

import com.softify.shared.db.currentTimeMs
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

@Serializable(with = ModuleFeatureSerializer::class)
enum class ModuleFeature {
    @SerialName("audio_source") AudioSource,
    @SerialName("lyrics") Lyrics,
    @SerialName("look") Look,
    @SerialName("metadata") Metadata,
    @SerialName("audio_processor") AudioProcessor,
}

object ModuleFeatureSerializer : KSerializer<ModuleFeature> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("ModuleFeature", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: ModuleFeature) {
        val wire = when (value) {
            ModuleFeature.AudioSource -> "audio_source"
            ModuleFeature.Lyrics -> "lyrics"
            ModuleFeature.Look -> "look"
            ModuleFeature.Metadata -> "metadata"
            ModuleFeature.AudioProcessor -> "audio_processor"
        }
        encoder.encodeString(wire)
    }

    override fun deserialize(decoder: Decoder): ModuleFeature {
        return when (decoder.decodeString().trim().lowercase().replace("-", "_")) {
            "audiosource", "audio_source", "source" -> ModuleFeature.AudioSource
            "lyrics" -> ModuleFeature.Lyrics
            "look", "theme", "ui" -> ModuleFeature.Look
            "metadata", "meta" -> ModuleFeature.Metadata
            "audioprocessor", "audio_processor", "dsp", "processor" -> ModuleFeature.AudioProcessor
            else -> ModuleFeature.Metadata
        }
    }
}

@Serializable
data class ModuleManifest(
    val id: String,
    val name: String,
    val version: String = "1.0.0",
    val description: String = "",
    val author: String = "Softify",
    val features: List<ModuleFeature> = emptyList(),
    @SerialName("entry_url") val entryUrl: String? = null,
    @SerialName("source_prefix") val sourcePrefix: String? = null,
    @SerialName("built_in") val isBuiltIn: Boolean = false,
    val priority: Int = 100,
    val enabled: Boolean = true,
    @SerialName("supports_lossless") val supportsLossless: Boolean = false,
)

class ModuleStoreCatalog(
    private val client: HttpClient = createSoftifyHttpClient(),
) {
    suspend fun fetchCatalog(catalogUrl: String = DEFAULT_CATALOG_URL): List<ModuleManifest> {
        val builtins = builtInModules()
        val raw = runCatching {
            client.get(catalogUrl) {
                header("Accept", "application/json")
                header("User-Agent", USER_AGENT)
            }.bodyAsText()
        }.getOrNull() ?: return builtins

        val remote = parseRemoteCatalog(raw)
        if (remote.isEmpty()) return builtins

        val merged = LinkedHashMap<String, ModuleManifest>()
        builtins.forEach { merged[it.id] = it }
        remote.forEach { module ->
            if (!merged.containsKey(module.id)) {
                merged[module.id] = module
            }
        }
        return merged.values.sortedBy { it.priority }
    }

    internal fun parseRemoteCatalog(raw: String): List<ModuleManifest> {
        val root = runCatching { SoftifyJson.parseToJsonElement(raw) }.getOrNull() ?: return emptyList()
        val array = when (root) {
            is JsonArray -> root
            is JsonObject -> root["modules"]?.jsonArray ?: root["items"]?.jsonArray
            else -> null
        } ?: return emptyList()

        return array.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            runCatching { SoftifyJson.decodeFromJsonElement(ModuleManifest.serializer(), obj) }
                .getOrNull()
                ?.takeIf { it.id.isNotBlank() && it.name.isNotBlank() }
                ?: parseLenientManifest(obj)
        }
    }

    private fun parseLenientManifest(obj: JsonObject): ModuleManifest? {
        val id = obj["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
        val name = obj["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
        val features = obj["features"]?.jsonArray.orEmpty().mapNotNull { feat ->
            val rawFeat = feat.jsonPrimitive.contentOrNull?.trim()?.lowercase()?.replace("-", "_")
            when (rawFeat) {
                "audiosource", "audio_source", "source" -> ModuleFeature.AudioSource
                "lyrics" -> ModuleFeature.Lyrics
                "look", "theme", "ui" -> ModuleFeature.Look
                "metadata", "meta" -> ModuleFeature.Metadata
                "audioprocessor", "audio_processor", "dsp", "processor" -> ModuleFeature.AudioProcessor
                else -> null
            }
        }
        return ModuleManifest(
            id = id,
            name = name,
            version = obj["version"]?.jsonPrimitive?.contentOrNull ?: "1.0.0",
            description = obj["description"]?.jsonPrimitive?.contentOrNull ?: "",
            author = obj["author"]?.jsonPrimitive?.contentOrNull ?: "Community",
            features = features,
            entryUrl = obj["entry_url"]?.jsonPrimitive?.contentOrNull
                ?: obj["entryUrl"]?.jsonPrimitive?.contentOrNull
                ?: obj["url"]?.jsonPrimitive?.contentOrNull,
            sourcePrefix = obj["source_prefix"]?.jsonPrimitive?.contentOrNull
                ?: obj["sourcePrefix"]?.jsonPrimitive?.contentOrNull,
            isBuiltIn = obj["built_in"]?.jsonPrimitive?.booleanOrNull ?: false,
            priority = obj["priority"]?.jsonPrimitive?.intOrNull ?: 100,
            enabled = obj["enabled"]?.jsonPrimitive?.booleanOrNull ?: true,
            supportsLossless = obj["supports_lossless"]?.jsonPrimitive?.booleanOrNull
                ?: obj["supportsLossless"]?.jsonPrimitive?.booleanOrNull
                ?: false,
        )
    }

    companion object {
        const val DEFAULT_CATALOG_URL =
            "https://raw.githubusercontent.com/realidkroo/Mochy-Music/main/modules/catalog.json"

        private const val USER_AGENT = "Softify/1.0 (KMP; ModuleStore)"

        fun builtInModules(): List<ModuleManifest> = listOf(
            ModuleManifest(
                id = "jiosaavn",
                name = "JioSaavn Audio Source",
                version = "1.0.0",
                description = "Built-in JioSaavn catalog search and DES-decrypted AAC streams.",
                author = "Softify",
                features = listOf(ModuleFeature.AudioSource, ModuleFeature.Metadata),
                sourcePrefix = "saavn_",
                isBuiltIn = true,
                priority = 10,
                enabled = true,
            ),
            ModuleManifest(
                id = "innertube_player",
                name = "InnerTube Player",
                version = "1.0.0",
                description = "Direct YouTube Music /youtubei/v1/player adaptive audio resolver.",
                author = "Softify",
                features = listOf(ModuleFeature.AudioSource, ModuleFeature.Metadata),
                sourcePrefix = "yt_",
                isBuiltIn = true,
                priority = 20,
                enabled = true,
            ),
            ModuleManifest(
                id = "monochrome_lossless",
                name = "Monochrome Lossless",
                version = "1.0.0",
                description = "Tidal-backed lossless FLAC/AAC stream resolver via Monochrome API.",
                author = "Softify",
                features = listOf(ModuleFeature.AudioSource, ModuleFeature.Metadata),
                sourcePrefix = "mono_",
                isBuiltIn = true,
                priority = 30,
                enabled = true,
                supportsLossless = true,
            ),
            ModuleManifest(
                id = "piped",
                name = "Piped Fallback",
                version = "1.0.0",
                description = "Federated Piped /streams fallback resolver for YouTube tracks.",
                author = "Softify",
                features = listOf(ModuleFeature.AudioSource),
                sourcePrefix = "yt_",
                isBuiltIn = true,
                priority = 40,
                enabled = true,
            ),
            ModuleManifest(
                id = "apple_music_preview",
                name = "Apple Music Preview / HLS",
                version = "1.0.0",
                description = "Apple Music / iTunes catalog search and AAC/HLS preview streams.",
                author = "Softify",
                features = listOf(ModuleFeature.AudioSource, ModuleFeature.Metadata),
                sourcePrefix = "apple_",
                isBuiltIn = true,
                priority = 50,
                enabled = false,
            ),
            ModuleManifest(
                id = "composite_lyrics",
                name = "Composite Lyrics",
                version = "1.0.0",
                description = "Multi-provider synced LRC and word-level lyrics provider.",
                author = "Softify",
                features = listOf(ModuleFeature.Lyrics),
                isBuiltIn = true,
                priority = 10,
                enabled = true,
            ),
            ModuleManifest(
                id = "rust_dsp",
                name = "Softify Rust DSP",
                version = "1.0.0",
                description = "Native Rust 10-band EQ, loudness normalization, and bass boost.",
                author = "Softify",
                features = listOf(ModuleFeature.AudioProcessor),
                isBuiltIn = true,
                priority = 10,
                enabled = true,
            ),
        )
    }
}

data class ModuleStoreState(
    val modules: List<ModuleManifest> = ModuleStoreCatalog.builtInModules().sortedBy { it.priority },
    val isLoading: Boolean = false,
    val lastError: String? = null,
    val lastUpdatedMs: Long = 0L,
)

class ModuleStoreClient(
    private val catalog: ModuleStoreCatalog = ModuleStoreCatalog(),
) {
    private val _state = MutableStateFlow(ModuleStoreState())
    val state: StateFlow<ModuleStoreState> = _state.asStateFlow()

    suspend fun refreshCatalog(catalogUrl: String = ModuleStoreCatalog.DEFAULT_CATALOG_URL): List<ModuleManifest> {
        _state.update { it.copy(isLoading = true, lastError = null) }
        return runCatching {
            val fetched = catalog.fetchCatalog(catalogUrl)
            val existingById = _state.value.modules.associateBy { it.id }
            val merged = fetched.map { incoming ->
                val existing = existingById[incoming.id]
                if (existing != null) {
                    incoming.copy(enabled = existing.enabled, priority = existing.priority)
                } else {
                    incoming
                }
            }.sortedBy { it.priority }
            _state.update {
                it.copy(
                    modules = merged,
                    isLoading = false,
                    lastError = null,
                    lastUpdatedMs = currentTimeMs(),
                )
            }
            merged
        }.getOrElse { err ->
            _state.update {
                it.copy(
                    isLoading = false,
                    lastError = err.message ?: "Failed to refresh module catalog",
                )
            }
            _state.value.modules
        }
    }

    fun setModuleEnabled(moduleId: String, enabled: Boolean) {
        _state.update { current ->
            val updated = current.modules.map { module ->
                if (module.id == moduleId) module.copy(enabled = enabled) else module
            }
            current.copy(modules = updated)
        }
    }

    fun setModulePriority(moduleId: String, priority: Int) {
        _state.update { current ->
            val updated = current.modules
                .map { module -> if (module.id == moduleId) module.copy(priority = priority) else module }
                .sortedBy { it.priority }
            current.copy(modules = updated)
        }
    }

    fun reorderModules(orderedIds: List<String>) {
        _state.update { current ->
            val orderIndex = orderedIds.withIndex().associate { it.value to it.index }
            val updated = current.modules.map { module ->
                val idx = orderIndex[module.id]
                if (idx != null) module.copy(priority = (idx + 1) * 10) else module
            }.sortedBy { it.priority }
            current.copy(modules = updated)
        }
    }

    fun enabledModules(feature: ModuleFeature? = null): List<ModuleManifest> =
        _state.value.modules
            .asSequence()
            .filter { it.enabled }
            .filter { feature == null || feature in it.features }
            .sortedBy { it.priority }
            .toList()

    fun isEnabled(moduleId: String): Boolean =
        _state.value.modules.firstOrNull { it.id == moduleId }?.enabled == true
}
