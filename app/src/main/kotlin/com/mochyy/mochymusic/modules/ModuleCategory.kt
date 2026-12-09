// which shelf a module sits on in the module manager, the store and the app graph: what it says it is, else what it adds

package com.mochyy.mochymusic.modules

import com.mochyy.mochymusic.module.MochyModule
import com.mochyy.mochymusic.module.ModuleFeature
import com.mochyy.mochymusic.module.ModuleIdentity
import com.mochyy.mochymusic.module.ServiceIntegrationModule
import com.mochyy.mochymusic.module.bridge.BridgedModule
import com.mochyy.mochymusic.modules.code.CodeSkinModule

enum class ModuleCategory(val wire: String) {
    Looks("looks"),
    Sources("sources"),
    Packs("packs"),
    Integrations("integrations"),
    AudioFx("audio_fx"),
    Minigames("minigames"),
    Lyrics("lyrics"),
    Info("info"),
    Tools("tools"),
    ;

    /** which tile on the module manager hub this category lives under */
    fun onHub(): ModuleCategory = when (this) {
        Lyrics, Info, Tools -> Sources
        else -> this
    }

    companion object {
        // the words makers actually write, so "theme", "skin" or "player" all land on looks
        private val Aliases = mapOf(
            "look" to Looks, "looks" to Looks, "theme" to Looks, "skin" to Looks, "player" to Looks, "players" to Looks,
            "source" to Sources, "sources" to Sources, "audio" to Sources, "stream" to Sources, "catalog" to Sources,
            "pack" to Packs, "packs" to Packs, "modulepack" to Packs,
            "integration" to Integrations, "integrations" to Integrations, "account" to Integrations, "service" to Integrations,
            "audio_fx" to AudioFx, "audiofx" to AudioFx, "fx" to AudioFx, "effects" to AudioFx, "dsp" to AudioFx,
            "minigame" to Minigames, "minigames" to Minigames, "game" to Minigames, "games" to Minigames,
            "lyrics" to Lyrics, "lyric" to Lyrics,
            "info" to Info, "metadata" to Info, "covers" to Info, "canvas" to Info,
            "tool" to Tools, "tools" to Tools, "other" to Tools,
        )

        fun parse(raw: String?): ModuleCategory? {
            val key = raw?.trim()?.lowercase()?.replace(' ', '_')?.replace('-', '_') ?: return null
            return Aliases[key] ?: Aliases[key.replace("_", "")]
        }

        fun fromWire(wire: String?): ModuleCategory? = entries.firstOrNull { it.wire == wire }
    }
}

/** the row inside a category: what kind of look, source or effect it is; [category] is the hub tile it sits under */
enum class ModuleSubcategory(val wire: String, val category: ModuleCategory) {
    Player("player", ModuleCategory.Looks),
    Theme("theme", ModuleCategory.Looks),
    Bar("bar", ModuleCategory.Looks),
    Font("font", ModuleCategory.Looks),
    Stream("stream", ModuleCategory.Sources),
    Catalog("catalog", ModuleCategory.Sources),
    Lyrics("lyrics", ModuleCategory.Sources),
    Info("info", ModuleCategory.Sources),
    Eq("eq", ModuleCategory.AudioFx),
    Effects("effects", ModuleCategory.AudioFx),
    Spatial("spatial", ModuleCategory.AudioFx),
    Dsp("dsp", ModuleCategory.AudioFx),
    ;

    companion object {
        // the words makers write, so "whole app", "navbar" or "equalizer" land on the right row
        private val Aliases = mapOf(
            "player" to Player, "players" to Player, "now_playing" to Player,
            "theme" to Theme, "themes" to Theme, "whole_app" to Theme, "app" to Theme, "app_theme" to Theme,
            "bar" to Bar, "nav_bar" to Bar, "navbar" to Bar, "navigation" to Bar, "glass" to Bar,
            "font" to Font, "fonts" to Font, "type" to Font,
            "stream" to Stream, "streaming" to Stream, "audio" to Stream, "songs" to Stream,
            "catalog" to Catalog, "search" to Catalog, "home" to Catalog,
            "lyrics" to Lyrics, "lyric" to Lyrics,
            "info" to Info, "song_info" to Info, "metadata" to Info, "covers" to Info, "canvas" to Info,
            "eq" to Eq, "equalizer" to Eq, "equaliser" to Eq,
            "effects" to Effects, "effect" to Effects, "fx" to Effects,
            "spatial" to Spatial, "surround" to Spatial, "atmos" to Spatial, "3d" to Spatial,
            "dsp" to Dsp, "script" to Dsp, "scripts" to Dsp, "liveprog" to Dsp,
        )

        fun parse(raw: String?): ModuleSubcategory? {
            val key = raw?.trim()?.lowercase()?.replace(' ', '_')?.replace('-', '_') ?: return null
            return Aliases[key] ?: Aliases[key.replace("_", "")]
        }

        fun of(category: ModuleCategory): List<ModuleSubcategory> = entries.filter { it.category == category }
    }
}

object ModuleCategories {

    fun of(entry: ModuleEntry): ModuleCategory = of(entry.module)

    fun of(module: MochyModule): ModuleCategory {
        ModuleCategory.parse((module as? ModuleIdentity)?.category)?.let { return it }
        val adds = module.adds
        return when {
            isIntegration(module) -> ModuleCategory.Integrations
            hasSurface(module) -> ModuleCategory.Minigames
            ModuleFeature.AudioSource in adds || ModuleFeature.Catalog in adds -> ModuleCategory.Sources
            ModuleFeature.Look in adds -> ModuleCategory.Looks
            ModuleFeature.AudioProcessor in adds -> ModuleCategory.AudioFx
            ModuleFeature.Lyrics in adds -> ModuleCategory.Lyrics
            ModuleFeature.Metadata in adds || ModuleFeature.Cover in adds || ModuleFeature.Canvas in adds -> ModuleCategory.Info
            else -> ModuleCategory.Tools
        }
    }

    /** which row of its hub tile a module sits in: what it says, as long as that row belongs to its tile, else what it adds; null when its tile has no rows */
    fun subOf(module: MochyModule): ModuleSubcategory? {
        val tile = of(module).onHub()
        ModuleSubcategory.parse((module as? ModuleIdentity)?.subcategory)?.takeIf { it.category == tile }?.let { return it }
        val adds = module.adds
        return when (tile) {
            ModuleCategory.Looks -> lookRow(module)
            ModuleCategory.Sources -> when {
                ModuleFeature.AudioSource in adds -> ModuleSubcategory.Stream
                ModuleFeature.Catalog in adds -> ModuleSubcategory.Catalog
                ModuleFeature.Lyrics in adds -> ModuleSubcategory.Lyrics
                ModuleFeature.Metadata in adds || ModuleFeature.Cover in adds || ModuleFeature.Canvas in adds -> ModuleSubcategory.Info
                else -> null
            }
            ModuleCategory.AudioFx -> ModuleSubcategory.Effects
            else -> null
        }
    }

    // reads the look's own parts, which parses it, so callers do this off the main thread
    private fun lookRow(module: MochyModule): ModuleSubcategory? {
        val skin = (module as? com.mochyy.mochymusic.modules.skin.SkinSource)?.skin
            // a look with no parts of its own only sets mochy's own options, a player style among them
            ?: return if (runCatching { (module as? com.mochyy.mochymusic.module.LookModule)?.look?.containsKey(com.mochyy.mochymusic.module.LookSetting.PLAYER_STYLE) }.getOrNull() == true) {
                ModuleSubcategory.Player
            } else {
                ModuleSubcategory.Theme
            }
        return when {
            skin.theme != null || skin.appBackground != null -> ModuleSubcategory.Theme
            skin.players.isNotEmpty() || skin.mini != null -> ModuleSubcategory.Player
            skin.bar != null || skin.glass != null -> ModuleSubcategory.Bar
            skin.font != null -> ModuleSubcategory.Font
            else -> ModuleSubcategory.Theme
        }
    }

    // a bridged module always implements the interface, so only its own flag counts
    private fun isIntegration(module: MochyModule): Boolean = when (module) {
        is BridgedModule -> module.supportsServiceIntegration || ModuleFeature.Integration in module.adds
        else -> module is ServiceIntegrationModule || ModuleFeature.Integration in module.adds
    }

    private fun hasSurface(module: MochyModule): Boolean =
        (module as? CodeSkinModule)?.hasSurface == true || (module as? BridgedModule)?.surface != null
}
