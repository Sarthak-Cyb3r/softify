package com.softify

import com.softify.core.network.HttpClientFactory
import com.softify.data.lyrics.LrcLibProvider
import kotlin.test.Test
import kotlin.test.assertEquals

class LrcLibParserTest {
    @Test
    fun parsesCentisecondsAndMillisecondsInOrder() {
        val provider = LrcLibProvider(HttpClientFactory.create())
        val lines = provider.parseLrc(
            """
            [01:05.50] Second
            [00:12.345] First
            [00:16.5] Middle
            """.trimIndent(),
        )
        assertEquals(listOf("First", "Middle", "Second"), lines.map { it.text })
        assertEquals(12_345L, lines[0].timestampMs)
        assertEquals(16_500L, lines[1].timestampMs)
        assertEquals(65_500L, lines[2].timestampMs)
    }
}
