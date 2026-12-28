package com.glasslauncher.tv.data

/**
 * A text box of Glassio's own open on the TV (Search's keys, a name, a sign-in field): the phone remote turns into a
 * keyboard for it, and what's typed there is put in whole. One at a time, the last opened; each process has its own.
 * Used on the main thread; read from any.
 */
internal object PhonePad {
    class Pad(val title: String, val secret: Boolean, val text: () -> String, val set: (String) -> Unit, val done: () -> Unit)

    private val open = ArrayList<Pad>()

    @Synchronized fun show(p: Pad) { open.remove(p); open.add(p) }
    @Synchronized fun hide(p: Pad) { open.remove(p) }
    @Synchronized fun now(): Pad? = open.lastOrNull()

    /** As the phone is told of it. A secret's letters never leave the TV: only that it's one. */
    fun json(p: Pad): org.json.JSONObject = org.json.JSONObject().put("title", p.title).put("secret", p.secret).put("text", if (p.secret) "" else p.text())

    /** What turns [was] into [now] on a keyboard: how many letters to rub out at the end, and what to type. Pure. */
    fun change(was: String, now: String): Pair<Int, String> {
        var i = 0
        while (i < was.length && i < now.length && was[i] == now[i]) i++
        if (i > 0 && i < was.length && Character.isLowSurrogate(was[i])) i--
        return was.codePointCount(i, was.length) to now.substring(i)
    }

    /** Whether the TV's own way of typing for other apps has every letter of [t] (it knows an American keyboard's only). Pure. */
    fun plain(t: String): Boolean = t.all { it in ' '..'~' }
}
