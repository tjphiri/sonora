package org.sonorahq.sonora

import org.junit.Assert.assertEquals
import org.junit.Test
import org.sonorahq.sonora.core.Track
import org.sonorahq.sonora.model.Kept
import org.sonorahq.sonora.model.arranged
import org.sonorahq.sonora.model.interleaved
import org.sonorahq.sonora.model.of
import org.sonorahq.sonora.model.payable
import org.sonorahq.sonora.model.runs
import org.sonorahq.sonora.model.sortable
import org.sonorahq.sonora.model.timeline

class CollateTest {
    private fun track(provider: String, id: String) =
        Track(provider, id, id, "", "", emptyList(), "", null, null, 0uL, false, true, 0u, 0u)

    @Test
    fun `sources take turns until each runs out`() {
        assertEquals(listOf(1, 10, 20, 2, 21, 3), interleaved(listOf(listOf(1, 2, 3), listOf(10), listOf(20, 21))))
        assertEquals(emptyList<Int>(), interleaved(emptyList<List<Int>>()))
    }

    @Test
    fun `a mixed list goes into the queue in its own order`() {
        val tracks = listOf(track("a", "1"), track("a", "2"), track("b", "1"), track("a", "3"))
        assertEquals(listOf(2, 1, 1), runs(tracks).map { it.size })
        assertEquals(tracks, runs(tracks).flatten())
    }

    @Test
    fun `a service without a plan stays out of a mixed queue, except for the song that was picked`() {
        val tracks = listOf(track("a", "1"), track("b", "1"), track("a", "2"), track("b", "2"))
        assertEquals(listOf("1", "1", "2"), payable(tracks, setOf("a")).map { it.id })
        assertEquals(tracks, payable(tracks, emptySet()))
    }

    @Test
    fun `sorting minds neither case nor accents, whichever source a name is from`() {
        assertEquals(listOf("abba", "Björk", "bjork 2", "Zoé"), listOf("Zoé", "bjork 2", "abba", "Björk").arranged(false, ::sortable))
    }

    @Test
    fun `a heart counts only for the account it was given in`() {
        val kept = mapOf("a" to Kept(songs = setOf("1")))
        assertEquals(true, "1" in kept.of("a").songs)
        assertEquals(false, "1" in kept.of("b").songs)
    }

    @Test
    fun `logs come together by time, and an entry without one stays where its log has it`() {
        val one = listOf("a" to 9L, "b" to null, "c" to 3L)
        val two = listOf("x" to 10L, "y" to 5L)
        val three = listOf<Pair<String, Long?>>("p" to null, "q" to null)
        assertEquals(listOf("x", "a", "b", "y", "c", "p", "q"), timeline(listOf(three, one, two)) { it.second }.map { it.first })
    }
}
