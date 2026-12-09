// the small tags under a module's name: what it says about itself plus what mochy knows (update waiting, who signed it, account), three at most

package com.mochyy.mochymusic.modules

import com.mochyy.mochymusic.module.AccountState
import com.mochyy.mochymusic.module.ModuleIdentity

enum class FlairTone { Green, Amber, Red, Blue, Pink, Neutral }

/** the facts mochy can tell on its own, each drawn with its own words from the strings */
enum class FlairKind { Update, Official, Community, Preinstalled, BuiltIn, SignIn, SignInAgain, Lossless }

sealed interface ModuleFlair {
    val tone: FlairTone

    data class Known(val kind: FlairKind, override val tone: FlairTone) : ModuleFlair

    /** a flair the module wrote itself, shown as written */
    data class Own(val text: String, override val tone: FlairTone) : ModuleFlair
}

object ModuleFlairs {

    const val MaxShown = 3

    fun of(entry: ModuleEntry): List<ModuleFlair> = buildList {
        if (entry.update != null) add(ModuleFlair.Known(FlairKind.Update, FlairTone.Blue))
        when (entry.account) {
            is AccountState.Expired -> add(ModuleFlair.Known(FlairKind.SignInAgain, FlairTone.Red))
            AccountState.SignedOut -> if (entry.module.signIn != null) add(ModuleFlair.Known(FlairKind.SignIn, FlairTone.Amber))
            is AccountState.SignedIn -> Unit
        }
        (entry.module as? ModuleIdentity)?.flairs.orEmpty().forEach { add(own(it)) }
        if (playsLossless(entry)) add(ModuleFlair.Known(FlairKind.Lossless, FlairTone.Blue))
        trustOf(entry.origin)?.let(::add)
    }.distinctBy { (it as? ModuleFlair.Known)?.kind ?: (it as ModuleFlair.Own).text.lowercase() }.take(MaxShown)

    /** a feed post's tags read the same way, so the store and the hub agree on colours */
    fun ofTags(tags: List<String>): List<ModuleFlair> = tags.map(::own).take(MaxShown)

    fun own(text: String): ModuleFlair.Own = ModuleFlair.Own(text.trim(), toneOf(text))

    private fun toneOf(text: String): FlairTone {
        val word = text.trim().lowercase()
        return when {
            listOf("hi-res", "hires", "hi res", "lossless", "flac", "24-bit", "24bit").any { it in word } -> FlairTone.Blue
            listOf("must have", "must-have", "essential", "recommended").any { it in word } -> FlairTone.Green
            listOf("paid", "premium", "beta", "experimental").any { it in word } -> FlairTone.Amber
            listOf("minigame", "game").any { it in word } -> FlairTone.Pink
            else -> FlairTone.Neutral
        }
    }

    private fun trustOf(origin: ModuleOrigin): ModuleFlair? = when (origin) {
        is ModuleOrigin.Pack -> when {
            origin.preinstalled -> ModuleFlair.Known(FlairKind.Preinstalled, FlairTone.Neutral)
            origin.official -> ModuleFlair.Known(FlairKind.Official, FlairTone.Green)
            else -> ModuleFlair.Known(FlairKind.Community, FlairTone.Amber)
        }
        ModuleOrigin.BuiltIn -> ModuleFlair.Known(FlairKind.BuiltIn, FlairTone.Neutral)
        else -> null
    }

    // a song source whose own quality choice offers lossless or hi-res
    private fun playsLossless(entry: ModuleEntry): Boolean = entry.module.choices.any { choice ->
        choice.options.any { option ->
            val id = option.id.lowercase()
            "lossless" in id || "hi_res" in id || "hires" in id || id == "flac"
        }
    }
}
