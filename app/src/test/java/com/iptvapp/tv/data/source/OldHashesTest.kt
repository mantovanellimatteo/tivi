package com.iptvapp.tv.data.source

import org.junit.Assert.assertEquals
import org.junit.Test

class OldHashesTest {
    @Test fun ritrovateCambiateESparite() {
        val old = OldHashes(longArrayOf(50, 10, 40, 20, 30), intArrayOf(5, 1, 4, 2, 3))
        val i = old.take(20)       // uguale: non si riscrive
        assertEquals(2, old.sortAt(i))
        assertEquals(4, old.sortAt(old.take(40)))
        assertEquals(-1, old.take(99)) // nuova o cambiata: si scrive
        assertEquals(-1, old.take(20)) // doppione nell'elenco: la seconda si riscrive
        assertEquals(listOf(10L, 30L, 50L), old.unseen()) // da togliere (o già sostituite)
    }

    @Test fun vuoto() {
        val old = OldHashes(LongArray(0))
        assertEquals(-1, old.take(1))
        assertEquals(emptyList<Long>(), old.unseen())
    }
}
