package com.choir.songbook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DataTest {

    @Test
    fun catalogValidationPasses() {
        val report = BookCatalog.validationReport
        assertTrue(report.errors.toString(), report.ok)
    }

    @Test
    fun printedNumberUsesSongPrintedByIndex() {
        for (book in SongRepository.books) {
            if (book.ui.songPrinted.isEmpty()) continue
            for (index in book.songs.indices) {
                val song = book.songs[index]
                assertEquals(
                    "${book.id} ${song.no}",
                    book.ui.songPrinted[index],
                    song.printedNumber()
                )
            }
        }
    }

    @Test
    fun chineseSimplifyHandlesCommonPairs() {
        assertEquals("爱", Chinese.simplify("愛"))
        assertEquals("国", Chinese.simplify("國"))
        assertEquals("万", Chinese.simplify("萬"))
    }
}
