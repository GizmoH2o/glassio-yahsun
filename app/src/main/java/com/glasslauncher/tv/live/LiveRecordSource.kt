package com.glasslauncher.tv.live

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.io.RandomAccessFile

/** A recording read from some byte on while it's still being made: at its newest, the rest as it comes. Loading thread. */
@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
internal class LiveRecordSource private constructor(
    private val app: Context,
    private val id: String?,
    private val file: File,
    private val from: Long,
) : BaseDataSource(false) {
    private var uri: Uri? = null
    private var input: RandomAccessFile? = null
    private var opened = false
    private var asked = 0L
    private var over = false

    @Throws(IOException::class)
    override fun open(spec: DataSpec): Long {
        uri = spec.uri
        transferInitializing(spec)
        val f = RandomAccessFile(file, "r")
        input = f
        f.seek(from + spec.position)
        over = false
        opened = true
        transferStarted(spec)
        return C.LENGTH_UNSET.toLong()
    }

    @Throws(IOException::class)
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        while (true) {
            val n = input!!.read(buffer, offset, length)
            if (n > 0) {
                bytesTransferred(n)
                return n
            }
            if (over) return C.RESULT_END_OF_INPUT     // read once more after it ended: nothing left
            val now = SystemClock.uptimeMillis()
            if (now - asked > 2000) {
                asked = now
                val r = LiveRecordings.find(app, id)
                over = r == null || LiveRecordings.RECORDING != r.state
                if (over) continue
            }
            if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
            SystemClock.sleep(60)
        }
    }

    override fun getUri(): Uri? = uri

    @Throws(IOException::class)
    override fun close() {
        if (input != null) input!!.close()
        input = null
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    companion object {
        @JvmStatic
        fun factory(c: Context, id: String?, file: File, from: Long): DataSource.Factory {
            val app = c.applicationContext
            return DataSource.Factory { LiveRecordSource(app, id, file, from) }
        }
    }
}
