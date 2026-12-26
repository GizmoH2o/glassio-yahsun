package com.glasslauncher.tv.live

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.ContextWrapper
import android.provider.Settings
import android.view.KeyEvent
import android.view.animation.PathInterpolator

/**
 * Live TV's full-screen panels (a sheet, a show's page, search, the guide's panel…): each comes in with its own spring,
 * and now goes the same way rather than vanishing: Back (or anything that closes it) fades it and lets it settle back
 * a little, then it really closes. Keys while it goes are its own (nothing behind it moves yet).
 */
internal open class LiveDialog(c: Context) : Dialog(c, android.R.style.Theme_Translucent_NoTitleBar_Fullscreen) {
    private var leaving = false

    /** Shown again after it closed (a show's page, as Back leaves the menu it opened): as it was, not faded out. */
    override fun show() {
        if (gone(context)) return      // found by a search that ended after Live TV was left
        val v = window?.decorView
        if (v != null) {
            v.animate().cancel()       // still on its way out: it stays
            v.alpha = 1f
            v.scaleX = 1f
            v.scaleY = 1f
            v.translationY = 0f
        }
        leaving = false
        super.show()
    }

    override fun dismiss() {
        if (leaving) return
        val v = if (window != null) window!!.decorView else null
        val a = activityOf(context)
        val scale = animatorScale(context)
        if (v == null || !isShowing || scale == 0f || Spring.still || (a != null && (a.isFinishing || a.isDestroyed)) || !v.isAttachedToWindow) {
            super.dismiss()
            return
        }
        leaving = true
        v.animate().alpha(0f).scaleX(0.985f).scaleY(0.985f).translationY(v.height * 0.012f)
            .setDuration((LEAVE_MS / scale).toLong())
            .setInterpolator(PathInterpolator(0.4f, 0f, 1f, 1f))
            .withEndAction {
                try { super.dismiss() } catch (ignored: RuntimeException) { }
            }
            .start()
    }

    private val mouse by lazy { com.glasslauncher.tv.ui.Mouse.Window(context) { dispatchKeyEvent(it) } }
    override fun dispatchGenericMotionEvent(ev: android.view.MotionEvent): Boolean = mouse.generic(ev) || super.dispatchGenericMotionEvent(ev)
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean = mouse.touch(ev, currentFocus, clickIsOk = true) || super.dispatchTouchEvent(ev)

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (leaving) return true
        return super.dispatchKeyEvent(e)
    }

    /** True while it's on its way out (it's still showing then). */
    fun leaving(): Boolean = leaving

    companion object {
        /** How long going takes, at Glassio's own speed (the TV's animation scale left out, 0 = off kept). */
        const val LEAVE_MS = 180L

        private fun animatorScale(c: Context): Float {
            return try { Settings.Global.getFloat(c.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) }
            catch (e: RuntimeException) { 1f }
        }

        /** Whether the screen a dialog is for has been left: showing one then crashes. */
        @JvmStatic
        fun gone(c: Context?): Boolean {
            val a = activityOf(c) ?: return false
            return a.isFinishing || a.isDestroyed
        }

        private fun activityOf(c0: Context?): Activity? {
            var c = c0
            while (c is ContextWrapper) {
                if (c is Activity) return c
                c = c.baseContext
            }
            return null
        }
    }
}
