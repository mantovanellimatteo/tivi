package com.iptvapp.tv.data.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TvIdentityTest {
    @Test fun stessaTvStessoCodice() {
        val id = TvIdentity.idFrom("abcdef0123456789")!!
        assertEquals(id, TvIdentity.idFrom("abcdef0123456789"))
        assertNotEquals(id, TvIdentity.idFrom("abcdef0123456780"))
        assertEquals(id, SyncManager.deviceIdOf("secure-$id.json")) // buono come nome di file
    }
    @Test fun identificativiInutilizzabili() {
        assertNull(TvIdentity.idFrom(null)); assertNull(TvIdentity.idFrom("")); assertNull(TvIdentity.idFrom("9774d56d682e549c"))
    }
    @Test fun nomePulito() {
        assertEquals("TV in cucina", TvIdentity.clean("  TV \n in   cucina "))
        assertEquals(30, TvIdentity.clean("x".repeat(50)).length)
    }
}
