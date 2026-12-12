package com.glasslauncher.tv.live

import android.R as AndroidR
import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.text.InputType
import android.text.TextUtils
import android.text.method.PasswordTransformationMethod
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import java.util.function.Consumer
import kotlin.math.max

/**
 * Typing something (a sign-in field, the guide's link, a channel to find), the way Glassio's own text entry looks: a
 * dark glass card with a light rim, the title and a line in Inter, a rounded frosted field, and buttons that take the
 * white plate when selected. Sits near the top, so the TV's keyboard never covers it.
 */
internal object LiveTextEntry {
    private const val INK = 0xFF111114.toInt()
    private const val SECONDARY = 0xFFB3B3B8.toInt()

    /** Text on the selected (white, or near-black on the light look) button. */
    private fun focusInk(): Int = if (LiveTheme.lightPage()) 0xFFFFFFFF.toInt() else INK

    /**
     * Shows `input` (its text, hint and keyboard type already set) under `title` and `message` (null for none); OK, or
     * the keyboard's Done, hands what was typed to `onOk`. Cancel and Back just close.
     */
    @JvmStatic
    fun show(c: Context, title: String?, message: String?, input: EditText, onOk: Consumer<String>) {
        // Modern dialogs (Glassio › Settings › Look & motion): typed on Live TV's own keyboard, not the TV's.
        if (LiveTheme.modernDialogs(c)) {
            val type = input.inputType
            val cls = type and InputType.TYPE_MASK_CLASS
            val variation = type and InputType.TYPE_MASK_VARIATION
            val secret = cls == InputType.TYPE_CLASS_TEXT && (variation == InputType.TYPE_TEXT_VARIATION_PASSWORD
                || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)
                || cls == InputType.TYPE_CLASS_NUMBER && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            val line = if (message != null && !message.isEmpty()) message else input.hint?.toString()
            LiveNamePad.type(c, title, line, input.text?.toString() ?: "", secret, LiveNamePad.Done { s -> onOk.accept(s) })
            return
        }
        val d = Dialog(c, AndroidR.style.Theme_DeviceDefault_Dialog_NoActionBar)
        val card = LinearLayout(c)
        card.orientation = LinearLayout.VERTICAL
        val pad = dp(c, 22f)
        card.setPadding(pad, dp(c, 20f), pad, pad)
        val bg = GradientDrawable()
        bg.setColor(if (LiveTheme.lightPage()) LiveTheme.sheet() else 0xF0181820.toInt())
        bg.cornerRadius = dp(c, if (LiveTheme.pills()) 26f else 20f).toFloat()
        bg.setStroke(max(1, dp(c, 0.8f)), LiveTheme.pg(0x38FFFFFF))
        card.background = bg

        val head = text(c, title, 17f, LiveTheme.pg(Color.WHITE), Ui.semibold)
        card.addView(head)
        if (message != null && !message.isEmpty()) {
            val line = text(c, message, 11.5f, SECONDARY, Ui.medium)
            line.setPadding(0, dp(c, 5f), 0, 0)
            card.addView(line)
        }

        // The field: frosted, rounded; a little brighter with a light rim while it has the focus.
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        input.setTextColor(LiveTheme.pg(Color.WHITE))
        input.setHintTextColor(LiveTheme.pg(0x73FFFFFF))
        if (Ui.medium != null) input.typeface = Ui.medium
        // (Single line is the caller's to set, before the keyboard type: set again here, it dropped a password's dots.)
        val variation = input.inputType and InputType.TYPE_MASK_VARIATION
        if ((input.inputType and InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_TEXT
            && (variation == InputType.TYPE_TEXT_VARIATION_PASSWORD || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)) {
            input.transformationMethod = PasswordTransformationMethod.getInstance()
        }
        input.setPadding(dp(c, 14f), dp(c, 11f), dp(c, 14f), dp(c, 11f))
        input.background = field(c)
        if (Build.VERSION.SDK_INT >= 29) {
            val caret = GradientDrawable()
            caret.setColor(LiveTheme.pg(Color.WHITE))
            caret.setSize(dp(c, 2f), dp(c, 20f))
            input.setTextCursorDrawable(caret)
            input.highlightColor = LiveTheme.pg(0x55FFFFFF)
        }
        input.imeOptions = EditorInfo.IME_ACTION_DONE
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.topMargin = dp(c, 14f)
        card.addView(input, lp)

        val buttons = LinearLayout(c)
        buttons.orientation = LinearLayout.HORIZONTAL
        val bp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        bp.topMargin = dp(c, 16f)
        card.addView(buttons, bp)
        val done = booleanArrayOf(false)
        val ok = Runnable {
            if (done[0]) return@Runnable
            done[0] = true
            d.dismiss()
            onOk.accept(input.text.toString())
        }
        val okButton = button(c, "OK")
        okButton.setOnClickListener { ok.run() }
        val cancel = button(c, Ui.tr("Cancelar", "Cancel"))
        cancel.setOnClickListener { d.dismiss() }
        buttons.addView(okButton)
        val gap = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        gap.leftMargin = dp(c, 10f)
        buttons.addView(cancel, gap)
        input.setOnEditorActionListener { _, action, event ->
            val enter = event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN
            if (action == EditorInfo.IME_ACTION_DONE || enter) {
                ok.run()
                true
            } else {
                false
            }
        }

        d.setContentView(card)
        val w = d.window
        if (w != null) {
            w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            w.setLayout(dp(c, 520f), ViewGroup.LayoutParams.WRAP_CONTENT)
            w.setGravity(Gravity.TOP or Gravity.CENTER_HORIZONTAL)
            val attrs = w.attributes
            attrs.y = dp(c, 48f)
            attrs.dimAmount = 0.55f
            w.attributes = attrs
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
        }
        input.requestFocus()
        input.setSelection(input.text.length)
        d.show()
    }

    private fun text(c: Context, s: String?, sp: Float, color: Int, face: Typeface?): TextView {
        val t = TextView(c)
        t.text = s
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        t.setTextColor(color)
        if (face != null) t.typeface = face
        t.ellipsize = TextUtils.TruncateAt.END
        t.maxLines = 3
        return t
    }

    /** A button: a faint glass pill, the white plate with dark text when selected (Glassio's dialog buttons). */
    private fun button(c: Context, label: String?): TextView {
        val b = text(c, label, 13f, LiveTheme.pg(Color.WHITE), Ui.semibold)
        b.maxLines = 1
        b.isFocusable = true
        b.isClickable = true
        b.gravity = Gravity.CENTER
        b.minWidth = dp(c, 84f)
        b.setPadding(dp(c, 18f), dp(c, 8f), dp(c, 18f), dp(c, 8f))
        val r = dp(c, if (LiveTheme.pills()) 40f else 10f).toFloat()     // the design language: pills (a drawable keeps it to half the height)
        val on = GradientDrawable()
        on.setColor(LiveTheme.pg(0xF2FFFFFF.toInt()))
        on.cornerRadius = r
        val off = GradientDrawable()
        off.setColor(LiveTheme.pg(0x14FFFFFF))
        off.cornerRadius = r
        val s = StateListDrawable()
        s.addState(intArrayOf(AndroidR.attr.state_focused), on)
        s.addState(intArrayOf(AndroidR.attr.state_pressed), on)
        s.addState(IntArray(0), off)
        b.background = s
        b.setTextColor(ColorStateList(arrayOf(intArrayOf(AndroidR.attr.state_focused), intArrayOf(AndroidR.attr.state_pressed), intArrayOf()),
            intArrayOf(focusInk(), focusInk(), LiveTheme.pg(Color.WHITE))))
        b.setOnFocusChangeListener { v, has -> v.animate().scaleX(if (has) 1.04f else 1f).scaleY(if (has) 1.04f else 1f).setDuration(140).start() }
        return b
    }

    /** The field's background: frosted at rest, brighter with a light rim while typing in it. */
    private fun field(c: Context): StateListDrawable {
        val r = dp(c, if (LiveTheme.pills()) 40f else 12f).toFloat()
        val on = GradientDrawable()
        on.setColor(LiveTheme.pg(0x29FFFFFF))
        on.cornerRadius = r
        on.setStroke(max(1, dp(c, 1f)), LiveTheme.pg(0x8CFFFFFF.toInt()))
        val off = GradientDrawable()
        off.setColor(LiveTheme.pg(0x1AFFFFFF))
        off.cornerRadius = r
        val s = StateListDrawable()
        s.addState(intArrayOf(AndroidR.attr.state_focused), on)
        s.addState(IntArray(0), off)
        return s
    }

    private fun dp(c: Context, v: Float): Int = Math.round(v * c.resources.displayMetrics.density)
}
