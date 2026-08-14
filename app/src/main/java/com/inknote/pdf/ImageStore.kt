package com.inknote.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import com.inknote.model.ImageLayer
import java.io.File
import java.io.FileOutputStream

/**
 * Sayfaya eklenen görselleri uygulama içine kopyalar ve çözünmüş bitmap'leri
 * bellekte tutar. PdfCache ile aynı mantık: dosya uygulamanın kendi klasörüne
 * kopyalanır, böylece kullanıcı galeriden silse bile not bozulmaz.
 */
object ImageStore {

    private val cache = object : LruCache<String, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 6).toInt()
    ) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    /** Seçilen görseli uygulama klasörüne kopyalar. */
    fun importToLocal(context: Context, uri: Uri): File? = try {
        val dir = File(context.filesDir, "inknote/images").apply { mkdirs() }
        val ext = when (context.contentResolver.getType(uri)) {
            "image/png" -> "png"
            "image/webp" -> "webp"
            else -> "jpg"
        }
        val out = File(dir, "${System.currentTimeMillis()}_${(0..9999).random()}.$ext")
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(out).use { input.copyTo(it) }
        }
        if (out.exists() && out.length() > 0) out else null
    } catch (e: Exception) { null }

    /** Dosyanın piksel boyutu — sayfaya eklerken en/boy oranını korumak için. */
    fun sizeOf(path: String): Pair<Int, Int>? = try {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, opts)
        if (opts.outWidth > 0 && opts.outHeight > 0) opts.outWidth to opts.outHeight else null
    } catch (e: Exception) { null }

    /**
     * Katmanın ekranda kapladığı boyuta uygun çözünürlükte bitmap döndürür.
     * Zoom kademesine göre örnekleme yapılır; böylece yakınlaşınca görsel
     * bulanıklaşmaz ama uzaktayken gereksiz bellek harcanmaz.
     */
    fun bitmapFor(layer: ImageLayer, scale: Float): Bitmap? {
        val targetW = (layer.w * scale).toInt().coerceIn(64, 3000)
        val bucket = when {
            targetW <= 400 -> 400
            targetW <= 800 -> 800
            targetW <= 1600 -> 1600
            else -> 3000
        }
        val key = "${layer.path}#$bucket"
        cache.get(key)?.let { return it }
        return try {
            val (srcW, srcH) = sizeOf(layer.path) ?: return null
            var sample = 1
            while (srcW / (sample * 2) >= bucket) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = BitmapFactory.decodeFile(layer.path, opts) ?: return null
            cache.put(key, bmp)
            bmp
        } catch (e: Exception) { null }
    }

    fun clear() = cache.evictAll()
}
