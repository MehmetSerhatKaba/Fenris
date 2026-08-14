package com.inknote.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.LruCache
import com.inknote.model.PageDoc
import com.inknote.model.PdfLayer
import com.inknote.ink.StrokeRenderer
import java.io.File
import java.io.FileOutputStream
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * PDF sayfalarını gerektikçe bitmap'e çevirir ve bellekte tutar.
 * Zoom seviyesine göre "kalite kademesi" seçilir; böylece yakınlaşınca
 * PDF bulanıklaşmaz ama bellek de şişmez.
 */
object PdfCache {

    private val cache = object : LruCache<String, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 5).toInt()
    ) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    private fun bucket(scale: Float): Int = when {
        scale < 0.75f -> 1
        scale < 1.6f -> 2
        scale < 3f -> 4
        else -> 6
    }

    /** PDF'i uygulama içine kopyalar; SAF izni kaybolsa bile dosya erişilebilir kalır. */
    fun importToLocal(context: Context, uri: Uri): File? = try {
        val dir = File(context.filesDir, "inknote/pdf").apply { mkdirs() }
        val out = File(dir, "${System.currentTimeMillis()}_${uri.lastPathSegment?.substringAfterLast('/')?.take(40) ?: "doc"}.pdf")
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(out).use { input.copyTo(it) }
        }
        if (out.exists() && out.length() > 0) out else null
    } catch (e: Exception) { null }

    fun pageCount(path: String): Int = openRenderer(path)?.use { it.pageCount } ?: 0

    /** Sayfanın nokta cinsinden boyutu (72dpi). */
    fun pageSize(path: String, index: Int): Pair<Float, Float>? = try {
        openRenderer(path)?.use { r ->
            if (index >= r.pageCount) null
            else r.openPage(index).use { p -> p.width.toFloat() to p.height.toFloat() }
        }
    } catch (e: Exception) { null }

    /** PDF'in tüm sayfalarını dikey olarak dizip katman listesi üretir. */
    fun buildLayers(path: String, targetWidth: Float = 1240f, startY: Float = 0f): List<PdfLayer> {
        val count = pageCount(path)
        val out = ArrayList<PdfLayer>(count)
        var y = startY
        for (i in 0 until count) {
            val size = pageSize(path, i) ?: (612f to 792f)
            val h = targetWidth * (size.second / size.first)
            out.add(PdfLayer(uri = path, pageIndex = i, x = 0f, y = y, w = targetWidth, h = h))
            y += h + 40f
        }
        return out
    }

    fun bitmapFor(layer: PdfLayer, scale: Float): Bitmap? {
        val q = bucket(scale)
        val key = "${layer.uri}#${layer.pageIndex}#$q"
        cache.get(key)?.let { return it }
        return try {
            openRenderer(layer.uri)?.use { r ->
                if (layer.pageIndex >= r.pageCount) return null
                r.openPage(layer.pageIndex).use { page ->
                    val w = (layer.w * q).toInt().coerceIn(64, 4096)
                    val h = (layer.h * q).toInt().coerceIn(64, 4096)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    Canvas(bmp).drawColor(Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    cache.put(key, bmp)
                    bmp
                }
            }
        } catch (e: Exception) { null }
    }

    private fun openRenderer(path: String): PdfRenderer? = try {
        val f = File(path)
        if (!f.exists()) null
        else PdfRenderer(ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY))
    } catch (e: Exception) { null }

    fun clear() = cache.evictAll()

    /**
     * Sayfanın tüm içeriğini (çizgiler, metinler, gömülü PDF'ler) tek bir PDF
     * dosyasına dışa aktarır. İçerik dikey olarak A4 genişliğinde sayfalara bölünür.
     */
    fun exportPageToPdf(context: Context, doc: PageDoc, outFile: File, pageWidthPt: Int = 595, pageHeightPt: Int = 842): Boolean {
        return try {
            var bottom = 0f
            doc.strokes.forEach { it.ensureBounds(); if (it.maxY > bottom) bottom = it.maxY }
            doc.pdfs.forEach { if (it.y + it.h > bottom) bottom = it.y + it.h }
            doc.images.forEach { if (it.y + it.h > bottom) bottom = it.y + it.h }
            doc.texts.forEach { if (it.y + it.size * 2 > bottom) bottom = it.y + it.size * 2 }
            var right = 0f
            doc.strokes.forEach { if (it.maxX > right) right = it.maxX }
            doc.pdfs.forEach { if (it.x + it.w > right) right = it.x + it.w }
            doc.images.forEach { if (it.x + it.w > right) right = it.x + it.w }
            if (bottom < 100f) bottom = pageHeightPt.toFloat()
            if (right < 100f) right = pageWidthPt.toFloat()

            val contentScale = pageWidthPt / right
            val totalHeightPt = bottom * contentScale
            val pageCount = max(1, ceil(totalHeightPt / pageHeightPt).toInt())

            val pdf = PdfDocument()
            for (pg in 0 until pageCount) {
                val info = PdfDocument.PageInfo.Builder(pageWidthPt, pageHeightPt, pg + 1).create()
                val page = pdf.startPage(info)
                val c = page.canvas
                c.drawColor(if (doc.paperColor == 0) Color.WHITE else doc.paperColor)
                c.save()
                val offsetYPt = -pg * pageHeightPt.toFloat()
                c.translate(0f, offsetYPt)
                c.scale(contentScale, contentScale)

                for (layer in doc.pdfs) {
                    val bmp = bitmapFor(layer, 1.5f) ?: continue
                    val dst = android.graphics.RectF(layer.x, layer.y, layer.x + layer.w, layer.y + layer.h)
                    c.drawBitmap(bmp, null, dst, null)
                }
                for (im in doc.images) {
                    val bmp = ImageStore.bitmapFor(im, 1.5f) ?: continue
                    val dst = android.graphics.RectF(im.x, im.y, im.x + im.w, im.y + im.h)
                    c.drawBitmap(bmp, null, dst, null)
                }
                for (s in doc.strokes) StrokeRenderer.draw(c, s, contentScale)
                val tp = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
                for (t in doc.texts) {
                    tp.color = t.color; tp.textSize = t.size; tp.isFakeBoldText = t.bold
                    tp.textSkewX = if (t.italic) -0.25f else 0f
                    tp.typeface = android.graphics.Typeface.create(
                        com.inknote.model.TextFontFamily.fromId(t.fontFamily).typefaceFamily,
                        if (t.bold) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL
                    )
                    var y = t.y
                    for (line in t.text.split("\n")) { c.drawText(line, t.x, y, tp); y += t.size * 1.3f }
                }
                c.restore()
                pdf.finishPage(page)
            }
            FileOutputStream(outFile).use { pdf.writeTo(it) }
            pdf.close()
            true
        } catch (e: Exception) { false }
    }

    /** Sayfanın küçük bir önizleme (thumbnail) bitmap'ini üretir. */
    fun renderThumbnail(doc: PageDoc, widthPx: Int = 320, heightPx: Int = 220): Bitmap {
        val bmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(if (doc.paperColor == 0) Color.WHITE else doc.paperColor)

        var right = 400f; var bottom = 300f
        doc.strokes.forEach { it.ensureBounds(); if (it.maxX > right) right = it.maxX; if (it.maxY > bottom) bottom = it.maxY }
        doc.pdfs.forEach { if (it.x + it.w > right) right = it.x + it.w; if (it.y + it.h > bottom) bottom = it.y + it.h }
        doc.images.forEach { if (it.x + it.w > right) right = it.x + it.w; if (it.y + it.h > bottom) bottom = it.y + it.h }

        val s = min(widthPx / right, heightPx / bottom)
        c.save(); c.scale(s, s)
        for (layer in doc.pdfs.take(2)) {
            val bmp2 = bitmapFor(layer, 0.5f) ?: continue
            val dst = android.graphics.RectF(layer.x, layer.y, layer.x + layer.w, layer.y + layer.h)
            c.drawBitmap(bmp2, null, dst, null)
        }
        for (im in doc.images.take(4)) {
            val bmp2 = ImageStore.bitmapFor(im, 0.5f) ?: continue
            val dst = android.graphics.RectF(im.x, im.y, im.x + im.w, im.y + im.h)
            c.drawBitmap(bmp2, null, dst, null)
        }
        for (st in doc.strokes) StrokeRenderer.draw(c, st, s)
        c.restore()
        return bmp
    }
}
