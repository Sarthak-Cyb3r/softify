package com.mochyy.mochymusic.modules

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// the words module makers write for their category, and the flairs mochy colours on its own
class ModuleCategoryTest {

    @Test
    fun theUsualWordsLandOnTheRightShelf() {
        assertEquals(ModuleCategory.Looks, ModuleCategory.parse("Theme"))
        assertEquals(ModuleCategory.Looks, ModuleCategory.parse("player"))
        assertEquals(ModuleCategory.AudioFx, ModuleCategory.parse("Audio FX"))
        assertEquals(ModuleCategory.AudioFx, ModuleCategory.parse("audio-fx"))
        assertEquals(ModuleCategory.Minigames, ModuleCategory.parse("game"))
        assertEquals(ModuleCategory.Integrations, ModuleCategory.parse("integration"))
        assertNull(ModuleCategory.parse("something else"))
        assertNull(ModuleCategory.parse(null))
    }

    @Test
    fun ownFlairsGetATone() {
        assertEquals(FlairTone.Blue, ModuleFlairs.own("Hi-res").tone)
        assertEquals(FlairTone.Green, ModuleFlairs.own("Must have").tone)
        assertEquals(FlairTone.Amber, ModuleFlairs.own("Paid").tone)
        assertEquals(FlairTone.Pink, ModuleFlairs.own("Minigame").tone)
        assertEquals(FlairTone.Neutral, ModuleFlairs.own("cozy").tone)
        assertEquals(3, ModuleFlairs.ofTags(listOf("a", "b", "c", "d")).size)
    }
}
