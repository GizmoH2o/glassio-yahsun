package com.glasslauncher.tv.live

import android.content.Context
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.locks.ReentrantLock

/**
 * One change at a time to Live TV's small files (the schedule, the recordings, the series, favorites and history), in
 * whichever process: the home screen, Live TV and the recorder each read a list, change it and write it back, and two at
 * once lost one of the changes. Always taken before any of the classes' own locks, so they never wait for each other.
 */
internal object LiveLock {
    private val HERE = ReentrantLock()

    @JvmStatic
    fun run(c: Context, change: Runnable) {
        HERE.lock()
        try {
            if (HERE.holdCount > 1) {      // inside another change of this thread's: it has the file
                change.run()
                return
            }
            // A thread being stopped (Stop recording) still locks: an interrupt would close the file under the lock.
            val interrupted = Thread.interrupted()
            try {
                RandomAccessFile(File(c.applicationContext.filesDir, "live.lock"), "rw").use { f ->
                    try {
                        f.channel.lock()      // let go of as the file closes
                    } catch (e: IOException) {
                        AppLog.w("live: lock: " + e.message)
                    }
                    change.run()
                }
            } catch (e: IOException) {
                AppLog.w("live: lock: " + e.message)
            } finally {
                if (interrupted) Thread.currentThread().interrupt()
            }
        } finally {
            HERE.unlock()
        }
    }
}
