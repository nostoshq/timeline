// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 NOSTOS, LLC

package market.nostos.timeline

/** One line of the search page: what was found, what it is, and what A does with it. */
class SearchHit(val key: String, val label: String, val kind: String, val game: Game? = null, val open: () -> Unit)

/** Search across the whole library: the games themselves, and the systems, studios, kinds and years they make up. */
object Everywhere {
    /** Whether every word typed begins a word of [name], in any order. */
    fun fits(name: String, words: List<String>): Boolean {
        val have = split(name)
        return words.all { w -> have.any { it.startsWith(w) } }
    }

    private val gap = Regex("[^a-z0-9]+")
    fun split(s: String): List<String> = Titles.fold(s).replace("'", "").replace("’",
        "").split(gap).filter { it.isNotEmpty() }

    /** The names of a kind that fit, those with the most games first, no more than [most]. */
    fun heaps(games: List<Game>, of: (Game) -> List<String>, words: List<String>,
        most: Int): List<Pair<String, List<Game>>> {
        val by = HashMap<String, MutableList<Game>>()
        for (g in games) for (n in of(g).distinct()) if (n.isNotEmpty()) by.getOrPut(n) { ArrayList() } += g
        return by.entries.filter {
            it.value.size > 1 && fits(it.key, words)
        }.sortedByDescending { it.value.size }.take(most).map { it.key to it.value }
    }

    fun find(app: AppState, query: String, all: List<Game>, facts: Map<String, BoxFacts>?): List<SearchHit> {
        val words = split(query)
        if (words.isEmpty()) return emptyList()
        val out = ArrayList<SearchHit>()
        fun list(kind: String, name: String, games: List<Game>) {
            val l = games.sortedWith(compareBy({ facts?.get(it.key)?.year ?: 0 }, { it.sort }))
            out += SearchHit("$kind:$name", name, "$kind, ${l.size} games") {
                app.page(l.first().key, l.map { it.key }, listOf("Search", name))
            }
        }
        app.systems().filter { fits(it.name, words) }.take(4).forEach { s ->
            out += SearchHit("system:" + s.id, s.name, "System") { app.push(Screen.Games(system = s.id)) }
        }
        if (facts != null && query.trim().length >= 2) {
            heaps(all, { g ->
                facts[g.key]?.let { listOf(it.dev, it.pub) } ?: emptyList()
            }, words, 2).forEach { (n, l) -> list("Studio", n, l) }
            heaps(all, { g -> listOfNotNull(facts[g.key]?.genre) }, words, 2).forEach { (n, l) -> list("Kind", n, l) }
            words.singleOrNull()?.takeIf { it.length == 4 }?.toIntOrNull()?.let { y ->
                all.filter { facts[it.key]?.year == y }.takeIf { it.size > 1 }?.let { list("Year", "$y", it) }
            }
        }
        Search.find(query, all).forEach { g ->
            out += SearchHit(g.key, g.title, Catalog.system(g.system)?.name ?: "", g) { app.play(g) }
        }
        return out
    }
}
