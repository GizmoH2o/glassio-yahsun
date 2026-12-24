@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.glasslauncher.tv.live

import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.SeekPoint
import androidx.media3.extractor.TrackOutput

/**
 * A live stream started partway: read from its first byte (the last whole picture before), shown from the position asked
 * for, the decoder running through what's before that unseen. Media3 takes a stream of unknown length for one that only
 * starts at 0; it's told here that any position is reached from the first byte.
 */
internal class LiveMidway(private val from: ExtractorsFactory) : ExtractorsFactory {
    override fun createExtractors(): Array<Extractor> = Array(1) { Midway(from.createExtractors().first { it.underlyingImplementation is androidx.media3.extractor.ts.TsExtractor }) }

    private class Midway(private val ts: Extractor) : Extractor {
        override fun sniff(input: ExtractorInput): Boolean = ts.sniff(input)

        override fun init(output: ExtractorOutput) = ts.init(object : ExtractorOutput {
            override fun track(id: Int, type: Int): TrackOutput = output.track(id, type)
            override fun endTracks() = output.endTracks()
            override fun seekMap(seekMap: SeekMap) = output.seekMap(FROM_START)
        })

        override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int = ts.read(input, seekPosition)
        /** Read again from the first byte: that's 0 still, whatever the position asked for. */
        override fun seek(position: Long, timeUs: Long) = ts.seek(position, 0)
        override fun release() = ts.release()
    }

    private object FROM_START : SeekMap {
        override fun isSeekable(): Boolean = true
        override fun getDurationUs(): Long = 24 * 3600_000_000L      // unknown, it isn't looked for in what's loaded
        override fun getSeekPoints(timeUs: Long): SeekMap.SeekPoints = SeekMap.SeekPoints(SeekPoint.START)
    }
}
