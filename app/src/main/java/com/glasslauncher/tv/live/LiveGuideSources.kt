package com.glasslauncher.tv.live

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Where the full guide comes from (Live TV › Settings › Guide › Guide sources): the provider's own, and XMLTV links of
 * your own, in order. All of them make one guide; a channel whose guide ID is in more than one takes it from the first
 * (XmltvStore). Each link keeps how its last update went. The one link of before ("Guide source", which replaced the
 * provider's) becomes the first link, the provider's off, as it was.
 */
internal object LiveGuideSources {
    private val SCHEME = Regex("(?i)^https?://")
    private val LINK = Regex("(?i)^https?://.+")

    /** One link: its address and whether it's in use. */
    class Link(@JvmField val url: String?, @JvmField val on: Boolean)

    /** A source to read now: its name (the provider's, or the link's site) and its address. */
    class Source(@JvmField val name: String?, @JvmField val url: String?, @JvmField val provider: Boolean)

    private fun sp(c: Context): SharedPreferences =
        c.applicationContext.getSharedPreferences("live-options", Context.MODE_PRIVATE)      // per playlist: LivePlaylists puts them aside

    /** The one link of before, carried over the first time (it stood in for the provider's guide). */
    private fun migrate(c: Context) {
        val s = sp(c)
        if (s.getBoolean("guideMigrated", false)) return
        val old = LiveOptions.guideUrl(c)
        val e = s.edit().putBoolean("guideMigrated", true)
        if (!old.isEmpty()) {
            val one = ArrayList<Link>()
            one.add(Link(old, true))
            e.putString("guideLinks", write(one)).putBoolean("guideProvider", false)
        }
        e.apply()
    }

    /** Whether the provider's own guide is one of the sources (on unless turned off). */
    @JvmStatic
    fun provider(c: Context): Boolean {
        migrate(c)
        return sp(c).getBoolean("guideProvider", true)
    }

    @JvmStatic
    fun setProvider(c: Context, on: Boolean) {
        migrate(c)
        sp(c).edit().putBoolean("guideProvider", on).apply()
    }

    /** Your links, in order. */
    @JvmStatic
    fun links(c: Context): MutableList<Link> {
        migrate(c)
        return read(sp(c).getString("guideLinks", "[]"))
    }

    @JvmStatic
    fun setLinks(c: Context, links: List<Link>) {
        migrate(c)
        sp(c).edit().putString("guideLinks", write(links)).apply()
    }

    /** The sources to read, in order: the provider's (when on and it has one), then the links that are on. */
    @JvmStatic
    fun active(c: Context): MutableList<Source> {
        val out = ArrayList<Source>()
        if (provider(c)) {
            val p = Xtream.xmltvUrl(c)
            if (p != null && !p.isEmpty()) out.add(Source(Ui.tr("Guia do provedor", "Provider's guide"), p, true))
        }
        for (l in links(c)) if (l.on) out.add(Source(site(l.url), l.url, false))
        return out
    }

    /** Whether a source's name (as XmltvStore keeps it) is the provider's guide. */
    @JvmStatic
    fun isProvider(name: String?): Boolean {
        return name == null || name == "Guia do provedor" || name == "Provider's guide" || name == Ui.tr("Guia do provedor", "Provider's guide")
    }

    /** How a source's last update went ("" never read), in words. */
    @JvmStatic
    fun status(c: Context, url: String): String? = sp(c).getString("guideStatus:" + url.hashCode(), "")

    @JvmStatic
    fun setStatus(c: Context, url: String, status: String?) {
        sp(c).edit().putString("guideStatus:" + url.hashCode(), status).apply()
    }

    // MARK: - Pure

    /** A link's site, its name in lists (never its whole address: it may carry a login). */
    @JvmStatic
    fun site(url: String?): String {
        if (url == null) return ""
        var s = url.replaceFirst(SCHEME, "")
        val at = s.indexOf('@')
        var slash = s.indexOf('/')
        if (at >= 0 && (slash < 0 || at < slash)) s = s.substring(at + 1)
        slash = s.indexOf('/')
        if (slash >= 0) s = s.substring(0, slash)
        val colon = s.indexOf(':')
        if (colon >= 0) s = s.substring(0, colon)
        return if (s.isEmpty()) url else s
    }

    /** Whether `url` can be a link (http or https, something after). */
    @JvmStatic
    fun valid(url: String?): Boolean = url != null && url.jtrim().matches(LINK)

    @JvmStatic
    fun read(json: String?): MutableList<Link> {
        val out = ArrayList<Link>()
        try {
            val a = JSONArray(json)
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i)
                if (o == null || !valid(o.optString("u"))) continue
                out.add(Link(o.optString("u").jtrim(), o.optBoolean("on", true)))
            }
        } catch (ignored: JSONException) {      // nothing readable: no links
        }
        return out
    }

    @JvmStatic
    fun write(links: List<Link>): String {
        val a = JSONArray()
        try {
            for (l in links) a.put(JSONObject().put("u", l.url).put("on", l.on))
        } catch (ignored: JSONException) {
        }
        return a.toString()
    }

    /** `links` with the one at `i` moved by `by` (-1 up, +1 down), kept within the list. */
    @JvmStatic
    fun moved(links: List<Link>, i: Int, by: Int): MutableList<Link> {
        val out = ArrayList(links)
        val j = i + by
        if (i < 0 || i >= out.size || j < 0 || j >= out.size) return out
        val l = out.removeAt(i)
        out.add(j, l)
        return out
    }
}
