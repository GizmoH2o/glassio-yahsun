package com.glasslauncher.tv.net

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.glasslauncher.tv.data.Settings
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

/** A picture Home Assistant sends with an alert or a camera: a link, or a place on Home Assistant itself (/api/image_proxy/…). */
object HaPicture {
    private const val MOST = 12 * 1024 * 1024

    /**
     * Where [at] is, given Home Assistant's address [base], and whether that is Home Assistant itself: only then does the
     * token go with it (the same scheme, host and port, never merely an address that starts alike). Null: no address. Pure.
     */
    fun where(base: String, at: String): Pair<String, Boolean>? {
        val home = runCatching { URI(base.trim()) }.getOrNull()?.takeIf { it.host != null }
        val full = if (at.startsWith("/") && !at.startsWith("//")) { if (home == null) return null else base.trim().trimEnd('/') + at } else at
        val to = runCatching { URI(full) }.getOrNull() ?: return null
        if (to.host == null || to.scheme?.lowercase() !in setOf("http", "https")) return null
        fun port(u: URI) = if (u.port > 0) u.port else if (u.scheme.equals("https", true)) 443 else 80
        val own = home != null && home.scheme.equals(to.scheme, true) && home.host.equals(to.host, true) && port(home) == port(to) && to.userInfo == null
        return full to own
    }

    /** The picture, small enough for a card. Blocking; null when there's none. */
    fun read(st: Settings, at: String): Bitmap? = runCatching {
        val (to, own) = where(st.haBase, at) ?: return null
        val c = URL(to).openConnection() as HttpURLConnection
        c.connectTimeout = 3000; c.readTimeout = 5000
        if (own && st.haToken.isNotBlank()) {
            c.setRequestProperty("Authorization", "Bearer ${st.haToken}")
            c.instanceFollowRedirects = false      // the token goes nowhere else
        }
        val b = try {
            c.inputStream.use { i ->
                val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(16 * 1024)
                while (true) { val n = i.read(buf); if (n < 0) break; out.write(buf, 0, n); check(out.size() <= MOST) { "too large" } }
                out.toByteArray()
            }
        } finally { c.disconnect() }
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(b, 0, b.size, o)
        var k = 1
        while (o.outWidth / (k * 2) >= 960) k *= 2
        BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = k })
    }.getOrNull()
}
