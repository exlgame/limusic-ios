package com.simohypers.limusic.listentogether

import kotlin.test.Test
import kotlin.test.assertEquals

class DeviceLinkSessionTest {
    @Test
    fun theSendRule() {
        val actions =
            listOf(
                PlaybackActions.CHANGE_TRACK to true,
                PlaybackActions.CHANGE_TRACK to false,
                PlaybackActions.PLAY to null,
                PlaybackActions.PAUSE to null,
                PlaybackActions.SEEK to null,
                PlaybackActions.SYNC_QUEUE to null,
                PlaybackActions.SET_VOLUME to null,
            )
        // The player sends everything as is.
        actions.forEach { (a, playing) -> assertEquals(LinkSend.SENT, linkSendRule(true, a, playing), a) }
        // Anyone else may only take over.
        assertEquals(LinkSend.SENT, linkSendRule(false, PlaybackActions.CHANGE_TRACK, true))
        assertEquals(LinkSend.TAKEOVER, linkSendRule(false, PlaybackActions.PLAY, null))
        actions.drop(1).filter { it.first != PlaybackActions.PLAY }.forEach { (a, playing) ->
            assertEquals(LinkSend.DROPPED, linkSendRule(false, a, playing), a)
        }
    }

    @Test
    fun theMirrorFollowsThePlayer() {
        val track = TrackInfo(id = "dQw4w9WgXcQ")
        var s =
            LinkState().applied(
                PlaybackActionPayload(action = PlaybackActions.CHANGE_TRACK, position = 1000, trackInfo = track, playing = true),
                now = 10_000,
            )
        assertEquals(track, s.currentTrack)
        assertEquals(true, s.isPlaying)
        assertEquals(10_000, s.lastUpdate)
        s = s.applied(PlaybackActionPayload(action = PlaybackActions.PAUSE, position = 2500), now = 11_500)
        assertEquals(false, s.isPlaying)
        assertEquals(2500, s.position)
        s = s.applied(PlaybackActionPayload(action = PlaybackActions.SET_VOLUME, volume = 0.4f), now = 0)
        assertEquals(0.4f, s.volume)
    }

    @Test
    fun staleRemoteDoesNotRewindNewerProgress() {
        val a = TrackInfo(id = "a")
        val b = TrackInfo(id = "b")
        val playA = PlaybackActionPayload(action = PlaybackActions.CHANGE_TRACK, position = 30_000, trackInfo = a, playing = true)
        val state = LinkState().applied(playA, now = 20_000)
        // A late packet with an older server timestamp must not move progress or replace the queue.
        val stale =
            PlaybackActionPayload(
                action = PlaybackActions.CHANGE_TRACK,
                position = 1_000,
                trackInfo = b,
                playing = false,
                serverTime = 15_000,
            )
        assertEquals(state, state.applied(stale, now = 21_000))
        // A newer timestamp still applies.
        val fresh = PlaybackActionPayload(action = PlaybackActions.SEEK, position = 31_000, serverTime = 22_000)
        assertEquals(31_000, state.applied(fresh, now = 22_000).position)
    }

    @Test
    fun changeTrackOnSameSongKeepsQueue() {
        val track = TrackInfo(id = "same")
        val next = TrackInfo(id = "next")
        val state =
            LinkState().applied(
                PlaybackActionPayload(action = PlaybackActions.CHANGE_TRACK, position = 5_000, trackInfo = track, playing = true, queue = listOf(next)),
                now = 1_000,
            )
        val update =
            PlaybackActionPayload(action = PlaybackActions.CHANGE_TRACK, position = 8_000, trackInfo = track, playing = true, queue = emptyList())
        val updated = state.applied(update, now = 2_000)
        assertEquals(8_000, updated.position)
        assertEquals(listOf(next), updated.queue)
        assertEquals(track, updated.currentTrack)
    }
}
