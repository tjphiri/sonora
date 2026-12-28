package org.sonorahq.sonora

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.sonorahq.sonora.core.LyricsLine
import org.sonorahq.sonora.core.Status
import org.sonorahq.sonora.model.Position
import org.sonorahq.sonora.model.Taps
import org.sonorahq.sonora.ui.address
import org.sonorahq.sonora.ui.clock
import org.sonorahq.sonora.ui.current
import org.sonorahq.sonora.ui.sung
import org.sonorahq.sonora.web.belongs
import org.sonorahq.sonora.web.proves

class RulesTest {
    @Test
    fun `what the player reports outlives the answer to the tap behind it`() {
        val shown = mutableListOf<String>()
        val taps = Taps()
        taps.answered(1u) { shown += "loading" }
        taps.reported(1u) { shown += "playing" }
        // The report on the second tap overtakes its answer.
        taps.reported(2u) { shown += "paused" }
        taps.answered(2u) { shown += "late answer" }
        taps.reported(1u) { shown += "late report" }
        assertEquals(listOf("loading", "playing", "paused"), shown)
    }

    @Test
    fun `only a playing song moves on, and never past its end`() {
        val from = Position(ms = 9_000, durationMs = 10_000, at = 100)
        assertEquals(9_500, current(from, Status.PLAYING, 600))
        assertEquals(10_000, current(from, Status.PLAYING, 60_000))
        assertEquals(9_000, current(from, Status.PAUSED, 600))
        assertEquals(9_000, current(from, Status.LOADING, 600))
    }

    @Test
    fun `a sign-in is proven by a cookie with a value, not by a name inside another`() {
        assertTrue(proves("a=1; SAPISID=xyz", listOf("SAPISID")))
        assertFalse(proves("a=1; SAPISID=", listOf("SAPISID")))
        assertFalse(proves("a=SAPISID; NOTSAPISID=1", listOf("SAPISID")))
        assertFalse(proves("", listOf("SAPISID")))
    }

    @Test
    fun `a style reaches the service's own pages alone`() {
        assertTrue(belongs("https://secure.soundcloud.com/signin", "soundcloud.com"))
        assertTrue(belongs("https://soundcloud.com/", "soundcloud.com"))
        assertFalse(belongs("https://notsoundcloud.com/", "soundcloud.com"))
        assertFalse(belongs("https://accounts.google.com/?next=soundcloud.com", "soundcloud.com"))
        assertFalse(belongs(null, "soundcloud.com"))
    }

    @Test
    fun `the sung line is the last that began`() {
        val lines = listOf(1_000, 2_000, 2_000, 5_000).map { LyricsLine(it.toULong(), null, "", emptyList(), null, emptyList(), false) }
        assertEquals(-1, sung(lines, 999))
        assertEquals(0, sung(lines, 1_000))
        assertEquals(2, sung(lines, 4_999))
        assertEquals(3, sung(lines, 60_000))
    }

    @Test
    fun `times and addresses read as people write them`() {
        assertEquals("3:07", clock(187_900))
        assertEquals("1:02:05", clock(3_725_000))
        assertEquals("https://music.example.com", address(" music.example.com "))
        assertEquals("http://10.0.0.2:4533", address("http://10.0.0.2:4533"))
    }
}
