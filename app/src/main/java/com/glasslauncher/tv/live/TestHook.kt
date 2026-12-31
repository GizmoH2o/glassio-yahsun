package com.glasslauncher.tv.live

import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import java.io.File
import java.io.IOException
import java.util.TreeMap

/**
 * For checking looks on the TV from a computer, without touching anyone's settings: a broadcast only adb can send
 * (it needs DUMP, which the shell has and apps don't). What it changes stays in memory and goes when the app does.
 *
 *   adb shell am broadcast -a com.glasslauncher.tv.live.TEST -p com.glassioyahsun.tv --es drop cut            Live TV (open): the stream's connection
 *                                                                    drops (quiet: stays open, nothing comes); --ei nonet 20: as
 *                                                                    if the home's internet were gone for 20 seconds; --es drop
 *                                                                    rec: the recording's; --ez forget_drops true
 *                                                                    [--el since MS]: their counts start again
 *   adb shell am broadcast -a com.glasslauncher.tv.live.TEST -p com.glassioyahsun.tv --es style sky   Live TV (open) in a style (zero: Glassio's,
 *                                                                    apple, youtube, now, sky, sling, hulu, custom,
 *                                                                    netflix, prime, disney, max, plex, pluto;
 *                                                                    off: the one chosen); --ez classic true: with the
 *                                                                    classic pages; --es look light, black or glass
 *   adb shell am broadcast -a com.glasslauncher.tv.live.TEST -p com.glassioyahsun.tv --ei remind 603  Live TV (open): a reminder card for that
 *            [--ei in 5] [--es match "Chelsea"]                      channel number, its show starting in that many
 *                                                                    seconds (60); with match, a match alert for that team
 *   adb shell am broadcast -a com.glasslauncher.tv.live.TEST -p com.glassioyahsun.tv --es follow "Arsenal"    Live TV (open): follows it, as
 *                                                                    Follow… does
 *   adb shell am broadcast -a com.glasslauncher.tv.live.TEST -p com.glassioyahsun.tv --es unfollow "Arsenal"  and stops following it
 *   adb shell am broadcast -a com.glasslauncher.tv.live.TEST -p com.glassioyahsun.tv --es recproblem missed   Live TV (open): a missed recording
 *                                                                    of the channel on, told as a real one is (off: deleted)
 *   adb shell am broadcast -a com.glasslauncher.tv.live.TEST -p com.glassioyahsun.tv --ez library true       Live TV (open): the Recordings page
 *                                                                    with made-up recordings of every kind (none is written;
 *                                                                    false: the real ones again)
 *   adb shell am broadcast -a com.glasslauncher.tv.live.TEST -p com.glassioyahsun.tv --ez channels true      Live TV (open): the Channels row
 *   adb shell am broadcast -a com.glasslauncher.tv.live.TEST -p com.glassioyahsun.tv --ez info true          Live TV (open): the player's Info
 *   adb shell am broadcast -a com.glasslauncher.tv.live.TEST -p com.glassioyahsun.tv --ez upnextcard true    Live TV (open): the Up next card
 *                                                                    setting on (false: off), as Settings does
 *   adb shell am broadcast -a com.glasslauncher.tv.live.TEST -p com.glassioyahsun.tv --ez fetchguide true    Live TV (open): the full guide again, now
 *   adb shell am broadcast -a com.glasslauncher.tv.live.TEST -p com.glassioyahsun.tv --ez guidecheck true    Live TV (open): both guide readers
 *                                                                    over the same file, compared and timed, logged ("guide check: …")
 *   adb shell am broadcast -a com.glasslauncher.tv.live.TEST -p com.glassioyahsun.tv --ez factcheck true [--ei ask 60]  Live TV (open): the tags that kick-offs
 *                                                                    and air dates change in the guide, logged ("facts: …"), after asking for that many US shows' dates
 *   adb shell am broadcast -a com.glasslauncher.tv.live.TEST -p com.glassioyahsun.tv --ez streaminfo true    Live TV (open): Stream info
 *   adb shell am broadcast -a com.glasslauncher.tv.live.TEST -p com.glassioyahsun.tv --ei catchup 267 --el at MS [--el from MS]
 *                                                                    Live TV (open): the show on that channel number at
 *                                                                    that moment, from `from` ms into it
 *   adb shell am broadcast -a com.glasslauncher.tv.live.TEST -p com.glassioyahsun.tv --es scores URL          Live TV (open): live scores from a
 *                                                                    stand-in (URL/soccer/all/scoreboard, …: ESPN's
 *                                                                    layout; off: ESPN's)
 *   adb shell am broadcast -a com.glasslauncher.tv.live.TEST -p com.glassioyahsun.tv --ez standin true       Live TV (open):
 *                                                                    a plain picture behind everything, for captures
 *                                                                    (off by itself after 2 min, or on leaving)
 *   adb shell am broadcast -a com.glasslauncher.tv.live.TEST -p com.glassioyahsun.tv --ez badsource true     Live TV (open):
 *                                                                    the source playing as if it kept failing (false: all forgotten)
 *   adb shell am broadcast -a com.glasslauncher.tv.live.TEST -p com.glassioyahsun.tv --ei familyused 59      Live TV (open):
 *                                                                    the profile watching has watched so many minutes today
 *                                                                    (extra time over), then the check. With --ez familykids
 *                                                                    true it counts as a Kids profile (until the process ends);
 *                                                                    --ei familylimit MIN and --ei familybed HOUR set the rules
 *   adb shell am broadcast -a com.glasslauncher.tv.live.TEST -p com.glassioyahsun.tv --ez speech true        Live TV (open):
 *                                                                    each line TalkBack would hear, logged ("speech: …")
 *   adb shell am broadcast -a com.glasslauncher.tv.live.TEST -p com.glassioyahsun.tv --ez contrast true      Live TV (open):
 *                                                                    high contrast on (false: off), as the setting does
 *   adb shell am broadcast -a com.glasslauncher.tv.live.TEST -p com.glassioyahsun.tv --ei textscale 130      Live TV (open):
 *                                                                    its text size (100, 115, 130), Live TV opened again
 *   adb shell am broadcast -a com.glasslauncher.tv.live.TEST -p com.glassioyahsun.tv --ez countries true     Live TV (open):
 *                                                                    which channels show a country, into live-countries.txt
 *                                                                    (Android/data/com.glassioyahsun.tv/files; names only)
 */
internal object TestHook {
    const val ACTION = "com.glasslauncher.tv.live.TEST"
    private const val DUMP = "android.permission.DUMP"

    @JvmStatic
    fun register(c: Context, r: BroadcastReceiver) {
        androidx.core.content.ContextCompat.registerReceiver(c, r, IntentFilter(ACTION), DUMP, null, androidx.core.content.ContextCompat.RECEIVER_EXPORTED)
    }

    /** Made-up recordings for the Recordings page, in memory only: one of each kind there is. */
    class Library(@JvmField val recs: List<LiveRecordings.Rec>, @JvmField val later: List<LiveSchedule.Item>, @JvmField val rules: List<LiveSeries.Rule>,
                  @JvmField val places: Map<String, LiveRecordingPlaces.Place>)

    @JvmField var library: Library? = null

    fun library(channels: List<Xtream.Channel>, now: Long): Library {
        val hour = 3600_000L
        val recs = ArrayList<LiveRecordings.Rec>()
        val places = HashMap<String, LiveRecordingPlaces.Place>()
        fun rec(ch: Int, title: String, about: String, ago: Double, hours: Double, change: LiveRecordings.Rec.() -> Unit = {}) {
            val r = LiveRecordings.Rec()
            r.id = "demo:" + recs.size + ":" + (now - (ago * hour).toLong())
            r.ch = channels[ch % channels.size]
            r.title = title
            r.about = about
            r.start = now - (ago * hour).toLong()
            r.end = r.start + (hours * hour).toLong()
            r.showEnd = r.end
            r.size = (hours * 2_100_000_000L).toLong()
            r.state = LiveRecordings.DONE
            r.file = "demo"
            r.change()
            recs.add(r)
        }
        fun at(part: Double) {
            val r = recs.last()
            places[r.id!!] = LiveRecordingPlaces.Place(((r.end - r.start) * part).toLong(), r.end - r.start)
        }
        rec(0, "Law & Order", "S24 E08 Third Law of Thermodynamics\nA stand-in for a recording under way.", 0.6, 1.0) { state = LiveRecordings.RECORDING; beat = now }
        for (i in 1..6) {
            rec(1, "The Office", "S0" + (1 + i / 4) + " E0" + i + " " + listOf("Pilot", "Diversity Day", "Health Care", "The Alliance", "Basketball", "Hot Girl")[i - 1] + "\nLife at a paper company's branch, filmed.", 2.0 + 24 * (6 - i), 0.5)
            if (i < 3) at(1.0)
        }
        rec(2, "Oppenheimer", "The story of the physicist who led the making of the first atomic bomb, and of what came after.", 4.0, 3.0); at(0.6)
        rec(3, "A Very Long Title of a Documentary About the Rivers of the North", "One river at a time.", 50.0, 1.75)
        rec(4, "Friends", "", 80.0, 0.5); at(1.0)
        rec(4, "Friends", "", 56.0, 0.5); at(1.0)
        rec(0, "Jeopardy!", "Three play.", 300.0, 0.5) { gaps.add(longArrayOf(start + 300_000, start + 540_000)) }
        rec(1, "Interstellar", "Explorers go through a wormhole.", 20.0, 2.8) { state = LiveRecordings.FAILED; file = ""; size = 0; why = Ui.tr("a TV estava desligada", "the TV was off") }
        rec(2, "", "", 700.0, 1.0)
        fun item(ch: Int, title: String, about: String, soon: Double, hours: Double, rule: LiveSeries.Rule? = null) = LiveSchedule.Item().apply {
            kind = LiveSchedule.RECORD
            this.ch = channels[ch % channels.size]
            this.title = title
            this.about = about
            start = now + (soon * hour).toLong()
            end = start + (hours * hour).toLong()
            series = rule?.key()
        }
        fun rule(ch: Int, title: String) = LiveSeries.Rule().apply { kind = LiveSchedule.RECORD; this.ch = channels[ch % channels.size]; this.title = title }
        val office = rule(1, "The Office")
        val nothing = rule(3, "Saturday Night Live")
        val later = listOf(item(1, "The Office", "S02 E07 The Client\nA meeting at a restaurant.", 20.0, 0.5, office), item(2, "Dune: Part Two", "Paul joins the Fremen.", 20.2, 2.8),
            item(0, "Oppenheimer", "", 20.4, 3.0), item(4, "Gladiator II", "Rome again.", 75.0, 2.5))
        return Library(recs, later, listOf(office, nothing), places)
    }

    @JvmStatic
    fun unregister(c: Context, r: BroadcastReceiver) {
        try {
            c.unregisterReceiver(r)
        } catch (ignored: IllegalArgumentException) {
        }
    }

    /** Writes (live-countries.txt in the app's external files) how many channels show a country, from where, and the ones without: names only. */
    @JvmStatic
    fun countries(ctx: Context, l: Xtream.Lineup) {
        val out = StringBuilder()
        val cats = LiveCountry.categories(l)
        val catName = HashMap<String, String>()
        for (cg in l.categories) if (cg.id != null) catName[cg.id!!] = cg.name!!
        var all = 0
        var byName = 0
        var byCat = 0
        var none = 0
        val perCat = TreeMap<String, IntArray>()
        for (ch in l.all()) {
            all++
            val n = LiveCountry.splitCached(ch.name, false).code
            val c = LiveCountry.of(ch, cats)
            val cg = java.lang.String.valueOf(catName[ch.category]) + " => " + (if (cats.containsKey(ch.category)) cats[ch.category] else "-")
            var t = perCat[cg]
            if (t == null) {
                t = IntArray(2)
                perCat[cg] = t
            }
            t[0]++
            if (!n.isEmpty()) byName++
            else if (!c.isEmpty()) byCat++
            else {
                none++
                t[1]++
                out.append("none: " + ch.num + " " + ch.name + "  [" + catName[ch.category] + "]\n")
            }
        }
        for ((key, value) in perCat)
            out.append("cat: " + key + "  " + value[0] + " channels, " + value[1] + " without\n")
        out.append("total " + all + ": name " + byName + ", category " + byCat + ", none " + none + "\n")
        try {
            Xtream.write(File(ctx.getExternalFilesDir(null), "live-countries.txt"), out.toString())
        } catch (e: IOException) {
            AppLog.w("countries: $e")
        }
    }

    /** A style's index for its name, -1 for off (or an unknown name). */
    @JvmStatic
    fun style(name: String?): Int {
        val names = arrayOf("zero", "apple", "youtube", "now", "sky", "sling", "hulu", "custom", "netflix", "prime", "disney", "max",
            "plex", "pluto", "cinema", "google", "broadcast", "scoreboard", "newspaper", "teletext", "aurora", "candle", "clear", "easy", "crayon")
        for (i in names.indices) if (names[i] == name) return i
        return -1
    }
}
