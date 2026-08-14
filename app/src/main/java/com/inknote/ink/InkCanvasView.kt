package com.inknote.ink

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import androidx.input.motionprediction.MotionEventPredictor
import com.inknote.model.EraserMode
import com.inknote.model.ImageLayer
import com.inknote.model.InkPoint
import com.inknote.model.PageDoc
import com.inknote.model.PaperType
import com.inknote.model.PdfLayer
import com.inknote.model.PenType
import com.inknote.model.ShapeType
import com.inknote.model.Stroke
import com.inknote.model.TextItem
import com.inknote.model.ToolMode
import com.inknote.pdf.ImageStore
import com.inknote.pdf.PdfCache
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

class InkCanvasView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    // ------------------------------------------------------------- durum

    var doc: PageDoc = PageDoc(id = "temp")
        set(value) {
            field = value
            scale = value.lastScale.coerceIn(MIN_SCALE, MAX_SCALE)
            offX = value.lastOffsetX
            offY = value.lastOffsetY
            undo.clear(); redo.clear()
            cancelAutoConvert()
            selectImage(null)
            StrokeRenderer.clearCache()
            invalidateCache()
        }

    var toolMode: ToolMode = ToolMode.PEN
    var penType: PenType = PenType.BALLPOINT
    var penColor: Int = 0xFF111111.toInt()
    var penWidth: Float = PenType.BALLPOINT.defaultWidth
    var eraserMode: EraserMode = EraserMode.PARTIAL
    var eraserRadius: Float = 18f
    var shapeType: ShapeType = ShapeType.LINE

    /** İstek 6: varsayılan olarak parmak çizmez, sadece gezinir. */
    var fingerDrawEnabled: Boolean = false

    /** Kement (lasso) ile seçilen öğeler ve sürükleme durumu. */
    private val lassoPath = Path()
    private val lassoPoints = ArrayList<PointF>()
    private var lassoClosed = false
    val selectedStrokes = ArrayList<Stroke>()
    val selectedTexts = ArrayList<TextItem>()
    val selectedPdfs = ArrayList<PdfLayer>()
    val selectedImages = ArrayList<ImageLayer>()
    private var dragLastX = 0f
    private var dragLastY = 0f
    private var draggingSelection = false
    private var dragDeltaX = 0f
    private var dragDeltaY = 0f
    var onSelectionChanged: ((Boolean) -> Unit)? = null

    var onContentChanged: (() -> Unit)? = null
    var onTextRequested: ((existing: TextItem?, worldX: Float, worldY: Float) -> Unit)? = null
    var onTransformChanged: ((scale: Float) -> Unit)? = null

    // ------------------------------------------------------ görsel katmanı

    /** Tutamakları gösterilen, taşınabilir/boyutlandırılabilir görsel. */
    var activeImage: ImageLayer? = null
        private set
    var onImageSelectionChanged: ((ImageLayer?) -> Unit)? = null

    private enum class ImageGrab { NONE, MOVE, TL, TR, BL, BR }
    private var imageGrab = ImageGrab.NONE
    private var imageGrabDx = 0f
    private var imageGrabDy = 0f
    private var imageBefore: ImageLayer? = null

    /** Tutamağın ekrandaki yarıçapı (dp değil px — dokunma hedefi rahat olsun diye geniş). */
    private val handleRadiusPx = 13f * resources.displayMetrics.density
    private val handleTouchSlop = 22f * resources.displayMetrics.density

    // -------------------------------------------- yazarken otomatik metne çevirme

    /** Açıkken, yazılan her kelime kısa bir duraklamadan sonra metne dönüştürülür. */
    var autoConvertEnabled: Boolean = false
        set(value) {
            field = value
            if (!value) cancelAutoConvert()
        }

    /** Dönüştürülen metnin kullanacağı yazı tipi kimliği (TextFontFamily.id). */
    var autoConvertFont: String = com.inknote.model.TextFontFamily.SANS.id

    /**
     * Bir kelime tamamlandığında çağrılır. Tanıma ML Kit ile ekran katmanında
     * (coroutine içinde) yapılır; sonuç [applyAutoConvert] ile geri verilir.
     */
    var onAutoConvertRequest: ((List<Stroke>) -> Unit)? = null

    /** Henüz metne çevrilmemiş, o an yazılmakta olan kelimenin çizgileri. */
    private val pendingWord = ArrayList<Stroke>()
    private val autoConvertHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val flushWordRunnable = Runnable { flushPendingWord() }

    /** Kalem kalktıktan sonra kelimenin bittiğine karar vermek için beklenen süre. */
    private val autoConvertIdleMs = 1100L

    // -------------------------------------------------------- dönüşüm

    var scale = 1f; private set
    private var offX = 0f
    private var offY = 0f

    val currentScale: Float get() = scale

    private fun toWorldX(sx: Float) = (sx - offX) / scale
    private fun toWorldY(sy: Float) = (sy - offY) / scale

    // ------------------------------------------------------- çizim durumu

    private var liveStroke: Stroke? = null
    private var drawingPointerId = -1
    private var shapeStart: PointF? = null
    private var lastEraseAt: PointF? = null
    private var eraserCursor: PointF? = null
    private var gestureActive = false
    private var panLastX = 0f
    private var panLastY = 0f
    private var panPointerId = -1

    /** Kalemin bir sonraki konumunu tahmin ederek algılanan gecikmeyi azaltır. */
    private val predictor = MotionEventPredictor.newInstance(this)
    private var predictedPoint: InkPoint? = null

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    // ------------------------------------------------------------ önbellek

    private var cacheBmp: Bitmap? = null
    private var cacheCanvas: Canvas? = null
    private var cacheScale = 1f
    private var cacheOffX = 0f
    private var cacheOffY = 0f
    private var cacheDirty = true

    fun invalidateCache() { cacheDirty = true; invalidate() }

    // --------------------------------------------------------------- undo

    private sealed interface Action {
        data class AddStroke(val stroke: Stroke) : Action
        data class RemoveStrokes(val items: List<Pair<Int, Stroke>>) : Action
        data class ReplaceStrokes(
            val removed: List<Pair<Int, Stroke>>,
            val added: List<Stroke>
        ) : Action
        data class AddText(val item: TextItem) : Action
        /** El yazısının metne çevrilmesi — silinen çizgiler ve eklenen metin tek adım. */
        data class ReplaceStrokesWithText(
            val removed: List<Pair<Int, Stroke>>, val text: TextItem
        ) : Action
        data class EditText(val index: Int, val before: TextItem, val after: TextItem) : Action
        data class RemoveText(val index: Int, val item: TextItem) : Action
        data class AddPdf(val items: List<PdfLayer>) : Action
        data class AddImage(val item: ImageLayer) : Action
        data class RemoveImage(val index: Int, val item: ImageLayer) : Action
        /** Görselin taşınması/boyutlandırılması — sadece dikdörtgeni değişir. */
        data class TransformImage(
            val item: ImageLayer,
            val bx: Float, val by: Float, val bw: Float, val bh: Float,
            val ax: Float, val ay: Float, val aw: Float, val ah: Float
        ) : Action
        data class MoveSelection(
            val strokes: List<Stroke>, val texts: List<TextItem>, val pdfs: List<PdfLayer>,
            val images: List<ImageLayer>,
            val dx: Float, val dy: Float
        ) : Action
    }

    private val undo = ArrayList<Action>()
    private val redo = ArrayList<Action>()

    val canUndo: Boolean get() = undo.isNotEmpty()
    val canRedo: Boolean get() = redo.isNotEmpty()

    private fun push(a: Action) {
        undo.add(a)
        if (undo.size > 200) undo.removeAt(0)
        redo.clear()
        onContentChanged?.invoke()
    }

    fun undo() {
        val a = undo.removeLastOrNull() ?: return
        // Geri alınan çizgi bekleyen kelimenin parçası olabilir; kuyruğu boşalt.
        cancelAutoConvert()
        applyInverse(a)
        redo.add(a)
        invalidateCache(); onContentChanged?.invoke()
    }

    fun redo() {
        val a = redo.removeLastOrNull() ?: return
        cancelAutoConvert()
        applyForward(a)
        undo.add(a)
        invalidateCache(); onContentChanged?.invoke()
    }

    private fun applyInverse(a: Action) { when (a) {
        is Action.AddStroke -> { doc.strokes.remove(a.stroke); StrokeRenderer.invalidate(a.stroke.id) }
        is Action.RemoveStrokes -> a.items.sortedBy { it.first }.forEach {
            doc.strokes.add(min(it.first, doc.strokes.size), it.second)
        }
        is Action.ReplaceStrokes -> {
            a.added.forEach { doc.strokes.remove(it); StrokeRenderer.invalidate(it.id) }
            a.removed.sortedBy { it.first }.forEach { doc.strokes.add(min(it.first, doc.strokes.size), it.second) }
        }
        is Action.AddText -> { doc.texts.remove(a.item); Unit }
        is Action.ReplaceStrokesWithText -> {
            doc.texts.remove(a.text)
            a.removed.sortedBy { it.first }.forEach { doc.strokes.add(min(it.first, doc.strokes.size), it.second) }
        }
        is Action.EditText -> { if (a.index in doc.texts.indices) doc.texts[a.index] = a.before }
        is Action.RemoveText -> doc.texts.add(min(a.index, doc.texts.size), a.item)
        is Action.AddPdf -> { doc.pdfs.removeAll(a.items); Unit }
        is Action.AddImage -> { doc.images.remove(a.item); if (activeImage == a.item) selectImage(null); Unit }
        is Action.RemoveImage -> doc.images.add(min(a.index, doc.images.size), a.item)
        is Action.TransformImage -> {
            a.item.x = a.bx; a.item.y = a.by; a.item.w = a.bw; a.item.h = a.bh
        }
        is Action.MoveSelection -> { shiftItems(a.strokes, a.texts, a.pdfs, a.images, -a.dx, -a.dy) }
    } }

    private fun applyForward(a: Action) { when (a) {
        is Action.AddStroke -> { doc.strokes.add(a.stroke); Unit }
        is Action.RemoveStrokes -> a.items.forEach { doc.strokes.remove(it.second) }
        is Action.ReplaceStrokes -> {
            a.removed.forEach { doc.strokes.remove(it.second) }
            doc.strokes.addAll(a.added)
        }
        is Action.AddText -> { doc.texts.add(a.item); Unit }
        is Action.ReplaceStrokesWithText -> {
            a.removed.forEach { doc.strokes.remove(it.second); StrokeRenderer.invalidate(it.second.id) }
            doc.texts.add(a.text)
        }
        is Action.EditText -> { if (a.index in doc.texts.indices) doc.texts[a.index] = a.after }
        is Action.RemoveText -> { doc.texts.remove(a.item); Unit }
        is Action.AddPdf -> { doc.pdfs.addAll(a.items); Unit }
        is Action.AddImage -> { doc.images.add(a.item); Unit }
        is Action.RemoveImage -> { doc.images.remove(a.item); if (activeImage == a.item) selectImage(null); Unit }
        is Action.TransformImage -> {
            a.item.x = a.ax; a.item.y = a.ay; a.item.w = a.aw; a.item.h = a.ah
        }
        is Action.MoveSelection -> { shiftItems(a.strokes, a.texts, a.pdfs, a.images, a.dx, a.dy) }
    } }

    // ------------------------------------------------------ dokunma olayı

    private val scaleDetector = ScaleGestureDetector(context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean {
                val prev = scale
                scale = (scale * d.scaleFactor).coerceIn(MIN_SCALE, MAX_SCALE)
                val k = scale / prev
                offX = d.focusX - (d.focusX - offX) * k
                offY = d.focusY - (d.focusY - offY) * k
                onTransformChanged?.invoke(scale)
                invalidate()
                return true
            }
        })

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        predictor.record(event)

        // Görsel taşıma/boyutlandırma her şeyden önce gelir: seçili bir görselin
        // tutamağına veya gövdesine dokunulmuşsa çizim/gezinme devreye girmez.
        if (handleImageTouch(event)) return true

        val index = event.actionIndex
        val tool = event.getToolType(index)
        val isStylus = tool == MotionEvent.TOOL_TYPE_STYLUS || tool == MotionEvent.TOOL_TYPE_ERASER
        // Kement (lasso) modunda parmakla seçim çizmek de doğal bir davranış;
        // diğer araçlarda istek 6 gereği yalnızca kalem çizer.
        val drawsHere = isStylus || (toolMode == ToolMode.LASSO && tool == MotionEvent.TOOL_TYPE_FINGER) ||
                (fingerDrawEnabled && tool == MotionEvent.TOOL_TYPE_FINGER)

        // Kalemin arka tuşu veya kalemin silgi ucu -> geçici silgi
        val stylusEraser = tool == MotionEvent.TOOL_TYPE_ERASER ||
                (event.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0

        // ---- Çizim (kalem) ----
        if (drawsHere || drawingPointerId != -1) {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                    if (drawsHere && drawingPointerId == -1) {
                        parent?.requestDisallowInterceptTouchEvent(true)
                        drawingPointerId = event.getPointerId(index)
                        cancelPan()
                        startInput(event, index, stylusEraser)
                        invalidate()
                        return true
                    }
                    // Çizim sürerken avuç/parmak dokunuşları yok sayılır (palm rejection)
                    if (drawingPointerId != -1) return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (drawingPointerId != -1) {
                        val pi = event.findPointerIndex(drawingPointerId)
                        if (pi >= 0) continueInput(event, pi, stylusEraser)
                        invalidate()
                        return true
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> {
                    if (drawingPointerId != -1 && event.getPointerId(index) == drawingPointerId) {
                        finishInput(event.actionMasked == MotionEvent.ACTION_CANCEL)
                        drawingPointerId = -1
                        eraserCursor = null
                        invalidate()
                        return true
                    }
                    if (drawingPointerId != -1) return true
                }
            }
            if (drawingPointerId != -1) return true
        }

        // ---- Parmak: gezinme + yakınlaştırma (istek 6) ----
        scaleDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                gestureActive = true
                panPointerId = event.getPointerId(0)
                panLastX = event.x; panLastY = event.y
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                val pid = event.getPointerId(index)
                panPointerId = pid
                panLastX = event.getX(index); panLastY = event.getY(index)
            }
            MotionEvent.ACTION_MOVE -> {
                if (!scaleDetector.isInProgress && panPointerId != -1) {
                    val pi = event.findPointerIndex(panPointerId)
                    if (pi >= 0) {
                        offX += event.getX(pi) - panLastX
                        offY += event.getY(pi) - panLastY
                        panLastX = event.getX(pi); panLastY = event.getY(pi)
                        invalidate()
                    }
                } else if (scaleDetector.isInProgress && event.pointerCount >= 2) {
                    // iki parmakla kaydırma da desteklenir
                    val pi = event.findPointerIndex(panPointerId)
                    if (pi >= 0) { panLastX = event.getX(pi); panLastY = event.getY(pi) }
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (event.getPointerId(index) == panPointerId) {
                    val other = (0 until event.pointerCount).firstOrNull { it != index }
                    if (other != null) {
                        panPointerId = event.getPointerId(other)
                        panLastX = event.getX(other); panLastY = event.getY(other)
                    } else panPointerId = -1
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                gestureActive = false
                panPointerId = -1
                invalidateCache()
                onTransformChanged?.invoke(scale)
            }
        }
        return true
    }

    private fun cancelPan() { gestureActive = false; panPointerId = -1 }

    // ------------------------------------------------------------- görseller

    /** Görseli sayfaya ekler; en/boy oranı korunur ve hemen seçili hâle gelir. */
    fun addImage(localPath: String, targetWidth: Float = 900f) {
        val size = ImageStore.sizeOf(localPath) ?: return
        val ratio = size.second.toFloat() / size.first.toFloat()
        // Görsel, o an ekranda görünen alanın ortasına yerleşsin.
        val cx = toWorldX(width / 2f)
        val cy = toWorldY(height / 2f)
        val w = (targetWidth / scale).coerceAtMost(3000f)
        val h = w * ratio
        val layer = ImageLayer(path = localPath, x = cx - w / 2f, y = cy - h / 2f, w = w, h = h)
        doc.images.add(layer)
        push(Action.AddImage(layer))
        selectImage(layer)
        invalidateCache()
    }

    fun selectImage(layer: ImageLayer?) {
        if (activeImage === layer) return
        activeImage = layer
        onImageSelectionChanged?.invoke(layer)
        invalidate()
    }

    fun deleteActiveImage() {
        val img = activeImage ?: return
        val idx = doc.images.indexOf(img)
        if (idx >= 0) {
            doc.images.removeAt(idx)
            push(Action.RemoveImage(idx, img))
        }
        selectImage(null)
        invalidateCache()
    }

    /** Aktif görseli sayfa genişliğine göre hazır oranlarda ölçekler. */
    fun scaleActiveImage(factor: Float) {
        val img = activeImage ?: return
        val before = img.copy()
        val cx = img.x + img.w / 2f
        val cy = img.y + img.h / 2f
        img.w = (img.w * factor).coerceIn(24f, 20000f)
        img.h = (img.h * factor).coerceIn(24f, 20000f)
        img.x = cx - img.w / 2f
        img.y = cy - img.h / 2f
        push(Action.TransformImage(img, before.x, before.y, before.w, before.h, img.x, img.y, img.w, img.h))
        invalidateCache()
    }

    private fun imageAt(wx: Float, wy: Float): ImageLayer? =
        doc.images.lastOrNull { wx >= it.x && wx <= it.x + it.w && wy >= it.y && wy <= it.y + it.h }

    /** Dokunulan köşe tutamağını bulur. Karşılaştırma ekran uzayında yapılır. */
    private fun handleAt(img: ImageLayer, sx: Float, sy: Float): ImageGrab {
        fun near(wx: Float, wy: Float): Boolean {
            val hx = wx * scale + offX
            val hy = wy * scale + offY
            return hypot(hx - sx, hy - sy) <= handleTouchSlop
        }
        return when {
            near(img.x, img.y) -> ImageGrab.TL
            near(img.x + img.w, img.y) -> ImageGrab.TR
            near(img.x, img.y + img.h) -> ImageGrab.BL
            near(img.x + img.w, img.y + img.h) -> ImageGrab.BR
            else -> ImageGrab.NONE
        }
    }

    /**
     * Görsel etkileşimi. Tutamak veya seçili görsel gövdesi tutulduysa olayı
     * tüketir (true döner), aksi hâlde normal çizim/gezinme akışına bırakır.
     * Görsel seçmek için kement veya el aracı kullanılır — böylece yazarken
     * yanlışlıkla görsel yakalanmaz.
     */
    private fun handleImageTouch(event: MotionEvent): Boolean {
        val selectableTool = toolMode == ToolMode.LASSO || toolMode == ToolMode.HAND

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val sx = event.x; val sy = event.y
                val wx = toWorldX(sx); val wy = toWorldY(sy)
                val img = activeImage

                if (img != null) {
                    val grab = handleAt(img, sx, sy)
                    if (grab != ImageGrab.NONE) {
                        imageGrab = grab
                        imageBefore = img.copy()
                        parent?.requestDisallowInterceptTouchEvent(true)
                        return true
                    }
                    // Gövdeden taşıma yalnızca seçim araçlarında. Kalem/silgi
                    // etkinken görselin üstü normal kağıt gibi davranır; üzerine
                    // yazılabilir, çizilebilir.
                    if (selectableTool &&
                        wx >= img.x && wx <= img.x + img.w && wy >= img.y && wy <= img.y + img.h
                    ) {
                        imageGrab = ImageGrab.MOVE
                        imageBefore = img.copy()
                        imageGrabDx = wx - img.x
                        imageGrabDy = wy - img.y
                        parent?.requestDisallowInterceptTouchEvent(true)
                        return true
                    }
                    // Tutamak dışına dokunuldu: seçimi kaldır ama olayı tüketme,
                    // böylece aynı dokunuşla çizmeye/gezinmeye devam edilebilir.
                    selectImage(null)
                }

                if (selectableTool) {
                    val hit = imageAt(wx, wy)
                    if (hit != null) {
                        selectImage(hit)
                        imageGrab = ImageGrab.MOVE
                        imageBefore = hit.copy()
                        imageGrabDx = wx - hit.x
                        imageGrabDy = wy - hit.y
                        parent?.requestDisallowInterceptTouchEvent(true)
                        return true
                    }
                }
                return false
            }

            MotionEvent.ACTION_MOVE -> {
                if (imageGrab == ImageGrab.NONE) return false
                val img = activeImage ?: return false
                val wx = toWorldX(event.x); val wy = toWorldY(event.y)
                if (imageGrab == ImageGrab.MOVE) {
                    img.x = wx - imageGrabDx
                    img.y = wy - imageGrabDy
                } else {
                    resizeActiveImage(wx, wy)
                }
                invalidateCache()
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (imageGrab == ImageGrab.NONE) return false
                val img = activeImage
                val before = imageBefore
                if (img != null && before != null &&
                    (before.x != img.x || before.y != img.y || before.w != img.w || before.h != img.h)
                ) {
                    push(Action.TransformImage(
                        img, before.x, before.y, before.w, before.h, img.x, img.y, img.w, img.h
                    ))
                }
                imageGrab = ImageGrab.NONE
                imageBefore = null
                invalidateCache()
                return true
            }
        }
        return imageGrab != ImageGrab.NONE
    }

    /** Köşeden boyutlandırma: en/boy oranı korunur, karşı köşe sabit kalır. */
    private fun resizeActiveImage(wx: Float, wy: Float) {
        val img = activeImage ?: return
        val before = imageBefore ?: return
        val ratio = before.h / before.w.coerceAtLeast(1e-3f)
        val minW = 24f / scale

        // Sabit kalan karşı köşe
        val anchorX = if (imageGrab == ImageGrab.TL || imageGrab == ImageGrab.BL) before.x + before.w else before.x
        val anchorY = if (imageGrab == ImageGrab.TL || imageGrab == ImageGrab.TR) before.y + before.h else before.y

        var newW = abs(wx - anchorX)
        var newH = abs(wy - anchorY)
        // Oranı koru: hangi eksende daha çok sürüklendiyse o belirlesin
        if (newW * ratio > newH) newH = newW * ratio else newW = newH / ratio
        newW = newW.coerceAtLeast(minW)
        newH = newW * ratio

        img.w = newW
        img.h = newH
        img.x = if (imageGrab == ImageGrab.TL || imageGrab == ImageGrab.BL) anchorX - newW else anchorX
        img.y = if (imageGrab == ImageGrab.TL || imageGrab == ImageGrab.TR) anchorY - newH else anchorY
    }

    // ------------------------------------------------------------- girdi

    private fun pointFrom(e: MotionEvent, pi: Int, hist: Int = -1): InkPoint {
        val sx = if (hist >= 0) e.getHistoricalX(pi, hist) else e.getX(pi)
        val sy = if (hist >= 0) e.getHistoricalY(pi, hist) else e.getY(pi)
        var pr = if (hist >= 0) e.getHistoricalPressure(pi, hist) else e.getPressure(pi)
        if (pr <= 0.001f) pr = 0.5f
        val tilt = try { e.getAxisValue(MotionEvent.AXIS_TILT, pi) } catch (ex: Exception) { 0f }
        return InkPoint(toWorldX(sx), toWorldY(sy), pr.coerceIn(0.02f, 1f), abs(tilt), e.eventTime)
    }

    private fun startInput(e: MotionEvent, pi: Int, stylusEraser: Boolean) {
        val p = pointFrom(e, pi)
        val mode = if (stylusEraser) ToolMode.ERASER else toolMode
        when (mode) {
            ToolMode.PEN -> {
                liveStroke = Stroke(pen = penType, color = penColor, baseWidth = penWidth)
                    .also { it.points.add(p) }
            }
            ToolMode.ERASER -> { lastEraseAt = PointF(p.x, p.y); eraserCursor = PointF(p.x, p.y); eraseAt(p.x, p.y) }
            ToolMode.SHAPE -> {
                shapeStart = PointF(p.x, p.y)
                liveStroke = Stroke(pen = penType, color = penColor, baseWidth = penWidth)
            }
            ToolMode.TEXT -> {
                val hit = hitTestText(p.x, p.y)
                onTextRequested?.invoke(hit, p.x, p.y)
            }
            ToolMode.LASSO -> {
                if (lassoClosed && hitTestSelection(p.x, p.y)) {
                    // Seçimin içine dokunuldu -> taşımaya başla
                    draggingSelection = true
                    dragLastX = p.x; dragLastY = p.y
                } else {
                    // Yeni bir kement çizmeye başla
                    clearSelection()
                    lassoPoints.clear()
                    lassoPoints.add(PointF(p.x, p.y))
                    lassoClosed = false
                    draggingSelection = false
                }
            }
            else -> {}
        }
    }

    private fun continueInput(e: MotionEvent, pi: Int, stylusEraser: Boolean) {
        val mode = if (stylusEraser) ToolMode.ERASER else toolMode
        // Bir sonraki karede kalemin muhtemel konumu — sadece görsel amaçlı, kalıcı veriye eklenmez.
        predictedPoint = predictor.predict()?.let { pred ->
            if (pred.pointerCount > 0) {
                val ppi = 0
                var pr = pred.getPressure(ppi)
                if (pr <= 0.001f) pr = 0.5f
                InkPoint(toWorldX(pred.getX(ppi)), toWorldY(pred.getY(ppi)), pr.coerceIn(0.02f, 1f), 0f, pred.eventTime)
            } else null
        }
        when (mode) {
            ToolMode.PEN -> {
                val s = liveStroke ?: return
                for (h in 0 until e.historySize) s.points.add(pointFrom(e, pi, h))
                s.points.add(pointFrom(e, pi))
                s.boundsDirty = true
            }
            ToolMode.ERASER -> {
                for (h in 0 until e.historySize) {
                    val p = pointFrom(e, pi, h); eraseAt(p.x, p.y)
                }
                val p = pointFrom(e, pi)
                eraserCursor = PointF(p.x, p.y)
                eraseAt(p.x, p.y)
            }
            ToolMode.SHAPE -> {
                val st = shapeStart ?: return
                val p = pointFrom(e, pi)
                val s = liveStroke ?: return
                s.points.clear()
                s.points.addAll(ShapeFactory.build(shapeType, st.x, st.y, p.x, p.y))
                s.boundsDirty = true
            }
            ToolMode.LASSO -> {
                val p = pointFrom(e, pi)
                if (draggingSelection) {
                    moveSelection(p.x - dragLastX, p.y - dragLastY)
                    dragLastX = p.x; dragLastY = p.y
                } else {
                    lassoPoints.add(PointF(p.x, p.y))
                }
            }
            else -> {}
        }
    }

    private fun finishInput(cancelled: Boolean) {
        val s = liveStroke
        liveStroke = null
        shapeStart = null
        if (!cancelled && s != null && s.points.size >= 1) {
            s.recomputeBounds()
            doc.strokes.add(s)
            push(Action.AddStroke(s))
            if (autoConvertEnabled && toolMode == ToolMode.PEN) noteStrokeForAutoConvert(s)
        }
        if (pendingErase.isNotEmpty() || pendingAdd.isNotEmpty()) {
            push(Action.ReplaceStrokes(pendingErase.toList(), pendingAdd.toList()))
            pendingErase.clear(); pendingAdd.clear()
        }
        if (toolMode == ToolMode.LASSO) {
            if (draggingSelection) {
                draggingSelection = false
                if (dragDeltaX != 0f || dragDeltaY != 0f) {
                    push(Action.MoveSelection(
                        ArrayList(selectedStrokes), ArrayList(selectedTexts), ArrayList(selectedPdfs),
                        ArrayList(selectedImages), dragDeltaX, dragDeltaY
                    ))
                }
                dragDeltaX = 0f; dragDeltaY = 0f
            } else if (lassoPoints.size >= 3 && !cancelled) {
                lassoClosed = true
                computeSelection()
                onSelectionChanged?.invoke(
                    selectedStrokes.isNotEmpty() || selectedTexts.isNotEmpty() ||
                            selectedPdfs.isNotEmpty() || selectedImages.isNotEmpty()
                )
            } else {
                lassoPoints.clear()
                lassoClosed = false
            }
        }
        lastEraseAt = null
        predictedPoint = null
        invalidateCache()
    }

    // ------------------------------------- yazarken otomatik metne çevirme

    /**
     * Yeni biten çizgiyi o an yazılmakta olan kelimeye ekler.
     * Çizgi, birikmiş kelimenin sağında belirgin bir boşluktan sonra başlıyorsa
     * önceki kelime bitmiş demektir — hemen çevrilir ve yeni kelime başlatılır.
     * Kalem bir süre kağıda değmezse ([autoConvertIdleMs]) kalan kelime de çevrilir.
     */
    private fun noteStrokeForAutoConvert(s: Stroke) {
        if (pendingWord.isNotEmpty()) {
            val word = rawExtent(pendingWord)
            val cur = rawExtent(listOf(s))
            // Kelime boşluğu, yazının kendi boyuyla orantılı olmalı: büyük yazıda
            // büyük, küçük yazıda küçük boşluk kelimeyi ayırsın.
            val lineHeight = (word[3] - word[1]).coerceAtLeast(12f)
            val gap = cur[0] - word[2]
            // Yeni satır: çizgi, birikmiş kelimenin belirgin biçimde altında başlıyor.
            val newLine = cur[1] > word[3] - lineHeight * 0.2f
            if (gap > lineHeight * 0.5f || newLine) flushPendingWord()
        }
        pendingWord.add(s)
        autoConvertHandler.removeCallbacks(flushWordRunnable)
        autoConvertHandler.postDelayed(flushWordRunnable, autoConvertIdleMs)
    }

    /**
     * Çizgilerin dolgu payı içermeyen gerçek sınırları: [minX, minY, maxX, maxY].
     * Stroke.ensureBounds kalem kalınlığı kadar pay eklediği için, kelime aralığı
     * gibi ölçümlerde ham nokta uçlarına bakmak gerekir.
     */
    private fun rawExtent(strokes: List<Stroke>): FloatArray {
        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        for (s in strokes) for (p in s.points) {
            if (p.x < minX) minX = p.x
            if (p.y < minY) minY = p.y
            if (p.x > maxX) maxX = p.x
            if (p.y > maxY) maxY = p.y
        }
        return floatArrayOf(minX, minY, maxX, maxY)
    }

    /** Birikmiş kelimeyi tanınmak üzere ekran katmanına gönderir. */
    private fun flushPendingWord() {
        autoConvertHandler.removeCallbacks(flushWordRunnable)
        if (pendingWord.isEmpty()) return
        val batch = ArrayList(pendingWord)
        pendingWord.clear()
        onAutoConvertRequest?.invoke(batch)
    }

    /** Bekleyen otomatik çevirmeyi iptal eder (silgi, geri alma, mod değişimi vb.). */
    fun cancelAutoConvert() {
        autoConvertHandler.removeCallbacks(flushWordRunnable)
        pendingWord.clear()
    }

    /**
     * Tanıma sonucunu uygular: verilen çizgiler silinir, yerlerine aynı konum ve
     * yaklaşık aynı boyda bir metin konur. Tek bir geri alma adımıdır.
     * Çizgiler bu arada silinmişse (kullanıcı sildiyse) hiçbir şey yapılmaz.
     */
    fun applyAutoConvert(strokes: List<Stroke>, text: String) {
        if (text.isBlank()) return
        val present = strokes.filter { doc.strokes.contains(it) }
        if (present.isEmpty()) return

        val e = rawExtent(present)
        val color = present.last().color
        // Yazının gövde yüksekliği; metin punto'su buradan türetilir.
        val height = (e[3] - e[1]).coerceAtLeast(14f)

        val removed = present.map { doc.strokes.indexOf(it) to it }.filter { it.first >= 0 }
        removed.forEach { doc.strokes.remove(it.second); StrokeRenderer.invalidate(it.second.id) }

        // Metin, el yazısının taban çizgisine ve sol kenarına oturur.
        val item = TextItem(
            x = e[0],
            y = e[3],
            text = text,
            size = (height * 0.78f).coerceIn(12f, 200f),
            color = color,
            fontFamily = autoConvertFont
        )
        doc.texts.add(item)
        push(Action.ReplaceStrokesWithText(removed, item))
        invalidateCache()
    }

    // ------------------------------------------------------------- silgi

    private val pendingErase = ArrayList<Pair<Int, Stroke>>()
    private val pendingAdd = ArrayList<Stroke>()

    private fun eraseAt(x: Float, y: Float) {
        // Silinen çizgi bekleyen kelimeye ait olabilir — yarım kelimeyi çevirme.
        if (pendingWord.isNotEmpty()) cancelAutoConvert()
        val r = eraserRadius / scale
        var changed = false
        var i = 0
        while (i < doc.strokes.size) {
            val s = doc.strokes[i]
            if (!s.intersectsRect(x - r, y - r, x + r, y + r)) { i++; continue }
            if (eraserMode == EraserMode.HIGHLIGHTER_ONLY && s.pen != PenType.HIGHLIGHTER) { i++; continue }

            val d = StrokeRenderer.distanceToStroke(s, x, y)
            val hitDist = r + s.baseWidth / 2f
            if (d > hitDist) { i++; continue }

            when (eraserMode) {
                EraserMode.WHOLE_STROKE, EraserMode.HIGHLIGHTER_ONLY -> {
                    pendingErase.add(i to s)
                    doc.strokes.removeAt(i)
                    StrokeRenderer.invalidate(s.id)
                    changed = true
                }
                EraserMode.PARTIAL -> {
                    val pieces = splitStroke(s, x, y, hitDist)
                    if (pieces == null) { i++; continue }
                    pendingErase.add(i to s)
                    doc.strokes.removeAt(i)
                    StrokeRenderer.invalidate(s.id)
                    pieces.forEach {
                        it.recomputeBounds()
                        doc.strokes.add(i, it)
                        pendingAdd.add(it)
                    }
                    i += pieces.size
                    changed = true
                }
            }
        }
        if (changed) invalidateCache()
    }

    /** Çizgiyi silgi dairesinin dışında kalan parçalara böler. null = değişiklik yok. */
    private fun splitStroke(s: Stroke, x: Float, y: Float, radius: Float): List<Stroke>? {
        val keep = ArrayList<Stroke>()
        var current: Stroke? = null
        var removedAny = false
        for (p in s.points) {
            val inside = hypot(p.x - x, p.y - y) <= radius
            if (inside) {
                removedAny = true
                if (current != null && current.points.size >= 2) keep.add(current)
                current = null
            } else {
                if (current == null) current = Stroke(pen = s.pen, color = s.color, baseWidth = s.baseWidth)
                current.points.add(p)
            }
        }
        if (current != null && current.points.size >= 2) keep.add(current)
        return if (!removedAny) null else keep
    }

    // ------------------------------------------------------------- kement

    private fun computeSelection() {
        lassoPath.reset()
        if (lassoPoints.isEmpty()) return
        lassoPath.moveTo(lassoPoints[0].x, lassoPoints[0].y)
        for (i in 1 until lassoPoints.size) lassoPath.lineTo(lassoPoints[i].x, lassoPoints[i].y)
        lassoPath.close()

        selectedStrokes.clear(); selectedTexts.clear(); selectedPdfs.clear(); selectedImages.clear()

        val bounds = RectF()
        val computed = android.graphics.Region()
        val boundsPath = android.graphics.RectF()
        lassoPath.computeBounds(boundsPath, true)
        val clip = android.graphics.Region(
            boundsPath.left.toInt() - 4, boundsPath.top.toInt() - 4,
            boundsPath.right.toInt() + 4, boundsPath.bottom.toInt() + 4
        )
        computed.setPath(lassoPath, clip)

        for (s in doc.strokes) {
            s.ensureBounds()
            // Basit ve hızlı test: çizginin herhangi bir noktası kementin içindeyse seç
            if (s.points.any { computed.contains(it.x.toInt(), it.y.toInt()) }) selectedStrokes.add(s)
        }
        for (t in doc.texts) {
            if (computed.contains(t.x.toInt(), t.y.toInt())) selectedTexts.add(t)
        }
        for (p in doc.pdfs) {
            val cx = (p.x + p.w / 2f).toInt(); val cy = (p.y + p.h / 2f).toInt()
            if (computed.contains(cx, cy)) selectedPdfs.add(p)
        }
        for (im in doc.images) {
            val cx = (im.x + im.w / 2f).toInt(); val cy = (im.y + im.h / 2f).toInt()
            if (computed.contains(cx, cy)) selectedImages.add(im)
        }
    }

    private fun hitTestSelection(x: Float, y: Float): Boolean {
        for (s in selectedStrokes) if (StrokeRenderer.distanceToStroke(s, x, y) < 24f / scale) return true
        for (t in selectedTexts) {
            if (x >= t.x - 10 && x <= t.x + t.maxWidth && y >= t.y - t.size && y <= t.y + t.size * 2) return true
        }
        for (p in selectedPdfs) if (x >= p.x && x <= p.x + p.w && y >= p.y && y <= p.y + p.h) return true
        for (im in selectedImages) if (x >= im.x && x <= im.x + im.w && y >= im.y && y <= im.y + im.h) return true
        return false
    }

    private fun moveSelection(dx: Float, dy: Float) {
        shiftItems(selectedStrokes, selectedTexts, selectedPdfs, selectedImages, dx, dy)
        dragDeltaX += dx; dragDeltaY += dy
        // kement dış hattı da seçimle birlikte kayar
        for (pt in lassoPoints) { pt.x += dx; pt.y += dy }
        lassoPath.offset(dx, dy)
        invalidateCache()
    }

    private fun shiftItems(
        strokes: List<Stroke>, texts: List<TextItem>, pdfs: List<PdfLayer>,
        images: List<ImageLayer>, dx: Float, dy: Float
    ) {
        for (s in strokes) {
            for (i in s.points.indices) {
                val p = s.points[i]
                s.points[i] = p.copy(x = p.x + dx, y = p.y + dy)
            }
            s.boundsDirty = true
            StrokeRenderer.invalidate(s.id)
        }
        for (t in texts) { t.x += dx; t.y += dy }
        for (p in pdfs) { p.x += dx; p.y += dy }
        for (im in images) { im.x += dx; im.y += dy }
        invalidateCache()
    }

    fun deleteSelection() {
        if (selectedStrokes.isEmpty() && selectedTexts.isEmpty() &&
            selectedPdfs.isEmpty() && selectedImages.isEmpty()) return
        val removedStrokes = selectedStrokes.map { doc.strokes.indexOf(it) to it }.filter { it.first >= 0 }
        removedStrokes.forEach { doc.strokes.remove(it.second); StrokeRenderer.invalidate(it.second.id) }
        if (removedStrokes.isNotEmpty()) push(Action.RemoveStrokes(removedStrokes))
        selectedTexts.forEach { doc.texts.remove(it) }
        selectedPdfs.forEach { doc.pdfs.remove(it) }
        selectedImages.forEach { im ->
            val idx = doc.images.indexOf(im)
            if (idx >= 0) { doc.images.removeAt(idx); push(Action.RemoveImage(idx, im)) }
            if (activeImage === im) selectImage(null)
        }
        clearSelection()
        invalidateCache()
    }

    fun duplicateSelection() {
        if (selectedStrokes.isEmpty() && selectedTexts.isEmpty() && selectedPdfs.isEmpty()) return
        val offset = 28f
        val newStrokes = selectedStrokes.map { s ->
            Stroke(pen = s.pen, color = s.color, baseWidth = s.baseWidth,
                points = s.points.map { it.copy(x = it.x + offset, y = it.y + offset) }.toMutableList())
                .also { it.recomputeBounds() }
        }
        val newTexts = selectedTexts.map { it.copy(x = it.x + offset, y = it.y + offset) }

        doc.strokes.addAll(newStrokes)
        doc.texts.addAll(newTexts)
        newStrokes.forEach { push(Action.AddStroke(it)) }
        newTexts.forEach { push(Action.AddText(it)) }

        selectedStrokes.clear(); selectedStrokes.addAll(newStrokes)
        selectedTexts.clear(); selectedTexts.addAll(newTexts)
        invalidateCache()
    }

    fun clearSelection() {
        selectedStrokes.clear(); selectedTexts.clear(); selectedPdfs.clear(); selectedImages.clear()
        lassoPoints.clear(); lassoPath.reset(); lassoClosed = false
        onSelectionChanged?.invoke(false)
        invalidateCache()
    }

    /**
     * Seçili çizgileri (el yazısını) verilen metinle değiştirir; yeni metin
     * seçili çizgilerin kapladığı alanın sol-üst köşesine, benzer punto ile yerleştirilir.
     * Undo/redo ile uyumludur. Seçim boşsa veya metin boşsa hiçbir şey yapmaz.
     */
    fun replaceSelectionWithText(
        text: String,
        fontSize: Float? = null,
        color: Int? = null,
        fontFamily: String = com.inknote.model.TextFontFamily.SANS.id
    ): TextItem? {
        if (text.isBlank() || selectedStrokes.isEmpty()) return null

        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        for (s in selectedStrokes) {
            s.ensureBounds()
            if (s.minX < minX) minX = s.minX
            if (s.minY < minY) minY = s.minY
            if (s.maxY > maxY) maxY = s.maxY
        }
        val approxHeight = (maxY - minY).coerceAtLeast(20f)
        val size = fontSize ?: (approxHeight * 0.62f).coerceIn(14f, 200f)
        val col = color ?: selectedStrokes.first().color

        val removed = selectedStrokes.map { doc.strokes.indexOf(it) to it }.filter { it.first >= 0 }
        removed.forEach { doc.strokes.remove(it.second); StrokeRenderer.invalidate(it.second.id) }
        if (removed.isNotEmpty()) push(Action.RemoveStrokes(removed))

        val item = TextItem(x = minX, y = maxY, text = text, size = size, color = col, fontFamily = fontFamily)
        doc.texts.add(item)
        push(Action.AddText(item))

        clearSelection()
        invalidateCache()
        return item
    }

    // ------------------------------------------------------------- metin

    private fun hitTestText(x: Float, y: Float): TextItem? {
        for (t in doc.texts.asReversed()) {
            val lines = t.text.split("\n")
            val h = max(1, lines.size) * t.size * 1.25f
            val w = min(t.maxWidth, (lines.maxOfOrNull { it.length } ?: 1) * t.size * 0.6f)
            if (x >= t.x - 8 && x <= t.x + w + 8 && y >= t.y - t.size && y <= t.y + h) return t
        }
        return null
    }

    fun commitText(existing: TextItem?, item: TextItem) {
        if (existing == null) {
            doc.texts.add(item)
            push(Action.AddText(item))
        } else {
            val idx = doc.texts.indexOf(existing)
            if (idx >= 0) {
                push(Action.EditText(idx, existing.copy(), item))
                doc.texts[idx] = item
            }
        }
        invalidateCache()
    }

    fun deleteText(item: TextItem) {
        val idx = doc.texts.indexOf(item)
        if (idx >= 0) {
            doc.texts.removeAt(idx)
            push(Action.RemoveText(idx, item))
            invalidateCache()
        }
    }

    // ---------------------------------------------------------------- pdf

    /** PDF'in tüm sayfalarını mevcut içeriğin altına ekler. */
    fun addPdf(localPath: String, targetWidth: Float = 1240f) {
        val count = PdfCache.pageCount(localPath)
        if (count <= 0) return
        var y = contentBottom() + 60f
        val added = ArrayList<PdfLayer>()
        for (i in 0 until count) {
            val size = PdfCache.pageSize(localPath, i) ?: (612f to 792f)
            val h = targetWidth * (size.second / size.first)
            val layer = PdfLayer(uri = localPath, pageIndex = i, x = 0f, y = y, w = targetWidth, h = h)
            doc.pdfs.add(layer); added.add(layer)
            y += h + 40f
        }
        push(Action.AddPdf(added))
        invalidateCache()
    }

    private fun contentBottom(): Float {
        var b = 0f
        doc.strokes.forEach { it.ensureBounds(); if (it.maxY > b) b = it.maxY }
        doc.pdfs.forEach { if (it.y + it.h > b) b = it.y + it.h }
        doc.images.forEach { if (it.y + it.h > b) b = it.y + it.h }
        doc.texts.forEach { if (it.y + it.size > b) b = it.y + it.size }
        return b
    }

    // --------------------------------------------------------- görünüm

    fun resetView() {
        scale = 1f; offX = 0f; offY = 0f
        onTransformChanged?.invoke(scale); invalidateCache()
    }

    fun zoomBy(factor: Float) {
        val prev = scale
        scale = (scale * factor).coerceIn(MIN_SCALE, MAX_SCALE)
        val k = scale / prev
        offX = width / 2f - (width / 2f - offX) * k
        offY = height / 2f - (height / 2f - offY) * k
        onTransformChanged?.invoke(scale); invalidateCache()
    }

    fun saveViewport() {
        doc.lastScale = scale; doc.lastOffsetX = offX; doc.lastOffsetY = offY
    }

    fun clearPage() {
        cancelAutoConvert()
        val removed = doc.strokes.mapIndexed { i, s -> i to s }
        doc.strokes.clear()
        if (removed.isNotEmpty()) push(Action.RemoveStrokes(removed))
        StrokeRenderer.clearCache()
        invalidateCache()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        autoConvertHandler.removeCallbacks(flushWordRunnable)
    }

    // --------------------------------------------------------------- çizim

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        cacheBmp?.recycle(); cacheBmp = null; cacheCanvas = null
        if (w > 0 && h > 0) {
            cacheBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            cacheCanvas = Canvas(cacheBmp!!)
        }
        invalidateCache()
    }

    override fun onDraw(canvas: Canvas) {
        drawPaper(canvas)

        if (cacheDirty && !gestureActive) rebuildCache()

        val bmp = cacheBmp
        if (bmp != null && !cacheDirty) {
            val k = scale / cacheScale
            canvas.save()
            canvas.translate(offX - k * cacheOffX, offY - k * cacheOffY)
            canvas.scale(k, k)
            canvas.drawBitmap(bmp, 0f, 0f, bmpPaint)
            canvas.restore()
        } else {
            canvas.save()
            canvas.translate(offX, offY); canvas.scale(scale, scale)
            drawContent(canvas)
            canvas.restore()
        }

        // Aktif çizgi her zaman canlı çizilir (gecikmesiz his)
        liveStroke?.let { s ->
            val pred = predictedPoint
            if (pred != null && toolMode == ToolMode.PEN) s.points.add(pred)
            canvas.save()
            canvas.translate(offX, offY); canvas.scale(scale, scale)
            StrokeRenderer.draw(canvas, s, scale, live = true)
            canvas.restore()
            if (pred != null && toolMode == ToolMode.PEN) s.points.removeAt(s.points.size - 1)
        }

        eraserCursor?.let {
            paint.reset(); paint.isAntiAlias = true
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2f
            paint.color = 0x88000000.toInt()
            canvas.drawCircle(it.x * scale + offX, it.y * scale + offY, eraserRadius, paint)
        }

        // Seçili görselin çerçevesi ve köşe tutamakları (ekran uzayında, zoom'dan bağımsız boyut)
        activeImage?.let { img -> drawImageHandles(canvas, img) }

        // Kement çizimi ve seçim vurgusu
        if (toolMode == ToolMode.LASSO && lassoPoints.size >= 2) {
            canvas.save()
            canvas.translate(offX, offY); canvas.scale(scale, scale)
            paint.reset(); paint.isAntiAlias = true
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1.6f / scale
            paint.color = MaterialBluePrimary
            paint.pathEffect = android.graphics.DashPathEffect(floatArrayOf(10f / scale, 6f / scale), 0f)
            val dpath = Path()
            dpath.moveTo(lassoPoints[0].x, lassoPoints[0].y)
            for (i in 1 until lassoPoints.size) dpath.lineTo(lassoPoints[i].x, lassoPoints[i].y)
            if (lassoClosed) dpath.close()
            canvas.drawPath(dpath, paint)
            if (lassoClosed) {
                paint.style = Paint.Style.FILL
                paint.pathEffect = null
                paint.alpha = 28
                canvas.drawPath(dpath, paint)
            }
            canvas.restore()
        }
    }

    /** Seçili görselin çerçevesi + 4 köşe tutamağı. Boyutları zoom'dan etkilenmez. */
    private fun drawImageHandles(canvas: Canvas, img: ImageLayer) {
        val l = img.x * scale + offX
        val t = img.y * scale + offY
        val r = (img.x + img.w) * scale + offX
        val b = (img.y + img.h) * scale + offY

        paint.reset(); paint.isAntiAlias = true
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        paint.color = MaterialBluePrimary
        canvas.drawRect(l, t, r, b, paint)

        val corners = arrayOf(l to t, r to t, l to b, r to b)
        for ((hx, hy) in corners) {
            paint.style = Paint.Style.FILL
            paint.color = 0xFFFFFFFF.toInt()
            canvas.drawCircle(hx, hy, handleRadiusPx, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2.5f
            paint.color = MaterialBluePrimary
            canvas.drawCircle(hx, hy, handleRadiusPx, paint)
        }
    }

    private fun rebuildCache() {
        val c = cacheCanvas ?: return
        cacheBmp?.eraseColor(Color.TRANSPARENT)
        c.save()
        c.translate(offX, offY); c.scale(scale, scale)
        drawContent(c)
        c.restore()
        cacheScale = scale; cacheOffX = offX; cacheOffY = offY
        cacheDirty = false
    }

    private val srcRect = Rect()
    private val dstRect = RectF()

    private fun drawContent(canvas: Canvas) {
        val l = toWorldX(0f); val t = toWorldY(0f)
        val r = toWorldX(width.toFloat()); val b = toWorldY(height.toFloat())

        // 1) PDF katmanları
        for (layer in doc.pdfs) {
            if (layer.x > r || layer.x + layer.w < l || layer.y > b || layer.y + layer.h < t) continue
            val bmp = PdfCache.bitmapFor(layer, scale) ?: continue
            srcRect.set(0, 0, bmp.width, bmp.height)
            dstRect.set(layer.x, layer.y, layer.x + layer.w, layer.y + layer.h)
            canvas.drawBitmap(bmp, srcRect, dstRect, bmpPaint)
        }

        // 1b) Görseller — mürekkebin altında kalır, üzerine yazılabilir
        for (im in doc.images) {
            if (im.x > r || im.x + im.w < l || im.y > b || im.y + im.h < t) continue
            val bmp = ImageStore.bitmapFor(im, scale) ?: continue
            srcRect.set(0, 0, bmp.width, bmp.height)
            dstRect.set(im.x, im.y, im.x + im.w, im.y + im.h)
            canvas.drawBitmap(bmp, srcRect, dstRect, bmpPaint)
        }

        // 2) Fosforlu kalemler (mürekkebin altında kalır)
        for (s in doc.strokes) {
            if (s.pen != PenType.HIGHLIGHTER) continue
            if (!s.intersectsRect(l, t, r, b)) continue
            StrokeRenderer.draw(canvas, s, scale)
        }

        // 3) Diğer tüm çizgiler
        for (s in doc.strokes) {
            if (s.pen == PenType.HIGHLIGHTER) continue
            if (!s.intersectsRect(l, t, r, b)) continue
            StrokeRenderer.draw(canvas, s, scale)
        }

        // 4) Metinler
        for (item in doc.texts) {
            if (item.x > r || item.y > b || item.y + item.size * 3 < t) continue
            textPaint.reset(); textPaint.isAntiAlias = true
            textPaint.color = item.color
            textPaint.textSize = item.size
            textPaint.isFakeBoldText = item.bold
            textPaint.textSkewX = if (item.italic) -0.25f else 0f
            textPaint.typeface = android.graphics.Typeface.create(
                com.inknote.model.TextFontFamily.fromId(item.fontFamily).typefaceFamily,
                if (item.bold) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL
            )
            var y = item.y
            for (line in item.text.split("\n")) {
                canvas.drawText(line, item.x, y, textPaint)
                y += item.size * 1.3f
            }
        }
    }

    /** Sonsuz kağıt zemini: ekranda görünen bölge için üretilir (istek 7). */
    private fun drawPaper(canvas: Canvas) {
        canvas.drawColor(doc.paperColor)
        if (doc.paper == PaperType.BLANK) return

        var step = 44f
        while (step * scale < 14f) step *= 2f
        while (step * scale > 130f) step /= 2f

        // Kağıt koyu mu açık mı olduğuna göre çizgi/benek rengini uyarla:
        // açık kağıtta hafif koyu, koyu kağıtta (gece modu vb.) hafif açık çizgiler.
        val r = android.graphics.Color.red(doc.paperColor)
        val g = android.graphics.Color.green(doc.paperColor)
        val b = android.graphics.Color.blue(doc.paperColor)
        val luminance = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
        val lineBase = if (luminance > 0.5f) 0x000000 else 0xFFFFFF
        val lineColor = (0x28 shl 24) or lineBase
        val dotColor = (0x3C shl 24) or lineBase

        paint.reset(); paint.isAntiAlias = true
        paint.color = lineColor
        paint.strokeWidth = 1f
        paint.style = Paint.Style.STROKE

        val wl = toWorldX(0f); val wt = toWorldY(0f)
        val wr = toWorldX(width.toFloat()); val wb = toWorldY(height.toFloat())

        when (doc.paper) {
            PaperType.GRID, PaperType.MUSIC -> {
                var x = floor(wl / step) * step
                while (x < wr) { val sx = x * scale + offX; canvas.drawLine(sx, 0f, sx, height.toFloat(), paint); x += step }
                var y = floor(wt / step) * step
                while (y < wb) { val sy = y * scale + offY; canvas.drawLine(0f, sy, width.toFloat(), sy, paint); y += step }
            }
            PaperType.LINED -> {
                var y = floor(wt / step) * step
                while (y < wb) { val sy = y * scale + offY; canvas.drawLine(0f, sy, width.toFloat(), sy, paint); y += step }
            }
            PaperType.DOTS -> {
                paint.style = Paint.Style.FILL
                paint.color = dotColor
                var x = floor(wl / step) * step
                while (x < wr) {
                    var y = floor(wt / step) * step
                    while (y < wb) {
                        canvas.drawCircle(x * scale + offX, y * scale + offY, 1.6f, paint)
                        y += step
                    }
                    x += step
                }
            }
            else -> {}
        }
    }

    companion object {
        const val MIN_SCALE = 0.08f
        const val MAX_SCALE = 12f
        private const val MaterialBluePrimary = 0xFF3F5EA8.toInt()
    }
}
