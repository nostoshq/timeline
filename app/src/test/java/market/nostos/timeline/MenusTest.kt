// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 NOSTOS, LLC

package market.nostos.timeline

import android.view.Surface
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The menus' own logic: orders, lights, search, a player's own console picture, and what a device is asked to draw. */
class MenusTest {
    private val now = 1_798_500_000_000L
    private val day = 86_400_000L

    private fun game(file: String, title: String, system: String = "snes") =
        Game(system, file, "/x/$file", title, title, emptyList(), "", false, false)

    private fun box(i: Int, year: Int = 1990 + i % 7) = Boxed(
        game("g$i.sfc", "${'A' + i * 7 % 26} game $i"),
        BoxFacts(year, listOf("Platformer", "RPG", "Racing", "")[i % 4], "Studio ${i % 5}", "", i % 6),
        if (i % 5 == 0) now - i * day / 2 else 0, if (i % 5 == 0) i * 700L else 0, i % 11 == 0)

    private fun many(n: Int) = (0 until n).map { box(it) }

    // ---- orders

    @Test fun everyOrderKeepsEveryGameOnce() {
        for (n in listOf(1, 2, 7, 43, 180, 900)) for (m in Order.entries) {
            val l = many(n)
            val r = Reels.arrange("x", "X", l, m, now)
            assertEquals("$m $n", l.map { it.g.key }.sorted(), r.order.map { it.g.key }.sorted())
            assertEquals("$m $n", n, r.marks.size)
            r.groups.forEach { g -> g.items.forEachIndexed { i, b -> assertEquals(b.g.key, r.order[g.from + i].g.key) } }
        }
    }

    @Test fun everyLightStandsUnderTheTitlesOnAnyScreen() {
        for (stage in listOf(1280f, 1707f, 1920f)) for (n in listOf(1, 2, 7, 43, 180)) for (m in Order.entries) {
            val left = stage / 2
            val wide = stage / 2 - 64
            for (k in Reels.arrange("x", "X", many(n), m, now, left, wide).marks) {
                assertTrue("$m $n $stage left ${k.x}", k.x >= left - 6f)
                assertTrue("$m $n $stage right ${k.x + k.w}", k.x + k.w <= left + wide + 6f)
                assertTrue("$m $n $stage top ${k.y - k.h}", k.y - k.h >= 706f && k.y <= Reels.FLOOR)
            }
        }
    }

    @Test fun shouldersStepThroughGroups() {
        val r = Reels.arrange("x", "X", (0 until 12).map { box(it, if (it < 5) 1990 else 1994) }, Order.Year, now)
        assertEquals(listOf(5, 5, 5, 0, 11, 0), listOf(r.jump(0, 1), r.jump(3, 1), r.jump(8, -1), r.jump(5, -1), r.jump(8, 1), r.jump(0, -1)))
    }

    @Test fun onlyOrdersThatSaySomethingAreOffered() {
        val bare = (0 until 5).map { Boxed(game("g$it.sfc", "G$it"), BoxFacts(year = 1990 + it), 0, 0, false) }
        assertEquals(listOf(Order.Year, Order.Title), Reels.offered(bare, false))
        assertTrue(Order.Given in Reels.offered(bare, true))
        // Before anything has been scraped there are only titles to go by.
        assertEquals(listOf(Order.Title), Reels.offered(bare.map { Boxed(it.g, BoxFacts(), 0, 0, false) }, false))
    }

    @Test fun aGameWithNoDetailsClaimsNone() {
        val f = BoxFacts.of(null)
        assertEquals(listOf(0, "", "", 0), listOf(f.year, f.genre, f.dev, f.players))
        val g = BoxFacts.of(Meta(date = "19941018T000000", genre = "Platform / Shooter Scrolling, Action", players = "1-4", developer = " Brightwave "))
        assertEquals(listOf(1994, "Platform", "Brightwave", 4), listOf(g.year, g.genre, g.dev, g.players))
    }

    @Test fun timesAreSaidPlainly() {
        assertEquals(listOf("", "30 minutes", "1 hour", "1½ hours"), listOf(0f, .5f, 1.1f, 1.5f).map(Reels::hours))
        assertEquals(listOf("today", "yesterday", "3 days ago"), listOf(0, 1, 3).map { Reels.ago(now - it * day, now) })
        for (d in 0..900) assertFalse(Reels.ago(now - d * day, now).let { it.startsWith("1 ") || it.startsWith("0 ") })
    }

    // ---- search

    @Test fun everyWordTypedHasToBeginAWordOfTheName() {
        assertTrue(Everywhere.fits("Wayfarer's Compass", listOf("wayfarers", "com")))
        assertTrue(Everywhere.fits("Pokémon Mini", listOf("pokemon")))
        assertFalse(Everywhere.fits("Wayfarer's Compass", listOf("farer")))
        val g = (0 until 6).map { game("$it.sfc", "G$it") }
        val studio = { x: Game -> listOf(if (x.file < "4") "Lantern Soft" else "Lantern Works") }
        assertEquals(listOf("Lantern Soft" to 4, "Lantern Works" to 2), Everywhere.heaps(g, studio, listOf("lan"), 5).map { it.first to it.second.size })
    }

    // ---- a player's own picture of a console

    @Test fun aCutOutPictureGetsAnOutline() {
        val w = 60
        val px = IntArray(w * w) { i -> if (i % w in 15..44 && i / w in 15..44) 0xFFB0B0B0.toInt() else 0 }
        val m = MenuPictures.Shape.of(px, w, w).map()
        fun far(x: Int, y: Int) = m[y * w + x] shr 8 and 255
        assertTrue(far(30, 30) > 170 && far(2, 2) < 85)
        assertTrue(far(15, 30) in 118..142)                     // the edge itself is halfway
        assertEquals(w * w, m.size)
    }

    // ---- light

    @Test fun theSticksGetTheColorAtTheirLevel() {
        val full = 0xFF shl 24 or 0xFF8000
        assertEquals("1-255:128:0 1-0:0:0", Sticks.line(full, 0, 100))
        assertEquals("1-25:12:0 1-25:12:0", Sticks.line(full, full, 10))
    }

    /** On a light a red has no blue in it, and a purple is mostly blue: anything nearer the middle is seen as pink. */
    @Test fun noSystemLightsTheSticksPink() {
        for (s in Catalog.systems) {
            assertTrue("${s.id} has no color", ConsoleColor.of(s.id) != null)
            val c = ConsoleColor.light(s.id) ?: error("${s.id} has no light")
            val (r, g, b) = listOf(c shr 16 and 255, c shr 8 and 255, c and 255)
            assertTrue("${s.id} at full: $r $g $b", maxOf(r, g, b) >= 250)
            if (r == 255 || (g == 255 && b < 100)) assertEquals("${s.id}: blue in a red or a green", 0, b)
            if (b == 255) assertTrue("${s.id}: too much red in a blue", r <= 100)
        }
    }

    @Test fun theLightOnTheBoxesFollowsTheScreenNotTheDevice() {
        // Held level in each of the four ways round, down is always down the screen.
        val held = listOf(Triple(0f, 1f, Surface.ROTATION_0), Triple(1f, 0f, Surface.ROTATION_90), Triple(0f, -1f, Surface.ROTATION_180), Triple(-1f, 0f, Surface.ROTATION_270))
        for ((x, y, way) in held) Lean.across(x, y, way).let { assertEquals("$way", 0f to 1f, it.first + 0f to it.second) }
    }

    // ---- folders

    @Test fun foldersWithoutASystemAreNamedAndOthersAreNot() {
        val root = Files.createTempDirectory("roms").toFile()
        for (f in listOf("snes/a.sfc", "MegaDrive/a.md", "3do/a.chd", "Amiga/a.adf", "bios/scph.bin", "_timeline/x.png", ".trash/x", "ngpc/a.ngc"))
            File(root, f).apply { parentFile!!.mkdirs(); writeText("x") }
        File(root, "empty").mkdirs()
        File(root, "notes/readme.txt").apply { parentFile!!.mkdirs(); writeText("x") }
        assertEquals(listOf("3do", "Amiga"), Library.others(root))
        assertEquals(setOf("snes", "genesis", "ngp"), Library.scan(root).keys)
    }

    @Test fun anAnswerIsReadToItsEndOrTheMostAllowed() {
        val b = ByteArray(50_000) { it.toByte() }
        assertTrue(b.contentEquals(Downloads.upTo(b.inputStream(), 1 shl 20)))
        assertEquals(20_000, Downloads.upTo(b.inputStream(), 20_000).size)
        assertEquals(0, Downloads.upTo(ByteArray(0).inputStream(), 10).size)
    }

    // ---- how much a chip is asked to draw

    @Test fun chipsAreToldApartByName() {
        val full = listOf("Adreno (TM) 740", "Adreno (TM) 750", "Adreno (TM) 830", "Adreno (TM) 735", "Immortalis-G720 MC12", "Samsung Xclipse 940")
        val middle = listOf("Adreno (TM) 650", "Adreno (TM) 642L", "Adreno (TM) 710", "Mali-G77 MC9", "Mali-G610 MC6", "Mali-G715", "Samsung Xclipse 920",
            "Android Emulator OpenGL ES Translator (Apple M1)", "")
        val light = listOf("Adreno (TM) 619", "Adreno (TM) 610", "Adreno (TM) 540", "Mali-G57 MC2", "Mali-G52 MC2", "Mali-T860", "PowerVR Rogue GE8320")
        for ((l, names) in listOf(Chip.FULL to full, Chip.MIDDLE to middle, Chip.LIGHT to light)) for (n in names) assertEquals(n, l, Chip.of(n))
        assertEquals(Chip.LIGHT, Chip.level("Light", "Adreno (TM) 740"))
        assertEquals(Chip.FULL, Chip.level(Chip.AUTO, "Adreno (TM) 740"))
    }

    private val p = RetroPack.Paths("/h", "pkg", "/d", "/a")
    private fun halvings(s: String?) = Regex("shaders = \"?(\\d+)").find(s.orEmpty())!!.groupValues[1].toInt()

    @Test fun lessDetailIsAlsoBroughtDownFewerTimes() {
        val by = (0..2).map { RetroPack.files(Look(detail = it, sharp = it > Chip.LIGHT), p) }
        fun of(file: String, key: String) = by.map { f -> Regex("$key = \"(.*?)\"").find(f.getValue(file))!!.groupValues[1] }
        assertEquals(listOf("1", "2", "4"), of("SwanStation/SwanStation.opt", "swanstation_GPU_ResolutionScale"))
        assertEquals(listOf("1x(native)", "2x", "4x"), of("Beetle PSX HW/Beetle PSX HW.opt", "beetle_psx_hw_internal_resolution"))
        assertEquals(listOf("640x480", "1280x960", "2560x1920"), of("Flycast/Flycast.opt", "reicast_internal_resolution"))
        assertEquals(listOf("640x480", "1280x960", "2560x1920"), of("Mupen64Plus-Next/Mupen64Plus-Next.opt", "mupen64plus-43screensize"))
        // The tube's lines stay the console's own: one halving fewer for each step down.
        for (file in listOf("SwanStation/SwanStation.slangp", "Flycast/Flycast.slangp", "Mupen64Plus-Next/Mupen64Plus-Next.glslp"))
            by.map { halvings(it[file]) }.let { (a, b, c) -> assertEquals(file, listOf(1, 1), listOf(b - a, c - b)) }
        // A game drawn at four times on every Full device needs nothing of its own below that.
        assertTrue(by.map { "Mupen64Plus-Next/Pokemon Snap (USA).glslp" in it } == listOf(false, false, true))
    }

    @Test fun fullDetailIsWhatEveryDeviceHadBefore() = assertEquals(RetroPack.files(Look(), p), RetroPack.files(Look(detail = Chip.FULL), p))
}
