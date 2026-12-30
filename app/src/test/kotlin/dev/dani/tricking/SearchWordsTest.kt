package dev.dani.tricking

import org.junit.Assert.assertEquals
import org.junit.Test

/** How the search reads names, and when. */
class SearchWordsTest {
    @Test fun `accents, ligatures and wide letters are read as plain ones`() {
        val same = mapOf(
            "b twist 540 gyro" to listOf("B-Twist 540Gyro", "B-TWÍST 540gyrö", "b twi\u0301st 540 gy\u0308ro", "ｂ ｔｗｉｓｔ ５４０ ｇｙｒｏ", "b/twist…540_gyro"),
            "flash kick" to listOf("Flash Kick", "ﬂash kick", "flash \u212Aick", "FLASH KİCK"), // the Kelvin sign, a dotted capital I
            "websters" to listOf("Webster's", "Webster’s", "wébster's"),
            "" to listOf("", "' ’ -", "фляк", "翻"),
        )
        for ((plain, texts) in same) for (text in texts) assertEquals(text, plain, Search.words(text).joinToString(" "))
    }

    @Test fun `names are read once, when something is first typed`() {
        val read = mutableListOf<String>()
        val search = Search(listOf("Cork", "Raiz")) { read += it; listOf(it) }
        assertEquals(listOf("Cork", "Raiz"), search.find(""))
        assertEquals(emptyList<String>(), read)
        for (query in listOf("cork", "raiz")) assertEquals(query, search.find(query).single().lowercase())
        assertEquals(listOf("Cork", "Raiz"), read)
    }
}
