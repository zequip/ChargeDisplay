package com.zequi.chargedisplay

import android.app.Activity
import android.content.pm.PackageManager
import rikka.shizuku.Shizuku

/**
 * Optional: if Shizuku is installed and running, asks for its permission once (system dialog) so the
 * app can put the screen to sleep right after the "fully charged" sequence. Without Shizuku the app
 * works the same, and the screen turns off with your normal screen timeout instead.
 */
class ShizukuHelper(private val activity: Activity) {
    private val requestCode = 4242

    private val binderListener = Shizuku.OnBinderReceivedListener { check() }

    fun start() {
        try {
            Shizuku.addBinderReceivedListenerSticky(binderListener)
        } catch (_: Throwable) {
        }
    }

    fun stop() {
        try {
            Shizuku.removeBinderReceivedListener(binderListener)
        } catch (_: Throwable) {
        }
    }

    private fun check() {
        try {
            if (Shizuku.isPreV11()) return
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED &&
                !Shizuku.shouldShowRequestPermissionRationale()
            ) {
                Shizuku.requestPermission(requestCode)
            }
        } catch (_: Throwable) {
        }
    }

    companion object {
        fun isReady(): Boolean = try {
            Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (_: Throwable) {
            false
        }

        fun statusText(): String = try {
            "running=${Shizuku.pingBinder()}, allowed=${Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED}"
        } catch (e: Throwable) {
            "not available (${e.javaClass.simpleName})"
        }

        /** Runs a shell command through Shizuku. Returns null if Shizuku is not ready. Call off the main thread. */
        fun runShell(cmd: String): String? = try {
            if (!Shizuku.pingBinder() || Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                null
            } else {
                // Shizuku.newProcess is not public in recent API versions, so it is called by reflection
                val m = Shizuku::class.java.getDeclaredMethod(
                    "newProcess",
                    Array<String>::class.java,
                    Array<String>::class.java,
                    String::class.java
                )
                m.isAccessible = true
                val p = m.invoke(null, arrayOf("sh", "-c", cmd), null, null) as Process
                val out = p.inputStream.bufferedReader().readText()
                p.waitFor()
                out
            }
        } catch (e: Throwable) {
            null
        }
    }
}
