package com.glasslauncher.tv.live

import android.content.Context

/** A problem worth telling (a recording that failed): in the log; Live TV shows its own card for it as well. */
internal object HomeMode {
    @JvmStatic
    fun notice(c: Context?, text: String?) {
        AppLog.w("notice: $text")
    }
}
