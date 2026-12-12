package com.glasslauncher.tv.live

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Live TV's process woken ahead (the home screen's Live TV page is open): its saved channel list read and the guide's
 * lists it matches against, so Watch opens Live TV at once instead of starting it all from nothing.
 */
class LiveWarm : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val done = goAsync()
        val app = context.applicationContext
        Thread({
            try {
                if (Xtream.signedIn(app)) {
                    Xtream.saved(app)
                    XmltvStore.guided(app)
                }
            } catch (ignored: RuntimeException) {     // only a head start
            } finally {
                done.finish()
            }
        }, "live-warm").start()
    }

    companion object {
        /** From the home screen: wake Live TV's process and let it get ready. */
        @JvmStatic
        fun ask(c: Context) {
            try {
                c.sendBroadcast(Intent(c, LiveWarm::class.java))
            } catch (ignored: RuntimeException) {
            }
        }
    }
}
