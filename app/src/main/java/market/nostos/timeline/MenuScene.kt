// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 NOSTOS, LLC

package market.nostos.timeline

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.opengl.EGL14
import android.opengl.EGLExt
import android.opengl.GLES30 as GL
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.Choreographer
import android.view.Surface
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin

/*
 * The menus themselves: Home's consoles, a system's boxes, the back of a box and the lights under them, drawn as one place
 * on a thread of its own. The pages (MenuPages.kt) only say what should be in hand ([Goal]); everything here moves towards
 * that. It draws while something moves and not at all when nothing does, and it is gone, pictures and all, the moment a
 * game covers the launcher.
 *
 * A system with a photograph (assets/menus/consoles, or one of the player's own: MenuPictures.kt) is shown by it. One
 * without is shown by its own games' boxes, so every system in the Catalog has a place here with nothing more to add.
 */

/** A word or two of a line, and its color. */
internal class Bit(val text: String, val ink: Int = QUIET) {
    companion object { const val QUIET = 0; const val GOLD = 1; const val CREAM = 2 }
}

/**
 * One system on Home. [picture] is what its screens show, for a handheld; [boxes] stand in its place when it has no
 * photograph.
 */
internal class HomeSys(
    val id: String, val name: String, val from: Int, val total: Int, val meta: List<Bit>, val picture: (() -> Bitmap?)?, val boxes: List<Boxed>,
)

/** Where a game's pictures and words are read from. Called on the loader's thread. */
internal class Shelved(val front: (Boxed) -> File?, val shots: (Boxed) -> List<File>, val about: (Boxed) -> String)

internal enum class Stand { Away, Home, Reel }

/** What the scene should come to rest at. Made by a page on the main thread and never changed after. */
internal data class Goal(
    val place: Stand = Stand.Away, val systems: List<HomeSys> = emptyList(), val sys: Int = 0,
    val reel: Reel? = null, val at: Int = 0, val turned: Boolean = false, val picking: List<Order>? = null,
    val warm: List<Boxed> = emptyList(), val going: Boolean = false, val gold: Int = Ink.GoldArgb,
)

/** A value that follows its target, arriving without passing it. */
internal class Spring(private val w: Float, var x: Float = 0f) {
    var v = 0f
    var t = x
    val still get() = x == t && v == 0f
    fun snap(to: Float = t) { t = to; x = to; v = 0f }
    fun step(d: Float) {
        if (still) return
        val e = exp(-w * d); val q = x - t; val c = v + w * q
        x = t + (q + c * d) * e; v = (v - w * c * d) * e
        if (abs(x - t) < 1e-4f && abs(v) < 1e-3f) { x = t; v = 0f }
    }
}

/**
 * [hz] is the screen's rate at this moment; [own] the player's own console pictures by system; [slow] is called once if this
 * device cannot keep up at this size; [broke] if the drawing could not go on at all.
 */
internal class MenuScene(
    private val ctx: Context, private val surface: Surface, private val w: Int, private val h: Int, private val hz: () -> Float,
    private val games: Shelved, private val own: () -> Map<String, PictureSource>, private val slow: () -> Unit, private val broke: (Throwable) -> Unit,
) {
    // The stage as wide as the screen: 1280 on 4:3. The boxes stand in the left half, the words begin at the middle.
    private val wide = 960f * w / h
    private val half = wide / 2
    private val extra = (wide - 1280f) / 2
    private val column = half - 66f                     // how wide a line of words may be
    private val right = wide - 64f

    private val thread = HandlerThread("menus", Process.THREAD_PRIORITY_DISPLAY).apply { start() }
    private val hand = Handler(thread.looper)
    @Volatile private var goal = Goal()
    @Volatile private var over = false

    @Volatile var leanX = 0f
    @Volatile var leanY = 0f

    fun show(g: Goal) { goal = g; wake() }
    fun wake() { if (!over) hand.post { guard { if (egl != null) { dirty = max(dirty, 2); ask() } } } }
    /** A knock at either end: the lights in the sticks dip. */
    fun knock() { hand.post { guard { knocked = SystemClock.uptimeMillis(); ask() } } }

    /** Gives the surface back before returning: Android takes it away the moment this does. */
    fun stop() {
        over = true
        val done = CountDownLatch(1)
        if (hand.postAtFrontOfQueue { end(); done.countDown() }) done.await(800, TimeUnit.MILLISECONDS)
        thread.quitSafely()
    }

    private fun guard(b: () -> Unit) {
        runCatching(b).onFailure {
            Log.w("Menus", "stopped", it)
            if (!over) { over = true; end(); thread.quitSafely(); broke(it) }
        }
    }

    // ---- set up

    private var egl: Egl? = null
    private lateinit var box: BoxInk
    private lateinit var con: ConsoleInk
    private lateinit var bars: BarInk
    private lateinit var word: WordInk
    private lateinit var loader: PictureLoader
    private lateinit var cases: Map<String, Case>       // the photographs that come with the app
    private var mine: Map<String, PictureSource> = emptyMap()
    private val mineAs = HashMap<String, Case>()        // the player's own, once each has been read
    private var shadeTex = 0
    private fun begin() {
        if (over) return
        val e = Egl(surface); egl = e
        EGL14.eglSwapInterval(e.dpy, 1)
        fun text(n: String) = ctx.assets.open("menus/$n").bufferedReader().use { it.readText() }
        box = BoxInk(::text, half); con = ConsoleInk(::text, half); bars = BarInk(half)
        word = WordInk(ctx.resources.getFont(R.font.space_grotesk_medium),
            ctx.resources.getFont(R.font.space_grotesk_bold), half)
        word.k = h / 960f; bars.stage = h.toFloat()
        BoxBack.fonts(ctx)
        cases = Case.read(text("consoles.tsv"))
        mine = own()
        val g = Bitmap.createBitmap(4, 128, Bitmap.Config.ARGB_8888)
        Canvas(g).drawRect(0f, 0f, 4f, 128f, Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, 128f, intArrayOf(Color.WHITE, Color.WHITE, 0), floatArrayOf(0f, .62f, 1f),
                Shader.TileMode.CLAMP)
        })
        shadeTex = Gl.tex(g, false); g.recycle()
        word.swept = { looks.clear() }
        loader = PictureLoader(e, { t -> hand.post { guard { throw t } } }) { id, t ->
            hand.post { if (!over) guard { arrived(id, t) } }
        }
        dirty = 2; ask()
    }

    private fun end() {
        val e = egl ?: return
        egl = null
        if (frames > 0) Log.i("Menus", "$frames pictures, $late late, ${"%.2f".format(work / 1e6 / frames)} ms each, longest ${"%.1f".format(worst / 1e6)}")
        hand.removeCallbacksAndMessages(null)
        runCatching { if (::loader.isInitialized) loader.end() }
        runCatching { e.end() }
    }

    // ---- pictures kept

    private class Held(val tex: Tex?, val at: Long) { var used = 0L }
    private val held = HashMap<String, Held>()
    private val solids = HashMap<String, Solid>()
    private val room = (ctx.getSystemService(ActivityManager::class.java)?.let { m ->
        ActivityManager.MemoryInfo().also(m::getMemoryInfo).totalMem
    } ?: 0L).let { if (it > 6_000_000_000L) 150_000_000L else 80_000_000L }
    private var wants = ""

    private fun arrived(id: String, t: Tex?) {
        held[id] = Held(t, SystemClock.uptimeMillis())
        dirty = max(dirty, 2)
        ask()
    }
    private fun tex(id: String): Tex? = held[id]?.let { it.used = tick; it.tex }
    /** 0 as a picture arrives, 1 a moment later: nothing pops into view. */
    private fun fade(id: String): Float = held[id]?.let { ease(clamp((now - it.at) / 160f)) } ?: 0f

    private val plain = ConcurrentHashMap.newKeySet<String>()          // fronts drawn here, because there was no picture
    /** The card has been read (again): what had no picture is looked for once more. */
    fun again() { hand.post { guard { if (egl != null) { plain.forEach { id -> held.remove(id)?.tex?.let { GL.glDeleteTextures(1, intArrayOf(it.id), 0) }; solids.remove(id.drop(2)); loader.forget(id) }
        plain.clear(); mine = own(); wants = ""; dirty = 2; ask() } } } }

    private val sharp = if (h < 900) 700 else 1000      // the long side of a front: no more than the screen can show
    private fun front(b: Boxed) = Want("f:" + b.g.key) {
        Pics.file(games.front(b), sharp) ?: BoxBack.face(ctx, b,
            games.shots(b).firstOrNull()).also { plain += "f:" + b.g.key }
    }
    private fun back(b: Boxed) = Want("b:" + b.g.key) {
        BoxBack.make(ctx, b, games.front(b), games.shots(b), games.about(b), max(1f, min(2f, h * 1.6f / 960)))
    }

    /** What should be ready, the nearest to hand first; anything not wanted for a while is let go. */
    private fun gather(g: Goal) {
        val key = "${g.place}|${g.sys}|${g.reel?.let { System.identityHashCode(it) }}|${g.at}|${g.turned}|${g.warm.size}|${g.systems.size}"
        if (key == wants) return
        wants = key
        val out = ArrayList<Want>()
        fun case(i: Int) {
            val s = g.systems.getOrNull(i) ?: return
            val own = mine[s.id]
            if (own != null) {
                out += Want("c:" + s.id) { MenuPictures.photo(ctx, own) }
                out += Want("n:" + s.id) { MenuPictures.lines(ctx, own) }
                return
            }
            if (s.id !in cases) { s.boxes.forEach { out += front(it) }; return }
            out += Want("c:" + s.id) { Pics.asset(ctx.assets, "menus/consoles/${s.id}-c.jpg") }
            out += Want("n:" + s.id) { Pics.asset(ctx.assets, "menus/consoles/${s.id}-n.jpg") }
            s.picture?.let { p ->
                if (abs(i - g.sys) < 2) out += Want("p:" + s.id) {
                    p()?.let { b -> Pics.upside(b, min(1f, 640f / max(b.width, b.height))) }
                }
            }
        }
        when (g.place) {
            Stand.Reel -> g.reel?.let { r ->
                r.order.getOrNull(g.at)?.let { out += front(it); if (g.turned) out += back(it) }
                for (d in 1..3) for (s in intArrayOf(1, -1)) r.order.getOrNull(g.at + d * s)?.let { out += front(it) }
                if (!g.turned) r.order.getOrNull(g.at)?.let { out += back(it) }
                    else for (s in intArrayOf(1, -1)) r.order.getOrNull(g.at + s)?.let { out += back(it) }
                for (d in 4..5) for (s in intArrayOf(1, -1)) r.order.getOrNull(g.at + d * s)?.let { out += front(it) }
            }
            Stand.Home -> {
                case(g.sys); for (d in 1..4) for (s in intArrayOf(1, -1)) case(g.sys + d * s)
                g.warm.forEach { out += front(it) }
            }
            Stand.Away -> return
        }
        val need = out.mapTo(HashSet()) { it.id }
        // A picture that was not there is looked for again: the card may only just have been read.
        held.entries.filter {
            it.value.tex == null && now - it.value.at > 2000 && it.key in need
        }.forEach { held.remove(it.key); loader.forget(it.key) }
        // So many bytes of pictures at most beyond what is in reach, the longest unused let go first.
        var size = held.values.sumOf { it.tex?.let { t -> t.w * t.h * 16L / 3 } ?: 0L }
        if (size > room) held.entries.filter { it.key !in need }.sortedBy { it.value.used }.takeWhile { (_, x) ->
            (size > room * 3 / 4).also { size -= x.tex?.let { t -> t.w * t.h * 16L / 3 } ?: 0L }
        }.forEach { (id, x) ->
            x.tex?.let { GL.glDeleteTextures(1, intArrayOf(it.id), 0) }
            held.remove(id); if (id.startsWith("f:")) solids.remove(id.drop(2)); loader.forget(id)
        }
        loader.want(out)
    }

    /** The box for a game, once its front is here. */
    private fun solid(b: Boxed): Solid? = solids[b.g.key] ?: run {
        val t = tex("f:" + b.g.key) ?: return null
        val id = b.g.system; val r = t.w / t.h.toFloat()
        fun rgb(c: Int) = floatArrayOf((c shr 16 and 255) / 255f, (c shr 8 and 255) / 255f, (c and 255) / 255f)
        val p = Pack.of(id, r); val ir = p.ins[2] / p.ins[3]
        // A picture of another shape than the case is shown whole, never stretched: what is left over is the case's own
        // paper.
        val fit = if (r / ir > 1.14f) floatArrayOf(1f, r / ir) else if (r / ir < .87f) floatArrayOf(ir / r, 1f)
            else floatArrayOf(1f, 1f)
        // The sides carry on the color printed at the front's edge, where that edge is one color all along.
        val e = t.side ?: intArrayOf(-1, -1, BLACK_CARD); val left = e[0]; val top = e[1]; val fix = Pack.spine[id]
        fun light(c: Int) = (c shr 16 and 255) * .3f + (c shr 8 and 255) * .59f + (c and 255) * .11f
        var grid = 0f
        var side = if (left >= 0) left else fix ?: BLACK_CARD
        if (id == "genesis" && (left < 0 || light(left) < 34f)) { grid = 1f; side = BLACK_CARD }
        if (id == "mastersystem") { grid = 2f; side = fix!! }
        if (id in setOf("wii", "wiiu", "saturn", "nds", "n3ds")) side = fix!!
        val over = if (p.k == 0) (if (top >= 0) top else if (left >= 0) left else BLACK_CARD) else side
        Solid(p, fit, rgb(side), rgb(over), rgb(e[2]), grid).also { solids[b.g.key] = it }
    }

    // ---- a picture a refresh, only while something moves

    private var asked = false
    private var dirty = 0
    private var last = 0L
    private var now = 0L
    private var tick = 0L
    private var frames = 0; private var late = 0; private var work = 0L; private var worst = 0L
    private var lastLog = 0L
    private var period = 8_333_333L                      // one refresh of this screen

    private fun ask() {
        if (asked || egl == null) return
        asked = true
        val c = Choreographer.getInstance()
        if (Build.VERSION.SDK_INT >= 33) c.postVsyncCallback { d ->
            frame(d.preferredFrameTimeline.expectedPresentationTimeNanos)
        } else c.postFrameCallback { t -> frame(t + 2 * period) }
    }

    private fun frame(shown: Long) {
        asked = false
        val e = egl ?: return
        guard {
            if (last == 0L) period = (1e9 / hz().coerceIn(30f, 240f)).toLong()
            val run = last != 0L && shown - last < max(60_000_000L, period * 4)
            val dt = if (run) (shown - last).coerceAtLeast(1_000_000L) else period
            if (run && dt > period * 3 / 2) late++
            last = shown; now = shown / 1_000_000; tick++; word.clock = tick
            val t0 = System.nanoTime()
            val d = min(dt, 50_000_000L) / 1e9f
            aim(goal)
            val moving = step(d)
            if (dirty > 0 || moving) {
                if (dirty > 0) dirty--
                // before the drawing: a swap that waits must not cost the next picture too
                ask()
                draw(d)
                val took = System.nanoTime() - t0
                work += took; worst = max(worst, took); frames++
                EGLExt.eglPresentationTimeANDROID(e.dpy, e.win, shown)
                if (!EGL14.eglSwapBuffers(e.dpy, e.win)) error("swap ${EGL14.eglGetError()}")
                // A device that misses two in five over its first few seconds is asked to draw fewer pixels, once.
                if (frames == TRIAL && late > TRIAL * 2 / 5) slow()
            } else {
                last = 0L
                if (frames - lastLog > 600) {
                    lastLog = frames.toLong()
                    Log.i("Menus", "$frames pictures, $late late, ${"%.2f".format(work / 1e6 / frames)} ms each, longest ${"%.1f".format(worst / 1e6)}")
                }
            }
            glow()
        }
    }

    // ---- where everything is

    private val hs = Spring(11f); private val op = Spring(7.5f); private val fl = Spring(7f); private val go = Spring(4.2f)
    private val aw = Spring(19f, 1f)
    private val pk = Spring(12f)
    private val lx = Spring(5f)
    private val ly = Spring(5f)
    private val pos = Spring(13f)
    private val pick = Spring(16f)
    private val all = listOf(hs, op, fl, go, aw, pk, lx, ly, pos, pick)
    private var g = Goal()                              // what is being drawn: the goal, or the last page while it fades
    private var beams: Beams? = null
    private var knocked = 0L
    private var reelAt = 0                              // the game last in hand, while its list fades behind Home
    private val turnOn = HashMap<String, FloatArray>()  // each console: how far its picture has come up, and its light

    /** The lights of one reel, on their way to where its order puts them. */
    private inner class Beams(val reel: Reel) {
        val n = reel.order.size
        val v = FloatArray(n * 4); val s = FloatArray(n * 4); val wait = FloatArray(n)
        var moving = true
        val said = labels(reel)
        fun to(i: Int, k: Int): Float {
            val m = reel.marks[i]
            return when (k) { 0 -> m.x; 1 -> m.y; 2 -> m.w; else -> m.h }
        }
        fun step(d: Float) {
            if (!moving) return
            moving = false
            val e = exp(-11f * d)
            for (i in 0 until n) {
                if (wait[i] > 0f) { wait[i] -= d; moving = true; continue }
                for (k in 0..3) {
                    val j = i * 4 + k; val t = to(i, k); val q = v[j] - t
                    if (q == 0f && s[j] == 0f) continue
                    val c = s[j] + 11f * q
                    v[j] = t + (q + c * d) * e; s[j] = (s[j] - 11f * c * d) * e
                    if (abs(v[j] - t) < .05f && abs(s[j]) < .5f) { v[j] = t; s[j] = 0f }
                    moving = true
                }
            }
        }
    }

    /** From where the last reel's lights stand, when it holds the same games; else out of [from]'s one light. */
    private fun light(r: Reel, old: Beams?, from: Float): Beams {
        val b = Beams(r); val n = max(1, b.n)
        val same = old != null && old.reel.id == r.id
        val was = if (same) HashMap<String, Int>().also { m ->
            old!!.reel.order.forEachIndexed { i, x -> m[x.g.key] = i }
        } else null
        for (i in 0 until b.n) {
            val j = was?.get(r.order[i].g.key)
            if (j != null) {
                for (k in 0..3) { b.v[i * 4 + k] = old!!.v[j * 4 + k]; b.s[i * 4 + k] = old.s[j * 4 + k] }
                b.wait[i] = .10f * i / n
            }
            else {
                b.v[i * 4] = from
                b.v[i * 4 + 1] = Reels.FLOOR - 6 - i * 1.0f.coerceAtMost(90f / n)
                b.v[i * 4 + 2] = 4f
                b.v[i * 4 + 3] = 6.6f
                b.wait[i] = .004f * abs(b.to(i, 0) - from) / 8 + .012f * (i % 7)
            }
        }
        return b
    }

    private fun aim(n: Goal) {
        if (n === g && n.place != Stand.Away) { if (wants.isEmpty()) gather(g); return }
        if (n.place == Stand.Away) {
            aw.t = 1f
            if (aw.x >= .999f && !go.still) go.snap(0f)
            if (n.going) go.t = 1f
            return
        }
        val hidden = aw.x > .98f
        aw.t = 0f
        val was = g; g = n
        gather(n)
        hs.t = n.sys.toFloat()
        op.t = if (n.place == Stand.Reel) 1f else 0f
        fl.t = if (n.turned) 1f else 0f
        if (n.going) go.t = 1f else if (go.t != 0f) go.snap(0f)
        pk.t = if (n.picking != null) 1f else 0f
        if (n.picking != null && n.reel != null) {
            val i = n.picking.indexOf(n.reel.mode).toFloat()
            if (was.picking == null) pick.snap(i) else pick.t = i
        }
        val r = n.reel
        if (r != null) {
            val b = beams
            if (b == null || b.reel !== r) {
                val fresh = b == null || b.reel.id != r.id
                beams = light(r, b, if (was.place == Stand.Home && !hidden) homeX(was, was.sys) else half)
                pos.snap(n.at.toFloat())
                looks.clear()
                if (fresh && hidden) fl.snap()
            } else {
                pos.t = n.at.toFloat()
                // A long jump starts near where it ends: running past forty games is only a blur, and a costly one.
                if (abs(pos.x - pos.t) > 6f) pos.x = pos.t - 6f * sign(pos.t - pos.x)
            }
            reelAt = n.at
        }
        if (hidden || was.systems.isEmpty() && n.place == Stand.Home) {
            hs.snap()
            op.snap()
            fl.snap()
            pos.snap()
            pk.snap()
        }
        dirty = max(dirty, 2)
    }

    private fun step(d: Float): Boolean {
        lx.t = leanX; ly.t = leanY
        // A lean too small to see is not worth waking for.
        if (abs(lx.t - lx.x) < .012f && lx.v == 0f) lx.t = lx.x
        if (abs(ly.t - ly.x) < .012f && ly.v == 0f) ly.t = ly.x
        for (s in all) s.step(d)
        if (aw.x >= .999f && g.place != Stand.Away && goal.place == Stand.Away) {
            if (g.place != Stand.Away) dirty = max(dirty, 1)
            g = Goal(systems = g.systems, sys = g.sys); op.snap(0f); fl.snap(0f); go.snap(0f); pk.snap(0f)
        }
        beams?.step(d)
        var m = all.any { !it.still } || (op.x > .01f && beams?.moving == true) || held.values.any { now - it.at < 170 }
        if (g.place != Stand.Reel || op.x < .5f) {
            g.systems.forEachIndexed { i, s ->
                val a = turnOn.getOrPut(s.id) { FloatArray(2) }; val a0 = a[0]; val a1 = a[1]
                val up = goal.place != Stand.Away && i == hs.t.roundToInt() && abs(hs.x - i) < .22f && ready(s)
                a[0] = clamp(a[0] + if (up) d * 1000 / (if (stands(s)) 420f else 1300f) else -d * 1000 /
                    (if (abs(hs.x - i) > .9f) 1f else 240f))
                a[1] = clamp(a[1] + if (a[0] >= 1f) d * 1000 / 170f else -d * 1000 / 90f)
                if (a[0] != a0 || a[1] != a1) m = true
            }
        }
        return m
    }

    /** Whether a system is shown by its games' boxes, having no photograph. */
    private fun stands(s: HomeSys) = s.id !in mine && s.id !in cases
    private fun ready(s: HomeSys) = if (stands(s)) s.boxes.any {
        held["f:" + it.g.key]?.tex != null
    } else held["c:" + s.id]?.tex != null && held["n:" + s.id]?.tex != null

    // ---- drawing

    private val gold = FloatArray(3)
    private val cream = floatArrayOf(.949f, .937f, .914f)
    private val quiet = floatArrayOf(.647f, .631f, .604f)
    private val pose = Pose()
    private val LT = FloatArray(2)
    private val TL = FloatArray(2)

    private fun homeX(g: Goal, i: Int): Float {
        val s = g.systems; if (s.isEmpty()) return 64f
        val a = s.first().from - 1f; val z = s.maxOf { it.from } + 2f
        val k = i.coerceIn(0, s.size - 1)
        return 64 + (s[k].from - a) / (z - a) * (wide - 150) + 12 + s.take(k).count { it.from == s[k].from } * 15
    }

    private fun draw(d: Float) {
        for (i in 0..2) gold[i] = (g.gold shr (16 - 8 * i) and 255) / 255f
        val o = ease(op.x)
        val oh = 1 - ease(clamp(op.x * 1.5f))
        val hv = 1 - ease(clamp(aw.x))
        val G = go.x
        val F = ease(clamp(fl.x))
        val gone = if (G > 0) 1 - ease(clamp(G * 3)) else 1f
        LT[0] = (lx.x * .5f + if (g.place == Stand.Home) hs.v * .02f else pos.v * .015f).coerceIn(-.9f, .9f)
        LT[1] = ly.x * .35f
        TL[0] = lx.x * .055f; TL[1] = ly.x * .045f
        GL.glBindFramebuffer(GL.GL_FRAMEBUFFER, 0)
        GL.glViewport(0, 0, w, h)
        GL.glClearColor(0f, 0f, 0f, 1f)
        GL.glClear(GL.GL_COLOR_BUFFER_BIT or GL.GL_DEPTH_BUFFER_BIT)
        if (hv > .002f) {
            homeLights(hv * (1 - clamp(op.x * 2.2f))); reelLights(clamp(op.x * 2) * hv * gone * (1 - clamp(fl.x * 2.4f)))
            bars.flush()
            if (oh * hv > .004f) consoles(o, oh, hv)
            if (op.x > .004f && beams != null) boxes(hv, F, G, gone)
            words(o, oh, hv, gone)
        }
        // The depth is never looked at again, so it is not written back to memory.
        GL.glInvalidateFramebuffer(GL.GL_FRAMEBUFFER, 1, intArrayOf(GL.GL_DEPTH), 0)
    }

    /** A light for each system, as tall as its shelf. */
    private fun homeLights(a: Float) {
        if (a < .004f) return
        val most = g.systems.maxOfOrNull { it.total } ?: return
        g.systems.forEachIndexed { i, s ->
            val x = homeX(g, i)
            val n = clamp(1 - abs(hs.x - i))
            bars.light(x - 2, Reels.FLOOR - 9 - s.total * min(.94f, 74f / most), x + 2, Reels.FLOOR, n, a, gold)
        }
    }

    private fun reelLights(a: Float) {
        val b = beams ?: return
        if (a < .004f || op.x <= .01f) return
        val r = b.reel; val mine = r.group(reelAt); val way = r.mode == Order.Given
        for (i in 0 until b.n) {
            val n = max(clamp(1 - abs(i - pos.x)), if (if (way) i <= reelAt else r.group(i) == mine) .42f else 0f)
            val x = b.v[i * 4]; val y = b.v[i * 4 + 1]; val ww = b.v[i * 4 + 2]; val hh = b.v[i * 4 + 3]
            val parts = r.marks[i].parts
            if (parts > 1) {
                val one = (ww - (parts - 1)) / parts
                for (k in 0 until parts) bars.light(x + k * (one + 1), y - hh, x + k * (one + 1) + one, y, n, a, gold)
            }
            else bars.light(x, y - hh, x + ww, y, n, a, gold)
        }
    }

    private fun consoles(o: Float, oh: Float, hv: Float) {
        val f = floor(hs.x).toInt()
        for (i in listOf(f - 1, f + 2, f, f + 1).sortedByDescending { abs(it - hs.x) }) {
            val s = g.systems.getOrNull(i) ?: continue
            val r = i - hs.x; val far = abs(r)
            if (far > 1.75f) continue
            val e = ease(min(far, 1f)); val inHand = i == g.sys
            // Where it stands and how large; the one in hand sinks back as its boxes come forward.
            val x = mix(half + 50 + (r * (if (far > 1) 470 else 600) + (if (far > 1) sign(r) * 130 else 0f)) * wide / 1280,
                half - 312 + extra / 2, if (inHand) o * .8f else 0f)
            val y = mix(352f, 440f, if (inHand) o else 0f) + e * 18
            val size = mix(1f, .62f, e) * (if (inHand) 1 - .25f * o else 1f)
            val op = clamp((1.75f - far) * 1.6f) * hv * (if (inHand) 1 - ease(clamp(op.x * 1.9f - .25f)) else oh)
            val on = turnOn[s.id] ?: continue
            if (stands(s)) { stack(s, x, y, size, r, on[0], op); continue }
            val photo = tex("c:" + s.id) ?: continue; val map = tex("n:" + s.id) ?: continue
            val c = if (s.id in mine) mineAs.getOrPut(s.id) {
                Case(s.id, photo.w.toFloat(), photo.h.toFloat(), .92f, emptyList(), emptyList())
            } else cases[s.id] ?: continue
            con.use()
            con.draw(c, photo, map, tex("p:" + s.id), x, y, min(700 / c.w, 500 / c.h) *
                Math.pow(min(c.s, 1f).toDouble(), .35).toFloat() * size,
                TL[0] + (-hs.v * .012f).coerceIn(-.09f, .09f) + r * .05f, TL[1], LT[0] + r *
                    .9f, LT[1], clamp(1 - far * 1.25f), on[0], ease(on[1]),
                op * min(fade("c:" + s.id), fade("n:" + s.id)))
        }
    }

    /** Up to three of a system's boxes, one in front, in the place of its photograph. Dark until it is in hand. */
    private fun stack(s: HomeSys, x: Float, y: Float, size: Float, r: Float, on: Float, op: Float) {
        box.use(); GL.glClear(GL.GL_DEPTH_BUFFER_BIT)
        val lit = ease(on); val q = pose
        for ((k, b) in s.boxes.withIndex().reversed()) {
            val m = solid(b) ?: continue; val ratio = m.m.ratio
            val tall = min(430f, 430 / ratio) * size; val side = if (k == 0) 0f else if (k == 1) -1f else 1f
            q.cx = 690 + side * (tall * ratio * .60f + 34 * size) + (if (k == 0) 0f else side * 26 * lit)
            q.cy = y + 8 - abs(side) * 6
            q.ox = x - 690
            q.z = -190f * abs(side); q.h = tall; q.rx = -5 - ly.x * 4; q.ry = 17 - side * 9 + lx.x * 5 + r * 8
            q.dim = mix(.80f, .16f * abs(side), lit); q.lit = 0f; q.lx = LT[0] + r * .5f + side * .12f; q.ly = LT[1]
            q.op = op * fade("f:" + b.g.key)
            if (q.op > .004f) box.draw(m, tex("f:" + b.g.key)!!.id, 0, q)
        }
    }

    private fun boxes(hv: Float, F: Float, G: Float, gone: Float) {
        val b = beams ?: return; val p = pos.x
        box.use(); GL.glClear(GL.GL_DEPTH_BUFFER_BIT)
        val near = (floor(p - 2.2f).toInt()..ceil(p + 2.2f).toInt()).filter {
            it in 0 until b.n && abs(it - p) < 2.2f
        }.sortedByDescending { abs(it - p) }
        for (i in near) {
            val x = b.reel.order[i]; val s = solid(x) ?: continue; val ratio = s.m.ratio
            val r = i - p; val A = abs(r); val mine = i == reelAt; val sg = sign(r)
            val a = min(A, 1f); val e1 = a * a * (3 - 2 * a); val hh = min(500f, 500 / ratio)
            val q = pose; q.lit = 0f; q.ox = extra / 2
            q.cx = 328 - 34 * e1
            q.cy = 456 + sg * (e1 * (hh * .5f + 168) + max(0f, A - 1) * 250)
            q.z = -330 * e1
            q.h = hh
            q.rx = -5 - sg * 22 * e1 - ly.x * 4
            q.ry = 17 + 16 * e1 + lx.x * 5
            q.dim = .80f * e1
            q.op = clamp(2.15f - A)
            q.lx = LT[0] + r * .25f
            q.ly = LT[1]
            val e = ease(clamp(op.x * 1.25f - .12f * min(A, 2f)))
            q.h *= mix(.62f, 1f, e)
            q.cy = mix(520f, q.cy, e)
            q.dim = mix(.95f, q.dim, e)
            q.op *= clamp(op.x * 2.4f - .8f) * hv * fade("f:" + x.g.key)
            q.dim = max(q.dim, .45f * pk.x)
            var bk = 0
            if (fl.x > 0f || g.turned) {
                val back = tex("b:" + x.g.key); bk = back?.id ?: 0
                q.ox = mix(q.ox, extra, F)
                q.cx = mix(q.cx, 640f, F)
                q.cy = mix(q.cy, 492 + r * 900, F)
                q.h = mix(q.h, backHeight(ratio), F)
                q.rx = mix(q.rx, -ly.x * 3, F)
                q.ry = mix(q.ry, 180 + lx.x * 4, fl.x)
                q.z = mix(q.z, 0f, F) + 150 * sin(PI.toFloat() * clamp(fl.x)) * clamp(1 - A)
                q.dim = mix(q.dim, 0f, F)
                q.lit = .16f * F
                if (!mine && fl.x < .98f && F < .98f) q.op *= 1 - clamp(fl.x * 2.4f)
            }
            if (G > 0) {
                if (mine) {
                    val k = ease(clamp(G * 1.7f))
                    q.ox = mix(q.ox, extra, k)
                    q.cx = mix(q.cx, 640f, k)
                    q.cy = mix(q.cy, 480f, k)
                    q.h = mix(q.h, min(700f, 1000 / ratio), k)
                    q.rx = mix(q.rx, 0f, k)
                    q.ry = mix(q.ry, if (g.turned) 360f else 0f, k)
                    q.dim = mix(q.dim, 0f, k)
                    q.lx = -1.1f + 2.6f * ease(clamp(G * 1.5f - .35f))
                    q.ly = 0f
                    q.op = hv * (1 - ease(clamp((G - .72f) / .2f)))
                } else q.op *= gone
            }
            if (q.op > .004f) box.draw(s, tex("f:" + x.g.key)!!.id, bk, q)
        }
    }

    // ---- words

    private class Look(val size: Int, val lines: List<Word>, val meta: List<List<Pair<Word, Int>>>) {
        val high = lines.size * size * .98f
        val low = meta.size * 33f
    }
    private val looks = HashMap<Int, Look>()

    /** The title of a game set as large as it goes in three lines, with what is worth knowing about it under it. */
    private fun look(r: Reel, i: Int): Look = looks.getOrPut(i) {
        if (looks.size > 24) looks.clear()
        val b = r.order[i]; val f = b.f
        val (z, l) = word.wrap(b.g.title, intArrayOf(72, 64, 57, 50, 44), column, 3, -.03f)
        val bits = ArrayList<Bit>()
        if (f.year > 0) bits += Bit("${f.year}", Bit.GOLD)
        val who = f.dev.ifEmpty { f.pub }
        if (who.isNotEmpty()) bits += Bit(who)
        if (!r.id.startsWith("sys:")) Catalog.system(b.g.system)?.let { bits += Bit(it.name) }
        val rows = ArrayList<List<Pair<Word, Int>>>(); rows += line(bits, 23f, column)
        when (r.mode) {
            Order.Players -> if (f.players > 0) rows += line(listOf(Bit(if (f.players == 1) "One player" else "Up to ${f.players} players")), 23f, column)
            Order.Genre -> if (f.genre.isNotEmpty()) rows += line(listOf(Bit(f.genre)), 23f, column)
            else -> if (b.note.isNotEmpty()) rows += line(listOf(Bit(b.note)), 23f, column)
            else if (b.last > 0) rows += line(listOf(Bit("Played ${Reels.ago(b.last)}" + Reels.played(b.seconds).let {
                if (it.isEmpty()) "" else ", $it in all"
            })), 23f, column)
        }
        Look(z, l.map { word.word(it, z.toFloat(), true, -.03f) }, rows)
    }

    private fun line(bits: List<Bit>, size: Float, wide: Float): List<Pair<Word, Int>> {
        var x = 0f; val out = ArrayList<Pair<Word, Int>>()
        for (b in bits) {
            val room = wide - x
            if (room < 60f) break
            val w = word.word(b.text, size, false, 0f, room)
            out += w to b.ink
            x += w.w + 22f
        }
        return out
    }

    private fun ink(k: Int) = when (k) { Bit.GOLD -> gold; Bit.CREAM -> cream; else -> quiet }
    private fun row(l: List<Pair<Word, Int>>, x: Float, y: Float, line: Float, a: Float, still: Boolean) {
        var q = x
        for ((w, k) in l) { word.draw(w, q, y, line, ink(k), a, still = still); q += w.w + 22f }
    }

    private fun shade(y0: Float, y1: Float, a: Float) =
        word.draw(Word(shadeTex, wide, y1 - y0, 0f, (wide * word.k).toInt(), ((y1 - y0) * word.k).toInt(), 0), 0f, y0, y1 -
        y0, BLACK, a)

    private fun words(o: Float, oh: Float, hv: Float, gone: Float) {
        word.use()
        if (o > .01f) { shade(0f, 118f, o * hv); shadeUp(o * hv) }
        // Home: the name of the thing, then what is worth knowing about it.
        fun put(i: Int, p: Float, name: String, meta: List<Bit>) {
            val r = i - p; val A = abs(r)
            if (A >= 1f) return
            val a = ease(clamp(1 - A * 2.1f)) * oh * hv
            if (a < .004f) return
            val (z, l) = named.getOrPut(name) { word.wrap(name, intArrayOf(92, 84, 76, 68), wide - 130, 1, -.03f) }
            word.draw(word.word(l[0], z.toFloat(), true, -.03f), 64 + r * 150, 612 + (92 - z) * .5f, z * .98f, cream, a,
                still = r == 0f)
            row(line(meta, 25f, wide - 130), 67 + r * 90, 708f, 32f, a, r == 0f)
        }
        val f = floor(hs.x).toInt()
        if (oh > .01f) for (i in f..f + 1) g.systems.getOrNull(i)?.let { put(i, hs.x, it.name, it.meta) }
        val ha = oh * hv
        if (ha > .004f && g.systems.isNotEmpty()) {
            val n = g.systems.size
            val cx = mix(homeX(g, f), homeX(g, min(n - 1, f + 1)), clamp(hs.x - f))
            fun mid(w: Word, x: Float, y: Float, c: FloatArray, a: Float) = word.draw(w, x - w.w / 2, y, 22f, c, a)
            mid(word.word("${g.systems[hs.x.roundToInt().coerceIn(0, n - 1)].from}", 20f, true, 0f), cx, Reels.FLOOR + 9,
                gold, ha)
            val a0 = g.systems.first().from - 1f; val z0 = g.systems.maxOf { it.from } + 2f
            for (y in 1980..2025 step 5) if (y > a0 && y < z0) {
                val x = 64 + (y - a0) / (z0 - a0) * (wide - 150) + 12
                mid(word.word("$y", 15f, false, 0f), x, Reels.FLOOR + 10, DIMMER, ha * clamp((abs(x - cx) - 46) / 16))
            }
        }
        val b = beams
        if (b != null && op.x > .01f && b.n > 0) reelWords(b, clamp(op.x * 2.6f - 1.4f) * hv * gone *
            (1 - clamp(fl.x * 2.8f)))
    }

    private val named = HashMap<String, Pair<Int, List<String>>>()

    private fun shadeUp(a: Float) {          // the same soft edge turned over, for the foot of the page on the boxes' side
        if (a < .004f) return
        bars.add(0f, 896f, half - 20, 960f, 0f, 0f, 0f, a)
        for (i in 0 until 22) bars.add(0f, 852f + i * 2, half - 20, 854f + i * 2, 0f, 0f, 0f, a * (i + 1) / 22f)
        bars.flush(); word.use()
    }

    /** The title in hand is set large with air round it; the ones before and after stay small and quiet, and never touch it. */
    private fun reelWords(b: Beams, show: Float) {
        if (show < .004f) return
        val r = b.reel; val p = pos.x; val f0 = floor(p).toInt().coerceIn(0, b.n - 1); val fr = (p - f0).coerceIn(0f, 1f)
        val t = show * (1 - clamp(pk.x * 1.6f))
        if (t > .004f) {
            fun hb(i: Int) = look(r, i).let { it.high + it.low * .5f }
            val f1 = min(b.n - 1, f0 + 1)
            val tall = mix(hb(f0), hb(f1), fr)
            val low = mix(look(r, f0).low, look(r, f1).low, fr)
            val mid = 384f
            val upY = mid - tall / 2 - 74; val dnY = mid + tall / 2 + low * .5f + 46
            for (i in (if (f0 == f1) listOf(f0) else listOf(f0, f1))) {
                val l = look(r, i)
                val q = i - p
                val A = clamp(abs(q))
                val z = mix(1f, .40f, A)
                val top = mid - (l.high + l.low * .5f) / 2
                val s = A * A * (3 - 2 * A)
                val x = mix(half - 2, half, A)
                val y = mix(top, if (q < 0) upY else dnY, mix(A, s, .4f))
                val a = clamp(1.12f - A * 1.75f) * t
                l.lines.forEachIndexed { k, w ->
                    word.draw(w, x, y + k * l.size * .98f * z, l.size * .98f, cream, a, z, still = q == 0f)
                }
                l.meta.forEachIndexed { k, m ->
                    row(m, half + 1, top + l.high + 14 + q * 90 + k * 33, 33f, clamp(1 - A * 3.6f) * t, q == 0f)
                }
            }
            for (i in f0 - 4..f0 + 5) {
                if (i !in 0 until b.n) continue
                val q = i - p; val A = abs(q); val y = if (q < 0) upY + (q + 1) * 50 else dnY + (q - 1) * 50
                if (A < .5f || y < 112 || y > 650) continue
                val a = t * clamp((A - .55f) * 2.6f) * clamp((3.9f - A) / 1.1f) * mix(.95f, .5f, clamp((A - 1) / 2)) *
                    clamp((y - 112) / 26) * clamp((650 - y) / 20)
                if (a > .004f) word.draw(word.word(r.order[i].g.title, 27f, false, -.015f, column + 2), half + 1, y, 34f,
                    NEAR, a)
            }
            val k = r.groups[r.group(reelAt.coerceIn(0, b.n - 1))]
            val by = word.word(r.mode.says, 23f, false, 0f)
            if (r.mode != Order.Given) row(line(listOf(Bit(k.say, Bit.GOLD),
                Bit(if (k.items.size > 1) "${reelAt - k.from + 1} of ${k.items.size}" else "1 game")), 23f, column - 14 -
                by.w), half, 676f, 30f, t, true)
            word.draw(by, right - by.w, 676f, 30f, quiet, t, still = true)
        }
        // The orders to choose from: the lights below take up each one as it is reached.
        val c = clamp(pk.x * 1.8f - .8f) * show; val list = g.picking ?: lastPick
        if (g.picking != null) lastPick = g.picking
        if (c > .004f && list != null) {
            val each = min(46f, 500f / list.size); val y0 = 384 - list.size * each / 2
            list.forEachIndexed { i, m ->
                val n = clamp(1 - abs(pick.x - i))
                word.draw(word.word(m.label, 30f, n > .5f, -.02f), half + 14 * n, y0 + i * each, each,
                    floatArrayOf(mix(.55f, gold[0], n), mix(.54f, gold[1], n), mix(.51f, gold[2], n)), c, still =
                    n == 1f || n == 0f)
            }
            val (_, l) = named.getOrPut("~" + r.mode.about) { word.wrap(r.mode.about, intArrayOf(23), column, 2, 0f) }
            l.forEachIndexed { i, s ->
                word.draw(word.word(s, 23f, false, 0f), half, 664f + i * 29 - (l.size - 1) * 8, 30f, quiet, c, still = true)
            }
        }
        val m = r.group(reelAt)
        for (s in b.said) word.draw(word.word(s.text, 15f, s.group == m, 0f, s.wide), s.x, Reels.FLOOR + 9, 20f,
            if (s.group == m) gold else if (s.full) LABEL else FAINT, show, still = true)
        // The group in hand is always named, even where there was no room to name every one.
        if (b.said.none { it.group == m }) r.groups[m].let { k ->
            if (k.short.isNotEmpty()) {
                val x = word.word(k.short, 15f, true, 0f, 300f)
                word.draw(x, k.x.coerceAtMost(right - x.w), Reels.FLOOR + 9, 20f, gold, show, still = true)
            }
        }
    }

    private var lastPick: List<Order>? = null

    private class Said(val text: String, val x: Float, val wide: Float, val group: Int, val full: Boolean)

    /** Names under the lights: every group's when they all fit side by side, else only the one in hand. */
    private fun labels(r: Reel): List<Said> {
        val g = r.groups.withIndex().filter { it.value.short.isNotEmpty() }
        if (g.isEmpty()) return emptyList()
        val mid = r.mode == Order.Year || r.mode == Order.Title
        val at = g.map { (i, k) ->
            val w = word.width(k.short, 15f, true, 0f)
            val x = if (mid) k.x - word.width(k.short, 15f, false, 0f) / 2 else k.x
            Triple(i, x, w)
        }
        val fits = at.zipWithNext().all { (a, b) ->
            a.second + a.third + 5 <= b.second
        } && at.last().let { it.second + it.third <= right + 6 }
        return if (!fits) emptyList() else at.map { (i, x, w) ->
            Said(r.groups[i].short, x, w + 4, i, r.groups[i].items.isNotEmpty())
        }
    }

    // ---- the sticks: the color of the system in hand, dimmer while things move, dark once the device is put down

    private var touched = 0L
    private var sent = 0L
    private val trail = ArrayDeque<FloatArray>()
    private var glowGoal: Goal? = null
    private val again = Runnable { guard { glow() } }

    private fun glow() {
        if (over || !Sticks.on) return
        val t = SystemClock.uptimeMillis()
        if (glowGoal !== goal) { glowGoal = goal; touched = t }
        hand.removeCallbacks(again)
        if (t - sent < 33) { hand.postDelayed(again, 34 - (t - sent)); return }
        sent = t
        if (goal.place == Stand.Away && aw.still) { Sticks.set(0, 0); return }
        trail.addLast(floatArrayOf(hs.x, op.x, pos.x)); if (trail.size > 6) trail.removeFirst()
        val l = one(0); val r = one(if (trail.size > 2) 2 else 0)
        Sticks.set(l, r)
        val rest = t - touched
        if (asked) return                                // the next picture sends the next light
        val wait = when {
            t - knocked < 260 -> 34
            rest < 2500 -> 2500 - rest
            rest < 5000 -> 110
            rest < 16_000 -> 16_000 - rest
            rest < 20_000 -> 160
            else -> return
        }
        hand.postDelayed(again, max(34, wait))
    }

    private var dip = 1f
    /** From one color to another through the dark, never through a mix of the two: red and blue make pink on the way. */
    private fun pass(a: Int, b: Int, k: Float): Int {
        if (a != b) dip *= ease(abs(2 * clamp(k) - 1))
        return if (k < .5f) a else b
    }

    /** One stick's color; [back] places ago, so the right one follows the left by a moment. */
    private fun one(back: Int): Int {
        val p = trail[(trail.size - 1 - back).coerceAtLeast(0)]
        dip = 1f
        fun of(id: String) = ConsoleColor.light(id) ?: ConsoleColor.GOLD_LIGHT
        val s = g.systems; val i = floor(p[0]).toInt().coerceIn(0, max(0, s.size - 1))
        var c = if (s.isEmpty()) ConsoleColor.GOLD_LIGHT else pass(of(s[i].id), of(s[min(s.size - 1, i + 1)].id), p[0] - i)
        val r = beams?.reel
        if (r != null && p[1] > 0f && r.order.isNotEmpty()) {
            val k = floor(p[2]).toInt().coerceIn(0, r.order.size - 1)
            fun at(j: Int) = of(r.order[min(j, r.order.size - 1)].g.system)
            val was = dip; dip = 1f
            val inList = pass(at(k), at(k + 1), p[2] - k); val there = dip
            dip = if (p[1] < .5f) was else there
            c = pass(c, inList, p[1])
        }
        val t = SystemClock.uptimeMillis(); val rest = (t - touched).toFloat()
        var lv = mix(.62f, .18f, clamp(abs(if (g.place == Stand.Reel) pos.v else hs.v) / 12))
        lv *= 1 - .72f * ease(clamp((rest - 2500) / 2500)) - .28f * ease(clamp((rest - 16_000) / 4000))
        if (fl.x > 0 && fl.x < 1) lv = mix(lv, .12f, sin(PI.toFloat() * clamp(fl.x)))
        if (go.x > 0) lv = mix(lv, 1f, ease(clamp(go.x * 2))) * (1 - ease(clamp((go.x - .72f) / .2f)))
        if (t - knocked < 260) lv *= .3f + .7f * (t - knocked) / 260
        lv *= (1 - clamp(aw.x)) * dip
        return Color.argb((clamp(lv) * 255).toInt(), Color.red(c), Color.green(c), Color.blue(c))
    }

    // Last, when everything above is in place: the thread may start on it at once.
    init { hand.post { guard { begin() } } }

    companion object {
        private const val BLACK_CARD = 0x0C0C0D
        private const val TRIAL = 240                    // pictures drawn before a device is judged
        private val BLACK = floatArrayOf(0f, 0f, 0f)
        private val NEAR = floatArrayOf(.545f, .545f, .545f)
        private val LABEL = floatArrayOf(.54f, .525f, .50f)
        private val FAINT = floatArrayOf(.227f, .216f, .20f)
        private val DIMMER = floatArrayOf(.333f, .322f, .298f)
        fun clamp(x: Float) = if (x < 0f) 0f else if (x > 1f) 1f else x
        fun ease(x: Float): Float { val t = clamp(x); return t * t * (3 - 2 * t) }
        fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
        /** How tall the back of a box of this shape stands. */
        fun backHeight(ratio: Float) = min(740f, 1080 / ratio) * .93f
    }
}
