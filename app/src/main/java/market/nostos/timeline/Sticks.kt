// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 NOSTOS, LLC

package market.nostos.timeline

import android.content.Context
import android.graphics.Color
import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import android.util.Log
import java.io.FileDescriptor

/**
 * The stick lights following the menus (MenuScene.kt), on devices whose maker leaves them open to apps: one thread that
 * writes each color straight to the lights' own files. It sleeps between colors and ends the moment anything covers the
 * launcher. Never a shell left running through the maker's service: that service answers nothing else until it ends, so
 * power and fan would wait behind it. Off until the player chooses it, like everything that touches the device's own lights.
 */
object Sticks {
    const val FOLLOW = "Follow the menus"

    @Volatile var on = false
        private set
    @Volatile private var percent = 10
    private val lock = Object()
    private var next = ""

    /** The line sent for both sticks: the level is the color's alpha, on top of the player's own light brightness. */
    fun line(l: Int, r: Int, percent: Int): String {
        fun one(c: Int): String {
            val k = (c ushr 24) / 255f * percent.coerceIn(5, 100) / 100f
            fun ch(v: Int) = (v * k).toInt().coerceIn(0, 255)
            return "1-${ch(c shr 16 and 255)}:${ch(c shr 8 and 255)}:${ch(c and 255)}"
        }
        return "${one(l)} ${one(r)}"
    }

    /** Which start this is: a worker from an earlier one stops, whatever has been switched on since. */
    private var turn = 0

    fun start(ctx: Context, level: Int) {
        percent = level
        synchronized(lock) {
            if (on) return
            on = true; next = ""; turn++
            val mine = turn
            Thread({ run(mine) }, "sticks").apply { isDaemon = true; start() }
        }
    }

    fun set(l: Int, r: Int) {
        if (!on) return
        val s = line(l, r, percent)
        synchronized(lock) { if (s != next) { next = s; lock.notifyAll() } }
    }

    /** Dark, and the worker ends. */
    fun end() = synchronized(lock) { on = false; turn++; lock.notifyAll() }

    private fun open(path: String): FileDescriptor =
        runCatching { Os.open(path, OsConstants.O_WRONLY, 0) }.getOrElse {
            Bridge.run("chmod 666 $path")
            Os.open(path, OsConstants.O_WRONLY, 0)
        }

    private fun FileDescriptor.say(s: String) { val b = (s + "\n").toByteArray(); Os.pwrite(this, b, 0, b.size, 0) }

    private fun run(mine: Int) {
        val files = ArrayList<FileDescriptor>()
        runCatching {
            val bright = Vendor.lightNodes.map { open("$it/brightness").also(files::add) }
            val enable = Vendor.lightNodes.map { open("$it/enable").also(files::add) }
            val began = SystemClock.uptimeMillis(); var woke = 0L; var sent = ""
            while (true) {
                val s = synchronized(lock) {
                    while (on && turn == mine && (next == sent || next.isEmpty())) lock.wait()
                    if (!on || turn != mine) null else next
                } ?: break
                val t = SystemClock.uptimeMillis()
                // The drivers may be switched off once more by what follows a game's end: switched on again for the first
                // moments.
                if (sent.isEmpty() || sent == DARK || (t - began < 4000 && t - woke > 400)) {
                    woke = t
                    enable.forEach { it.say("1") }
                }
                s.split(' ').forEachIndexed { i, c -> bright.getOrNull(i)?.say(c) }
                sent = s
            }
            if (sent.isNotEmpty()) bright.forEach { it.say("1-0:0:0") }
        }.onFailure { Log.w("Sticks", "$it") }
        files.forEach { runCatching { Os.close(it) } }
        synchronized(lock) { if (turn == mine) on = false }
    }

    private const val DARK = "1-0:0:0 1-0:0:0"
}
