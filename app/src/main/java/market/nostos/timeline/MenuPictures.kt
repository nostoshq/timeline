// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 NOSTOS, LLC

package market.nostos.timeline

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.Log
import java.io.File
import java.io.InputStream
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Where a console's picture is read from: a file of the player's, or one that comes with the app. */
internal class PictureSource(val name: String, val open: (Context) -> InputStream)

/**
 * Console pictures beyond the ones that come prepared: a PNG with a transparent background, named after the system's
 * folder ("psp.png"), in ROMs/_timeline/consoles on the card or in assets/menus/consoles in the source. Home draws a console
 * first as lines and then as its photograph, inside an exact outline, so besides the photograph it needs those two things.
 * Both are worked out here from the picture alone, in the form the prepared ones have: red the drawn lines, green how far
 * a point is inside (above one half) or outside the outline, a step of 1/26 for each pixel.
 */
internal object MenuPictures {
    private const val LONG = 960                        // the long side of the console itself
    private const val PAD = 26                          // and the air left around it for the outline
    const val FOLDER = "consoles"

    /** Every picture there is, the player's own (in [FOLDER] of [data], Timeline's folder on the card) before one in the app. */
    fun all(ctx: Context, data: File): Map<String, PictureSource> {
        val out = HashMap<String, PictureSource>()
        val known = Catalog.systems.map { it.id }.toSet()
        fun id(name: String) = name.takeIf { it.endsWith(".png", true) }?.dropLast(4)?.lowercase()?.takeIf { it in known }
        runCatching {
            ctx.assets.list("menus/consoles").orEmpty().forEach { n ->
                id(n)?.let { out[it] = PictureSource(n) { c -> c.assets.open("menus/consoles/$n") } }
            }
            File(data, FOLDER).listFiles().orEmpty().forEach { f ->
                id(f.name)?.let { out[it] = PictureSource(f.path) { f.inputStream() } }
            }
        }.onFailure { Log.w("Menus", "console pictures: $it") }
        return out
    }

    private class Made(val name: String, val photo: Bitmap, val lines: Bitmap)
    private var last: Made? = null                      // the photograph and its lines are asked for one after the other

    fun photo(ctx: Context, s: PictureSource): Bitmap? = made(ctx, s)?.photo?.let {
        it.copy(Bitmap.Config.ARGB_8888, false)
    }
    fun lines(ctx: Context, s: PictureSource): Bitmap? = made(ctx, s)?.lines?.let { last = null; it }

    private fun made(ctx: Context, s: PictureSource): Made? {
        last?.takeIf { it.name == s.name }?.let { return it }
        val bytes = s.open(ctx).use { it.readBytes() }
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        if (o.outWidth <= 0) return null
        o.inJustDecodeBounds = false
        o.inSampleSize = 1
        while (max(o.outWidth, o.outHeight) / (o.inSampleSize * 2) >= LONG) o.inSampleSize *= 2
        val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o) ?: return null
        val k = LONG / max(raw.width, raw.height).toFloat()
        val w = Math.round(raw.width * k) + PAD * 2
        val h = Math.round(raw.height * k) + PAD * 2
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        // On its head, as the shaders read it.
        Canvas(b).apply { scale(1f, -1f, w / 2f, h / 2f) }
            .drawBitmap(raw, null, RectF(PAD.toFloat(), PAD.toFloat(), (w - PAD).toFloat(), (h - PAD).toFloat()),
                Paint(Paint.FILTER_BITMAP_FLAG))
        raw.recycle()
        val px = IntArray(w * h)
        b.getPixels(px, 0, w, 0, 0, w, h)
        val shape = Shape.of(px, w, h)
        val photo = Bitmap.createBitmap(shape.color, w, h, Bitmap.Config.ARGB_8888)
        val map = Bitmap.createBitmap(shape.map(), w, h, Bitmap.Config.ARGB_8888)
        b.recycle()
        return Made(s.name, photo, map).also { last = it }
    }

    /** What is worked out from the pixels: nothing of Android's, so it is tested without a device. */
    class Shape(val w: Int, val h: Int, val color: IntArray, val inside: FloatArray) {
        /** The lines and the distance, packed the way console.frag reads them. */
        fun map(): IntArray {
            val ink = ink()
            return IntArray(w * h) { i ->
                val r = (ink[i] * 255).toInt().coerceIn(0, 255)
                val g = ((inside[i] / 26f + .5f) * 255).toInt().coerceIn(0, 255)
                (0xFF shl 24) or (r shl 16) or (g shl 8)
            }
        }

        /** Dark lines along the picture's own edges: a narrow blur less a wider one, against how busy that part is. */
        private fun ink(): FloatArray {
            val l = FloatArray(w * h) { i ->
                val c = color[i]
                sqrt(((c shr 16 and 255) * .3f + (c shr 8 and 255) * .59f + (c and 255) * .11f) / 255f)
            }
            val fine = blur(l, w, h, 1.2f)
            val wide = blur(l, w, h, 2.2f)
            val far = blur(l, w, h, 14f)
            val busy = blur(FloatArray(l.size) { (l[it] - far[it]).let { d -> d * d } }, w, h, 14f)
            return FloatArray(l.size) { i ->
                val d = (wide[i] - fine[i]) / (sqrt(busy[i]) * .22f + .03f)
                smooth(.10f, .34f, d) * smooth(2f, 6f, inside[i])
            }
        }

        companion object {
            private fun smooth(a: Float, b: Float, x: Float): Float {
                val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
                return t * t * (3 - 2 * t)
            }

            /** [px]: the picture, with its transparency. Each pixel outside takes the color of the nearest one inside. */
            fun of(px: IntArray, w: Int, h: Int): Shape {
                // The scissors' wobble is smoothed away before the outline is measured.
                val soft = blur(FloatArray(px.size) { (px[it] ushr 24) / 255f }, w, h, 1.6f)
                val solid = BooleanArray(px.size) { soft[it] > .5f }
                val toIn = near(solid, w, h, true)
                val toOut = near(solid, w, h, false)
                val inside = FloatArray(px.size) { i ->
                    if (solid[i]) dist(i, toOut[i], w) - .5f else .5f - dist(i, toIn[i], w)
                }
                // Color from well inside the edge, where none of the old background is mixed into it.
                val core = BooleanArray(px.size) { solid[it] && inside[it] > 2.5f && px[it] ushr 24 > 250 }
                val from = near(core, w, h, true)
                val color = IntArray(px.size) { i -> (if (core[i] || from[i] < 0) px[i] else px[from[i]]) or (0xFF shl 24) }
                return Shape(w, h, color, inside)
            }

            private fun dist(i: Int, j: Int, w: Int): Float {
                if (j < 0) return 99f
                val dx = (i % w - j % w).toFloat(); val dy = (i / w - j / w).toFloat()
                return sqrt(dx * dx + dy * dy)
            }

            /**
             * The nearest pixel whose [m] is [want], for every pixel: two sweeps that hand the answer from neighbor to
             * neighbor.
             */
            private fun near(m: BooleanArray, w: Int, h: Int, want: Boolean): IntArray {
                val at = IntArray(w * h) { if (m[it] == want) it else -1 }
                fun take(i: Int, j: Int) {
                    val c = at[j]
                    if (c >= 0 && (at[i] < 0 || dist(i, c, w) < dist(i, at[i], w))) at[i] = c
                }
                for (y in 0 until h) {
                    for (x in 0 until w) {
                        val i = y * w + x
                        if (x > 0) take(i, i - 1)
                        if (y > 0) { take(i, i - w); if (x > 0) take(i, i - w - 1); if (x < w - 1) take(i, i - w + 1) }
                    }
                    for (x in w - 2 downTo 0) take(y * w + x, y * w + x + 1)
                }
                for (y in h - 1 downTo 0) {
                    for (x in w - 1 downTo 0) {
                        val i = y * w + x
                        if (x < w - 1) take(i, i + 1)
                        if (y < h - 1) { take(i, i + w); if (x > 0) take(i, i + w - 1); if (x < w - 1) take(i, i + w + 1) }
                    }
                    for (x in 1 until w) take(y * w + x, y * w + x - 1)
                }
                return at
            }

            /** A Gaussian blur of [s] pixels, across and then down. The edge of the picture is carried on past itself. */
            private fun blur(a: FloatArray, w: Int, h: Int, s: Float): FloatArray {
                val n = min(40, max(1, (s * 2.6f).toInt()))
                val g = FloatArray(n + 1) { exp(-it * it / (2 * s * s)) }
                val sum = g[0] + 2 * g.drop(1).sum()
                for (i in g.indices) g[i] /= sum
                val t = FloatArray(a.size); val out = FloatArray(a.size)
                for (y in 0 until h) for (x in 0 until w) {
                    var v = 0f
                    for (d in -n..n) v += a[y * w + (x + d).coerceIn(0, w - 1)] * g[abs(d)]
                    t[y * w + x] = v
                }
                for (y in 0 until h) for (x in 0 until w) {
                    var v = 0f
                    for (d in -n..n) v += t[(y + d).coerceIn(0, h - 1) * w + x] * g[abs(d)]
                    out[y * w + x] = v
                }
                return out
            }
        }
    }
}
