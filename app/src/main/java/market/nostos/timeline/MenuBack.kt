// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 NOSTOS, LLC

package market.nostos.timeline

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.text.LineBreaker
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import java.io.File
import kotlin.math.max
import kotlin.math.min

/**
 * The printing on a box that no picture exists for: its back always, made from the game's screenshots, description and
 * facts, and its front when the game has no cover. Drawn once, when a box is about to be shown, on the loader's thread.
 */
internal object BoxBack {
    private const val PAPER = 0xFF121211.toInt()
    private const val CREAM = 0xFFF2EFE9.toInt()
    private const val MUTED = 0xFF9A968E.toInt()

    @Volatile private var bold: Typeface? = null
    @Volatile private var medium: Typeface? = null

    fun fonts(ctx: Context) {
        if (bold != null) return
        medium = ctx.resources.getFont(R.font.space_grotesk_medium)
        bold = ctx.resources.getFont(R.font.space_grotesk_bold)
    }

    private fun pen(face: Typeface?, size: Float, ink: Int, track: Float = 0f) =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = face; textSize = size; color = ink; letterSpacing = track }

    private fun lines(s: CharSequence, p: TextPaint, w: Int, most: Int, air: Float = 1f): StaticLayout =
        StaticLayout.Builder.obtain(s, 0, s.length, p,
            max(1, w)).setMaxLines(max(1, most)).setEllipsize(TextUtils.TruncateAt.END)
            .setLineSpacing(0f, air).setBreakStrategy(LineBreaker.BREAK_STRATEGY_HIGH_QUALITY).setIncludePad(false).build()

    private fun Canvas.put(l: Layout, x: Float, y: Float) { save(); translate(x, y); l.draw(this); restore() }

    private fun read(f: File?): Bitmap? {
        if (f == null || !f.isFile) return null
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        if (o.outWidth <= 0) return null
        var s = 1
        while (max(o.outWidth, o.outHeight) / (s * 2) >= 900) s *= 2
        return BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = s })
    }

    /** The whole of [b] inside [box], against its top left. A small screenshot keeps its square pixels. */
    private fun Canvas.fit(b: Bitmap, box: RectF): RectF {
        val k = min(box.width() / b.width, box.height() / b.height)
        val at = RectF(box.left, box.top, box.left + b.width * k, box.top + b.height * k)
        drawBitmap(b, Rect(0, 0, b.width, b.height), at, Paint().apply { isFilterBitmap = b.width > 400 })
        return at
    }

    /** The band along the bottom: the system's name, on the system's own color, clear of what the case covers [under] it. */
    private fun Canvas.band(system: String, w: Float, h: Float, tall: Float, pad: Float, under: Float = 0f) {
        val color = ConsoleColor.of(system) ?: Ink.GoldArgb
        drawRect(0f, h - tall - under, w, h, Paint().apply { this.color = color })
        val lum = Color.red(color) * .3f + Color.green(color) * .59f + Color.blue(color) * .11f
        val p = pen(bold, tall * .46f, if (lum > 120) Color.BLACK else Color.WHITE)
        val name = TextUtils.ellipsize(Catalog.system(system)?.name ?: system, p, w - pad * 2,
            TextUtils.TruncateAt.END).toString()
        val f = p.fontMetrics
        drawText(name, pad, h - under - tall / 2 - (f.ascent + f.descent) / 2, p)
    }

    /** The front of a game with no cover: its name, a screenshot if there is one, and the system's band. */
    fun face(ctx: Context, x: Boxed, shot: File?): Bitmap {
        fonts(ctx)
        val sheet = Pack.of(x.g.system, .72f).ins
        val r = (sheet[2] / sheet[3]).coerceIn(.6f, 1.5f)
        val h = if (r < 1f) 1000 else (1000 / r).toInt()
        val w = (h * r).toInt()
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(PAPER)
        val pad = w * .07f
        val band = h * .10f
        var size = 88f
        var name: StaticLayout
        do { name = lines(x.g.title, pen(bold, size, CREAM, -.03f), (w - pad * 2).toInt(), 5, .95f); size -= 8f }
        while (size > 44f && (name.height > h * .40f || name.getEllipsisCount(name.lineCount - 1) > 0))
        c.put(name, pad, pad)
        read(shot)?.let { s ->
            val room = RectF(pad, pad + name.height + pad * .8f, w - pad, h - band - pad)
            if (room.height() > h * .2f) {
                val k = min(room.width() / s.width, room.height() / s.height)
                c.fit(s, RectF(pad, room.bottom - s.height * k, pad + s.width * k, room.bottom))
            }
            s.recycle()
        }
        c.band(x.g.system, w.toFloat(), h.toFloat(), band, pad)
        return Pics.upside(b, 1f)
    }

    /**
     * The back. [front] gives the box its shape. Every measure is in the stage's own pixels at the size the box is shown
     * when it is turned over, times [k], so the words are as large as any others on the screen.
     */
    fun make(ctx: Context, x: Boxed, front: File?, shots: List<File>, about: String, k: Float): Bitmap {
        fonts(ctx)
        val case = Pack.of(x.g.system, if (front != null) Pictures.ratio(front) else .72f)
        val ratio = case.ratio
        val tall = MenuScene.backHeight(ratio)
        val h = (tall * k).toInt()
        val w = (tall * ratio * k).toInt()
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(PAPER)
        val pad = 28 * k
        // The rim of a plastic case lies over the edge of its sleeve.
        val rim = if (case.k == 1 || case.k == 2) (.5f - case.ins[3] / case.h) * h else 0f
        val band = 40 * k + rim
        c.band(x.g.system, w.toFloat(), h.toFloat(), 40 * k, pad, rim)
        val facts = listOf("Year" to if (x.f.year > 0) "${x.f.year}" else "",
            "Players" to if (x.f.players > 0) "${x.f.players}" else "",
            "Kind" to x.f.genre, "Made by" to x.f.dev, "Published by" to x.f.pub.takeIf { it != x.f.dev }.orEmpty()).filter { it.second.isNotEmpty() }
        val pics = shots.take(if (ratio > 1.1f) 2 else 1).mapNotNull(::read)
        val foot = h - band - 20 * k
        if (ratio > 1.1f) {
            // A wide box: pictures down the left, words on the right.
            val left = if (pics.isEmpty()) pad else {
                val wide = w * .40f
                val each = (foot - pad - 14 * k * (pics.size - 1)) / pics.size
                var y = pad
                pics.forEach { p -> y = c.fit(p, RectF(pad, y, pad + wide, y + each)).bottom + 14 * k }
                pad + wide + 26 * k
            }
            words(c, facts, about, RectF(left, pad, w - pad, foot), k)
        } else {
            var y = pad
            pics.firstOrNull()?.let { p -> y = c.fit(p, RectF(pad, pad, w - pad, pad + h * .44f)).bottom + 20 * k }
            words(c, facts, about, RectF(pad, y, w - pad, foot), k)
        }
        pics.forEach { it.recycle() }
        return Pics.upside(b, 1f)
    }

    /** The facts in two columns along the bottom of [box], and the description in what is left above them. */
    private fun words(c: Canvas, facts: List<Pair<String, String>>, about: String, box: RectF, k: Float) {
        val col = (box.width() - 18 * k) / 2
        val small = pen(medium, 14 * k, MUTED)
        val big = pen(bold, 18 * k, CREAM)
        // A long name takes a row to itself.
        val rows = ArrayList<List<Pair<String, String>>>()
        for (f in facts) {
            val last = rows.lastOrNull()
            fun fits(q: Pair<String, String>) = big.measureText(q.second) <= col
            if (last != null && last.size == 1 && fits(last[0]) && fits(f)) rows[rows.size - 1] = last + f
                else rows += listOf(f)
        }
        val row = 46 * k
        var y = box.bottom - rows.size * row
        for (r in rows) {
            r.forEachIndexed { i, (name, value) ->
                val x = box.left + i * (col + 18 * k)
                val room = if (r.size == 1) box.width() else col
                c.drawText(name, x, y + 14 * k, small)
                c.drawText(TextUtils.ellipsize(value, big, room, TextUtils.TruncateAt.END).toString(), x, y + 35 * k, big)
            }
            y += row
        }
        val text = about.trim().ifEmpty {
            if (facts.size > 1) "" else "There are no details for this game yet. Settings, Scraper can fetch its description and pictures."
        }
        val room = box.height() - rows.size * row - (if (rows.isEmpty()) 0f else 14 * k)
        if (text.isEmpty() || room < 40 * k) return
        // As large as it can be and still fit whole, down to 16; longer than that, it is cut at the last whole line.
        var size = 20f
        while (true) {
            val p = pen(medium, size * k, CREAM)
            val all = lines(text, p, box.width().toInt(), Int.MAX_VALUE, 1.22f)
            if (all.height <= room) { c.put(all, box.left, box.top); return }
            if (size <= 16f) {
                val fit = (0 until all.lineCount).count { all.getLineBottom(it) <= room }
                c.put(lines(text, p, box.width().toInt(), fit, 1.22f), box.left, box.top)
                return
            }
            size -= 1f
        }
    }
}
