package com.glasslauncher.tv.ui

import android.content.Context
import android.hardware.input.InputManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import androidx.compose.runtime.mutableStateOf

/**
 * A mouse (an air mouse) with Glassio, made for the remote: what takes OK takes its click ([tvPress]), the right button is
 * Back and the wheel is the arrows. Nothing changes while none is connected, or with Settings › System › Mouse off.
 */
object Mouse {
    /** One is connected and it's on: the screens take its clicks from then. */
    val here = mutableStateOf(false)
    /** When the pointer itself last moved (a page moving under a still one doesn't count). */
    @Volatile private var movedAt = 0L
    fun moving() = SystemClock.uptimeMillis() - movedAt < 150
    private var x = 0f
    private var y = 0f
    private var watching = false

    fun wanted(ctx: Context) = ctx.applicationContext.getSharedPreferences("glass", Context.MODE_PRIVATE).getBoolean("mouseOn", true)

    /** Looks for one now. */
    fun look(ctx: Context) {
        here.value = wanted(ctx) && InputDevice.getDeviceIds().any { id ->
            InputDevice.getDevice(id)?.let { !it.isVirtual && it.supportsSource(InputDevice.SOURCE_MOUSE) } == true }
    }

    /** From here on, one plugged in or gone is seen (once per process). */
    fun watch(ctx: Context) {
        if (watching) return
        watching = true
        val app = ctx.applicationContext
        app.getSystemService(InputManager::class.java)?.registerInputDeviceListener(object : InputManager.InputDeviceListener {
            override fun onInputDeviceAdded(id: Int) = look(app)
            override fun onInputDeviceRemoved(id: Int) = look(app)
            override fun onInputDeviceChanged(id: Int) = look(app)
        }, Handler(Looper.getMainLooper()))
        look(app)
    }

    /** One window's mouse: its keys go to [send] (that window's own dispatchKeyEvent). */
    class Window(private val ctx: Context, private val send: (KeyEvent) -> Boolean) {
        private var wheel = 0f
        private var wheelAt = 0L
        private var other = false      // a press of a button that isn't the left one: all of it is taken here
        private var left = false       // [clickIsOk]: the left one is down

        private fun press(code: Int) {
            val t = SystemClock.uptimeMillis()
            send(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0))
            send(KeyEvent(t, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, code, 0))
        }

        /** From dispatchGenericMotionEvent; true: it was used. */
        fun generic(e: MotionEvent): Boolean {
            if (!e.isFromSource(InputDevice.SOURCE_MOUSE) || !wanted(ctx)) return false
            if (e.actionMasked == MotionEvent.ACTION_HOVER_MOVE && (e.x != x || e.y != y)) { x = e.x; y = e.y; movedAt = SystemClock.uptimeMillis() }
            if (e.actionMasked != MotionEvent.ACTION_SCROLL) return false
            wheel += e.getAxisValue(MotionEvent.AXIS_VSCROLL)
            // A notch is a press; a fast spin's rest doesn't go on after it stops.
            val now = SystemClock.uptimeMillis()
            if (Math.abs(wheel) >= 0.99f) {
                if (now - wheelAt >= 90) { wheelAt = now; press(if (wheel < 0) KeyEvent.KEYCODE_DPAD_DOWN else KeyEvent.KEYCODE_DPAD_UP) }
                wheel = 0f
            }
            return true
        }

        /** From dispatchTouchEvent; [clickIsOk]: Live TV's drawn pages, where a click is OK on what's selected. True: it was used. */
        fun touch(e: MotionEvent, focused: View?, clickIsOk: Boolean = false): Boolean {
            if (!e.isFromSource(InputDevice.SOURCE_MOUSE) || !wanted(ctx)) return false
            // A press puts the window in touch mode, where what's selected with the remote loses its selection: out of it at once.
            if (e.actionMasked == MotionEvent.ACTION_DOWN && focused != null && focused.isInTouchMode) runCatching { focused.requestFocusFromTouch() }
            if (e.actionMasked == MotionEvent.ACTION_DOWN) {
                other = e.buttonState and MotionEvent.BUTTON_PRIMARY == 0 && e.buttonState != 0
                left = !other
                if (other && e.buttonState and MotionEvent.BUTTON_SECONDARY != 0) { press(KeyEvent.KEYCODE_BACK); return true }
            }
            if (other) return true
            if (!clickIsOk) return false
            if (e.actionMasked == MotionEvent.ACTION_UP && left) press(KeyEvent.KEYCODE_DPAD_CENTER)
            if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) left = false
            return true
        }
    }
}
