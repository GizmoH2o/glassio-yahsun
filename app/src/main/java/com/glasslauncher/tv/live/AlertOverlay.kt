package com.glasslauncher.tv.live

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.FrameLayout
import com.glasslauncher.tv.HomeKeyService

/** The card over everything, drawn by the Home button service: it has no focus, so the remote stays with what's on. */
internal class AlertOverlay(private val service: HomeKeyService, alerts: List<LiveAlert>) : AlertCentre.Host {
    private val wm = service.getSystemService(WindowManager::class.java)
    private var up = false
    override val card = AlertCard(service, alerts, false) { gone() }

    fun show(): Boolean {
        val lp = WindowManager.LayoutParams(-2, -2, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.TRANSLUCENT)
        // (Home's small channel window has the top right: under it then.)
        lp.gravity = (if (com.glasslauncher.tv.ui.Notice.front && com.glasslauncher.tv.ui.MiniLive.now.value != null && !com.glasslauncher.tv.ui.MiniLive.low.value) Gravity.BOTTOM else Gravity.TOP) or Gravity.END
        up = runCatching { wm.addView(card, lp) }.onFailure { AppLog.w("alert: couldn't be drawn: $it") }.isSuccess
        return up
    }

    override fun gone() {
        if (!up) return
        up = false
        runCatching { wm.removeView(card) }
        AlertCentre.ended(this)
    }
}

/** The same card in a see-through window, with the Home button service off: it has the remote, so it comes opened. */
internal class AlertActivity : Activity(), AlertCentre.Host {
    private var made: AlertCard? = null
    override val card: AlertCard get() = made!!

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val alerts = intent.getStringArrayExtra(ALERTS).orEmpty().mapNotNull { LiveAlert.of(it) }
        if (alerts.isEmpty() || savedInstanceState != null) {
            finish()
            return
        }
        val card = AlertCard(this, alerts, true) { gone() }
        made = card
        setContentView(FrameLayout(this).apply { addView(card, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END)) })
        AlertCentre.hosted(this)
    }

    override fun gone() {
        AlertCentre.ended(this)
        finish()
        @Suppress("DEPRECATION") overridePendingTransition(0, 0)
    }

    override fun onStop() {
        super.onStop()
        if (made != null && !isFinishing) gone()      // covered by something else: over
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val down = e.action == KeyEvent.ACTION_DOWN
        return made != null && AlertCentre.key(e.keyCode, down, e.repeatCount) || super.dispatchKeyEvent(e)
    }

    companion object {
        private const val ALERTS = "alerts"

        fun show(c: Context, alerts: List<LiveAlert>) {
            try {
                c.startActivity(Intent(c, AlertActivity::class.java).putExtra(ALERTS, alerts.map { it.json().toString() }.toTypedArray())
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION))
            } catch (e: RuntimeException) {
                AppLog.w("alert: couldn't open its window: " + e.message)
            }
        }
    }
}
