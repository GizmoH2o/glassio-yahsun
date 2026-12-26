package com.glasslauncher.tv.live

import java.io.File
import java.io.IOException
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Small files saved off the screen's thread, one after another in the order asked: with a thread for each, an older save
 * could land over a newer one. Before the files move (another playlist, signing out) [flush] waits for those still to come.
 */
internal object LiveSave {
    private val IO: ExecutorService = Executors.newSingleThreadExecutor { r -> Thread(r, "live-save") }

    /** One thread for a screen's work; what's still asked once the screen has shut it down is let go (it crashed the app). */
    @JvmStatic
    @JvmOverloads
    fun worker(threads: Int = 1): ThreadPoolExecutor =
        ThreadPoolExecutor(threads, threads, 0L, TimeUnit.MILLISECONDS, LinkedBlockingQueue(), ThreadPoolExecutor.DiscardPolicy())

    @JvmStatic
    fun later(f: File, text: String) = run {
        try {
            Xtream.write(f, text)
        } catch (e: IOException) {
            AppLog.w("live: couldn't save " + f.name)
        }
    }

    @JvmStatic
    fun run(save: Runnable) {
        IO.execute {
            try {
                save.run()
            } catch (e: RuntimeException) {
                AppLog.w("live: a save failed: " + e)
            }
        }
    }

    /** Waits for the saves asked so far (a few seconds at most). Not from a save itself. */
    @JvmStatic
    fun flush() {
        try {
            IO.submit {}.get(5, TimeUnit.SECONDS)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        } catch (ignored: ExecutionException) {
        } catch (e: TimeoutException) {
            AppLog.w("live: the saves take long")
        }
    }
}
