package com.iptvapp.tv.data.meta

import org.junit.Assert.assertEquals
import org.junit.Test

class TitleCleanerTest {
    private fun check(raw: String, title: String, year: Int?) =
        assertEquals(raw, TitleCleaner.Clean(title, year), TitleCleaner.clean(raw))

    @Test fun prefixes() {
        check("IT: Il Padrino (1972)", "Il Padrino", 1972)
        check("|IT| Dune - Parte Due 4K", "Dune - Parte Due", null)
        check("IT - La vita è bella (1997)", "La vita è bella", 1997)
        check("[ITA] Up", "Up", null)
        check("Up", "Up", null)
    }

    @Test fun tagsAndYears() {
        check("Inception [FHD] 2010", "Inception", 2010)
        check("Oppenheimer (2023) SUB ITA", "Oppenheimer", 2023)
        check("Interstellar 4K HDR", "Interstellar", null)
        check("Nuovo Cinema Paradiso 1988", "Nuovo Cinema Paradiso", 1988)
        check("1917", "1917", null)
        check("1917 (2019)", "1917", 2019)
        check("Blade Runner 2049 (2017)", "Blade Runner 2049", 2017)
        check("The.Matrix.1999.1080p.BluRay", "The Matrix", 1999)
        check("Il buono, il brutto, il cattivo", "Il buono, il brutto, il cattivo", null)
    }

    @Test fun norm() {
        assertEquals("la vita e bella", TitleCleaner.norm("La vita è bella!"))
    }
}
