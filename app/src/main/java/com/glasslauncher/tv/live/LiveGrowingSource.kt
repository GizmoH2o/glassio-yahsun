package com.glasslauncher.tv.live

import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.io.IOException
import java.io.InterruptedIOException
import java.util.function.BooleanSupplier

/** The player's sources, reading a file that's still growing as LiveGrowingFile says. Loading thread. */
@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
internal class LiveGrowingSource private constructor(
    private val upstream: DataSource,
    private val growing: BooleanSupplier,
) : DataSource {
    class Factory(private val upstream: DataSource.Factory, private val growing: BooleanSupplier) : DataSource.Factory {
        override fun createDataSource(): DataSource = LiveGrowingSource(upstream.createDataSource(), growing)
    }

    private var spec: DataSpec? = null
    private val file: LiveGrowingFile = LiveGrowingFile(object : LiveGrowingFile.Bytes {
        @Throws(IOException::class)
        override fun open(position: Long): Long = upstream.open(spec!!.buildUpon().setPosition(position).build())

        @Throws(IOException::class)
        override fun read(into: ByteArray, offset: Int, length: Int): Int = upstream.read(into, offset, length)

        @Throws(IOException::class)
        override fun close() {
            upstream.close()
        }
    }, {
        try {
            Thread.sleep(WAIT_MS)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw InterruptedIOException()
        }
    }, PATIENCE)

    override fun addTransferListener(listener: TransferListener) {
        upstream.addTransferListener(listener)
    }

    @Throws(IOException::class)
    override fun open(dataSpec: DataSpec): Long {
        spec = dataSpec
        return file.open(dataSpec.position, dataSpec.length == LiveGrowingFile.UNKNOWN && growing.asBoolean)
    }

    @Throws(IOException::class)
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = file.read(buffer, offset, length)

    override fun getUri(): Uri? = upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    @Throws(IOException::class)
    override fun close() {
        file.close()
    }

    companion object {
        private const val WAIT_MS = 1000L
        private const val PATIENCE = 8
    }
}
