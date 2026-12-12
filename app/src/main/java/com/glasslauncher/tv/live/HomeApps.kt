package com.glasslauncher.tv.live

import android.content.ComponentName
import android.content.Context
import android.content.Intent

/** Opening Live TV (on a channel, or on its guide). */
internal object HomeApps {
    @JvmStatic
    fun liveIntent(c: Context, channel: Int, guide: Boolean): Intent {
        val i = Intent().setComponent(ComponentName(c, Live::class.java)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (channel >= 0) i.putExtra(Live.EXTRA_CHANNEL, channel)
        if (guide) i.putExtra(Live.EXTRA_GUIDE, true)
        return i
    }
}
