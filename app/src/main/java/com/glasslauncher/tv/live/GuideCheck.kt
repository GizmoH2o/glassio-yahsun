package com.glasslauncher.tv.live

import android.content.Context
import android.os.Debug
import android.os.Process
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * The two guide readers over the same file on this TV (TestHook's `guidecheck`): the same shows, and how long each
 * takes. First a small file with all that can trip one of them, then the provider's own, kept until it's done.
 */
internal object GuideCheck {
    private const val DAY = 86_400_000L

    /** Each show as one number, to compare 100,000s of them; the words of one, when they differ. */
    private class Told(private val want: Int) : GuideTaker {
        var prints = LongArray(1 shl 16)
        var n = 0
        var said = ""

        private fun add(vararg parts: Any) {
            var h = 1125899906842597L
            for (p in parts) h = 31 * h + p.hashCode()
            if (n == want) said = parts.joinToString(" | ")
            if (n == prints.size) prints = prints.copyOf(n * 2)
            prints[n++] = h
        }

        override fun channel(id: String, name: String, icon: String) = add(id, name, icon)

        override fun show(s: GuideShow) = add(s.key, s.start, s.stop, s.title, s.sub, s.about.take(320), s.icon, s.age, s.fresh, s.live,
            s.repeat, s.shownDay, s.airDay)
    }

    private val ODD = """<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE tv SYSTEM "xmltv.dtd">
<!-- <programme channel="a">no</programme> -->
<tv generator-info-name="a > b">
<channel id="A.uk"><display-name> One </display-name><display-name>1</display-name><icon src="http://x/y.png?a=1&amp;b=2"/></channel>
<channel id="none"/>
<programme start="20260101100000 +0100" stop="20260101110000 +0100" channel="a.UK"><title lang="en">Tom &amp; Jerry &#233;&#x1F600;</title>
<sub-title>  S1 E2 </sub-title><desc><![CDATA[A <b>cat</b> & a mouse]]>, again
on two lines</desc><date>2026</date><date>20260101</date><icon src="ftp://no"/><icon src='https://yes'/>
<rating system="VCHIP"><value>TV-14</value></rating><star-rating><value>99</value></star-rating><rating><value>16+</value></rating><new/></programme>
<programme channel='A.uk' stop='202601011200' start='202601011100'><title> </title><title>Second</title><live></live>
<previously-shown start="20200101000000"/><episode-num system="original-air-date">2019-05-04 20:00</episode-num>
<episode-num system="onscreen">S01E02</episode-num><credits><actor>x</actor><title>not this</title></credits></programme>
<programme start="20260101100000" stop="20260101110000" channel="other"><title>Not wanted</title></programme>
<programme start="20260101100000" stop="20260101100000" channel="a.uk"><title>No length</title></programme>
<programme start="20260101120000 -0530" stop="20260101130000 -0530" channel="a.uk"/>
</tv>"""

    @JvmStatic
    fun run(c: Context) {
        val lineup = Xtream.saved(c) ?: return
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            val file = File(c.cacheDir, "guide-check")
            try {
                if (!RustGuide.ready()) throw IllegalStateException("no fast reader")
                same("odd file", GuideWanted(mapOf("a.uk" to 0L), Long.MAX_VALUE)) { ByteArrayInputStream(ODD.toByteArray()) }
                val now = System.currentTimeMillis()
                val since = HashMap<String, Long>()
                for (ch in lineup.every()) if (!ch.epg.isNullOrEmpty())
                    since[ch.epg!!.lowercase(Locale.ROOT)] = now - DAY * XmltvStore.pastDaysOf(ch.archive, LiveOptions.pastDays(c))
                val conn = URL(LiveGuideSources.active(c)[0].url).openConnection() as HttpURLConnection
                conn.setRequestProperty("User-Agent", Live.USER_AGENT)
                conn.setRequestProperty("Accept-Encoding", "gzip")
                val t0 = System.currentTimeMillis()
                conn.inputStream.use { from -> file.outputStream().use { from.copyTo(it, 1 shl 16) } }
                AppLog.w("guide check: " + file.length() / 1_000_000 + " MB came in " + (System.currentTimeMillis() - t0) + " ms")
                time("only unzipped") {
                    val b = ByteArray(1 shl 16)
                    var all = 0L
                    XmltvStore.unzipped(file.inputStream()).use { while (true) { val n = it.read(b); if (n < 0) break; all += n } }
                    AppLog.w("guide check: " + all / 1_000_000 + " MB of text")
                }
                same("provider's", GuideWanted(since, now + LiveOptions.daysAhead(c) * DAY)) { XmltvStore.unzipped(file.inputStream()) }
            } catch (e: Exception) {
                AppLog.w("guide check: " + e.javaClass.simpleName)      // never its words: they may hold the address
            } finally {
                file.delete()
            }
        }, "guide-check").start()
    }

    private fun same(what: String, wanted: GuideWanted, open: () -> InputStream) {
        fun rust(want: Int) = Told(want).also { t -> open().use { RustGuide.read(it, wanted, t) } }
        fun kotlin(want: Int) = Told(want).also { t -> open().use { KotlinGuide.read(it, wanted, t) } }
        lateinit var a: Told
        lateinit var b: Told
        time("$what, Rust") { a = rust(-1) }
        time("$what, Kotlin") { b = kotlin(-1) }
        val n = Math.min(a.n, b.n)
        var first = 0
        while (first < n && a.prints[first] == b.prints[first]) first++
        if (first == a.n && first == b.n) {
            AppLog.w("guide check: $what: the same ${a.n} entries")
            return
        }
        AppLog.w("guide check: $what: DIFFERENT from entry $first (${a.n} and ${b.n})")
        AppLog.w("guide check: Rust:   " + rust(first).said)
        AppLog.w("guide check: Kotlin: " + kotlin(first).said)
    }

    private fun time(what: String, work: () -> Unit) {
        val t = System.nanoTime()
        val cpu = Debug.threadCpuTimeNanos()
        work()
        AppLog.w("guide check: " + what + ": " + (System.nanoTime() - t) / 1_000_000 + " ms, processor " +
            (Debug.threadCpuTimeNanos() - cpu) / 1_000_000 + " ms")
    }

    /** What LiveFacts changes, two days back to two ahead, over every channel's guide: how many of each, and some of them. */
    fun facts(c: Context, ask: Int) {
        Thread({
            val at = System.currentTimeMillis()
            LiveMatchCards.refresh(c)
            val n = java.util.TreeMap<String, Int>()
            var all = 0
            var shown = 0
            val epgs = Xtream.saved(c)?.all()?.map { it.epg.orEmpty().lowercase(Locale.ROOT) }?.filter { it.isNotEmpty() }?.distinct().orEmpty()
            val asked = HashSet<String>()
            for (epg in epgs) if (epg.endsWith(".us") && asked.size < ask) for (p in XmltvStore.programs(c, epg, at, at + DAY / 2) ?: continue) {
                if (asked.size >= ask || p.live || p.repeat || LiveAirDates.episodeOf(p.about) == null || !asked.add(p.title)) continue
                LiveAirDates.ask(c, p) {}
            }
            if (ask > 0) Thread.sleep(40_000)
            for (epg in epgs) for (p in XmltvStore.programs(c, epg, at - 2 * DAY, at + 2 * DAY) ?: continue) {
                all++
                LiveFacts.settle(p)
                val now = LiveTags.text(LiveTags.tag(p, 0)) ?: "-"
                val was = when { p.said and 2 != 0 -> "LIVE"; p.said and 4 != 0 -> "REPEAT"; p.said and 1 != 0 -> "NEW"; else -> "-" }
                val is0 = when { p.live -> "LIVE"; p.repeat -> "REPEAT"; p.doubt -> "doubt"; p.fresh -> "NEW"; else -> "-" }
                if (was == is0) continue
                val k = "$was > $is0"
                val m = (n[k] ?: 0) + 1
                n[k] = m
                if (m % 40 == 1 || LiveHome.teamsKey(p.title) == null && m < 1000 && shown++ < 60) AppLog.w("facts: " + k + " (" + now + "): " + epg + " " + java.util.Date(p.start) + " " + p.title + " | " + p.about.take(60).replace('\n', ' '))
            }
            AppLog.w("facts: " + all + " shows on " + epgs.size + " channels, changed " + n + ", " + (System.currentTimeMillis() - at) + " ms")
        }, "fact-check").start()
    }
}
