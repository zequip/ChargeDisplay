package com.zequi.chargedisplay

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager

/** Plays the alarm sounds. */
class Sounds(private val context: Context) {
    private val players = mutableListOf<MediaPlayer>()

    /** Plays res/raw/<resName> if it was added to the repo (sounds folder), otherwise a system sound. */
    fun play(resName: String, fallbackType: Int, usage: Int) {
        val attrs = AudioAttributes.Builder()
            .setUsage(usage)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        try {
            val id = context.resources.getIdentifier(resName, "raw", context.packageName)
            if (id != 0) {
                val afd = context.resources.openRawResourceFd(id)
                val mp = MediaPlayer()
                mp.setAudioAttributes(attrs)
                mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                afd.close()
                mp.setOnPreparedListener { it.start() }
                mp.setOnCompletionListener { it.release(); players.remove(it) }
                mp.setOnErrorListener { p, _, _ -> p.release(); players.remove(p); true }
                players.add(mp)
                mp.prepareAsync()
                return
            }
        } catch (_: Exception) {
        }
        try {
            val uri = RingtoneManager.getDefaultUri(fallbackType)
            val r = RingtoneManager.getRingtone(context, uri) ?: return
            r.setAudioAttributes(attrs)
            r.play()
        } catch (_: Exception) {
        }
    }

    fun release() {
        players.forEach { try { it.release() } catch (_: Exception) {} }
        players.clear()
    }
}
