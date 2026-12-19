package com.iptvapp.tv.data.source

import org.junit.Assert.assertEquals
import org.junit.Test

class FindYearTest {
    private val regex = Regex("""\b(19[3-9]\d|20[0-4]\d)\b""")

    @Test fun comeLaRegex() {
        val titoli = listOf(
            "Il film (2019)", "IT: Titolo 1999", "2012", "Blade Runner 2049", "Spazio 2050", "Anno 1929 e 1930",
            "Codice 12019", "x2019", "2019x", "_2019", "2019_", "Film [2003] HD", "1984 - 2001", "", "Niente anni qui",
            "Serie S01E2019", "àèì 1975 ùò", "4K 2160p 2021", "Epoca2010-2011", "12345 2001",
        )
        for (t in titoli) assertEquals(t, regex.find(t)?.value?.toInt(), findYear(t))
    }
}
