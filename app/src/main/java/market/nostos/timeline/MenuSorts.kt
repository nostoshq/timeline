// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 NOSTOS, LLC

package market.nostos.timeline

import java.text.Normalizer
import java.util.Calendar
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/*
 * Every way of putting a list of games in order, for the menus (MenuPages.kt): the groups each order falls into, and where
 * each game's light stands under the titles. Nothing here draws or touches Android, so all of it is tested without a device.
 */

/** What is known of a game, from its gamelist.xml. A game with no details there has no year, and says none. */
class BoxFacts(val year: Int = 0, val genre: String = "", val dev: String = "", val pub: String = "",
    val players: Int = 0) {
    companion object {
        fun of(m: Meta?): BoxFacts = BoxFacts(
            year = m?.year?.toIntOrNull() ?: 0,
            genre = kind(m?.genre.orEmpty()), dev = m?.developer.orEmpty().trim(), pub =
                m?.publisher.orEmpty().trim(), players = count(m?.players.orEmpty()),
        )

        /** "1-4", "1 to 2", "2": how many can play at most. */
        fun count(s: String): Int = Regex("\\d+").findAll(s).mapNotNull { it.value.toIntOrNull() }.maxOrNull() ?: 0

        /** The first and widest of the kinds a scraper lists: "Platform / Shooter Scrolling, Action" is Platform. */
        fun kind(s: String): String = s.substringBefore('/').substringBefore(',').substringBefore(" - ").trim()
    }
}

/** One box in a reel. */
class Boxed(val g: Game, val f: BoxFacts, val last: Long, val seconds: Long, val favorite: Boolean, val note: String = "") {
    val name: String get() = g.title
}

/** An order the boxes can be put in. [label] in the picker, [says] beside the group, [about] under the picker. */
enum class Order(val label: String, val says: String, val about: String) {
    Given("In order", "In order", "The order this shelf was made in."),
    Year("Year", "By year", "By year. Each light is one game."),
    Title("Title", "A to Z", "By name, with a stack for each letter."),
    Genre("Genre", "By genre", "By kind of game, biggest group first."),
    Players("Players", "By players", "By number of players. A light with four parts is a game for four."),
    Studio("Studio", "By studio", "By studio, starting with the one that has the most games here."),
    Last("Last played", "Newest first", "By when you last played, with games you haven't tried at the end."),
    Played("Time played", "Most first", "By how long you've played. The tallest light is the one you've played most."),
    Loved("Favorites", "Favorites first", "Your favorites first, then everything else."),
}

class ReelGroup(val short: String, val say: String, val items: List<Boxed>, val from: Int) { var x = 0f; var end = 0f }

/** Where one game's light stands: its left foot, its height, and how many parts it has side by side. */
class Bar(val x: Float, val y: Float, val w: Float, val h: Float, val parts: Int = 1)

/** A list of boxes in one order. Made once for each order and never changed, so the drawing thread can read it freely. */
class Reel(val id: String, val name: String, val mode: Order, val groups: List<ReelGroup>, val marks: List<Bar>) {
    val order: List<Boxed> = groups.flatMap { it.items }
    private val groupAt = IntArray(order.size).also { a ->
        groups.forEachIndexed { k, g -> for (i in g.items.indices) a[g.from + i] = k }
    }
    fun group(i: Int): Int = groupAt.getOrElse(i) { 0 }

    /** The first game of the group before or after (L1 and R1); back to the start of this one first. */
    fun jump(from: Int, dir: Int): Int {
        val g = group(from)
        if (dir < 0 && from > groups[g].from) return groups[g].from
        var j = g + dir
        while (j in groups.indices && groups[j].items.isEmpty()) j += dir
        return groups.getOrNull(j)?.from ?: if (dir > 0) order.size - 1 else 0
    }
}

object Reels {
    /** Where the lights begin and how wide they run on a 4:3 screen. A wider one gives its own ([Span]). */
    const val LEFT = 640f
    const val WIDE = 576f
    const val FLOOR = 832f

    private class Span(val left: Float, val wide: Float)

    private val marksOff = Regex("\\p{Mn}+")
    fun plain(s: String): String = marksOff.replace(Normalizer.normalize(s, Normalizer.Form.NFD), "").lowercase()
    private val byName = compareBy<Boxed> { plain(it.g.sort) }

    /** Orders worth offering for these games: one that would leave them all in a single heap is left out. */
    fun offered(items: List<Boxed>, given: Boolean): List<Order> = Order.entries.filter { o ->
        when (o) {
            Order.Given -> given
            Order.Year -> items.size > 1 && items.count { it.f.year > 0 } * 2 >= items.size      // before any details are fetched, titles are the better order
            Order.Genre -> items.map { it.f.genre }.distinct().size > 1
            Order.Studio -> items.groupBy { it.f.dev }.any { it.key.isNotEmpty() && it.value.size > 1 }
            Order.Players -> items.map { it.f.players }.distinct().size > 1
            Order.Loved -> items.any { it.favorite }
            Order.Played, Order.Last -> items.any { it.last > 0 }
            else -> items.size > 1
        }
    }

    fun arrange(id: String, name: String, items: List<Boxed>, mode: Order, now: Long = System.currentTimeMillis(),
        left: Float = LEFT, wide: Float = WIDE): Reel {
        val g = groups(items, mode, now); val at = Span(left, wide)
        val marks = when (mode) {
            Order.Year, Order.Title, Order.Last, Order.Players, Order.Loved -> stacks(g, at)
            Order.Played -> skyline(g, at) { it.seconds / 3600f }
            Order.Given -> line(g, at)
            else -> blocks(g, at)
        }
        return Reel(id, name, mode, g, marks)
    }

    // ---- the groups

    private class Pile(val short: String, val say: String, val items: List<Boxed>)

    private fun groups(items: List<Boxed>, mode: Order, now: Long): List<ReelGroup> {
        val piles: List<Pile> = when (mode) {
            Order.Given -> listOf(Pile("", "In order", items))
            Order.Year -> {
                val years = items.map { it.f.year }.filter { it > 0 }
                if (years.isEmpty()) listOf(Pile("", "No year", items.sortedWith(byName))) else {
                    val a = years.min(); val z = years.max()
                    // A stretch of years without a game takes the room of one: a homebrew game can come twenty years after
                    // the rest.
                    val shown = (a..z).filter { y -> y in years || y - 1 in years }
                    shown.map { y ->
                        Pile(if (y !in years && y + 1 !in years) "" else if (shown.size > 13) "%02d".format(y % 100) else "$y", "From $y", items.filter { it.f.year == y }.sortedWith(byName))
                    } +
                        Pile("", "No year", items.filter { it.f.year <= 0 }.sortedWith(byName))
                }
            }
            Order.Title -> {
                val by = items.sortedWith(byName).groupBy {
                    plain(it.g.sort).firstOrNull()?.uppercaseChar()?.takeIf { c -> c in 'A'..'Z' } ?: '#'
                }
                (listOf('#') + ('A'..'Z')).mapNotNull { c ->
                    val l = by[c].orEmpty()
                    if (c == '#' && l.isEmpty()) null else Pile("$c", if (c == '#') "Numbers" else "$c", l)
                }
            }
            Order.Genre -> items.groupBy { it.f.genre.ifEmpty { "Something else" } }.map { (k, l) ->
                Pile(k, k, l.sortedWith(byName))
            }
                .sortedWith(compareByDescending<Pile> { it.items.size }.thenBy { it.say })
            Order.Players -> listOf(
                Pile("Alone", "On your own", items.filter { it.f.players == 1 }), Pile("Two", "Two players",
                    items.filter { it.f.players == 2 }),
                Pile("Three, four", "Three or four players", items.filter { it.f.players in 3..4 }), Pile("More",
                    "More than four", items.filter { it.f.players > 4 }),
                Pile("Not said", "Not said", items.filter { it.f.players <= 0 }),
            ).filter { it.items.isNotEmpty() }.map { Pile(it.short, it.say, it.items.sortedWith(byName)) }
            Order.Studio -> {
                val by = items.groupBy { it.f.dev }.filter { it.key.isNotEmpty() && it.value.size > 1 }
                by.map { (k, l) ->
                    Pile(k, k, l.sortedWith(compareBy<Boxed> { it.f.year }.then(byName)))
                }.sortedWith(compareByDescending<Pile> { it.items.size }.thenBy { it.say }) +
                    Pile("One game each", "One game each",
                        items.filter { it.f.dev !in by }.sortedWith(compareBy<Boxed> { plain(it.f.dev) }.then(byName)))
            }
            Order.Last -> {
                val mid = Calendar.getInstance().run {
                    timeInMillis = now
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                    timeInMillis
                }
                val day = 86_400_000L
                val s = items.sortedWith(compareByDescending<Boxed> { it.last }.then(byName))
                listOf(
                    Pile("Today", "Today", s.filter { it.last >= mid }), Pile("This week", "This week", s.filter {
                        it.last < mid && it.last >= mid - 6 * day
                    }),
                    Pile("This month", "This month", s.filter { it.last < mid - 6 * day && it.last >= mid - 30 * day }),
                    Pile("Earlier", "A while ago", s.filter {
                        it.last in 1 until mid - 30 * day
                    }), Pile("Waiting", "Still waiting", s.filter { it.last <= 0 }),
                ).filter { it.items.isNotEmpty() }
            }
            Order.Played -> {
                val s = items.sortedWith(compareByDescending<Boxed> { it.seconds }.then(byName))
                listOf(
                    Pile("10 hours up", "Ten hours and up", s.filter { it.seconds >= 36_000 }), Pile("Hours",
                        "One to ten hours", s.filter {
                        it.seconds in 3_600 until 36_000
                    }),
                    Pile("Minutes", "Under an hour", s.filter {
                        it.seconds < 3_600 && (it.seconds > 0 || it.last > 0)
                    }), Pile("Waiting", "Still waiting", s.filter { it.seconds <= 0 && it.last <= 0 }),
                ).filter { it.items.isNotEmpty() }
            }
            Order.Loved -> listOf(Pile("Favorites", "Favorites", items.filter { it.favorite }.sortedWith(byName)),
                Pile("The rest", "The rest", items.filter { !it.favorite }.sortedWith(byName))).filter { it.items.isNotEmpty() }
        }
        var at = 0
        return piles.filter {
            it.items.isNotEmpty() || mode == Order.Year || mode == Order.Title
        }.dropLastWhile { it.items.isEmpty() }
            .map { p -> ReelGroup(p.short, p.say, p.items, at).also { at += p.items.size } }
    }

    // ---- where the lights stand

    private const val T = 6.6f                      // one light
    private const val STEP = 10f                    // and the room it takes in a stack

    private fun parts(b: Boxed, on: Boolean) = if (on) b.f.players.coerceIn(1, 4) else 1

    /** A stack for every group, side by side: years, letters, or a few wide ones with their names under them. */
    private fun stacks(g: List<ReelGroup>, at: Span): List<Bar> {
        val out = ArrayList<Bar>()
        val n = max(1, g.size)
        val wide = g.any { it.short.length > 4 }
        val split = g.any { it.short == "Alone" || it.short == "Two" }
        val most = g.maxOf { it.items.size }.coerceAtLeast(1)
        if (wide) {
            // As much of the width as each has games, and never less than its name needs.
            val need = g.map { it.short.length * 8.6f + 22f }
            val spare = (at.wide - need.sum()).coerceAtLeast(0f)
            val all = g.sumOf { it.items.size }.coerceAtLeast(1)
            var x = at.left
            g.forEachIndexed { k, q ->
                val w = need[k] + spare * q.items.size / all
                q.x = x; q.end = x + w - 14f
                val one = if (split) (q.items.maxOfOrNull { parts(it, true) } ?: 1) * 5f + 7f else 11f
                val cols = max(1, ((w - 14f) / one).toInt())
                val rows = max(1, min(11, ceil(q.items.size / cols.toFloat()).toInt())).let {
                    if (q.items.size <= 8) min(4, q.items.size.coerceAtLeast(1)) else it
                }
                val pitch = min(one, (w - 14f) / max(1f, ceil(q.items.size / rows.toFloat())))
                q.items.forEachIndexed { j, b ->
                    val p = parts(b, split)
                    out += Bar(x + (j / rows) * pitch, FLOOR - 6f - (j % rows) * STEP, p * 4f + (p - 1), T, parts = p)
                }
                x += w
            }
            return out
        }
        val step = at.wide / n
        val cap = max(6, min(11, most))
        val sub = min(11f, max(4.4f, (step - 3f) / max(1f, ceil(most / cap.toFloat()))))
        g.forEachIndexed { k, q ->
            val x = at.left + (k + .5f) * step
            q.x = x; q.end = x
            val cols = ceil(q.items.size / cap.toFloat())
            q.items.forEachIndexed { j, _ ->
                out += Bar(x + (j / cap) * sub - (cols - 1) * sub / 2 - 2f, FLOOR - 6f - (j % cap) * STEP, 4f, T)
            }
        }
        return out
    }

    /** A shelf in the order it was made: one line of lights, and the way through it filled in as far as the game in hand. */
    private fun line(g: List<ReelGroup>, at: Span): List<Bar> {
        val n = g.sumOf { it.items.size }
        val pitch = min(20f, at.wide / max(1, n))
        if (pitch < 4f) return blocks(g, at)
        g.forEach { it.x = at.left; it.end = at.left + pitch * (n - 1) + 4f }
        return List(n) { Bar(at.left + it * pitch, FLOOR - 6f, min(4f, pitch * .55f), 22f) }
    }

    /** Books on a shelf: every group a block of its own, with air between them. */
    private fun blocks(g: List<ReelGroup>, at: Span): List<Bar> {
        val out = ArrayList<Bar>()
        val gap = min(22f, at.wide * .28f / max(1, g.size))
        var rows = 4; var pitch: Float
        while (true) {
            val cols = g.sumOf { ceil(it.items.size / rows.toFloat()).toInt() }
            pitch = (at.wide - gap * (g.size - 1)) / max(1, cols)
            if (pitch >= 7.5f || rows >= 11) break
            rows++
        }
        pitch = min(pitch, 11f)
        // The room left over goes between the groups, so a few games stand across the page as many do.
        val used = g.sumOf { ceil(it.items.size / rows.toFloat()).toInt() } * pitch
        val air = if (g.size > 1) ((at.wide - used) / (g.size - 1)).coerceIn(gap, 40f) else gap
        var x = at.left
        for (q in g) {
            q.x = x
            q.items.forEachIndexed { j, _ ->
                out += Bar(x + (j / rows) * pitch, FLOOR - 6f - (j % rows) * STEP, min(4f, pitch * .55f), T)
            }
            x += ceil(q.items.size / rows.toFloat()) * pitch
            q.end = x - pitch + 4f
            x += air
        }
        return out
    }

    /** One light a game, as tall as its hours (by the square root, so that ten hours still stand beside a hundred). */
    private fun skyline(g: List<ReelGroup>, at: Span, of: (Boxed) -> Float): List<Bar> {
        val out = ArrayList<Bar>()
        val n = g.sumOf { it.items.size }
        val gap = 12f
        val pitch = min(14f, (at.wide - gap * (g.size - 1)) / max(1, n))
        val top = g.flatMap { it.items }.maxOfOrNull(of)?.coerceAtLeast(1f) ?: 1f
        val w = min(4f, max(2f, pitch * .55f))
        var x = at.left
        for (q in g) {
            q.x = x
            for (b in q.items) {
                val a = of(b)
                out += Bar(x, FLOOR - 6f, w, if (a <= 0f) 3f else max(4f, 112f * sqrt(a / top)))
                x += pitch
            }
            q.end = x - pitch + w
            x += gap
        }
        return out
    }

    // ---- words

    /** "45 minutes", "3½ hours", "22 hours". */
    fun hours(h: Float): String = when {
        h <= 0f -> ""
        h < 0.96f -> { val m = max(5, Math.round(h * 12) * 5); "$m minutes" }
        h < 10f -> {
            val half = Math.round(h * 2)
            val w = half / 2
            if (half % 2 == 1) "$w½ hours" else if (w == 1) "1 hour" else "$w hours"
        }
        else -> "${Math.round(h)} hours"
    }

    fun played(seconds: Long): String = when {
        seconds < 60 -> ""
        seconds < 120 -> "1 minute"
        seconds < 3600 -> "${seconds / 60} minutes"
        else -> hours(seconds / 3600f)
    }

    fun ago(last: Long, now: Long = System.currentTimeMillis()): String {
        val c = Calendar.getInstance()
        fun midnight(t: Long): Long {
            c.timeInMillis = t
            c.set(Calendar.HOUR_OF_DAY, 0)
            c.set(Calendar.MINUTE, 0)
            c.set(Calendar.SECOND, 0)
            c.set(Calendar.MILLISECOND, 0)
            return c.timeInMillis
        }
        val d = Math.round((midnight(now) - midnight(last)) / 86_400_000.0).toInt()
        return when {
            d <= 0 -> "today"
            d == 1 -> "yesterday"
            d < 7 -> "$d days ago"
            d < 14 -> "last week"
            d < 60 -> "${d / 7} weeks ago"
            d < 730 -> "${d / 30} months ago"
            else -> "${d / 365} years ago"
        }
    }
}
