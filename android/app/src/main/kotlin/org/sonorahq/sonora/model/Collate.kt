package org.sonorahq.sonora.model

import java.text.Normalizer
import org.sonorahq.sonora.core.Track

/**
 * Lists of several sources as one, the first of each and then the second of each. Every source
 * keeps its own order and shows near the top, however long the others are.
 */
fun <T> interleaved(lists: List<List<T>>): List<T> = lists.singleOrNull() ?: buildList {
    for (at in 0 until (lists.maxOfOrNull { it.size } ?: 0)) for (list in lists) if (at < list.size) add(list[at])
}

/** Songs in stretches of one source each, which is how the core takes them into its queue. */
fun runs(tracks: List<Track>): List<List<Track>> {
    val runs = mutableListOf<MutableList<Track>>()
    for (track in tracks) {
        if (runs.lastOrNull()?.last()?.provider == track.provider) runs.last() += track else runs += mutableListOf(track)
    }
    return runs
}

/**
 * [tracks] without those of the accounts in [unpaid], which would stop a queue of several sources.
 * The first stays whatever it is, since the listener picked it.
 */
fun payable(tracks: List<Track>, unpaid: Set<String>): List<Track> =
    tracks.filterIndexed { index, track -> index == 0 || track.provider !in unpaid }

private val accents = Regex("\\p{M}+")

/** Text as lists of several sources are sorted by it: without case and accents. */
fun sortable(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD).replace(accents, "").lowercase().trim()

/** Sorts by [key], asking for it once per item. Equal ones keep their order. */
fun <T, K : Comparable<K>> List<T>.arranged(descending: Boolean, key: (T) -> K): List<T> {
    val keyed = map { key(it) to it }
    return (if (descending) keyed.sortedByDescending { it.first } else keyed.sortedBy { it.first }).map { it.second }
}

val Track.plays: Boolean get() = playable && id.isNotEmpty()

/**
 * What several logs hold, the latest first. An entry whose moment [at] nobody noted stays beside
 * the one it follows in its log, and a log without any moments comes last.
 */
fun <T> timeline(logs: List<List<T>>, at: (T) -> Long?): List<T> = logs.flatMap { log ->
    var last = log.firstNotNullOfOrNull(at) ?: Long.MIN_VALUE
    log.map { entry -> (at(entry) ?: last).also { last = it } to entry }
}.sortedByDescending { it.first }.map { it.second }
