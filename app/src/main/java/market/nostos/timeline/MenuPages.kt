// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 NOSTOS, LLC

package market.nostos.timeline

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.PixelFormat
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.viewinterop.AndroidView
import java.io.File
import java.util.Calendar
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/*
 * The pages of the menus: Home with its consoles, a system's or a shelf's boxes, and a box turned over. They hold what is
 * in hand and what each button does. The drawing is MenuScene's, on a surface under them. A device that can't draw it, and
 * a player who prefers lists, have the pages in Screens.kt instead.
 */
object Showcase {
    const val NEW = "Boxes and consoles"
    const val CLASSIC = "Classic list"

    /** The drawing could not be started, or gave up: the lists take over until the launcher starts again. */
    var broken by mutableStateOf(false)

    /** What is known of every game, by its key. Null until it has been read. */
    var facts by mutableStateOf<Map<String, BoxFacts>?>(null)

    // the tick: read again when a setting changes
    fun on(app: AppState): Boolean { app.settingsTick; return !broken && app.prefs.str("ui.menus", NEW) != CLASSIC }

    /** Whether [s] is a page the scene draws. */
    fun draws(s: Screen): Boolean = s == Screen.Timeline || s is Screen.Games || s is Screen.Detail

    internal var scene: MenuScene? = null
    internal var goal = Goal()
        private set
    /** The most lines the scene is drawn at: fewer once this device has shown it can't keep up with more. */
    internal var most = 1440
    private val main = Handler(Looper.getMainLooper())
    private var launching = false

    internal fun show(g: Goal) {
        if (g.place == Stand.Away) { launching = false; main.removeCallbacks(landed) }
        goal = if (launching) g.copy(going = true) else g
        scene?.show(goal)
    }

    /** The sticks follow the menus while the scene is up, if that is what was chosen. */
    fun lights(app: AppState) {
        if (scene != null && app.device.canLight && app.prefs.str("dev.lights", "Leave alone") == Sticks.FOLLOW)
            Sticks.start(app.ctx, app.prefs.int("dev.lightLevel", 60))
    }

    private val landed = Runnable {
        if (launching) { launching = false; goal = goal.copy(going = false); scene?.show(goal) }
    }

    /**
     * A game is on its way: the box in hand comes forward and goes dark. Put back if nothing covered the launcher after
     * all.
     */
    fun starting(g: Game) {
        val r = goal.reel ?: return
        if (goal.place != Stand.Reel || r.order.getOrNull(goal.at)?.g?.key != g.key) return
        launching = true
        goal = goal.copy(going = true)
        scene?.show(goal)
        main.removeCallbacks(landed)
        main.postDelayed(landed, 4000)
    }

    /** The launcher was covered: the next picture starts from rest. */
    internal fun covered() { launching = false; main.removeCallbacks(landed); goal = goal.copy(going = false) }

    /** What each list is showing, for as long as the launcher runs. */
    internal val lists = HashMap<String, Kept>()
    internal fun hold(id: String): Kept = lists.getOrPut(id) { Kept() }

    suspend fun read(app: AppState) {
        val library = app.library
        if (library.isEmpty()) return
        val store = app.meta
        facts = withContext(Dispatchers.IO) {
            val out = HashMap<String, BoxFacts>()
            for ((id, games) in library) {
                val known = store.system(id)
                for (g in games) out[g.key] = BoxFacts.of(known[g.file])
            }
            out
        }
    }

    internal fun boxed(app: AppState, games: List<Game>, notes: Map<String, String> = emptyMap()): List<Boxed>? {
        val f = facts ?: return null
        val none = BoxFacts()
        return games.map { g ->
            val p = app.plays[g.key]
            Boxed(g, f[g.key] ?: none, p?.last ?: 0L, p?.seconds ?: 0L, g.key in app.favorites, notes[g.key].orEmpty())
        }
    }

    /** The order kept for this kind of list, or the nearest one that says something about these games. */
    internal fun order(app: AppState, items: List<Boxed>, given: Boolean): Order {
        val want = Order.entries.firstOrNull {
            it.name == app.prefs.str(if (given) "ui.orderShelf" else "ui.order")
        } ?: if (given) Order.Given else Order.Year
        val can = Reels.offered(items, given)
        return if (want in can) want else if (given) Order.Given else if (Order.Year in can) Order.Year else Order.Title
    }

    /** A new order for every system's games: the ones changed from inside a list are forgotten. */
    fun sort(app: AppState, o: Order) {
        app.prefs.put("ui.order", o.name)
        lists.forEach { (id, h) -> if (id.startsWith("sys:")) h.mode = null }
    }

    /** Until when each system was made, for the line under its name. One that is not here shows the year it came out. */
    private val until = mapOf(
        "atari2600" to 1992, "arcade" to 2002, "nes" to 1995, "mastersystem" to 1992, "tg16" to 1994, "genesis" to 1997, "gb" to 2003, "tg-cd" to 1994,
        "snes" to 1999, "gamegear" to 1997, "segacd" to 1996, "psx" to 2006, "saturn" to 1998, "n64" to 2002, "gbc" to 2003, "dreamcast" to 2001,
        "ps2" to 2013, "gba" to 2010, "gc" to 2007, "xbox" to 2006, "nds" to 2013, "psp" to 2014, "wii" to 2013, "n3ds" to 2020, "psvita" to 2019, "wiiu" to 2017,
        "vectrex" to 1984, "sg-1000" to 1985, "atari7800" to 1992, "atarilynx" to 1995, "sega32x" to 1996, "virtualboy" to 1996, "ngp" to 2001,
        "wonderswan" to 2003, "pokemini" to 2002,
    )

    /** The handhelds whose photograph has a screen to put a game's picture on. */
    private val screens = setOf("gb", "gbc", "gba", "gamegear", "nds")

    internal fun system(app: AppState, s: SystemDef): HomeSys {
        val games = app.library[s.id].orEmpty()
        val played = games.filter { (app.plays[it.key]?.last ?: 0L) > 0 }.sortedByDescending { app.plays[it.key]!!.last }
        val last = played.firstOrNull()
        val meta = listOfNotNull(
            Bit(until[s.id]?.let { "${s.year} to $it" } ?: "${s.year}",
                Bit.GOLD), Bit(if (games.size == 1) "1 game" else "${games.size} games"),
            last?.let { Bit("Last played: ${it.title}, ${Reels.ago(app.plays[it.key]!!.last)}") })
        val glass = if (s.id in screens) (listOfNotNull(last) + games).take(12) else emptyList()
        // The three that stand for a system with no photograph: what was played last, then whatever comes first.
        val stand = boxed(app, (played.take(3) + app.spotlight(s.id)).distinctBy { it.key }.take(3)).orEmpty()
        return HomeSys(s.id, s.name, s.year, games.size, meta,
            if (glass.isEmpty()) null else ({
                glass.firstNotNullOfOrNull { g -> glass(app.meta, g, s.id == "gb") }
            }), stand)
    }

    /**
     * The picture on a handheld's glass. The first Game Boy shows nothing of a dark one, so there the brighter of the two
     * is taken.
     */
    private fun glass(store: MetaStore, g: Game, bright: Boolean): Bitmap? {
        fun read(f: File?) = f?.let { BitmapFactory.decodeFile(it.path) }
        val a = read(store.screenshot(g)) ?: return null
        if (!bright || light(a) > .45f) return a
        val b = read(store.titleShot(g)) ?: return a
        return if (light(b) > light(a)) b else a
    }

    private fun light(b: Bitmap): Float {
        var s = 0f
        for (i in 0..11) for (j in 0..11) {
            val c = b.getPixel(b.width * i / 12, b.height * j / 12)
            s += (c shr 16 and 255) * .3f + (c shr 8 and 255) * .6f + (c and 255) * .1f
        }
        return s / 144 / 255
    }
}

/** One list as it was left: its order, the game in hand, and whether the box is turned over. */
internal class Kept {
    var mode by mutableStateOf<Order?>(null)
    var key by mutableStateOf("")
    var at by mutableIntStateOf(0)
    var turned by mutableStateOf(false)
}

// ---------------------------------------------------------------------------------------------- the surface

/** The scene, under every page. Its surface, its pictures and its thread go the moment the launcher is covered. */
@Composable
fun MenuLayer(modifier: Modifier) {
    val app = LocalApp.current
    val drawn = Showcase.draws(app.current) && app.hasAccess && app.library.isNotEmpty()
    // Any other page on top: the scene goes dark and stops drawing.
    LaunchedEffect(drawn) {
        if (!drawn) Showcase.show(Showcase.goal.copy(place = Stand.Away, going = false, picking = null))
    }
    LaunchedEffect(app.library, app.metaTick) { Showcase.read(app) }
    LaunchedEffect(app.meta, app.metaTick) { Showcase.scene?.again() }
    // the maker's service answers a moment after a cold start
    LaunchedEffect(app.device.canLight) { Showcase.lights(app) }
    AndroidView(modifier = modifier, factory = { c ->
        SurfaceView(c).apply {
            isFocusable = false
            isClickable = false
            holder.setFormat(PixelFormat.RGBX_8888)
            holder.addCallback(object : SurfaceHolder.Callback {
                private var shape = 0 to 0
                private val lean = Lean(c)

                override fun surfaceCreated(h: SurfaceHolder) {}

                override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, lines: Int) {
                    // No finer than [Showcase.most]: past 1440 lines nothing more can be seen, on a television or a phone.
                    if (lines > Showcase.most * 1.04f) {
                        h.setFixedSize((w * (Showcase.most.toFloat() / lines)).toInt(), Showcase.most)
                        return
                    }
                    if (Showcase.scene != null && shape == w to lines) return
                    Showcase.scene?.stop()
                    shape = w to lines
                    runCatching { h.surface.setFrameRate(app.refreshRate, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT) }
                    // Each asks the store as it is at that moment: the first one is empty until the card has been read.
                    val games = Shelved(
                        front = { b -> app.meta.front(b.g) },
                        shots = { b -> listOfNotNull(app.meta.screenshot(b.g), app.meta.titleShot(b.g)).distinct() },
                        about = { b -> app.meta.meta(b.g)?.desc.orEmpty() })
                    var mine: MenuScene? = null
                    fun mine(then: () -> Unit) { post { if (Showcase.scene === mine) then() } }
                    val s = MenuScene(c.applicationContext, h.surface, w, lines, {
                        display?.refreshRate ?: app.refreshRate
                    }, games, { MenuPictures.all(c.applicationContext, app.meta.dir) },
                        slow = {
                            mine {
                                if (lines > 600) {
                                    Showcase.most = if (lines > 960) 720 else 540
                                    Log.i("Menus", "drawn at ${Showcase.most} lines from here on")
                                    h.setFixedSize(w * Showcase.most / lines, Showcase.most)
                                }
                            }
                        },
                        broke = { mine { Showcase.scene = null; Sticks.end(); lean.off(); Showcase.broken = true } })
                    mine = s
                    Showcase.scene = s
                    Showcase.lights(app)
                    s.show(Showcase.goal)
                    lean.on(s, display?.rotation ?: Surface.ROTATION_0)
                }

                override fun surfaceDestroyed(h: SurfaceHolder) {
                    lean.off()
                    Showcase.scene?.stop()
                    Showcase.scene = null
                    Showcase.covered()
                    Sticks.end()
                }
            })
        }
    })
    // A screen longer than two to one has black at both ends of the stage: what stands there fades out rather than being cut.
    if (LocalStage.current.width > 1919f) Box(modifier.drawBehind {
        val e = size.width * .03f
        drawRect(Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), 0f, e), size = Size(e, size.height))
        drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), size.width - e, size.width),
            Offset(size.width - e, 0f), Size(e, size.height))
    })
}

/**
 * How the device is being held, for the light on the boxes. Read a few times a second, and only while the menus are up and
 * in use.
 */
internal class Lean(ctx: Context) : SensorEventListener {
    private val m = ctx.getSystemService(SensorManager::class.java)
    private val s: Sensor? = m?.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: m?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val hand = Handler(Looper.getMainLooper())
    private var scene: MenuScene? = null
    private var turned = Surface.ROTATION_0
    private var listening = false
    private var bx = 0f
    private var by = 0f
    private var first = true
    private var x = 0f
    private var y = 0f
    private val look = object : Runnable {
        override fun run() {
            if (scene == null) return
            val want = Showcase.goal.place != Stand.Away && SystemClock.uptimeMillis() - used < 20_000
            if (want != listening) {
                listening = want
                first = true
                if (want) m?.registerListener(this@Lean, s, 40_000) else m?.unregisterListener(this@Lean)
            }
            hand.postDelayed(this, 1000)
        }
    }

    fun on(to: MenuScene, rotation: Int) {
        if (s == null) return
        scene = to
        turned = rotation
        hand.removeCallbacks(look)
        hand.postDelayed(look, 400)
    }

    fun off() {
        scene = null
        hand.removeCallbacks(look)
        if (listening) { listening = false; m?.unregisterListener(this) }
    }

    override fun onSensorChanged(e: SensorEvent) {
        val to = scene ?: return
        val (gx, gy) = across(e.values[0] / 9.81f, e.values[1] / 9.81f, turned)
        if (first) { bx = gx; by = gy; x = 0f; y = 0f; first = false }
        // However it is held becomes level again within a few seconds: it is a change of angle that moves the light.
        bx += (gx - bx) * .012f
        by += (gy - by) * .012f
        x += ((gx - bx) - x) * .35f
        y += ((gy - by) - y) * .35f
        val nx = (x * 2.6f).coerceIn(-1f, 1f)
        val ny = (y * 2.6f).coerceIn(-1f, 1f)
        if (abs(nx - to.leanX) > .02f || abs(ny - to.leanY) > .02f) { to.leanX = nx; to.leanY = ny; to.wake() }
    }

    override fun onAccuracyChanged(s: Sensor?, a: Int) {}

    companion object {
        @Volatile var used = 0L

        /** The sensor's axes belong to the device as it was built; the light needs the screen's, whichever way up it is now. */
        fun across(x: Float, y: Float, rotation: Int): Pair<Float, Float> = when (rotation) {
            Surface.ROTATION_90 -> -y to x
            Surface.ROTATION_180 -> -x to -y
            Surface.ROTATION_270 -> y to -x
            else -> x to y
        }
    }
}

// ---------------------------------------------------------------------------------------------- touch

/** A finger on the stage: a tap where it lands, in design pixels, and a swipe one step at a time. */
@Composable
private fun Modifier.hand(tap: (Float, Float) -> Unit, swipe: (dx: Int, dy: Int) -> Unit): Modifier {
    val wide = LocalStage.current.width
    val onTap by rememberUpdatedState(tap)
    val onSwipe by rememberUpdatedState(swipe)
    return this.pointerInput(wide) { detectTapGestures { o -> onTap(o.x / size.width * wide, o.y / size.height * 960f) } }
        .pointerInput(wide) {
            var x = 0f
            var y = 0f
            detectDragGestures(onDragStart = { x = 0f; y = 0f }) { c, d ->
                c.consume()
                x += d.x / size.width * wide
                y += d.y / size.height * 960f
                while (abs(x) > 150f && abs(x) > abs(y)) {
                    onSwipe(if (x < 0) 1 else -1, 0)
                    x -= if (x < 0) -150f else 150f
                    y = 0f
                }
                while (abs(y) > 90f && abs(y) >= abs(x)) {
                    onSwipe(0, if (y < 0) 1 else -1)
                    y -= if (y < 0) -90f else 90f
                    x = 0f
                }
            }
        }
}

// ---------------------------------------------------------------------------------------------- Home

@Composable
fun MenuHome() {
    val app = LocalApp.current
    val systems = app.systems()
    if (systems.isEmpty()) { EmptyLibrary(); return }
    val wide = LocalStage.current.width
    val cursor = rememberCursor("timeline", systems.size, initial = systems.indexOfFirst {
        it.id == app.prefs.str("lastSystem")
    }.coerceAtLeast(0))
    val last = app.recent.firstOrNull { it !in app.hidden || app.isOpen(it) }?.let(app::find)
    fun open() = app.push(Screen.Games(system = systems[cursor.index].id))
    fun surprise() {
        val s = systems[cursor.index]
        Surprise.pick(app.library[s.id].orEmpty(), app.lastSurprise)?.let { g ->
            app.lastSurprise = g.key
            app.page(g.key, emptyList(), listOf("Timeline", s.name))
        }
    }
    fun resume() {
        if (last != null) app.page(last.key, app.recent.filter {
            it !in app.hidden || app.isOpen(it)
        }, listOf("Timeline", "Continue")) else Feel.edge()
    }
    val onThisDay = remember(app.history, app.day) {
        val cal = Calendar.getInstance()
        History.today(app.history, cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH))
            ?.takeIf { app.library[it.first.system]?.any { g -> g.key == it.first.key } == true }
    }
    fun step(d: Int) {
        val was = cursor.index
        cursor.move(d)
        if (cursor.index == was) Showcase.scene?.knock()
    }
    OnKey { k ->
        Lean.used = SystemClock.uptimeMillis()
        when (k) {
            Key.Left -> step(-1)
            Key.Right -> step(1)
            Key.Up, Key.Down -> Feel.edge()
            Key.A -> open()
            Key.X -> surprise()
            Key.Y -> app.push(Screen.Search)
            Key.Select -> onThisDay?.let {
                app.page(it.first.key, app.history.map { h -> h.first.key }, listOf("Timeline", "On this day"))
            } ?: return@OnKey false
            Key.L1 -> resume()
            Key.R1 -> app.push(Screen.ShelfList)
            Key.Start -> app.push(Screen.Menu("settings"))
            else -> return@OnKey false
        }
        true
    }
    val row = remember(systems, app.library, app.plays, app.metaTick, app.day, Showcase.facts) {
        systems.map { Showcase.system(app, it) }
    }
    // Resting on a console: its first boxes are made ready, so opening it finds them there.
    val warm by produceState(emptyList<Boxed>(), cursor.index, Showcase.facts) {
        value = emptyList()
        delay(350)
        val s = systems[cursor.index.coerceIn(0, systems.size - 1)]
        val items = Showcase.boxed(app, app.library[s.id].orEmpty()) ?: return@produceState
        val h = Showcase.hold("sys:" + s.id)
        val mode = h.mode ?: Showcase.order(app, items, false)
        val r = withContext(Dispatchers.Default) { Reels.arrange("sys:" + s.id, s.name, items, mode) }
        val key = h.key.ifEmpty { items.filter { it.last > 0 }.maxByOrNull { it.last }?.g?.key.orEmpty() }
        val at = r.order.indexOfFirst { it.g.key == key }.coerceAtLeast(0)
        value = r.order.withIndex().filter { abs(it.index - at) <= 3 }.sortedBy { abs(it.index - at) }.map { it.value }
    }
    val on = app.current == Screen.Timeline
    val g = Goal(Stand.Home, row, cursor.index, warm = warm, gold = Ink.Accent.toArgb())
    SideEffect { if (on) Showcase.show(g) }
    Box(Modifier.fillMaxSize().hand(
        tap = { x, y ->
            if (y in 120f..700f) { if (x < wide * .23f) step(-1) else if (x > wide * .83f) step(1) else open() }
        },
        swipe = { dx, _ -> if (dx != 0) step(dx) })) {
        Frame(header = { Crumbs("Timeline") }, hints = emptyList(), hintsSlot = {
            Hint("A", "Open")
            Hint("X", "Surprise me")
            if (last != null) Hint("L1", if (app.isOpen(last.key)) "Still open" else "Continue")
            Hint("Y", "Search")
            Hint("R1", "Shelves")
            if (onThisDay != null) Hint("SELECT", if (last == null) "On this day" else "Today")    // beside Continue there is only room for a word
            Hint("START", "Settings")
        }) {}
    }
}

// ---------------------------------------------------------------------------------------------- a reel of boxes

/** A system, a shelf, or any list of games a page was opened from. */
@Composable
fun MenuReel(screen: Screen) {
    val app = LocalApp.current
    val wide = LocalStage.current.width
    val detail = (screen as? Screen.Detail)?.key?.let(app::find)
    if (screen is Screen.Detail && detail == null) { LaunchedEffect(Unit) { app.pop() }; return }
    val system: String?
    val shelf: AppState.Shelf?
    val id: String
    val name: String
    val from: String
    val games: List<Game>
    val browse = remember(screen) { app.browse }
    val browseFrom = remember(screen) { app.browseFrom }
    if (detail != null && browse.size > 1 && detail.key in browse) {
        system = null
        shelf = null
        id = "list:" + browseFrom.joinToString("/") + browse.size
        name = browseFrom.lastOrNull() ?: "Games"
        from = browseFrom.dropLast(1).lastOrNull() ?: "Timeline"
        games = remember(browse, app.library) { browse.mapNotNull(app::find).distinctBy { it.key } }
    } else if (screen is Screen.Games && screen.shelf != null) {
        system = null
        shelf = app.shelf(screen.shelf)
        id = "shelf:" + screen.shelf
        name = shelf?.name ?: ""
        from = "Shelves"
        games = shelf?.games.orEmpty()
    } else {
        system = detail?.system ?: (screen as Screen.Games).system!!
        shelf = null
        id = "sys:$system"
        name = Catalog.system(system)?.name ?: ""
        from = "Timeline"
        games = app.library[system].orEmpty().let { l ->
            if (detail != null && l.none { it.key == detail.key }) l + detail else l
        }
    }
    if (games.isEmpty()) {
        OnKey { false }
        SideEffect { if (app.current == screen) Showcase.show(Goal(Stand.Away)) }
        Frame(header = { Crumbs(from, name) }, hints = listOf("B" to "Back")) {
            Label(if (shelf?.user == true) "Empty. Add games from any game's options (START)." else "Nothing here yet")
        }
        return
    }
    val given = system == null
    val items = remember(games, Showcase.facts, app.plays, app.favorites) {
        Showcase.boxed(app, games, shelf?.notes ?: emptyMap())
    }
    val hold = remember(id, screen) { Showcase.hold(id) }
    // The game this page was opened for is in hand once: coming back from another page finds what was left.
    if (detail != null) rememberSaveable(screen.toString()) { hold.key = detail.key; hold.turned = false; true }
    if (items == null) { OnKey { false }; Frame(header = { Crumbs(from, name) }, hints = emptyList()) {}; return }
    val mode = hold.mode?.takeIf { it != Order.Given || given } ?: Showcase.order(app, items, given)
    val reel = remember(items, mode, id, wide) {
        Reels.arrange(id, name, items, mode, left = wide / 2, wide = wide / 2 - 64)
    }
    if (hold.key.isEmpty()) hold.key = (if (given) null else items.filter { it.last > 0 }.maxByOrNull { it.last })?.g?.key ?: reel.order[0].g.key
    val at = remember(reel, hold.key) {
        reel.order.indexOfFirst { it.g.key == hold.key }.let {
            if (it >= 0) it else hold.at.coerceIn(0, reel.order.size - 1)
        }
    }
    SideEffect { hold.at = at }
    val b = reel.order[at]
    var picking by remember { mutableStateOf<List<Order>?>(null) }
    var before by remember { mutableStateOf(mode) }

    fun go(i: Int) {
        val n = i.coerceIn(0, reel.order.size - 1)
        if (n == at) { Feel.edge(); Showcase.scene?.knock(); return }
        Feel.moved(n - at)
        hold.key = reel.order[n].g.key
    }
    fun keep() { picking = null; if (given) app.prefs.put("ui.orderShelf", mode.name) else Showcase.sort(app, mode) }
    fun turn() { hold.turned = !hold.turned; Feel.moved(if (hold.turned) 1 else -1) }
    OnKey { k ->
        Lean.used = SystemClock.uptimeMillis()
        val p = picking
        if (p != null) {
            when (k) {
                Key.Up, Key.Down -> {
                    val d = if (k == Key.Down) 1 else -1
                    val i = p.indexOf(mode) + d
                    if (i in p.indices) { hold.mode = p[i]; Feel.moved(d) } else Feel.edge()
                }
                Key.A, Key.Select, Key.Start -> keep()
                Key.B -> { hold.mode = before; picking = null }
                else -> Unit
            }
            return@OnKey true
        }
        when (k) {
            Key.Up -> go(at - 1)
            Key.Down -> go(at + 1)
            Key.L1 -> go(if (reel.groups.size > 1) reel.jump(at, -1) else at - 9)
            Key.R1 -> go(if (reel.groups.size > 1) reel.jump(at, 1) else at + 9)
            Key.A -> app.play(b.g)
            Key.X -> turn()
            Key.Y -> app.push(Screen.Search)
            Key.Start -> app.push(Screen.Menu("game:" + b.g.key))
            Key.Select -> {
                hold.turned = false
                val l = Reels.offered(items, given)
                if (l.size > 1) { before = mode; picking = l } else Feel.edge()
            }
            Key.B -> if (hold.turned) turn() else return@OnKey false
            else -> return@OnKey false
        }
        true
    }
    val on = app.current == screen
    val systems = remember(app.library, app.plays, app.metaTick, app.day, Showcase.facts) {
        app.systems().map { Showcase.system(app, it) }
    }
    val sys = systems.indexOfFirst { it.id == b.g.system }.coerceAtLeast(0)
    val g = Goal(Stand.Reel, systems, sys, reel, at, hold.turned, picking, gold = Ink.Accent.toArgb())
    SideEffect { if (on) Showcase.show(g) }
    // Home is at the console of the game last in hand.
    LaunchedEffect(Unit) {
        snapshotFlow { hold.key }.collect { k ->
            if (system != null) app.focus["timeline"] =
                app.systems().indexOfFirst { it.id == k.substringBefore('/') }.coerceAtLeast(0)
        }
    }
    Box(Modifier.fillMaxSize().hand(
        tap = { x, y ->
            Lean.used = SystemClock.uptimeMillis()
            if (picking != null) keep()
            else if (hold.turned) { if (y in 118f..850f) turn() }
            else if (x < wide / 2 - 40) {
                if (y in 220f..700f) turn() else if (y in 118f..850f) go(at + if (y < 220) -1 else 1)
            }
            else if (y in 118f..330f) go(at - 1)
            else if (y in 460f..660f) go(at + 1)
        },
        swipe = { dx, dy -> if (dy != 0) go(at + dy) else if (dx != 0) turn() })) {
        Frame(
            header = { if (hold.turned) Crumbs(from, name, b.g.title) else Crumbs(from, name) },
            headerRight = { Label("${at + 1} of ${reel.order.size}") },
            hints = emptyList(),
            hintsSlot = {
                if (picking != null) { Hint("▲ ▼", "Order"); Hint("A", "Keep"); Hint("B", "As it was") } else {
                    Hint("A", if (app.isOpen(b.g.key)) "Go back" else if (b.last > 0) "Continue" else "Play")
                    if (hold.turned) { Hint("X", "Front"); Hint("▲ ▼", "Next box") } else {
                        Hint("X", "Turn it over")
                        Hint("SELECT", "Sort")
                    }
                    Hint("Y", "Search")
                    if (!hold.turned && reel.groups.size > 1) Hint("L1 R1", skip(mode))
                    Hint("START", "Options")
                }
            },
        ) {}
    }
}

/** What L1 and R1 step through in each order. */
private fun skip(m: Order) = when (m) {
    Order.Year -> "Year"
    Order.Title -> "Letter"
    Order.Genre -> "Genre"
    Order.Studio -> "Studio"
    else -> "Group"
}
