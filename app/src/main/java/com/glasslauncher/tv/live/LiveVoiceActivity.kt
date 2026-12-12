package com.glasslauncher.tv.live

import android.app.Activity
import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper

/**
 * Where Google's voice and Google TV's search hand a channel to Glassio: "Play TLC on Glassio Yahsun"
 * (MEDIA_PLAY_FROM_SEARCH), a search typed or said (SEARCH), or one of Glassio's results in Google TV's search
 * (glassioyahsun://live/channel/ID). Nothing of its own shows: it finds the channel (LiveVoice) and opens Live TV on
 * it; no fit, Live TV's search with the words; nothing said, the channel watched last. Off in Live TV's settings, it
 * isn't there at all (LiveVoice.apply).
 */
class LiveVoiceActivity : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val input: Intent? = intent
        val app = applicationContext
        val said = input?.getStringExtra(SearchManager.QUERY)
        val data = input?.data
        // A search typed or said tunes only with "watch" first ("watch TLC"); a name on its own is Live TV's search.
        // ("Play TLC on Glassio Yahsun" comes as MEDIA_PLAY_FROM_SEARCH: Google has asked to play it already.)
        val search = input != null && Intent.ACTION_SEARCH == input.action
        if (search && said != null && !said.jtrim().isEmpty() && LiveVoice.afterWatch(said) == null
            && LiveOptions.voiceChannels(app)) {
            try {
                startActivity(HomeApps.liveIntent(app, -1, false).putExtra(Live.EXTRA_SEARCH, said.jtrim()))
            } catch (e: RuntimeException) {
                AppLog.w("live: voice couldn't open Live TV: " + e.message)
            }
            finish()
            return
        }
        Thread({
            val open = target(app, said, data)
            Handler(Looper.getMainLooper()).post {
                try {
                    startActivity(open)
                } catch (e: RuntimeException) {
                    AppLog.w("live: voice couldn't open Live TV: " + e.message)
                }
                finish()
            }
        }, "live-voice").start()
    }

    companion object {
        const val SCHEME = "glassioyahsun"

        /** Live TV on the channel asked for (blocking: it may read the whole channel list). */
        @JvmStatic
        fun target(c: Context, said: String?, data: Uri?): Intent {
            if (!LiveOptions.voiceChannels(c)) return HomeApps.liveIntent(c, -1, false)
            // One of Glassio's own results in Google TV's search: its channel.
            if (data != null && SCHEME == data.scheme && "live" == data.host) {
                val last = data.lastPathSegment
                var id = -1
                try {
                    id = if (last == null) -1 else Integer.parseInt(last)
                } catch (ignored: NumberFormatException) {
                }
                return HomeApps.liveIntent(c, id, false)
            }
            if (said == null || said.jtrim().isEmpty()) return HomeApps.liveIntent(c, -1, false)
            // "Play the Arsenal game on Glassio Yahsun": Live TV finds the game (LiveVoiceCommand), not a channel.
            if (LiveOptions.voiceCommands(c) && LiveVoiceCommand.parse(said) != null) {
                return HomeApps.liveIntent(c, -1, false).putExtra(Live.EXTRA_SEARCH, said.jtrim())
            }
            val q = LiveVoice.parse(said)
            val cat = (if (Xtream.ready(c)) LiveVoice.catalog(c) else null) ?: return HomeApps.liveIntent(c, -1, false)
            val ch = cat.find(q)
            AppLog.w("live: voice \"" + said + "\" → " + (if (ch == null) "no channel" else ch.num.toString() + " " + ch.name))
            if (ch != null) return HomeApps.liveIntent(c, ch.id, false)
            return HomeApps.liveIntent(c, -1, false).putExtra(Live.EXTRA_SEARCH, if (q.name.isEmpty()) said else q.name)
        }
    }
}
