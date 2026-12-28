package com.glasslauncher.tv.live

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** The schedule's alarms (a reminder pops up, a recording starts), and setting them again after the TV restarts. */
open class ScheduleReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        val action = intent.action
        if (Intent.ACTION_BOOT_COMPLETED == action || Intent.ACTION_MY_PACKAGE_REPLACED == action) LivePlaylists.finish(c)
        if (LivePlaylists.OTHERS == action) {      // something's set on a playlist put aside
            val id = if (intent.data == null) "" else intent.data!!.schemeSpecificPart
            val it = LivePlaylists.tell(c, id) ?: return
            try {
                c.startActivity(ReminderActivity.intent(c, it).putExtra(ReminderActivity.EXTRA_PLAYLIST, id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e: RuntimeException) {
                AppLog.w("live: couldn't tell of another playlist: " + e.message)
            }
            return
        }
        if (Intent.ACTION_BOOT_COMPLETED == action || Intent.ACTION_MY_PACKAGE_REPLACED == action
            || LiveSeries.ACTION == action) {
            if (LiveSeries.ACTION != action) {
                LiveSchedule.armAll(c)
                LivePlaylists.armOthers(c)
            }
            if (LiveSeries.ACTION == action) RecordService.recover(c)
            else RecordService.recoverAll(c)       // a recording the restart (or the update) stopped
            LiveSeries.arm(c)
            GuideJob.arm(c)
            // The series' airings from the guide (the network: off the main thread, the broadcast kept open).
            val done = goAsync()
            val app = c.applicationContext
            Thread({
                try {
                    LiveSeries.sync(app)
                    LiveRecordings.fetchMissed(app)
                    LiveFollow.sync(app)       // what's followed, through the full guide
                    LiveTell.sync(app)
                } finally {
                    done.finish()
                }
            }, "series").start()
            return
        }
        val key = LiveSchedule.keyOf(intent)
        val it = (if (key == null) null else LiveSchedule.find(c, key)) ?: return
        LiveFollow.told(c, it)
        LiveSchedule.started(c, it)     // a followed match: still "on now" for the home screen and the screensaver
        if (LiveSchedule.RECORD == it.kind) {
            RecordService.awake(c, 30_000)      // in standby: till the recorder has its own hold on the TV
            val on = RecordService.start(c, it, true)
            LiveSchedule.remove(c, key)
            if (!on) LiveRecordings.missed(c, it, Ui.tr("a TV não deixou começar", "the TV didn't let it start"), null)
            return
        }
        LiveSchedule.remove(c, key)     // it's happening now
        try {
            // Over whatever is on: Glassio, the TV's home app, may open an activity from the background.
            c.startActivity(ReminderActivity.intent(c, it).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: RuntimeException) {
            AppLog.w("live: couldn't show a reminder: " + e.message)
        }
    }
}
