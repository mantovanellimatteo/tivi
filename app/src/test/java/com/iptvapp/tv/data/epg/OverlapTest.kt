package com.iptvapp.tv.data.epg

import org.junit.Assert.assertEquals
import org.junit.Test

class OverlapTest {
    private val m = 60_000L
    private fun p(start: Long, stop: Long, t: String) = ChannelProgramme("c", start * m, stop * m, t, null, null, null, null)
    private fun List<ChannelProgramme>.spans() = map { "${it.title}:${it.start / m}-${it.stop / m}" }

    @Test fun cleanListUnchanged() {
        val l = listOf(p(0, 30, "a"), p(30, 60, "b"))
        assertEquals(l, l.withoutOverlaps())
    }

    @Test fun shiftedDuplicateTrimsEarlier() {
        assertEquals(listOf("a:0-5", "a2:5-35", "b:35-60"), listOf(p(5, 35, "a2"), p(0, 30, "a"), p(35, 60, "b")).withoutOverlaps().spans())
    }

    @Test fun almostSameStartKeepsLater() {
        val b = p(10, 40, "b").copy(start = 10 * m + 30_000)
        assertEquals(listOf("x:0-10", "b:10-40"), listOf(p(0, 10, "x"), p(10, 40, "a"), b).withoutOverlaps().spans())
    }

    @Test fun longBlockCutAtFirstRealProgramme() {
        assertEquals(listOf("blk:0-60", "a:60-90", "b:90-120"), listOf(p(0, 600, "blk"), p(60, 90, "a"), p(90, 120, "b")).withoutOverlaps().spans())
    }
}
