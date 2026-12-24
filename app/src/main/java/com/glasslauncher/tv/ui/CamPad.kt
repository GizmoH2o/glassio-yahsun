package com.glasslauncher.tv.ui

import android.content.Context
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import com.glasslauncher.tv.net.Ptz
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The remote as a camera's controls (the menu's Camera page, hold OK): a held arrow moves it (sent again while held: each
 * move lasts a second at most, so a release that's lost still stops it), let go stops it. OK: ▲ ▼ zoom and ◀ ▶ go through
 * its presets. Back: done.
 */
internal class CamPad(private val ctx: Context) {
    private var ptz by mutableStateOf<Ptz?>(null)
    private var note by mutableStateOf("")
    private var zoom by mutableStateOf(false)
    private var preset by mutableStateOf(-1)
    var on by mutableStateOf(false); private set
    private var sentAt = 0L
    private var turn = 0

    fun open(cam: Cam, scope: CoroutineScope) {
        close()
        on = true; note = "Checking the camera's controls…"
        val mine = turn
        scope.launch {
            val r = withContext(Dispatchers.IO) { Ptz.open(ctx, cam) }
            if (mine != turn) { r.getOrNull()?.close(); return@launch }
            r.onSuccess { ptz = it; note = "" }
                .onFailure { on = false; note = if (it.message.orEmpty().startsWith("No PTZ")) "This camera can't be moved" else "The camera's controls didn't answer" }
        }
    }

    fun close() { turn++; ptz?.close(); ptz = null; on = false; zoom = false; preset = -1; note = "" }

    /** Every key while it's on. */
    fun key(ev: KeyEvent): Boolean {
        val down = ev.type == KeyEventType.KeyDown
        val first = down && ev.nativeKeyEvent.repeatCount == 0
        val p = ptz
        val pan = when (ev.key) { Key.DirectionLeft -> -1; Key.DirectionRight -> 1; else -> 0 }
        val tilt = when (ev.key) { Key.DirectionUp -> 1; Key.DirectionDown -> -1; else -> 0 }
        when {
            ev.key == Key.Back -> if (!down) close()
            ev.isSelect -> if (first && p != null) zoom = !zoom
            pan == 0 && tilt == 0 -> return false
            p == null -> {}
            zoom && pan != 0 -> if (first && p.presetNames.isNotEmpty()) {
                preset = if (preset < 0) (if (pan > 0) 0 else p.presetNames.lastIndex) else (preset + pan).mod(p.presetNames.size)
                p.preset(preset)
            }
            !down -> p.stop()
            else -> {
                val now = SystemClock.uptimeMillis()
                if (first || now - sentAt > 600) { sentAt = now; if (zoom) p.move(0, 0, tilt) else p.move(pan, tilt, 0) }
            }
        }
        return true
    }

    /** What the keys do now. */
    fun line(): String {
        val p = ptz
        return when {
            note.isNotEmpty() -> Lang.tr(note)
            p == null -> Lang.tr("Hold OK: move the camera")
            !zoom -> Lang.tr("◀ ▶ ▲ ▼ move  ·  OK: zoom  ·  Back: done")
            else -> Lang.tr("▲ ▼ zoom") + (if (p.presetNames.isEmpty()) "" else "  ·  ◀ ▶ " + (p.presetNames.getOrNull(preset) ?: Lang.tr("presets"))) + "  ·  " + Lang.tr("OK: move  ·  Back: done")
        }
    }
}
