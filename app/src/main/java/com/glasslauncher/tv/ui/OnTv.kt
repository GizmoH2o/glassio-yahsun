package com.glasslauncher.tv.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import com.glasslauncher.tv.data.HeroItem

/**
 * What's selected on Glassio's own screens, for the phone remote: the title page open, else the card selected, else
 * Home's big picture. Only kept, never sent: the phone asks for it.
 */
internal object OnTv {
    /** Glassio's home screen is in front. */
    @Volatile var front = false
    @Volatile var screen: Screen = Screen.Home
    @Volatile var page: HeroItem? = null
    @Volatile var card: HeroItem? = null
    @Volatile var home: HeroItem? = null

    fun now(): HeroItem? = pick(screen, page, card, home)

    /** Pure. */
    fun pick(screen: Screen, page: HeroItem?, card: HeroItem?, home: HeroItem?): HeroItem? =
        if (screen == Screen.Title) page else card ?: home.takeIf { screen == Screen.Home }
}

/** A title's card: while it's selected, the phone remote shows it. */
internal fun Modifier.onTv(item: HeroItem): Modifier = onFocusChanged {
    if (it.isFocused || it.hasFocus) OnTv.card = item else if (OnTv.card === item) OnTv.card = null
}

/** A text box of Glassio's while it's shown ([PhonePad]). */
@Composable
internal fun PhoneTypes(title: String, secret: Boolean, text: () -> String, set: (String) -> Unit, done: () -> Unit) {
    val t = androidx.compose.runtime.rememberUpdatedState(text)
    val s = androidx.compose.runtime.rememberUpdatedState(set)
    val d = androidx.compose.runtime.rememberUpdatedState(done)
    DisposableEffect(title, secret) {
        val pad = com.glasslauncher.tv.data.PhonePad.Pad(title, secret, { t.value() }, { s.value(it) }, { d.value() })
        com.glasslauncher.tv.data.PhonePad.show(pad)
        onDispose { com.glasslauncher.tv.data.PhonePad.hide(pad) }
    }
}
