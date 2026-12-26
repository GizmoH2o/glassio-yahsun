package com.glasslauncher.tv.live

/** Where subtitles that come as pictures go (European channels' DVB ones, a disc's): places as left, top, right, bottom. */
object LiveSubtitlePlace {
    /** Part of the picture a cue says it takes: `at` with its anchor (0 start, 1 middle, 2 end) and its length, as fractions; from, to. */
    fun span(at: Float, anchor: Int, length: Float): FloatArray {
        val from = at - (if (anchor == 1) length / 2 else if (anchor == 2) length else 0f)
        return floatArrayOf(from, from + length)
    }

    /**
     * The pictures' places on the screen. `parts`: each one's fractions of the video, which is at `video` on a screen
     * `w` by `h`. They grow or shrink together by `scale` from the edge they're nearest, stay on the screen, and end over
     * `floor` (the player's own things under it).
     */
    fun places(parts: List<FloatArray>, video: FloatArray, w: Float, h: Float, scale: Float, floor: Float): List<FloatArray> {
        if (parts.isEmpty()) return emptyList()
        val vw = video[2] - video[0]
        val vh = video[3] - video[1]
        val at = parts.map { floatArrayOf(video[0] + it[0] * vw, video[1] + it[1] * vh, video[0] + it[2] * vw, video[1] + it[3] * vh) }
        val left = at.minOf { it[0] }
        val top = at.minOf { it[1] }
        val right = at.maxOf { it[2] }
        val bottom = at.maxOf { it[3] }
        if (right <= left || bottom <= top) return emptyList()
        val s = Math.min(scale, Math.min(w * ROOM / (right - left), Math.min(h * ROOM, floor) / (bottom - top)))
        val cx = (left + right) / 2
        val fixed = if (top + bottom > h) bottom else top      // the lower half grows up, the upper half down
        val wide = (right - left) * s / 2
        val edge = w * (1 - ROOM) / 2
        val x = Math.max(edge + wide, Math.min(w - edge - wide, cx))
        val b = fixed + (bottom - fixed) * s
        val t = fixed + (top - fixed) * s
        val end = Math.min(floor, h * (1 + ROOM) / 2)
        val move = if (b > end) end - b else if (t < 0) -t else 0f
        return at.map {
            floatArrayOf(x + (it[0] - cx) * s, fixed + (it[1] - fixed) * s + move, x + (it[2] - cx) * s, fixed + (it[3] - fixed) * s + move)
        }
    }

    /** How much of the screen they may take: the TV's edges stay free. */
    private const val ROOM = 0.96f
}
