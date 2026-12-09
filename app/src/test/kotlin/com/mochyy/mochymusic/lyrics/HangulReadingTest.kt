package com.mochyy.mochymusic.lyrics

import org.junit.Assert.assertEquals
import org.junit.Test

class HangulReadingTest {
    @Test
    fun japaneseRomajiInHangul() {
        assertEquals("콘니치하", HangulReading.fromRomaji("konnichiha"))
        assertEquals("아리가토", HangulReading.fromRomaji("arigato"))
        assertEquals("츠키", HangulReading.fromRomaji("tsuki"))
        assertEquals("갓코", HangulReading.fromRomaji("gakko"))
        assertEquals("맛치", HangulReading.fromRomaji("matchi"))
        assertEquals("쿄", HangulReading.fromRomaji("kyo"))
        assertEquals("시샤스", HangulReading.fromRomaji("shishasu"))
        assertEquals("하피이", HangulReading.fromRomaji("hapii"))
        assertEquals("아아", HangulReading.fromRomaji("aa"))
        assertEquals("맛", HangulReading.fromRomaji("matt"))
        assertEquals("토-쿄-", HangulReading.fromRomaji("to-kyo-"))
        assertEquals("응", HangulReading.fromRomaji("n"))
        assertEquals("후지", HangulReading.fromRomaji("fuji"))
    }

    @Test
    fun chinesePinyinInHangul() {
        assertEquals("중", HangulReading.fromPinyin("zhong"))
        assertEquals("궈", HangulReading.fromPinyin("guo"))
        assertEquals("쉐", HangulReading.fromPinyin("xue"))
        assertEquals("자", HangulReading.fromPinyin("jia"))
        assertEquals("스", HangulReading.fromPinyin("shi"))
        assertEquals("니", HangulReading.fromPinyin("ni"))
        assertEquals("하오", HangulReading.fromPinyin("hao"))
        assertEquals("워", HangulReading.fromPinyin("wo"))
        assertEquals("아이", HangulReading.fromPinyin("ai"))
    }
}
