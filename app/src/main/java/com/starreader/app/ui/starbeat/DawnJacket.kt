package com.starreader.app.ui.starbeat

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import kotlin.math.sin

/** 400 × 400 screen print. The centre strip is also the panoramic crop on wide displays. */
internal class DawnJacket(private val accent: Int) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val sky = LinearGradient(0f, 46f, 0f, 259f,
        intArrayOf(0xff14276b.toInt(), 0xff437dd9.toInt(), 0xff9adbec.toInt(),
            0xffffbc99.toInt(), 0xffff6352.toInt()),
        floatArrayOf(0f, .42f, .62f, .78f, 1f), Shader.TileMode.CLAMP)
    private val ink = 0xff0d1b39.toInt()
    private val cream = 0xfffff5c8.toInt()
    private val red = 0xffff5a38.toInt()

    fun draw(c: Canvas, phase: Float) {
        paint.style = Paint.Style.FILL
        paint.alpha = 255
        paint.shader = sky
        c.drawRect(0f, 0f, 400f, 400f, paint)
        paint.shader = null
        paint.color = cream
        c.drawCircle(274f, 195f, 58f, paint)
        for (i in 0..7) {
            paint.color = if (i < 4) 0xffffc2a7.toInt() else 0xffff997f.toInt()
            c.drawRect(212f, 206f+i*6, 337f, 207f+i*6+i*.55f, paint)
        }
        // Streaks of cloud and the two thin vapour trails.
        paint.color = 0xbafff4df.toInt()
        for (i in 0..21) {
            val x = (i * 313 % 420) - 25f + sin(phase * 6.283f) * 4
            val y = 155f + i * 173 % 64
            path.rewind()
            path.moveTo(x, y)
            path.lineTo(x+25, y-1-i%3)
            path.lineTo(x+65+i%6*11, y)
            c.drawPath(path, paint)
        }
        paint.strokeWidth = 1.6f
        c.drawLine(11f, 192f, 383f, 24f, paint)
        paint.strokeWidth = .45f
        c.drawLine(11f, 195f, 383f, 27f, paint)
        // Distant ridge, two layers of buildings and a broadcast tower.
        for (j in 0..1) {
            paint.color = if (j == 0) 0xff8175a2.toInt() else 0xff384e86.toInt()
            path.rewind()
            path.moveTo(0f, 270f)
            for (i in 0..50) path.lineTo(i * 8f, 220f + 11*j + sin(i * .3f+j*4)*8 + i*37%9)
            path.lineTo(400f, 270f)
            c.drawPath(path, paint)
        }
        for (j in 0..1) {
            val tint = if (j == 0) 0xff253e78.toInt() else ink
            val width = 7f + j * 6
            for (i in 0..(400 / width).toInt()) {
                val x = i * width
                val y = 246f + j * 14 - (i * 337 + j * 53) % 27
                paint.color = tint
                c.drawRect(x, y, x + width + .3f, 276f, paint)
                c.drawRect(x+2, y-3-i%3, x+4+i%4, y, paint)
                paint.color = if (i % 2 == 0) cream else accent
                for (k in 0..i%3) c.drawRect(x+2, y+3+k*4, x+4, y+4+k*4, paint)
            }
        }
        paint.color = ink
        c.drawRect(0f, 275f, 400f, 400f, paint)
        c.drawRect(324f, 202f, 328f, 251f, paint)
        c.drawRect(321f, 203f, 331f, 207f, paint)
        c.drawRect(325.5f, 168f, 326.5f, 203f, paint)
        paint.color = red
        c.drawCircle(326f, 168f, 1.5f, paint)
        // Overhead lines. Off-centre silhouettes remain visible on either side of the lanes.
        paint.color = ink
        c.drawRect(58f, 105f, 64f, 286f, paint)
        for (i in 0..2) {
            val y = 111f + i * 17
            c.drawRect(37f, y, 84f, y+2.8f, paint)
            c.drawRect(50f, y+3, 55f, y+10, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = if (i == 0) 1.5f else .9f
            path.rewind()
            path.moveTo(-1f, y-16+i*4)
            path.lineTo(40f, y)
            path.quadTo(191f, y+75-i*4, 419f, y-66+i*6)
            c.drawPath(path, paint)
            paint.style = Paint.Style.FILL
        }
        c.drawRect(64f, 156f, 76f, 175f, paint)
        paint.strokeWidth = 1.5f
        for (i in 0..4) {
            val x = 180f + i * 12 + sin(phase * 6.283f) * 7
            val y = 182f - i*5 + i*17%11
            c.drawLine(x-4, y-2, x, y, paint)
            c.drawLine(x, y, x+3, y-3, paint)
        }
        // A passing local train.
        c.save()
        c.translate(phase * 690f - 280f, 0f)
        for (car in 0..2) {
            val x = car * 89f
            paint.color = cream
            c.drawRoundRect(x, 245f, x+87, 264f, 3f, 3f, paint)
            paint.color = red
            c.drawRect(x, 257f, x+87, 261f, paint)
            paint.color = ink
            for (i in 0..8) c.drawRect(x+3+i*9, 248f, x+10+i*9, 255f, paint)
        }
        c.restore()
        paint.color = ink
        c.drawRect(0f, 263f, 400f, 268f, paint)
        paint.color = 0xff344679.toInt()
        for (i in 0..26) c.drawRect(0f, 280f+i*4, 400f, 281f+i*4, paint)
    }
}
