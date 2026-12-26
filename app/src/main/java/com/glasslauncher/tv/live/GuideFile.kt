package com.glasslauncher.tv.live

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import java.io.IOException
import java.io.InputStream
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/** What's wanted of a guide file: the channels (epg, lowercase), each with since when, up to the days ahead kept. */
internal class GuideWanted(@JvmField val since: Map<String, Long>, @JvmField val until: Long)

/** A programme as the file has it: nothing cut, joined or marked yet. One is used again for the next. */
internal class GuideShow {
    @JvmField var key = ""
    @JvmField var start = 0L
    @JvmField var stop = 0L
    @JvmField var title = ""
    @JvmField var sub = ""
    /** The description; RustGuide's stops some way past what's kept of it. */
    @JvmField var about = ""
    @JvmField var icon = ""
    @JvmField var age = -1
    @JvmField var fresh = false
    @JvmField var live = false
    @JvmField var repeat = false
    /** The whole dates it says it was shown before, and first shown (LiveMarks.dayOf); "" for none. */
    @JvmField var shownDay = ""
    @JvmField var airDay = ""

    fun clear() {
        title = ""
        sub = ""
        about = ""
        icon = ""
        age = -1
        fresh = false
        live = false
        repeat = false
        shownDay = ""
        airDay = ""
    }
}

/** What a guide file's reader hands over, in the file's order. */
internal interface GuideTaker {
    /** Any channel of the file, wanted or not. */
    fun channel(id: String, name: String, icon: String)

    fun show(s: GuideShow)
}

/** The guide file read with Android's own XML reader: when RustGuide is off, missing, or can't read it. */
internal object KotlinGuide {
    @JvmStatic
    @Throws(IOException::class, XmlPullParserException::class)
    fun read(xml: InputStream, wanted: GuideWanted, to: GuideTaker) {
        val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.ROOT)
        val s = GuideShow()
        val p = Xml.newPullParser()
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        p.setInput(xml, null)
        var e = p.eventType
        while (e != XmlPullParser.END_DOCUMENT) {
            if (e == XmlPullParser.START_TAG && "channel" == p.name) channel(p, to)
            else if (e == XmlPullParser.START_TAG && "programme" == p.name) {
                s.key = p.getAttributeValue(null, "channel")?.lowercase(Locale.ROOT) ?: ""
                s.start = time(p.getAttributeValue(null, "start"), utc)
                s.stop = time(p.getAttributeValue(null, "stop"), utc)
                val since = wanted.since[s.key]
                if (since == null || s.start <= 0 || s.stop <= s.start || s.stop <= since || s.start >= wanted.until) skip(p)
                else {
                    show(p, s)
                    to.show(s)
                }
            }
            e = p.next()
        }
    }

    private fun channel(p: XmlPullParser, to: GuideTaker) {
        val id = p.getAttributeValue(null, "id") ?: ""
        var src = ""
        var shownName = ""
        var depth = 1
        while (depth > 0) {
            val t = p.next()
            if (t == XmlPullParser.START_TAG) {
                if (depth == 1 && "display-name" == p.name) {
                    val text = p.nextText().jtrim()     // ends on its end tag: the depth stays
                    if (shownName.isEmpty()) shownName = text
                    continue
                }
                if (depth == 1 && "icon" == p.name && src.isEmpty()) src = web(p)
                depth++
            } else if (t == XmlPullParser.END_TAG) {
                depth--
            } else if (t == XmlPullParser.END_DOCUMENT) {
                break
            }
        }
        to.channel(id, shownName, src)
    }

    private fun show(p: XmlPullParser, s: GuideShow) {
        s.clear()
        var inRating = false
        var depth = 1
        while (depth > 0) {
            val t = p.next()
            if (t == XmlPullParser.START_TAG) {
                val n = p.name
                if (inRating && depth == 2 && "value" == n) {     // <rating><value>TV-14</value></rating>
                    s.age = Math.max(s.age, XmltvStore.ageOf(p.nextText()))
                    continue
                }
                if (depth == 1) when (n) {
                    "title", "sub-title", "desc" -> {
                        val text = p.nextText().jtrim()     // ends on its end tag: the depth stays
                        if ("title" == n && s.title.isEmpty()) s.title = text
                        else if ("sub-title" == n && s.sub.isEmpty()) s.sub = text
                        else if ("desc" == n && s.about.isEmpty()) s.about = text
                        continue
                    }
                    "date" -> {       // a whole date is when it was first shown; a year says nothing
                        val text = p.nextText()
                        if (s.airDay.isEmpty()) s.airDay = LiveMarks.dayOf(text.jtrim())
                        continue
                    }
                    "episode-num" -> {
                        val aired = "original-air-date" == p.getAttributeValue(null, "system")
                        val text = p.nextText()
                        if (aired) s.airDay = LiveMarks.dayOf(text.jtrim())
                        continue
                    }
                    "rating" -> inRating = true
                    "previously-shown" -> {
                        s.shownDay = LiveMarks.dayOf(p.getAttributeValue(null, "start"))
                        s.repeat = true
                    }
                    "new", "premiere" -> s.fresh = true
                    "live" -> s.live = true
                    "icon" -> if (s.icon.isEmpty()) s.icon = web(p)
                }
                depth++
            } else if (t == XmlPullParser.END_TAG) {
                depth--
                if (depth == 1) inRating = false
            } else if (t == XmlPullParser.END_DOCUMENT) {
                break
            }
        }
    }

    private fun web(p: XmlPullParser): String {
        val src = p.getAttributeValue(null, "src")
        return if (src != null && src.startsWith("http")) src else ""
    }

    /** Past the element the parser is on (its start tag), children and all. */
    @Throws(IOException::class, XmlPullParserException::class)
    private fun skip(p: XmlPullParser) {
        var depth = 1
        while (depth > 0) {
            val t = p.next()
            if (t == XmlPullParser.START_TAG) depth++
            else if (t == XmlPullParser.END_TAG) depth--
            else if (t == XmlPullParser.END_DOCUMENT) return
        }
    }

    /** An XMLTV time ("20261021140000 +0100", the zone optional: then UTC) in ms; 0 when it isn't one. */
    private fun time(s: String?, utc: Calendar): Long {
        if (s == null || s.length < 12) return 0
        try {
            val y = Integer.parseInt(s.substring(0, 4))
            val mo = Integer.parseInt(s.substring(4, 6))
            val d = Integer.parseInt(s.substring(6, 8))
            val h = Integer.parseInt(s.substring(8, 10))
            val mi = Integer.parseInt(s.substring(10, 12))
            val sec = if (s.length >= 14 && Character.isDigit(s[12])) Integer.parseInt(s.substring(12, 14)) else 0
            utc.clear()
            utc.set(y, mo - 1, d, h, mi, sec)
            var t = utc.timeInMillis
            val plus = s.indexOf('+', 12)
            val minus = s.indexOf('-', 12)
            val at = if (plus >= 0) plus else minus
            if (at >= 0 && s.length >= at + 5) {
                val off = Integer.parseInt(s.substring(at + 1, at + 3)) * 60 + Integer.parseInt(s.substring(at + 3, at + 5))
                t -= (if (plus >= 0) 1 else -1) * off * 60_000L
            }
            return t
        } catch (e: NumberFormatException) {
            return 0
        }
    }
}
