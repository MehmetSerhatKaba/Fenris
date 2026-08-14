package com.inknote.model

import kotlinx.serialization.Serializable
import java.util.UUID

/** Tek bir dokunma noktası. p = basınç (0..1), tilt = kalem eğimi (radyan). */
@Serializable
data class InkPoint(
    val x: Float,
    val y: Float,
    val p: Float = 1f,
    val tilt: Float = 0f,
    val t: Long = 0L
)

/** Kalem türleri. Her biri farklı genişlik/doku davranışına sahip. */
@Serializable
enum class PenType(val label: String, val defaultWidth: Float, val pressureSensitive: Boolean) {
    PENCIL("Kurşun Kalem", 3.0f, true),
    BALLPOINT("Tükenmez Kalem", 2.2f, true),
    GEL("Jel Kalem", 2.6f, false),
    FINELINER("İnce Uçlu (Liner)", 1.6f, false),
    FOUNTAIN("Dolma Kalem", 3.2f, true),
    BRUSH("Fırça", 6.0f, true),
    MARKER("Keçeli Kalem", 8.0f, false),
    HIGHLIGHTER("Fosforlu Kalem", 22.0f, false),
    CRAYON("Pastel Boya", 9.0f, true),
    DASHED("Kesik Çizgi", 2.4f, false);
}

/** Silgi modu. */
@Serializable
enum class EraserMode(val label: String) {
    PARTIAL("Kısmi Silgi"),      // çizginin sadece dokunulan kısmını siler
    WHOLE_STROKE("Çizgi Silgisi"), // dokunulan çizginin tamamını siler
    HIGHLIGHTER_ONLY("Sadece Fosforlu")
}

/** Şekil araçları. Şekiller de stroke olarak üretilir, böylece silgi/undo aynı şekilde çalışır. */
@Serializable
enum class ShapeType(val label: String) {
    LINE("Çizgi"),
    ARROW("Ok"),
    RECT("Dikdörtgen"),
    ROUND_RECT("Yuvarlak Dikdörtgen"),
    ELLIPSE("Elips / Daire"),
    TRIANGLE("Üçgen"),
    STAR("Yıldız")
}

/** Aktif araç. */
enum class ToolMode { PEN, ERASER, SHAPE, TEXT, LASSO, HAND }

@Serializable
data class Stroke(
    val id: String = UUID.randomUUID().toString(),
    val pen: PenType = PenType.BALLPOINT,
    val color: Int = 0xFF111111.toInt(),
    val baseWidth: Float = 2.2f,
    val points: MutableList<InkPoint> = mutableListOf()
) {
    // Aşağıdaki alanlar gövdede tanımlı olduğu için serileştirilmez (sadece render önbelleği).
    var minX = Float.MAX_VALUE
    var minY = Float.MAX_VALUE
    var maxX = -Float.MAX_VALUE
    var maxY = -Float.MAX_VALUE
    var boundsDirty = true

    fun recomputeBounds() {
        minX = Float.MAX_VALUE; minY = Float.MAX_VALUE
        maxX = -Float.MAX_VALUE; maxY = -Float.MAX_VALUE
        for (pt in points) {
            if (pt.x < minX) minX = pt.x
            if (pt.y < minY) minY = pt.y
            if (pt.x > maxX) maxX = pt.x
            if (pt.y > maxY) maxY = pt.y
        }
        val pad = baseWidth * 2f + 4f
        minX -= pad; minY -= pad; maxX += pad; maxY += pad
        boundsDirty = false
    }

    fun ensureBounds() { if (boundsDirty) recomputeBounds() }

    fun intersectsRect(l: Float, t: Float, r: Float, b: Float): Boolean {
        ensureBounds()
        return !(maxX < l || minX > r || maxY < t || minY > b)
    }
}

@Serializable
data class TextItem(
    val id: String = UUID.randomUUID().toString(),
    var x: Float = 0f,
    var y: Float = 0f,
    var text: String = "",
    var size: Float = 26f,
    var color: Int = 0xFF111111.toInt(),
    var bold: Boolean = false,
    var italic: Boolean = false,
    var maxWidth: Float = 900f,
    var fontFamily: String = TextFontFamily.SANS.id
)

/**
 * Uygulamada seçilebilen yazı tipleri. Hepsi Android'in kendi yerleşik font
 * aileleridir — ek dosya indirmeye gerek yok, her cihazda anında çalışır.
 * Bir aile cihazda yoksa Android sessizce varsayılana düşer.
 */
@Serializable
enum class TextFontFamily(val id: String, val label: String, val typefaceFamily: String) {
    SANS("sans", "Modern", "sans-serif"),
    SANS_LIGHT("sans_light", "İnce", "sans-serif-light"),
    SANS_CONDENSED("sans_cond", "Dar", "sans-serif-condensed"),
    SANS_MEDIUM("sans_medium", "Orta", "sans-serif-medium"),
    SANS_BLACK("sans_black", "Kalın", "sans-serif-black"),
    SMALLCAPS("smallcaps", "Kapital", "sans-serif-smallcaps"),
    SERIF("serif", "Klasik", "serif"),
    SERIF_MONO("serif_mono", "Kitap", "serif-monospace"),
    MONOSPACE("mono", "Daktilo", "monospace"),
    CASUAL("casual", "Rahat", "casual"),
    CURSIVE("cursive", "El Yazısı", "cursive");

    companion object {
        fun fromId(id: String): TextFontFamily = entries.firstOrNull { it.id == id } ?: SANS
    }
}

/** Sayfaya yerleştirilmiş bir görsel. Dosya uygulama içine kopyalanır. */
@Serializable
data class ImageLayer(
    val id: String = UUID.randomUUID().toString(),
    val path: String,
    var x: Float,
    var y: Float,
    var w: Float,
    var h: Float
)

/** Sayfaya yerleştirilmiş bir PDF sayfası. Bitmap ihtiyaç anında render edilir. */
@Serializable
data class PdfLayer(
    val id: String = UUID.randomUUID().toString(),
    val uri: String,
    val pageIndex: Int,
    var x: Float,
    var y: Float,
    var w: Float,
    var h: Float
)

@Serializable
enum class PaperType(val label: String) {
    BLANK("Düz"), GRID("Kareli"), LINED("Çizgili"), DOTS("Noktalı"), MUSIC("Nota")
}

/** Sonsuz tuvalin tüm içeriği. */
@Serializable
data class PageDoc(
    val id: String,
    var paper: PaperType = PaperType.BLANK,
    var paperColor: Int = 0xFFFDFDFB.toInt(),
    val strokes: MutableList<Stroke> = mutableListOf(),
    val texts: MutableList<TextItem> = mutableListOf(),
    val pdfs: MutableList<PdfLayer> = mutableListOf(),
    val images: MutableList<ImageLayer> = mutableListOf(),
    var lastScale: Float = 1f,
    var lastOffsetX: Float = 0f,
    var lastOffsetY: Float = 0f
)
