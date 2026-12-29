package com.glasslauncher.tv.data

import android.content.Context

/** The changelog, as built into the app: what each version changed, for the What's new page. */
object Changelog {
    /** A line of What's new: a heading, or a point under one. */
    data class Line(val text: String, val heading: Boolean)

    /** A heading with its points ([title] "": points before the first heading). */
    data class Group(val title: String, val points: List<String>)

    /** A release: its number, its day ("2026-12-28", "" when not given) and what it changed. */
    data class Version(val name: String, val day: String, val groups: List<Group>)

    private val LINK = Regex("\\[([^\\]]+)]\\([^)]*\\)")

    /** One version's lines, as plain text: bullets without their mark, no bold marks. Pure. */
    internal fun section(text: String, version: String): List<Line> {
        val lines = text.lines()
        val start = lines.indexOfFirst { it.startsWith("## ") && it.removePrefix("## ").trim().substringBefore(' ') == version }
        if (start < 0) return emptyList()
        return lines.drop(start + 1).takeWhile { !it.startsWith("## ") }.map { it.trim() }.filter { it.isNotBlank() }
            // (A heading is a line all in bold; a sentence on its own is a point like the others.)
            .map { Line(it.removePrefix("### ").removePrefix("- ").removePrefix("* ").replace("*", "").replace("`", "").replace(LINK, "$1"), it.startsWith("### ") || it.startsWith("**") && it.endsWith("**")) }
    }

    /** [lines] under their headings. Pure. */
    internal fun groups(lines: List<Line>): List<Group> {
        val out = ArrayList<Pair<String, MutableList<String>>>()
        for (l in lines) {
            if (l.heading) out += l.text to ArrayList()
            else { if (out.isEmpty()) out += "" to ArrayList(); out.last().second += l.text }
        }
        return out.filter { it.second.isNotEmpty() }.map { Group(it.first, it.second) }
    }

    /** Every version up to [current] (what a build doesn't have yet isn't told), newest first. Pure. */
    internal fun versions(text: String, current: String): List<Version> = text.lines().filter { it.startsWith("## ") }.mapNotNull { h ->
        val name = h.removePrefix("## ").trim().substringBefore(' ')
        if (order(name).isEmpty() || newer(name, current)) null
        else Version(name, Regex("\\d{4}-\\d{2}-\\d{2}").find(h)?.value.orEmpty(), groups(section(text, name)))
    }.filter { it.groups.isNotEmpty() }

    private fun order(v: String): List<Int> = Regex("\\d+").findAll(v.substringBefore('-')).map { it.value.toIntOrNull() ?: 0 }.toList()

    internal fun newer(a: String, b: String): Boolean {
        val x = order(a); val y = order(b)
        for (i in 0 until maxOf(x.size, y.size)) { val d = (x.getOrElse(i) { 0 }).compareTo(y.getOrElse(i) { 0 }); if (d != 0) return d > 0 }
        return false
    }

    private fun text(ctx: Context) = ctx.assets.open("CHANGELOG.md").bufferedReader().use { it.readText() }

    fun versions(ctx: Context, current: String): List<Version> = runCatching { versions(text(ctx), current) }.getOrDefault(emptyList())

    fun forVersion(ctx: Context, version: String): List<Line> = runCatching { section(text(ctx), version) }.getOrDefault(emptyList())
}
