package com.zequi.chargedisplay

import android.content.ComponentName
import android.content.Context
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState

/** Finds the player to show. Returns nothing until notification access is allowed. */
class MediaReader(private val context: Context) {
    private var last: MediaController? = null

    /** The player that is playing. With [keepPaused], the last one also counts while it is paused. */
    fun read(keepPaused: Boolean): MediaController? {
        val sessions = try {
            context.getSystemService(MediaSessionManager::class.java)
                .getActiveSessions(ComponentName(context, MediaListener::class.java))
        } catch (_: SecurityException) {
            return null
        }
        val playing = sessions.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
        if (playing != null) {
            last = playing
            return playing
        }
        if (!keepPaused) return null
        return sessions.firstOrNull { it.sessionToken == last?.sessionToken }
    }
}
