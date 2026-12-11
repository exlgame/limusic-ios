package com.simohypers.limusic.viewModel

import com.simohypers.limusic.domain.data.entities.PairSongLocalPlaylist
import com.simohypers.limusic.domain.data.entities.SongEntity
import com.simohypers.limusic.domain.data.model.browse.album.Track
import com.simohypers.limusic.domain.utils.PlaylistSort
import com.simohypers.limusic.domain.utils.PlaylistSort.ALBUM
import com.simohypers.limusic.domain.utils.PlaylistSort.ARTIST
import com.simohypers.limusic.domain.utils.PlaylistSort.DEFAULT
import com.simohypers.limusic.domain.utils.PlaylistSort.NEWEST
import com.simohypers.limusic.domain.utils.PlaylistSort.OLDEST
import com.simohypers.limusic.domain.utils.PlaylistSort.PLAYS
import com.simohypers.limusic.domain.utils.PlaylistSort.TITLE
import com.simohypers.limusic.domain.utils.PlaylistSort.TOP
import com.simohypers.limusic.domain.utils.toTrack
import com.simohypers.limusic.expect.compareLocalized

// Desktop's playlist sorting (ui/src/lib/sort.ts). Wherever YouTube offers a sort menu it orders the
// playlist itself, and remembers it, so the page asks it for an ordered list (PlaylistViewModel).
// sortTracks is the fallback for what YouTube cannot do: rank by this phone's play counts, reverse a
// playlist's stored order, and lists with no menu at all.

/** What the sort sheet offers. Not [TOP]: a list can already be in it, but nothing here computes it. */
val PLAYLIST_SORTS = listOf(DEFAULT, NEWEST, OLDEST, TITLE, ARTIST, ALBUM, PLAYS)

/** A sort and its Reverse switch as a list on the phone keeps them: "NAME", "NAME:desc", or "" for the list's own order. */
data class ListSort(
    val sort: PlaylistSort = DEFAULT,
    val desc: Boolean = false,
) {
    val isDefault get() = sort == DEFAULT && !desc

    fun stored() = if (isDefault) "" else sort.name + if (desc) ":desc" else ""

    companion object {
        /** What [stored] wrote; anything unreadable or not in [allowed] is the list's own order. */
        fun parse(
            stored: String?,
            allowed: List<PlaylistSort> = PLAYLIST_SORTS,
        ): ListSort {
            val parts = stored?.split(":") ?: return ListSort()
            val sort = PlaylistSort.entries.firstOrNull { it.name == parts[0] && it in allowed } ?: return ListSort()
            return ListSort(sort, parts.getOrNull(1) == "desc")
        }
    }
}

/**
 * The nearest order YouTube can store for this choice, or null when it has none. There is no
 * descending Title/Artist/Album and no reversed manual order, so a reversed sort stores the
 * ascending one and keeps the reverse on the phone: YouTube Music then shows the same sort the
 * right way up. Reversing a date sort simply is the other one.
 */
fun persistedSort(
    sort: PlaylistSort,
    desc: Boolean,
): PlaylistSort? =
    when (sort) {
        PLAYS -> null
        NEWEST, OLDEST -> if ((sort == NEWEST) != desc) NEWEST else OLDEST
        else -> sort
    }

/** Whether YouTube's stored order reproduces this choice exactly, so the phone has nothing to keep. */
fun storedExactly(
    sort: PlaylistSort,
    desc: Boolean,
) = sort != PLAYS && (!desc || sort == NEWEST || sort == OLDEST)

/** What to ask YouTube for. Most played ranks the playlist's own order, not whatever it is in. */
fun fetchSort(sort: PlaylistSort) = if (sort == PLAYS) DEFAULT else sort

// Desktop's Intl.Collator(numeric, base): case and accents ignored, digit runs compared as numbers.
private val runs = Regex("\\d+|\\D+")

private fun compareText(
    a: String,
    b: String,
): Int {
    val x = runs.findAll(a).iterator()
    val y = runs.findAll(b).iterator()
    while (x.hasNext() && y.hasNext()) {
        val p = x.next().value
        val q = y.next().value
        val c =
            if (p[0].isDigit() && q[0].isDigit()) {
                val (m, n) = p.trimStart('0') to q.trimStart('0')
                if (m.length != n.length) m.length.compareTo(n.length) else m.compareTo(n)
            } else {
                compareLocalized(p, q)
            }
        if (c != 0) return c
    }
    return x.hasNext().compareTo(y.hasNext())
}

private val Track.artistText get() = artists?.joinToString(", ") { it.name }.orEmpty()

/**
 * The key order for [sort], or null when it only reverses or keeps the incoming order. Shared by
 * YouTube tracks and phone playlist rows so both sort exactly the same way.
 */
private fun sortComparator(
    sort: PlaylistSort,
    desc: Boolean,
    plays: Map<String, Long>,
): Comparator<Track>? {
    val dir = if (desc) -1 else 1
    return when (sort) {
        // Top voted is YouTube's ranking; off the server it behaves like Default.
        DEFAULT, TOP, NEWEST, OLDEST -> null
        PLAYS -> Comparator { a, b -> dir * (plays[b.videoId] ?: 0L).compareTo(plays[a.videoId] ?: 0L) }
        // Album is a grouping: inside one album the playlist's own order stands, and descending
        // reverses the albums, not the tracks within one.
        ALBUM ->
            Comparator { a, b ->
                val aEmpty = a.album?.name.isNullOrEmpty()
                val bEmpty = b.album?.name.isNullOrEmpty()
                if (aEmpty != bEmpty) aEmpty.compareTo(bEmpty)
                else dir * compareText(a.album?.name.orEmpty(), b.album?.name.orEmpty())
            }
        // Title orders an artist's block; on a title sort the tiebreak is a no-op.
        TITLE, ARTIST -> {
            val key: (Track) -> String = if (sort == TITLE) Track::title else { t -> t.artistText }
            Comparator { a, b ->
                dir * compareText(key(a), key(b)).let { if (it != 0) it else compareText(a.title, b.title) }
            }
        }
    }
}

/**
 * Sort [items] by the track they carry, keeping each wrapper attached to its own track.
 *
 * A phone playlist can hold the same song twice, so the rows cannot be matched back by value;
 * sorting the wrappers themselves is the only way to keep both copies distinct.
 */
private fun <T> sortRows(
    items: List<T>,
    trackOf: (T) -> Track,
    sort: PlaylistSort,
    baseNewestFirst: Boolean,
    desc: Boolean,
    plays: Map<String, Long>,
): List<T> {
    if (items.size < 2) return items
    return when (sort) {
        DEFAULT, TOP -> if (desc) items.reversed() else items
        NEWEST, OLDEST -> if (((sort == NEWEST) != desc) == baseNewestFirst) items else items.reversed()
        else -> {
            val comparator = sortComparator(sort, desc, plays) ?: return items
            items.sortedWith { a, b -> comparator.compare(trackOf(a), trackOf(b)) }
        }
    }
}

/**
 * Sort a playlist's tracks; returns [items] itself when there is nothing to do.
 *
 * [baseNewestFirst] says which end of the incoming order is the newest addition. Rows carry no
 * timestamp, so newest/oldest is add order: Liked Music arrives most recently liked first, every
 * other playlist oldest added first. [desc] reverses what the key ordered and nothing else: ties
 * keep playlist order and a track with no album still sorts last. [plays] is videoId to play count;
 * Most played puts the highest first, so descending means least played first.
 */
fun sortTracks(
    items: List<Track>,
    sort: PlaylistSort,
    baseNewestFirst: Boolean,
    desc: Boolean = false,
    plays: Map<String, Long> = emptyMap(),
): List<Track> = sortRows(items, { it }, sort, baseNewestFirst, desc, plays)

/**
 * A phone playlist's rows, given in stored (Custom order) position, in [sort]. Unlike a YouTube
 * playlist each row knows when it was added, so Newest/Oldest read that: a dragged playlist's
 * stored order is no longer its add order. Play counts are this phone's.
 */
fun sortPhonePlaylist(
    rows: List<Pair<SongEntity, PairSongLocalPlaylist>>,
    sort: ListSort,
): List<Pair<SongEntity, PairSongLocalPlaylist>> {
    if (sort.isDefault || rows.size < 2) return rows
    val base = if (sort.sort == NEWEST || sort.sort == OLDEST) rows.sortedBy { it.second.inPlaylist } else rows
    val plays = rows.associate { it.first.videoId to it.first.totalPlayTime }
    return sortRows(base, { it.first.toTrack() }, sort.sort, baseNewestFirst = false, desc = sort.desc, plays = plays)
}
