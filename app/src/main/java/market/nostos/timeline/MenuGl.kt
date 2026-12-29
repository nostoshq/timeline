// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 NOSTOS, LLC

package market.nostos.timeline

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Typeface
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES30 as GL
import android.opengl.GLUtils
import android.os.Process
import android.text.TextPaint
import android.text.TextUtils
import android.util.Log
import android.view.Surface
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Drawing for the menus (MenuScene.kt): the boxes, the consoles, the lights and the words, in OpenGL ES 3. The looks
 * themselves are the shaders in assets/menus. All of it runs on the scene's own thread. Pictures are read and handed over
 * by [PictureLoader] on another.
 *
 * Every position is in design pixels on a stage 960 tall, as in the rest of the app. How wide the stage is follows the
 * screen (1280 on 4:3), and [half], half that width, is what turns a position into a place on the screen.
 */

internal class Tex(val id: Int, val w: Int, val h: Int, val side: IntArray? = null)

internal class Prog(val id: Int) {
    private val where = HashMap<String, Int>()
    fun u(n: String): Int = where.getOrPut(n) { GL.glGetUniformLocation(id, n) }
    fun f(n: String, a: Float) = GL.glUniform1f(u(n), a)
    fun f(n: String, a: Float, b: Float) = GL.glUniform2f(u(n), a, b)
    fun f(n: String, a: Float, b: Float, c: Float) = GL.glUniform3f(u(n), a, b, c)
    fun f(n: String, a: Float, b: Float, c: Float, d: Float) = GL.glUniform4f(u(n), a, b, c, d)
    fun i(n: String, a: Int) = GL.glUniform1i(u(n), a)
    fun m(n: String, a: FloatArray) = GL.glUniformMatrix3fv(u(n), 1, false, a, 0)
    fun v3(n: String, a: FloatArray) = GL.glUniform3f(u(n), a[0], a[1], a[2])
}

internal object Gl {
    private const val ANISOTROPY = 0x84FE

    fun prog(vs: String, fs: String): Prog {
        fun sh(kind: Int, src: String): Int {
            val id = GL.glCreateShader(kind); GL.glShaderSource(id, src); GL.glCompileShader(id)
            val ok = IntArray(1); GL.glGetShaderiv(id, GL.GL_COMPILE_STATUS, ok, 0)
            check(ok[0] != 0) { "shader: " + GL.glGetShaderInfoLog(id) }
            return id
        }
        val p = GL.glCreateProgram(); val a = sh(GL.GL_VERTEX_SHADER, vs); val b = sh(GL.GL_FRAGMENT_SHADER, fs)
        GL.glAttachShader(p, a); GL.glAttachShader(p, b); GL.glLinkProgram(p)
        val ok = IntArray(1); GL.glGetProgramiv(p, GL.GL_LINK_STATUS, ok, 0)
        check(ok[0] != 0) { "program: " + GL.glGetProgramInfoLog(p) }
        GL.glDeleteShader(a); GL.glDeleteShader(b)
        return Prog(p)
    }

    fun floats(a: FloatArray) = ByteBuffer.allocateDirect(a.size *
        4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(a); position(0) }
    fun buffer(kind: Int): Int { val b = IntArray(1); GL.glGenBuffers(1, b, 0); GL.glBindBuffer(kind, b[0]); return b[0] }
    fun vao(): Int { val b = IntArray(1); GL.glGenVertexArrays(1, b, 0); GL.glBindVertexArray(b[0]); return b[0] }

    /** A picture as a texture, with its smaller copies for when it is drawn small or turned away. */
    fun tex(b: Bitmap, smooth: Boolean = true): Int {
        val t = IntArray(1); GL.glGenTextures(1, t, 0)
        GL.glActiveTexture(GL.GL_TEXTURE3); GL.glBindTexture(GL.GL_TEXTURE_2D, t[0])
        GLUtils.texImage2D(GL.GL_TEXTURE_2D, 0, b, 0)
        if (smooth) GL.glGenerateMipmap(GL.GL_TEXTURE_2D)
        GL.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_MIN_FILTER,
            if (smooth) GL.GL_LINEAR_MIPMAP_LINEAR else GL.GL_LINEAR)
        GL.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_MAG_FILTER, GL.GL_LINEAR)
        GL.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_WRAP_S, GL.GL_CLAMP_TO_EDGE)
        GL.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_WRAP_T, GL.GL_CLAMP_TO_EDGE)
        // sharp on a face turned away (anisotropic; a chip without it ignores this)
        if (smooth) GL.glTexParameterf(GL.GL_TEXTURE_2D, ANISOTROPY, 8f)
        return t[0]
    }

    fun over() { GL.glEnable(GL.GL_BLEND); GL.glBlendFunc(GL.GL_ONE, GL.GL_ONE_MINUS_SRC_ALPHA) }
    fun flat() { GL.glDisable(GL.GL_DEPTH_TEST); GL.glDisable(GL.GL_CULL_FACE); over() }

    // ---- 3 by 3 turns, column by column
    fun turnX(d: Float): FloatArray {
        val a = d * PI.toFloat() / 180
        val c = cos(a)
        val s = sin(a)
        return floatArrayOf(1f, 0f, 0f, 0f, c, -s, 0f, s, c)
    }
    fun turnY(d: Float): FloatArray {
        val a = d * PI.toFloat() / 180
        val c = cos(a)
        val s = sin(a)
        return floatArrayOf(c, 0f, -s, 0f, 1f, 0f, s, 0f, c)
    }
    fun mul(a: FloatArray, b: FloatArray): FloatArray {
        val o = FloatArray(9)
        for (c in 0..2) for (r in 0..2) o[c * 3 + r] = a[r] * b[c * 3] + a[3 + r] * b[c * 3 + 1] + a[6 + r] * b[c * 3 + 2]
        return o
    }
}

/** The screen's own drawing surface, and a second small one that lets the loader share its pictures. */
internal class Egl(surface: Surface?, share: Egl? = null) {
    val dpy: EGLDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    val conf: EGLConfig
    val ctx: EGLContext
    val win: EGLSurface

    init {
        val v = IntArray(2)
        check(EGL14.eglInitialize(dpy, v, 0, v, 1))
        conf = share?.conf ?: pick(4) ?: pick(0) ?: error("no config")
        ctx = EGL14.eglCreateContext(dpy, conf, share?.ctx ?: EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
        check(ctx != EGL14.EGL_NO_CONTEXT) { "no context" }
        var at = EGL14.EGL_NO_SURFACE
        try {
            at = if (surface != null) EGL14.eglCreateWindowSurface(dpy, conf, surface, intArrayOf(EGL14.EGL_NONE), 0)
            else EGL14.eglCreatePbufferSurface(dpy, conf,
                intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
            check(EGL14.eglMakeCurrent(dpy, at, at, ctx)) { "no surface" }
        } catch (t: Throwable) {
            if (at != null && at != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(dpy, at)
            EGL14.eglDestroyContext(dpy, ctx); throw t
        }
        win = at
    }

    private fun pick(samples: Int): EGLConfig? {
        val c = arrayOfNulls<EGLConfig>(1); val n = IntArray(1)
        val ok = EGL14.eglChooseConfig(dpy, intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_DEPTH_SIZE, 24,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_SAMPLE_BUFFERS, if (samples > 0) 1 else 0, EGL14.EGL_SAMPLES, samples,
            EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR, EGL14.EGL_NONE), 0, c, 0, 1, n, 0)
        return if (ok && n[0] > 0) c[0] else null
    }

    fun end() {
        EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroySurface(dpy, win); EGL14.eglDestroyContext(dpy, ctx); EGL14.eglReleaseThread()
    }

    companion object {
        /** The graphics chip's name for itself, such as "Adreno (TM) 740", or null when it can't be asked. */
        fun renderer(): String? = runCatching { Egl(null).run { GL.glGetString(GL.GL_RENDERER).also { end() } } }.getOrNull()
    }
}

// ============================================================================================== packages

/** What a system's games came in: its size in millimeters, its edges, and where the printed sheet sits in it. */
internal class Pack(val k: Int, val w: Float, val h: Float, val d: Float, val r: Float, val c: FloatArray,
    val ins: FloatArray, val flap: Int) {
    val ratio get() = w / h

    companion object {
        private class P(val k: Int, val w: Float, val h: Float, val d: Float, val flap: Int = 0,
            val c: FloatArray = floatArrayOf(.2f, .2f, .2f))
        private val black = floatArrayOf(.045f, .045f, .05f)
        private val dvd = floatArrayOf(.05f, .05f, .055f)
        private val clear = floatArrayOf(.70f, .71f, .72f)

        /**
         * Millimeters: how wide, how high and how deep, with 0 for "as wide as its picture says". The first number is what
         * it is made of: 0 a printed carton, 1 a clamshell with a sleeve, 2 a disc or card case, 3 a jewel case, 4 a flyer.
         * A system that is not here gets a plain carton of ordinary size.
         */
        private val all = mapOf(
            "nes" to P(0, 0f, 178f, 22f, 1), "snes" to P(0, 0f, 127f, 28f, 2), "n64" to P(0, 0f, 127f, 28f, 2),
            "gb" to P(0, 0f, 127f, 22f, 1), "gbc" to P(0, 0f, 127f, 22f, 1), "gba" to P(0, 0f, 127f, 22f, 1),
            "gamegear" to P(0, 0f, 171f, 25f, 1), "atari2600" to P(0, 0f, 165f, 28f, 1), "atari7800" to P(0, 0f, 165f, 28f,
                1),
            "atarilynx" to P(0, 0f, 127f, 22f, 1), "virtualboy" to P(0, 0f, 135f, 28f, 1), "vectrex" to P(0, 0f, 190f, 28f,
                1),
            "sega32x" to P(0, 0f, 181f, 28f, 1), "sg-1000" to P(0, 0f, 180f, 25f, 1), "ngp" to P(0, 0f, 127f, 20f, 1),
            "wonderswan" to P(0, 0f, 127f, 20f, 1), "pokemini" to P(0, 0f, 127f, 22f, 1),
            "scummvm" to P(0, 0f, 235f, 40f, 1), "doom" to P(0, 0f, 235f, 40f, 1), "quake" to P(0, 0f, 235f, 40f, 1),
            "arcade" to P(4, 0f, 280f, 2.4f),
            "genesis" to P(1, 129f, 181f, 28f, 0, dvd), "mastersystem" to P(1, 129f, 181f, 28f, 0, dvd),
            "ps2" to P(2, 135f, 190f, 14f, 0, floatArrayOf(.045f, .047f, .06f)), "gc" to P(2, 135f, 190f, 14f, 0, dvd),
            "xbox" to P(2, 135f, 190f, 14f, 0, floatArrayOf(.24f, .62f, .12f)),
            "wii" to P(2, 135f, 190f, 14f, 0, floatArrayOf(.86f, .87f, .88f)),
            "wiiu" to P(2, 135f, 190f, 14f, 0, floatArrayOf(.10f, .52f, .74f)),
            "nds" to P(2, 138f, 124f, 15f, 0, dvd), "n3ds" to P(2, 138f, 124f, 13f, 0, floatArrayOf(.86f, .87f, .88f)),
            "psp" to P(2, 104f, 177f, 14f, 0, clear), "psvita" to P(2, 105f, 135f, 13f, 0, floatArrayOf(.08f, .26f, .62f)),
            "psx" to P(3, 142f, 125f, 10f, 0, black), "dreamcast" to P(3, 142f, 125f, 10f, 0, black),
            "tg16" to P(3, 142f, 125f, 10f, 0, black), "tg-cd" to P(3, 142f, 125f, 10f, 0, black),
            "segacd" to P(3, 136f, 196f, 18f, 0, black), "saturn" to P(3, 136f, 196f, 18f, 0, black),
        )

        private val superFamicom = P(0, 0f, 106f, 30f, 2)

        /** The package for a game of [system] whose front is [ratio] wide for each high. */
        fun of(system: String, ratio: Float): Pack {
            // A Super Famicom box lying on its long side is lower than an American one, and a little deeper.
            val p = if (system == "snes" && ratio > 1.6f) superFamicom else all[system] ?: P(0, 0f, 170f, 22f, 1)
            val w = if (p.w > 0f) p.w else p.h * ratio.coerceIn(.5f, 2f)
            val hw = w / 2; val hh = p.h / 2
            var x0 = -hw; var x1 = hw; var y = hh
            when (p.k) {
                1 -> { x1 = hw - 5.2f; y = hh - 4.4f; x0 = -hw + .6f }
                2 -> { x1 = hw - 3.4f; y = hh - 2.8f; x0 = -hw + .6f }
                3 -> { x0 = -hw + 15.8f; x1 = hw - 3.2f; y = hh - 2.4f }
            }
            return Pack(p.k, w, p.h, p.d, floatArrayOf(.9f, 3.4f, 2.3f, .8f, .35f)[p.k], p.c,
                floatArrayOf((x0 + x1) / 2, 0f, (x1 - x0) / 2, y), p.flap)
        }

        /** Sides that are the case's own paper whatever is on the front. */
        val spine = mapOf(
            "mastersystem" to 0xF3F3F1, "saturn" to 0xECECEC, "wii" to 0xF0F1F2, "nds" to 0xEEEEEE, "dreamcast" to 0x0C0C0D, "psx" to 0x0B0B0C,
            "ps2" to 0x090A0D, "gc" to 0x0A0A0D, "xbox" to 0x0C0E0B, "segacd" to 0x0C0C0D, "wiiu" to 0xF0F1F2, "n3ds" to 0xF0F1F2, "psvita" to 0x0C0C0D)
    }
}

/** Everything about one box that does not move: ready to be drawn. */
internal class Solid(val m: Pack, val fit: FloatArray, val side: FloatArray, val top: FloatArray, val edge: FloatArray,
    val grid: Float)

/** Where a box is this moment. [ox] moves it sideways as it is, without turning it to or from the middle. */
internal class Pose {
    var cx = 0f
    var cy = 0f
    var z = 0f
    var h = 0f
    var rx = 0f
    var ry = 0f
    var dim = 0f
    var op = 1f
    var lit = 0f
    var ox = 0f
    var lx = 0f; var ly = 0f
}

internal class BoxInk(assets: (String) -> String, private val half: Float) {
    private val p = Gl.prog(assets("box.vert"), assets("box.frag"))
    private val vao = Gl.vao()
    private var count = 0

    init {
        val t = floatArrayOf(-1f, -.62f, -.3f, 0f, 0f, .3f, .62f, 1f)
        val sg = floatArrayOf(-1f, -1f, -1f, -1f, 1f, 1f, 1f, 1f)
        val v = ArrayList<Float>(); val ix = ArrayList<Int>()
        for ((a, s) in listOf(0 to 1, 0 to -1, 1 to 1, 1 to -1, 2 to 1, 2 to -1)) {
            val b0 = v.size / 6; val b = (a + 1) % 3; val c = (a + 2) % 3
            for (j in 0..7) for (i in 0..7) {
                val n = FloatArray(3); val g = FloatArray(3)
                n[a] = s.toFloat(); n[b] = t[i]; n[c] = t[j]; g[a] = s.toFloat(); g[b] = sg[i]; g[c] = sg[j]
                val l = sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2])
                for (k in n) v += k / l
                for (k in g) v += k
            }
            for (j in 0..6) for (i in 0..6) {
                val q = b0 + j * 8 + i
                ix += if (s > 0) listOf(q, q + 1, q + 9, q, q + 9, q + 8) else listOf(q, q + 9, q + 1, q, q + 8, q + 9)
            }
        }
        count = ix.size
        Gl.buffer(GL.GL_ARRAY_BUFFER)
        GL.glBufferData(GL.GL_ARRAY_BUFFER, v.size * 4, Gl.floats(v.toFloatArray()), GL.GL_STATIC_DRAW)
        Gl.buffer(GL.GL_ELEMENT_ARRAY_BUFFER)
        val sb = ByteBuffer.allocateDirect(count * 2).order(ByteOrder.nativeOrder()).asShortBuffer().apply {
            ix.forEach { put(it.toShort()) }
            position(0)
        }
        GL.glBufferData(GL.GL_ELEMENT_ARRAY_BUFFER, count * 2, sb, GL.GL_STATIC_DRAW)
        for ((n, o) in listOf("aN" to 0, "aS" to 12)) {
            val l = GL.glGetAttribLocation(p.id, n)
            GL.glEnableVertexAttribArray(l)
            GL.glVertexAttribPointer(l, 3, GL.GL_FLOAT, false, 24, o)
        }
        GL.glUseProgram(p.id); p.i("uArt", 0); p.i("uBk", 2)
    }

    fun use() {
        GL.glUseProgram(p.id)
        GL.glBindVertexArray(vao)
        GL.glEnable(GL.GL_DEPTH_TEST)
        GL.glEnable(GL.GL_CULL_FACE)
        Gl.over()
    }

    private val rot = FloatArray(9)
    fun draw(b: Solid, art: Int, back: Int, q: Pose) {
        val a = q.rx * PI.toFloat() / 180; val c = q.ry * PI.toFloat() / 180
        val ca = cos(a); val sa = sin(a); val cc = cos(c); val sc = sin(c)
        rot[0] = cc
        rot[1] = -sa * sc
        rot[2] = -ca * sc
        rot[3] = 0f
        rot[4] = ca
        rot[5] = -sa
        rot[6] = sc
        rot[7] = sa * cc
        rot[8] = ca * cc
        val m = b.m
        p.m("uRot", rot); p.v3("uSide", b.side); p.v3("uTopC", b.top); p.f("uGrid", b.grid); p.f("uView", q.ox, half)
        p.i("uFlap", m.flap)
        p.f("uL", q.lx, q.ly)
        p.f("uPos", q.cx, 480 - q.cy, q.z)
        p.f("uHalf", m.w / 2, m.h / 2, m.d / 2)
        p.f("uR", m.r)
        p.f("uK", q.h / m.h)
        p.i("uKind", m.k)
        p.v3("uCase", m.c)
        p.v3("uEdge", b.edge)
        p.f("uIns", m.ins[0], m.ins[1], m.ins[2], m.ins[3])
        p.f("uFit", b.fit[0], b.fit[1])
        p.f("uDim", q.dim); p.f("uOp", q.op); p.f("uLit", q.lit); p.f("uBack", if (back != 0) 1f else 0f)
        GL.glActiveTexture(GL.GL_TEXTURE0); GL.glBindTexture(GL.GL_TEXTURE_2D, art)
        GL.glActiveTexture(GL.GL_TEXTURE2); GL.glBindTexture(GL.GL_TEXTURE_2D, if (back != 0) back else art)
        GL.glDrawElements(GL.GL_TRIANGLES, count, GL.GL_UNSIGNED_SHORT, 0)
    }
}

// ============================================================================================== consoles

/**
 * One console's picture: its size, how large it stands among the others, its lamps, and the corners of its screens. The
 * ones that come with the app are the lines of assets/menus/consoles.tsv.
 */
internal class Case(val id: String, val w: Float, val h: Float, val s: Float, val leds: List<FloatArray>,
    screens: List<FloatArray>) {
    val quads = screens.map(::quad)
    val mode: IntArray = modes[id] ?: intArrayOf(2)

    /** What takes a point of the photograph to a point of the four-cornered screen's own square. */
    private fun quad(q: FloatArray): FloatArray {
        val x0 = q[0]
        val y0 = q[1]
        val x1 = q[2]
        val y1 = q[3]
        val x2 = q[4]
        val y2 = q[5]
        val x3 = q[6]
        val y3 = q[7]
        val dx1 = x1 - x2
        val dx2 = x3 - x2
        val dx3 = x0 - x1 + x2 - x3
        val dy1 = y1 - y2
        val dy2 = y3 - y2
        val dy3 = y0 - y1 + y2 - y3
        val dd = dx1 * dy2 - dx2 * dy1; val g = (dx3 * dy2 - dx2 * dy3) / dd; val h = (dx1 * dy3 - dx3 * dy1) / dd
        val a = x1 - x0 + g * x1
        val b = x3 - x0 + h * x3
        val c = x0
        val d = y1 - y0 + g * y1
        val e = y3 - y0 + h * y3
        val f = y0
        return floatArrayOf(e - f * h, f * g - d, d * h - e * g, c * h - b, a - c * g, b * g - a * h, b * f - c * e, c *
            d - a * f, a * e - b * d)
    }

    companion object {
        /** The way each one comes up out of its pixels (console.frag), and where the middle of its disc is, in hundredths. */
        private val modes = mapOf(
            "atari2600" to intArrayOf(0), "nes" to intArrayOf(1), "snes" to intArrayOf(2), "genesis" to intArrayOf(3), "gb" to intArrayOf(4), "gbc" to intArrayOf(5),
            "gba" to intArrayOf(6), "n64" to intArrayOf(7), "psx" to intArrayOf(8), "saturn" to intArrayOf(9), "dreamcast" to intArrayOf(10, 50, 40), "ps2" to intArrayOf(11),
            "gc" to intArrayOf(12), "xbox" to intArrayOf(13, 51,
                33), "wii" to intArrayOf(14), "nds" to intArrayOf(15), "mastersystem" to intArrayOf(16),
            "gamegear" to intArrayOf(17), "tg16" to intArrayOf(18), "tg-cd" to intArrayOf(19, 64,
                18), "segacd" to intArrayOf(19, 72, 42), "arcade" to intArrayOf(20))
        /** Each handheld's glass: how bright it is in the photograph, how bright its picture is, how much color it had. */
        val glass = mapOf("gba" to floatArrayOf(.43f, .62f, .88f), "gbc" to floatArrayOf(.67f, .64f, .86f),
            "gamegear" to floatArrayOf(.30f, .56f, .92f), "nds" to floatArrayOf(.68f, .74f, .95f))

        fun read(text: String): Map<String, Case> = text.lineSequence().filter { it.isNotBlank() }.associate { l ->
            val c = l.split('\t')
            fun nums(s: String) = s.split(';').filter { it.isNotBlank() }.map { q ->
                q.split(',').map { it.toFloat() }.toFloatArray()
            }
            c[0] to Case(c[0], c[1].toFloat(), c[2].toFloat(), c[3].toFloat(), nums(c.getOrElse(4) { "" }),
                nums(c.getOrElse(5) { "" }))
        }
    }
}

internal class ConsoleInk(assets: (String) -> String, private val half: Float) {
    private val p = Gl.prog(assets("console.vert"), assets("console.frag"))
    private val vao = Gl.vao()

    init {
        Gl.buffer(GL.GL_ARRAY_BUFFER)
        GL.glBufferData(GL.GL_ARRAY_BUFFER, 32, Gl.floats(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)), GL.GL_STATIC_DRAW)
        val l = GL.glGetAttribLocation(p.id, "aQ")
        GL.glEnableVertexAttribArray(l)
        GL.glVertexAttribPointer(l, 2, GL.GL_FLOAT, false, 0, 0)
        GL.glUseProgram(p.id); p.f("uView", half); listOf("uC", "uN", "uS", "uS2").forEachIndexed { i, n -> p.i(n, i) }
    }

    fun use() { GL.glUseProgram(p.id); GL.glBindVertexArray(vao); Gl.flat() }

    fun draw(c: Case, photo: Tex, map: Tex, pic: Tex?, cx: Float, cy: Float, k: Float, tx: Float, ty: Float, lx: Float,
        ly: Float, on: Float, ar: Float, pw: Float, op: Float) {
        p.f("uR", cx, cy, c.w * k, c.h * k)
        p.f("uSz", c.w, c.h)
        p.f("uT", tx, ty)
        p.f("uL", lx, ly)
        p.f("uOn", on)
        p.f("uPw", pw)
        p.f("uOp", op)
        val s = if (pic != null) c.quads.size else 0
        p.f("uHas", s.toFloat()); p.f("uSl", if (c.id == "gb") 1f else 0f)
        val g = Case.glass[c.id]
        p.f("uGl", g?.get(0) ?: 1f, g?.get(1) ?: .6f, g?.get(2) ?: 1f, if (pic != null && pic.h > pic.w) 1f else 0f)
        p.f("uK", k)
        p.f("uAr", ar)
        p.i("uMd", c.mode[0])
        p.f("uCe", (c.mode.getOrNull(1) ?: 50) / 100f, (c.mode.getOrNull(2) ?: 50) / 100f)
        if (s > 0) p.m("uH", c.quads[0]); if (s > 1) p.m("uH2", c.quads[1])
        val a = FloatArray(8); val b = FloatArray(8)
        for (i in 0..1) c.leds.getOrNull(i)?.let { e ->
            a[i * 4] = e[0] * c.w; a[i * 4 + 1] = e[1] * c.h; a[i * 4 + 2] = e[5]; a[i * 4 + 3] = (e.getOrNull(6) ?: 0f) * 9
            b[i * 4] = e[2] / 255; b[i * 4 + 1] = e[3] / 255; b[i * 4 + 2] = e[4] / 255; b[i * 4 + 3] = e.getOrNull(7) ?: 0f
        }
        GL.glUniform4fv(p.u("uLd"), 2, a, 0); GL.glUniform4fv(p.u("uLc"), 2, b, 0)
        intArrayOf(photo.id, map.id, (pic ?: photo).id, (pic ?: photo).id).forEachIndexed { i, t ->
            GL.glActiveTexture(GL.GL_TEXTURE0 + i)
            GL.glBindTexture(GL.GL_TEXTURE_2D, t)
        }
        GL.glDrawArrays(GL.GL_TRIANGLE_STRIP, 0, 4)
    }
}

// ============================================================================================== lights and words

/** Flat bars, all of them in one go. */
internal class BarInk(half: Float) {
    private val p = Gl.prog(
        "#version 300 es\nin vec2 aQ;in vec4 aB;in vec4 aI;uniform vec2 uPx;uniform float uView;out vec2 vP;flat out vec4 vB,vI;void main(){vB=aB;vI=aI;vP=mix(aB.xy-1.,aB.zw+1.,aQ);gl_Position=vec4((vP.x-uView)/uView,(480.-vP.y)/480.,0.,1.);}",
        "#version 300 es\nprecision highp float;in vec2 vP;flat in vec4 vB,vI;uniform vec2 uPx;out vec4 o;void main(){vec2 a=clamp((vP-vB.xy)*uPx+.5,0.,1.)*clamp((vB.zw-vP)*uPx+.5,0.,1.);float m=a.x*a.y*vI.a;o=vec4(vI.rgb*m,m);}")
    private val vao = Gl.vao()
    private val buf: Int
    private var room = 1024
    private var data = ByteBuffer.allocateDirect(room * 32).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private var n = 0
    var stage = 960f

    init {
        Gl.buffer(GL.GL_ARRAY_BUFFER)
        GL.glBufferData(GL.GL_ARRAY_BUFFER, 32, Gl.floats(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)), GL.GL_STATIC_DRAW)
        GL.glGetAttribLocation(p.id, "aQ").let {
            GL.glEnableVertexAttribArray(it)
            GL.glVertexAttribPointer(it, 2, GL.GL_FLOAT, false, 0, 0)
        }
        GL.glUseProgram(p.id); p.f("uView", half)
        buf = Gl.buffer(GL.GL_ARRAY_BUFFER)
        for ((k, o) in listOf("aB" to 0, "aI" to 16)) GL.glGetAttribLocation(p.id, k).let {
            GL.glEnableVertexAttribArray(it)
            GL.glVertexAttribPointer(it, 4, GL.GL_FLOAT, false, 32, o)
            GL.glVertexAttribDivisor(it, 1)
        }
    }

    fun add(x0: Float, y0: Float, x1: Float, y1: Float, r: Float, g: Float, b: Float, a: Float) {
        if (a < .004f) return
        if (n == room) {
            room *= 2
            val d = ByteBuffer.allocateDirect(room * 32).order(ByteOrder.nativeOrder()).asFloatBuffer()
            data.flip()
            d.put(data)
            data = d
        }
        data.put(x0).put(y0).put(x1).put(y1).put(r).put(g).put(b).put(a); n++
    }

    /** [on] 0 is one waiting, 1 the one in hand. */
    fun light(x0: Float, y0: Float, x1: Float, y1: Float, on: Float, a: Float, gold: FloatArray) =
        add(x0, y0, x1, y1, .36f + (gold[0] - .36f) * on, .345f + (gold[1] - .345f) * on, .32f + (gold[2] - .32f) * on, a)

    fun flush() {
        if (n == 0) return
        GL.glUseProgram(p.id); GL.glBindVertexArray(vao); Gl.flat(); p.f("uPx", stage / 960f, stage / 960f)
        data.flip()
        GL.glBindBuffer(GL.GL_ARRAY_BUFFER, buf)
        GL.glBufferData(GL.GL_ARRAY_BUFFER, n * 32, data, GL.GL_STREAM_DRAW)
        GL.glDrawArraysInstanced(GL.GL_TRIANGLE_STRIP, 0, 4, n)
        data.clear(); n = 0
    }
}

internal class Word(val tex: Int, val w: Float, val h: Float, val pad: Float, val tw: Int, val th: Int, var used: Long)

/**
 * Words, each line made once as a picture and kept while it is in use. Positions are the top left of a line whose height is
 * its size.
 */
internal class WordInk(private val medium: Typeface, private val bold: Typeface, half: Float) {
    private val p = Gl.prog(
        "#version 300 es\nin vec2 aQ;uniform vec4 uR;uniform float uView;out vec2 vU;void main(){vU=aQ;vec2 q=mix(uR.xy,uR.xy+uR.zw,aQ);gl_Position=vec4((q.x-uView)/uView,(480.-q.y)/480.,0.,1.);}",
        "#version 300 es\nprecision mediump float;in vec2 vU;out vec4 o;uniform sampler2D uT;uniform vec4 uI;void main(){float a=texture(uT,vU).a*uI.a;o=vec4(uI.rgb*a,a);}")
    private val vao = Gl.vao()
    private val have = LinkedHashMap<String, Word>()
    /** Device pixels to a stage pixel, so words are as sharp on a television. */
    var k = 1f
    var clock = 0L
    /** Told when old words have been let go: anything holding words of its own drops them. */
    var swept: () -> Unit = {}

    init {
        Gl.buffer(GL.GL_ARRAY_BUFFER)
        GL.glBufferData(GL.GL_ARRAY_BUFFER, 32, Gl.floats(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)), GL.GL_STATIC_DRAW)
        GL.glGetAttribLocation(p.id, "aQ").let {
            GL.glEnableVertexAttribArray(it)
            GL.glVertexAttribPointer(it, 2, GL.GL_FLOAT, false, 0, 0)
        }
        GL.glUseProgram(p.id); p.i("uT", 0); p.f("uView", half)
    }

    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private fun set(size: Float, heavy: Boolean, track: Float) {
        paint.typeface = if (heavy) bold else medium
        paint.textSize = size
        paint.letterSpacing = track
        paint.color = Color.WHITE
    }

    fun width(t: String, size: Float, heavy: Boolean, track: Float): Float {
        set(size, heavy, track)
        return paint.measureText(t)
    }

    /** [t] in as many lines as it takes at the first of [sizes] where it needs no more than [most]. */
    fun wrap(t: String, sizes: IntArray, wide: Float, most: Int, track: Float): Pair<Int, List<String>> {
        for (z in sizes) {
            set(z.toFloat(), true, track)
            val out = ArrayList<String>(); var a = ""
            for (w in t.split(' ')) {
                val b = if (a.isEmpty()) w else "$a $w"
                if (a.isNotEmpty() && paint.measureText(b) > wide) { out += a; a = w } else a = b
            }
            out += a
            if (out.size <= most && out.all { paint.measureText(it) <= wide }) return z to out
        }
        val z = sizes.last(); set(z.toFloat(), true, track)
        return z to listOf(TextUtils.ellipsize(t, paint, wide, TextUtils.TruncateAt.END).toString())
    }

    fun word(t: String, size: Float, heavy: Boolean, track: Float, wide: Float = 0f): Word {
        val key = "$size|$heavy|$track|$wide|$t"
        have[key]?.let { it.used = clock; return it }
        set(size * k, heavy, track)
        val s = if (wide > 0f) TextUtils.ellipsize(t, paint, wide * k, TextUtils.TruncateAt.END).toString() else t
        val f = paint.fontMetrics; val pad = 3f * k
        val w = max(1f, paint.measureText(s)); val h = f.descent - f.ascent
        val b = Bitmap.createBitmap((w + 2 * pad).toInt() + 1, (h + 2 * pad).toInt() + 1, Bitmap.Config.ARGB_8888)
        Canvas(b).drawText(s, pad, pad - f.ascent, paint)
        val x = Word(Gl.tex(b, size > 40), w / k, h / k, pad / k, b.width, b.height, clock)
        b.recycle(); have[key] = x
        if (have.size > 260) sweep()
        return x
    }

    private fun sweep() {
        val old = have.entries.filter { it.value.used < clock - 240 }.map { it.key }
        for (key in old) have.remove(key)?.let { GL.glDeleteTextures(1, intArrayOf(it.tex), 0) }
        if (old.isNotEmpty()) swept()
    }

    fun use() { GL.glUseProgram(p.id); GL.glBindVertexArray(vao); Gl.flat(); GL.glActiveTexture(GL.GL_TEXTURE0) }

    /** Draws at ([x], [y]), the top of a line box [line] high in which the letters stand in the middle. */
    fun draw(w: Word, x: Float, y: Float, line: Float, c: FloatArray, a: Float, scale: Float = 1f, still: Boolean = false) {
        if (a < .004f) return
        var px = x - w.pad * scale; var py = y + (line - w.h) / 2 * scale - w.pad * scale
        if (still && scale == 1f) { px = Math.round(px * k) / k; py = Math.round(py * k) / k }
        w.used = clock
        // a word made since the last one was drawn left another unit in hand
        GL.glActiveTexture(GL.GL_TEXTURE0); GL.glBindTexture(GL.GL_TEXTURE_2D, w.tex)
        p.f("uR", px, py, w.tw / k * scale, w.th / k * scale); p.f("uI", c[0], c[1], c[2], a)
        GL.glDrawArrays(GL.GL_TRIANGLE_STRIP, 0, 4)
    }
}

// ============================================================================================== pictures

/** One picture asked for: its name, and how to read it. [get] runs on the loader's thread. */
internal class Want(val id: String, val get: () -> Bitmap?)

/** Reads pictures from the card and hands them over ready to draw, the most wanted first, on a thread of its own. */
internal class PictureLoader(private val egl: Egl, private val failed: (Throwable) -> Unit,
    private val ready: (String, Tex?) -> Unit) {
    private val lock = Object()
    private var list: List<Want> = emptyList()
    private val done = HashSet<String>()
    private var over = false
    private val thread = Thread({
        Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY)
        val e = runCatching { Egl(null, egl) }.getOrElse { failed(it); return@Thread }
        try {
            while (true) {
                val w = synchronized(lock) {
                    var next: Want? = null
                    while (!over) { next = list.firstOrNull { it.id !in done }; if (next != null) break; lock.wait() }
                    if (over) return@synchronized null
                    done += next!!.id; next
                } ?: break
                val t = runCatching {
                    w.get()?.let { b ->
                        val side = Pics.edges(b)
                        Tex(Gl.tex(b), b.width, b.height, side).also { b.recycle() }
                    }
                }.onFailure { Log.w("Menus", "${w.id}: $it") }.getOrNull()
                if (t != null) {
                    val f = GL.glFenceSync(GL.GL_SYNC_GPU_COMMANDS_COMPLETE, 0)
                    GL.glClientWaitSync(f, GL.GL_SYNC_FLUSH_COMMANDS_BIT, 100_000_000L)
                    GL.glDeleteSync(f)
                }
                ready(w.id, t)
            }
        } finally { e.end() }
    }, "menu-pictures").apply { start() }

    fun want(l: List<Want>) = synchronized(lock) { list = l; lock.notifyAll() }
    fun forget(id: String) = synchronized(lock) { done -= id }
    fun end() { synchronized(lock) { over = true; lock.notifyAll() }; thread.join(400) }
}

internal object Pics {
    /** A picture file as a bitmap no larger than [most] on its long side, standing on its head as the shaders read it. */
    fun file(f: File?, most: Int): Bitmap? {
        if (f == null || !f.isFile) return null
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        if (o.outWidth <= 0) return null
        var s = 1; while (max(o.outWidth, o.outHeight) / (s * 2) >= most) s *= 2
        val b = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = s }) ?: return null
        return upside(b, min(1f, most.toFloat() / max(b.width, b.height)))
    }

    fun upside(b: Bitmap, k: Float): Bitmap {
        val w = max(1, Math.round(b.width * k)); val h = max(1, Math.round(b.height * k))
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val m = Matrix().apply { setScale(w / b.width.toFloat(), -h / b.height.toFloat()); postTranslate(0f, h.toFloat()) }
        Canvas(out).drawBitmap(b, m, Paint(Paint.FILTER_BITMAP_FLAG))
        b.recycle()
        return out
    }

    /** A picture that comes with the app. Those are kept standing on their heads already. */
    fun asset(a: AssetManager, name: String): Bitmap? = a.open(name).use { BitmapFactory.decodeStream(it) }

    /**
     * The colors printed at the left and the top edge, each only when that edge is one color all along (else -1), then the
     * average.
     */
    fun edges(b: Bitmap): IntArray {
        fun strip(top: Boolean): IntArray {
            val n = 48; val deep = 4; val r = IntArray(n * deep)
            var c = 0
            for (i in 0 until n) for (j in 0 until deep) {
                val along = (i + .5f) / n; val across = (j + .5f) / deep * .03f
                val x = ((if (top) along else across) * b.width).toInt().coerceIn(0, b.width - 1)
                val y = b.height - 1 - ((if (top) across else along) * b.height).toInt().coerceIn(0, b.height - 1)
                r[c++] = b.getPixel(x, y)
            }
            return r
        }
        fun one(px: IntArray): Pair<Int, Int> {
            val m = FloatArray(3)
            for (q in px) {
                m[0] += Color.red(q).toFloat()
                m[1] += Color.green(q).toFloat()
                m[2] += Color.blue(q).toFloat()
            }
            for (i in 0..2) m[i] /= px.size.toFloat()
            val far = px.count { hypot(hypot(Color.red(it) - m[0], Color.green(it) - m[1]), Color.blue(it) - m[2]) > 46 }
            val c = Color.rgb(m[0].toInt(), m[1].toInt(), m[2].toInt()) and 0xFFFFFF
            return (if (far < px.size * .16f) c else -1) to c
        }
        val l = one(strip(false)); val t = one(strip(true))
        return intArrayOf(l.first, t.first, l.second)
    }
}
