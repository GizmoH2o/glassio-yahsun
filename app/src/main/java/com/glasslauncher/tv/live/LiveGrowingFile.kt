package com.glasslauncher.tv.live

import java.io.IOException
import java.io.InterruptedIOException

/**
 * A past show's file the provider is still adding to: a show on the air, whose address answers with the size it has so
 * far. Told that size, the player's MPEG-TS reader goes to the file's end to learn how long it is, finds it has moved,
 * and goes again, for ever, and nothing ever plays. So the size isn't passed on; and when the bytes that were there run
 * out, it asks again from the same byte, since there are more by then. Apart from the player, to be tested.
 */
internal class LiveGrowingFile(
    private val bytes: Bytes,
    private val pause: Pause,
    /** How many times to `pause` and ask again before it's the end. */
    private val patience: Int,
) {
    interface Bytes {
        @Throws(IOException::class)
        fun open(position: Long): Long

        @Throws(IOException::class)
        fun read(into: ByteArray, offset: Int, length: Int): Int

        @Throws(IOException::class)
        fun close()
    }

    fun interface Pause {
        @Throws(IOException::class)
        fun run()
    }

    private var following = false
    private var connected = false
    private var position = 0L

    @Throws(IOException::class)
    fun open(position: Long, growing: Boolean): Long {
        this.position = position
        val length = bytes.open(position)
        connected = true
        following = growing && length != UNKNOWN       // no length of its own: a stream, which ends when it ends
        return if (following) UNKNOWN else length
    }

    @Throws(IOException::class)
    fun read(into: ByteArray, offset: Int, length: Int): Int {
        var tries = 0
        while (true) {
            val n = if (connected) bytes.read(into, offset, length) else END
            if (n != END) {
                position += n
                return n
            }
            if (!following || tries >= patience) return END
            tries++
            pause.run()
            bytes.close()
            try {
                bytes.open(position)
                connected = true
            } catch (e: InterruptedIOException) {
                throw e
            } catch (e: IOException) {       // nothing past there yet
                connected = false
            }
        }
    }

    @Throws(IOException::class)
    fun close() {
        connected = false
        bytes.close()
    }

    companion object {
        /** What the player's sources say for "no length" and for "the end" (C.LENGTH_UNSET, C.RESULT_END_OF_INPUT). */
        const val UNKNOWN = -1L
        private const val END = -1
    }
}
