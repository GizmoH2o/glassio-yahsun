package com.glasslauncher.tv.live

import android.app.ActivityManager
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.PersistableBundle

/**
 * Keeps the full guide fresh with Live TV closed, in Live TV's process (it holds the settings the guide goes by, and
 * XmltvStore's "already fetching"). The system wakes it every hour with a connection; it fetches only when the guide is
 * older than Update every says. Home showing looks too, for a TV that was asleep through the hours.
 */
open class GuideJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        val app = applicationContext
        Prefs.init(app)
        Thread({
            var fetching = false
            var later = false
            try {
                LiveRecordings.cleanup(app)
                RecordService.recover(app)
                LiveRecordings.fetchMissed(app)
                VodCatalog.refresh(app)
                val age = System.currentTimeMillis() - XmltvStore.updatedAt(app)
                val newer = params.extras.getInt("newer", 0) == 1 && age > HOUR
                if (!LiveOptions.fullGuide(app) || !newer && !overdue(age, LiveOptions.guideHours(app))) {
                    AppLog.w("guide: left alone, " + age / 60_000 + " min old, every " + LiveOptions.guideHours(app) + " h, on: " + LiveOptions.fullGuide(app))
                    return@Thread
                }
                val lineup = Xtream.saved(app)
                if (lineup == null) {
                    AppLog.w("guide: not signed in")
                    return@Thread
                }
                if (lowMemory(app)) {        // it would be stopped halfway, and start over: when there's room
                    AppLog.w("guide: the TV is short of memory, later")
                    later = true
                    return@Thread
                }
                AppLog.w("guide: fetching with Live TV closed or open, " + age / 60_000 + " min old")
                fetching = XmltvStore.fetch(app, lineup) {
                    try {       // new airings of what's followed and the series, for their reminders
                        LiveSeries.sync(app)
                        LiveFollow.sync(app)
                        LiveTell.sync(app)
                    } catch (e: RuntimeException) {
                        AppLog.w("guide: after fetching: " + e.message)
                    }
                    jobFinished(params, false)
                }
            } catch (e: RuntimeException) {
                AppLog.w("guide: background: " + e.message)
            } finally {
                if (!fetching) jobFinished(params, later)
            }
        }, "guide-job").start()
        return true
    }

    /** Out of time, or the connection went: the fetch has its own thread, and the next hour tries again if it fails. */
    override fun onStopJob(params: JobParameters): Boolean = false

    companion object {
        private const val HOURLY = 0x6d1
        private const val ONCE = 0x6d2
        private const val HOUR = 3600_000L
        /** The hourly wake-ups aren't exact: this early still counts, or a 6 hour guide would wait for 7. */
        private const val EARLY = 30 * 60_000L

        private var lookedAt = 0L

        /** The hourly wake-up set, once (it survives restarts). */
        @JvmStatic
        fun arm(c: Context) {
            val js = c.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler?
            if (js == null || js.getPendingJob(HOURLY) != null) return
            js.schedule(JobInfo.Builder(HOURLY, ComponentName(c, GuideJob::class.java))
                .setPeriodic(HOUR)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true)
                .build())
        }

        /** Home is showing: an old guide is fetched now. The settings are read in the job: this process's may be stale. */
        @JvmStatic
        fun look(c: Context) {
            arm(c)
            val now = System.currentTimeMillis()
            if (now - lookedAt < HOUR || now - XmltvStore.updatedAt(c) < HOUR) return
            lookedAt = now
            val js = c.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler? ?: return
            js.schedule(JobInfo.Builder(ONCE, ComponentName(c, GuideJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .build())
        }

        /** Live TV closed with a newer guide wanted (Update on start): in a minute, unless it's opened again. */
        @JvmStatic
        fun afterClose(c: Context) {
            val js = c.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler? ?: return
            val wanted = PersistableBundle()
            wanted.putInt("newer", 1)
            js.schedule(JobInfo.Builder(ONCE, ComponentName(c, GuideJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setMinimumLatency(60_000)
                .setExtras(wanted)
                .build())
        }

        private fun lowMemory(c: Context): Boolean {
            val am = c.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager? ?: return false
            val m = ActivityManager.MemoryInfo()
            am.getMemoryInfo(m)
            return m.lowMemory
        }

        /** Whether a guide fetched `age` ago should be fetched again, with Update every at `hours`. Pure. */
        @JvmStatic
        fun overdue(age: Long, hours: Int): Boolean = age < 0 || age > hours * HOUR - EARLY
    }
}
