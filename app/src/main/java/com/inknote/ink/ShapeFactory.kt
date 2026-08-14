package com.inknote.ink

import com.inknote.model.InkPoint
import com.inknote.model.ShapeType
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Şekiller de nokta dizisine dönüştürülür; böylece silgi, undo ve
 * kalem türleri şekiller üzerinde de aynen çalışır.
 */
object ShapeFactory {

    fun build(type: ShapeType, sx: Float, sy: Float, ex: Float, ey: Float): List<InkPoint> {
        val l = min(sx, ex); val r = max(sx, ex)
        val t = min(sy, ey); val b = max(sy, ey)
        return when (type) {
            ShapeType.LINE -> line(sx, sy, ex, ey)
            ShapeType.ARROW -> arrow(sx, sy, ex, ey)
            ShapeType.RECT -> poly(listOf(l to t, r to t, r to b, l to b, l to t))
            ShapeType.ROUND_RECT -> roundRect(l, t, r, b)
            ShapeType.ELLIPSE -> ellipse((l + r) / 2f, (t + b) / 2f, (r - l) / 2f, (b - t) / 2f)
            ShapeType.TRIANGLE -> poly(listOf((l + r) / 2f to t, r to b, l to b, (l + r) / 2f to t))
            ShapeType.STAR -> star((l + r) / 2f, (t + b) / 2f, (r - l) / 2f, (b - t) / 2f)
        }
    }

    private fun pt(x: Float, y: Float) = InkPoint(x, y, 1f)

    private fun line(sx: Float, sy: Float, ex: Float, ey: Float): List<InkPoint> {
        val out = ArrayList<InkPoint>()
        val steps = max(2, (hypot(ex - sx, ey - sy) / 6f).toInt())
        for (i in 0..steps) {
            val f = i.toFloat() / steps
            out.add(pt(sx + (ex - sx) * f, sy + (ey - sy) * f))
        }
        return out
    }

    private fun arrow(sx: Float, sy: Float, ex: Float, ey: Float): List<InkPoint> {
        val out = ArrayList<InkPoint>(line(sx, sy, ex, ey))
        val ang = atan2(ey - sy, ex - sx)
        val head = max(18f, hypot(ex - sx, ey - sy) * 0.16f)
        val a1 = ang + (PI * 0.82).toFloat()
        val a2 = ang - (PI * 0.82).toFloat()
        out.addAll(line(ex, ey, ex + cos(a1) * head, ey + sin(a1) * head))
        out.addAll(line(ex + cos(a1) * head, ey + sin(a1) * head, ex, ey))
        out.addAll(line(ex, ey, ex + cos(a2) * head, ey + sin(a2) * head))
        return out
    }

    private fun poly(corners: List<Pair<Float, Float>>): List<InkPoint> {
        val out = ArrayList<InkPoint>()
        for (i in 0 until corners.size - 1) {
            out.addAll(line(corners[i].first, corners[i].second, corners[i + 1].first, corners[i + 1].second))
        }
        return out
    }

    private fun roundRect(l: Float, t: Float, r: Float, b: Float): List<InkPoint> {
        val rad = min(min(r - l, b - t) * 0.22f, 48f)
        val out = ArrayList<InkPoint>()
        out.addAll(line(l + rad, t, r - rad, t))
        out.addAll(arc(r - rad, t + rad, rad, -90f, 0f))
        out.addAll(line(r, t + rad, r, b - rad))
        out.addAll(arc(r - rad, b - rad, rad, 0f, 90f))
        out.addAll(line(r - rad, b, l + rad, b))
        out.addAll(arc(l + rad, b - rad, rad, 90f, 180f))
        out.addAll(line(l, b - rad, l, t + rad))
        out.addAll(arc(l + rad, t + rad, rad, 180f, 270f))
        return out
    }

    private fun arc(cx: Float, cy: Float, rad: Float, from: Float, to: Float): List<InkPoint> {
        val out = ArrayList<InkPoint>()
        val steps = 14
        for (i in 0..steps) {
            val a = Math.toRadians((from + (to - from) * i / steps).toDouble())
            out.add(pt(cx + (cos(a) * rad).toFloat(), cy + (sin(a) * rad).toFloat()))
        }
        return out
    }

    private fun ellipse(cx: Float, cy: Float, rx: Float, ry: Float): List<InkPoint> {
        val out = ArrayList<InkPoint>()
        val steps = max(24, ((rx + ry) / 3f).toInt().coerceAtMost(180))
        for (i in 0..steps) {
            val a = 2.0 * PI * i / steps
            out.add(pt(cx + (cos(a) * rx).toFloat(), cy + (sin(a) * ry).toFloat()))
        }
        return out
    }

    private fun star(cx: Float, cy: Float, rx: Float, ry: Float): List<InkPoint> {
        val corners = ArrayList<Pair<Float, Float>>()
        val arms = 5
        for (i in 0..arms * 2) {
            val outer = i % 2 == 0
            val a = -PI / 2 + PI * i / arms
            val fx = if (outer) rx else rx * 0.42f
            val fy = if (outer) ry else ry * 0.42f
            corners.add((cx + (cos(a) * fx).toFloat()) to (cy + (sin(a) * fy).toFloat()))
        }
        return poly(corners)
    }
}
