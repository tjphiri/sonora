package org.sonorahq.sonora.model

/**
 * Decides whose word on the player counts. The core numbers every tap, answers it at once with
 * what it will lead to, and reports what came of it from another thread under the same number.
 * Either can arrive first.
 */
class Taps {
    private var last = 0uL

    /** Runs [take] for the answer to a tap, unless the player has already said what came of it. */
    @Synchronized
    fun answered(tap: ULong, take: () -> Unit) {
        if (tap <= last) return
        last = tap
        take()
    }

    /** Runs [take] for a report of the player, unless it is from before the last tap. */
    @Synchronized
    fun reported(tap: ULong, take: () -> Unit) {
        if (tap < last) return
        last = tap
        take()
    }
}
