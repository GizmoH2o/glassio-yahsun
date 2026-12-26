package com.glasslauncher.tv.live

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import com.glasslauncher.tv.GlassApp
import com.glasslauncher.tv.MainActivity
import com.glasslauncher.tv.data.Glog

/**
 * A past show's card on another home screen (Google TV's Continue Watching): Live TV isn't open to other apps, so its
 * card couldn't be opened from there. This is, and takes only which show it is ("zero-live://resume/channel/start"):
 * the rest is read from Live TV's own list, so nothing else can be asked of it. Gone from the list: just Live TV.
 */
class OpenPast : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = applicationContext
        val which = LiveResume.which(intent?.data?.toString())
        val kids = (application as? GlassApp)?.settings?.kidsMode == true
        Thread({
            runCatching {
                // Kids mode: Glassio's home, as its own Live TV button isn't there either.
                val to = if (kids) Intent(app, MainActivity::class.java)
                    else which?.let { (channel, start) -> LiveHome.resumeFromOutside(app, channel, start) } ?: HomeApps.liveIntent(app, -1, false)
                app.startActivity(to.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }.onFailure { Glog.w("past show's card", it) }
        }, "open-past").start()
        finish()
    }
}
