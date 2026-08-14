package com.inknote.ink

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.util.LruCache
import com.inknote.model.InkPoint
import com.inknote.model.PenType
import com.inknote.model.Stroke
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * Tüm kalem türlerini çizen motor.
 *
 * Sabit kalınlıklı kalemler (jel, liner, keçeli, fosforlu) STROKE paint ile,
 * basınca duyarlı kalemler (kurşun, tükenmez, dolma, fırça, pastel) ise
 * "şerit" (ribbon) poligonu doldurularak çizilir.
 */
object StrokeRenderer {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pathCache = object : LruCache<String, Path>(1200) {}

    private var crayonShader: BitmapShader? = null
    private val shaderMatrix = android.graphics.Matrix()

    /** Tamamlanmış bir çizgide üretilecek karakalem izi sayısı üst sınırı. */
    private const val MAX_TICKS = 12000f
    /** Çizim sürerken geçerli olan, daha düşük sınır (her karede yeniden üretilir). */
    private const val MAX_TICKS_LIVE = 1400f

    fun invalidate(strokeId: String) {
        pathCache.remove(strokeId)
        // karakalemin tırnak izi yolları
        pathCache.remove("$strokeId~t0")
        pathCache.remove("$strokeId~t1")
        pathCache.remove("$strokeId~t2")
    }
    fun clearCache() = pathCache.evictAll()

    /**
     * Kullanıcının ayarlayabileceği yazma yumuşatma seviyesi (0-3).
     * 0 = ham/titrek ama en sadık çizgi, 3 = en akıcı ama ince detayı en çok eriten.
     * Tüm kalemler bu ayarı kullanır; değiştirildiğinde önbellek temizlenmelidir.
     */
    var smoothingLevel: Int = 1

    // ------------------------------------------------------------------ doku

    private fun noiseBitmap(
        seed: Int, density: Float, dotAlpha: Int, size: Int = 96,
        dotMinAlphaFrac: Float = 0.35f, radiusMin: Float = 0.5f, radiusMax: Float = 1.4f
    ): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ALPHA_8)
        val c = Canvas(bmp)
        c.drawColor(Color.TRANSPARENT)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val rnd = Random(seed)
        val count = (size * size * density).toInt()
        repeat(count) {
            val range = 1f - dotMinAlphaFrac
            p.alpha = (dotAlpha * (dotMinAlphaFrac + rnd.nextFloat() * range)).toInt().coerceIn(0, 255)
            val radius = radiusMin + rnd.nextFloat() * (radiusMax - radiusMin)
            c.drawCircle(rnd.nextFloat() * size, rnd.nextFloat() * size, radius, p)
        }
        return bmp
    }

    /**
     * Pastel dokusunu ekran ölçeğine oturtur; stroke id'sinden gelen dönme ve
     * kaydırma sayesinde üst üste binen çizgiler aynı deseni tekrarlamaz ve
     * doku eksenlere paralel döşenmediği için tekrar gözle fark edilmez.
     */
    private fun applyGrainMatrix(shader: BitmapShader, scale: Float, baseWidth: Float, seed: Int) {
        val blobOnScreen = (baseWidth * scale * 0.55f).coerceIn(1.5f, 9f)
        val k = (blobOnScreen / 8f) / scale.coerceIn(0.05f, 20f)
        shaderMatrix.setScale(k, k)
        shaderMatrix.postRotate((seed % 360).toFloat())
        shaderMatrix.postTranslate((seed and 0x3F).toFloat(), ((seed shr 6) and 0x3F).toFloat())
        shader.setLocalMatrix(shaderMatrix)
    }

    private fun crayon(): BitmapShader {
        crayonShader?.let { return it }
        val s = BitmapShader(noiseBitmap(23, 0.20f, 255, 128), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        crayonShader = s
        return s
    }

    // ------------------------------------------------------------- genişlik

    /** Bir noktadaki fiziksel kalem genişliği. */
    fun widthAt(pen: PenType, base: Float, pt: InkPoint, speed: Float): Float = when (pen) {
        PenType.PENCIL -> base * (0.6f + 0.55f * pt.p) * (1f + pt.tilt * 0.35f)
        PenType.BALLPOINT -> base * (0.75f + 0.45f * pt.p)
        PenType.FOUNTAIN -> {
            val v = (speed / 2.6f).coerceIn(0f, 1f)
            base * (0.35f + 1.05f * pt.p) * (1.25f - 0.55f * v)
        }
        PenType.BRUSH -> base * (0.18f + 1.25f * pt.p * pt.p)
        PenType.CRAYON -> base * (0.55f + 0.7f * pt.p)
        else -> base
    }

    private fun isRibbonPen(pen: PenType) = when (pen) {
        PenType.PENCIL, PenType.BALLPOINT, PenType.FOUNTAIN, PenType.BRUSH, PenType.CRAYON -> true
        else -> false
    }

    fun isHighlighter(pen: PenType) = pen == PenType.HIGHLIGHTER

    // --------------------------------------------------------------- çizim

    fun draw(canvas: Canvas, s: Stroke, scale: Float, live: Boolean = false) {
        if (s.points.isEmpty()) return
        val pts = s.points

        if (pts.size == 1) {
            val w = widthAt(s.pen, s.baseWidth, pts[0], 0f)
            paint.reset(); paint.isAntiAlias = true
            paint.style = Paint.Style.FILL
            paint.color = s.color
            if (isHighlighter(s.pen)) paint.alpha = 92
            if (s.pen == PenType.PENCIL) paint.alpha = 225
            canvas.drawCircle(pts[0].x, pts[0].y, max(w / 2f, 0.6f), paint)
            return
        }

        val key = if (live) null else s.id
        if (isRibbonPen(s.pen)) drawRibbon(canvas, s, key, scale)
        else drawLine(canvas, s, key)
    }

    private fun drawLine(canvas: Canvas, s: Stroke, key: String?) {
        val path = key?.let { pathCache.get(it) } ?: buildSmoothPath(smooth(s.points, smoothingLevel)).also {
            if (key != null) pathCache.put(key, it)
        }
        paint.reset(); paint.isAntiAlias = true
        paint.style = Paint.Style.STROKE
        paint.strokeJoin = Paint.Join.ROUND
        paint.color = s.color
        paint.strokeWidth = s.baseWidth

        when (s.pen) {
            PenType.HIGHLIGHTER -> {
                paint.strokeCap = Paint.Cap.SQUARE
                paint.alpha = 92
            }
            PenType.MARKER -> {
                paint.strokeCap = Paint.Cap.ROUND
                paint.alpha = 232
            }
            PenType.DASHED -> {
                paint.strokeCap = Paint.Cap.BUTT
                paint.pathEffect = DashPathEffect(
                    floatArrayOf(s.baseWidth * 4f, s.baseWidth * 3.2f), 0f
                )
            }
            else -> paint.strokeCap = Paint.Cap.ROUND
        }
        canvas.drawPath(path, paint)
    }

    private fun drawRibbon(canvas: Canvas, s: Stroke, key: String?, scale: Float) {
        val path = key?.let { pathCache.get(it) } ?: buildRibbonPath(s).also {
            if (key != null) pathCache.put(key, it)
        }
        paint.reset(); paint.isAntiAlias = true
        paint.style = Paint.Style.FILL
        paint.color = s.color

        when (s.pen) {
            PenType.PENCIL -> {
                drawPencil(canvas, s, path, key, scale)
                return
            }
            PenType.CRAYON -> {
                val sh = crayon()
                applyGrainMatrix(sh, scale, s.baseWidth, s.id.hashCode())
                paint.shader = sh
                paint.alpha = 238
            }
            PenType.BALLPOINT -> paint.alpha = 248
            else -> {}
        }
        canvas.drawPath(path, paint)
        paint.shader = null
    }

    /** Tırnak izlerinin üç koyuluk bandı. */
    private val TICK_ALPHAS = intArrayOf(110, 185, 245)

    /**
     * Karakalem. Grafit, kağıda çizgi yönüne DİK kısa tırnak izleri hâlinde
     * bırakılır — gerçek kurşun kalemin yakından görünüşü budur. Doku bu yüzden
     * bir kaplama (shader) ile değil, çizginin kendi yönünü takip eden
     * geometriyle üretilir; kaplama döndürülemediği için o yolla bu görünüm elde edilemez.
     *
     * 1) Açık gri gövde — izlerin arasını bağlayan omurga. Alfası çizginin
     *    EKRANDAKİ kalınlığına göre değişir: normal yazı boyutunda tek tek izler
     *    zaten seçilemeyeceği için gövde baskındır ve çizgi dolu/okunaklı çıkar;
     *    yakınlaşınca gövde geri çekilir, izler öne çıkar.
     * 2) Üç koyuluk bandında tırnak izleri — her biri tek bir Path'te toplanıp
     *    tek çağrıda çizilir, böylece binlerce iz olsa da maliyet üç çizimdir.
     */
    private fun drawPencil(canvas: Canvas, s: Stroke, path: Path, key: String?, scale: Float) {
        val widthOnScreen = s.baseWidth * scale

        val f = ((widthOnScreen - 4f) / 14f).coerceIn(0f, 1f)
        paint.alpha = (150 + (34 - 150) * f).toInt().coerceIn(0, 255)
        canvas.drawPath(path, paint)

        val ticks = pencilTicks(s, key)

        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        // Dünya biriminde kalınlık: tuval zaten ölçekli olduğu için izler
        // yakınlaşınca gerçek kalemdeki gibi büyür.
        paint.strokeWidth = max(s.baseWidth * 0.11f, 0.12f)
        for (i in 0..2) {
            paint.alpha = TICK_ALPHAS[i]
            canvas.drawPath(ticks[i], paint)
        }
        paint.style = Paint.Style.FILL
    }

    /**
     * Üç koyuluk bandındaki tırnak izi yolları; önbellekten gelir veya üretilir.
     *
     * Çizim sürerken (key == null) çizgi her karede yeniden üretilir, bu yüzden
     * iz sayısı daha düşük tutulur — uzun bir sürüklemede kare hızı düşmesin.
     * Kalem kalkınca çizgi bir kez tam yoğunlukta üretilip önbelleğe alınır;
     * normal yazı boyutunda aradaki fark gözle seçilmez.
     */
    private fun pencilTicks(s: Stroke, key: String?): Array<Path> {
        if (key == null) return buildPencilTicks(s, MAX_TICKS_LIVE)

        val c0 = pathCache.get("$key~t0")
        val c1 = pathCache.get("$key~t1")
        val c2 = pathCache.get("$key~t2")
        if (c0 != null && c1 != null && c2 != null) return arrayOf(c0, c1, c2)

        val built = buildPencilTicks(s, MAX_TICKS)
        pathCache.put("$key~t0", built[0])
        pathCache.put("$key~t1", built[1])
        pathCache.put("$key~t2", built[2])
        return built
    }

    /**
     * Çizgi boyunca ilerleyip, her adımda çizgiyi enine kesen kısa bir iz üretir.
     * İzin iki ucu bağımsız değiştiği için kimi iz kenardan taşar (tırtıklı kenar),
     * kimi ortada kalır. Yol boyunca yavaş değişen bir dalga, gerçek kalemdeki gibi
     * koyu ve açık bölgeler oluşturur. Tümü stroke id'siyle tohumlandığı için sonuç
     * her çizimde aynıdır — önbellek ve dışa aktarma tutarlı kalır.
     */
    private fun buildPencilTicks(s: Stroke, maxTicks: Float): Array<Path> {
        val out = arrayOf(Path(), Path(), Path())
        val pts = smooth(s.points, smoothingLevel)
        val n = pts.size
        if (n < 2) return out

        val widths = computeWidths(s, pts, 1f)
        val rnd = Random(s.id.hashCode())
        val bias = (rnd.nextFloat() - 0.5f) * 0.7f          // kalemin tutuş açısı
        val ph1 = rnd.nextFloat() * 6.283f
        val ph2 = rnd.nextFloat() * 6.283f

        // Aşırı uzun çizgilerde iz sayısını sınırla: adım aralığını büyüterek
        // görünümü bozmadan üst sınırın altında kal.
        var total = 0f
        for (i in 0 until n - 1) total += hypot(pts[i + 1].x - pts[i].x, pts[i + 1].y - pts[i].y)
        val minStep = max(0.35f, total / maxTicks)

        var acc = 0f
        var travelled = 0f
        for (i in 0 until n - 1) {
            val a = pts[i]; val b = pts[i + 1]
            val segLen = hypot(b.x - a.x, b.y - a.y)
            if (segLen < 1e-4f) continue
            val dx = (b.x - a.x) / segLen
            val dy = (b.y - a.y) / segLen
            val w = widths[i]
            val step = max(minStep, w * 0.10f)

            var t = acc
            while (t < segLen) {
                val cx = a.x + dx * t
                val cy = a.y + dy * t

                val ang = bias + (rnd.nextFloat() - 0.5f) * 0.30f
                val ca = kotlin.math.cos(ang)
                val sa = kotlin.math.sin(ang)
                // Çizgiye dik birim vektör, tutuş açısı kadar döndürülmüş
                val px = -dy * ca - dx * sa
                val py = dx * ca - dy * sa

                val e1 = -w / 2f * (0.45f + rnd.nextFloat() * 0.60f)
                val e2 = w / 2f * (0.45f + rnd.nextFloat() * 0.60f)
                val jx = dx * (rnd.nextFloat() - 0.5f) * step * 1.4f
                val jy = dy * (rnd.nextFloat() - 0.5f) * step * 1.4f

                // Bölgesel koyuluk dalgası: tepede koyu, çukurda açık izler ağır basar
                val zone = 0.5f + 0.5f * (
                        0.62f * kotlin.math.sin(travelled / (w * 5.5f) + ph1) +
                                0.38f * kotlin.math.sin(travelled / (w * 1.9f) + ph2)
                        )
                val pick = rnd.nextFloat() * 0.65f + zone * 0.35f
                val band = if (pick < 0.34f) 0 else if (pick < 0.68f) 1 else 2

                out[band].moveTo(cx + px * e1 + jx, cy + py * e1 + jy)
                out[band].lineTo(cx + px * e2 + jx, cy + py * e2 + jy)

                val adv = step * (0.75f + rnd.nextFloat() * 0.5f)
                t += adv
                travelled += adv
            }
            acc = t - segLen
        }
        return out
    }

    // ------------------------------------------------------------ yol inşa

    /** Orta nokta + quadratic bezier ile yumuşatılmış sabit kalınlık yolu. */
    fun buildSmoothPath(points: List<InkPoint>): Path {
        val p = Path()
        if (points.isEmpty()) return p
        p.moveTo(points[0].x, points[0].y)
        if (points.size == 2) { p.lineTo(points[1].x, points[1].y); return p }
        for (i in 1 until points.size - 1) {
            val a = points[i]; val b = points[i + 1]
            p.quadTo(a.x, a.y, (a.x + b.x) / 2f, (a.y + b.y) / 2f)
        }
        val last = points.last()
        p.lineTo(last.x, last.y)
        return p
    }

    /**
     * Her noktadaki çizgi genişliği: basınç/hız/eğim etkisi, kurşun kalem ve
     * pastelde küçük deterministik kenar titreşimi, uçlarda incelme.
     * Şerit gövdesi ile karakalemin tırnak izleri aynı genişliği kullanmalı,
     * bu yüzden hesap tek yerde toplanmıştır.
     */
    private fun computeWidths(s: Stroke, pts: List<InkPoint>, widthScale: Float): FloatArray {
        val n = pts.size
        val widths = FloatArray(n)
        val edgeJitter = s.pen == PenType.PENCIL || s.pen == PenType.CRAYON
        val rnd = if (edgeJitter) Random(s.id.hashCode()) else null
        for (i in 0 until n) {
            val speed = if (i == 0) 0f else hypot(pts[i].x - pts[i - 1].x, pts[i].y - pts[i - 1].y)
            var w = widthAt(s.pen, s.baseWidth, pts[i], speed) * widthScale
            if (rnd != null) w *= 0.92f + rnd.nextFloat() * 0.16f
            widths[i] = max(w, 0.35f)
        }
        // uçlarda incelme (kalemin kağıda değme/kalkma hissi)
        val taper = min(6, n / 3)
        for (i in 0 until taper) {
            val f = 0.35f + 0.65f * (i.toFloat() / taper)
            widths[i] *= f
            widths[n - 1 - i] *= f
        }
        return widths
    }

    /**
     * Basınca göre genişleyen "şerit" poligonu.
     * @param widthScale tüm genişlikleri ölçekler; karakalemin kenar dokusu için
     *   gövdeden biraz geniş ikinci bir yol üretmekte kullanılır.
     */
    fun buildRibbonPath(s: Stroke, widthScale: Float = 1f): Path {
        val src = s.points
        val pts = smooth(src, smoothingLevel)
        val n = pts.size
        val path = Path()
        if (n < 2) return path

        val widths = computeWidths(s, pts, widthScale)

        val leftX = FloatArray(n); val leftY = FloatArray(n)
        val rightX = FloatArray(n); val rightY = FloatArray(n)
        for (i in 0 until n) {
            val prev = pts[max(i - 1, 0)]
            val next = pts[min(i + 1, n - 1)]
            var dx = next.x - prev.x
            var dy = next.y - prev.y
            val len = hypot(dx, dy)
            if (len < 1e-4f) { dx = 1f; dy = 0f } else { dx /= len; dy /= len }
            val nx = -dy; val ny = dx
            val h = widths[i] / 2f
            leftX[i] = pts[i].x + nx * h; leftY[i] = pts[i].y + ny * h
            rightX[i] = pts[i].x - nx * h; rightY[i] = pts[i].y - ny * h
        }

        path.moveTo(leftX[0], leftY[0])
        for (i in 1 until n) {
            val mx = (leftX[i - 1] + leftX[i]) / 2f
            val my = (leftY[i - 1] + leftY[i]) / 2f
            path.quadTo(leftX[i - 1], leftY[i - 1], mx, my)
        }
        path.lineTo(leftX[n - 1], leftY[n - 1])
        path.lineTo(rightX[n - 1], rightY[n - 1])
        for (i in n - 2 downTo 0) {
            val mx = (rightX[i + 1] + rightX[i]) / 2f
            val my = (rightY[i + 1] + rightY[i]) / 2f
            path.quadTo(rightX[i + 1], rightY[i + 1], mx, my)
        }
        path.lineTo(rightX[0], rightY[0])
        path.close()
        return path
    }

    /**
     * Titremeyi azaltan hareketli ortalama. `passes` kaç kez üst üste
     * uygulanacağını belirler: 0 = ham çizgi (titrek ama en sadık),
     * 1 = hafif yumuşatma (varsayılan benzeri), 2-3 = daha akıcı ama
     * ince detayları biraz daha fazla eriten çizgi.
     */
    fun smooth(points: List<InkPoint>, passes: Int = 1): List<InkPoint> {
        if (points.size < 4 || passes <= 0) return points
        var current = points
        repeat(passes) {
            val out = ArrayList<InkPoint>(current.size)
            out.add(current.first())
            for (i in 1 until current.size - 1) {
                val a = current[i - 1]; val b = current[i]; val c = current[i + 1]
                out.add(
                    InkPoint(
                        x = (a.x + b.x * 2f + c.x) / 4f,
                        y = (a.y + b.y * 2f + c.y) / 4f,
                        p = (a.p + b.p * 2f + c.p) / 4f,
                        tilt = b.tilt,
                        t = b.t
                    )
                )
            }
            out.add(current.last())
            current = out
        }
        return current
    }

    /** Nokta -> çizgi mesafesi (silgi ve seçim testleri için). */
    fun distanceToStroke(s: Stroke, x: Float, y: Float): Float {
        var best = Float.MAX_VALUE
        val pts = s.points
        if (pts.isEmpty()) return best
        if (pts.size == 1) return hypot(pts[0].x - x, pts[0].y - y)
        for (i in 0 until pts.size - 1) {
            val d = pointSegDistance(x, y, pts[i].x, pts[i].y, pts[i + 1].x, pts[i + 1].y)
            if (d < best) best = d
        }
        return best
    }

    fun pointSegDistance(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
        val vx = bx - ax; val vy = by - ay
        val wx = px - ax; val wy = py - ay
        val len2 = vx * vx + vy * vy
        if (len2 < 1e-6f) return hypot(wx, wy)
        var t = (wx * vx + wy * vy) / len2
        t = t.coerceIn(0f, 1f)
        return hypot(px - (ax + vx * t), py - (ay + vy * t))
    }

    fun approxEquals(a: Float, b: Float, eps: Float = 0.001f) = abs(a - b) < eps
}
