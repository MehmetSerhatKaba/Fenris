package com.inknote.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.AutoFixOff
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FontDownload
import androidx.compose.material.icons.filled.Gesture
import androidx.compose.material.icons.filled.HighlightAlt
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Redo
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.inknote.data.LibraryRepository
import com.inknote.ink.HandwritingRecognizer
import com.inknote.ink.InkCanvasView
import com.inknote.model.EraserMode
import com.inknote.model.PaperType
import com.inknote.model.PenType
import com.inknote.model.ShapeType
import com.inknote.model.TextItem
import com.inknote.model.ToolMode
import com.inknote.pdf.PdfCache
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(pageId: String, onBack: () -> Unit) {

    val context = LocalContext.current
    val repo = remember { LibraryRepository.get(context) }
    val pageDoc = remember(pageId) { repo.loadPage(pageId) }
    val meta = remember(pageId) { repo.get(pageId) }

    var canvas by remember { mutableStateOf<InkCanvasView?>(null) }

    // --- araç durumu ---
    var toolbarOpen by remember { mutableStateOf(true) }
    var tool by remember { mutableStateOf(ToolMode.PEN) }
    var penType by remember { mutableStateOf(PenType.BALLPOINT) }
    var penColor by remember { mutableIntStateOf(0xFF111111.toInt()) }
    var penWidth by remember { mutableFloatStateOf(PenType.BALLPOINT.defaultWidth) }
    var eraserMode by remember { mutableStateOf(EraserMode.PARTIAL) }
    var eraserRadius by remember { mutableFloatStateOf(22f) }
    var smoothingLevel by remember { mutableIntStateOf(com.inknote.ink.StrokeRenderer.smoothingLevel) }
    var shape by remember { mutableStateOf(ShapeType.LINE) }
    var fingerDraw by remember { mutableStateOf(false) }
    var paper by remember { mutableStateOf(pageDoc.paper) }
    var paperColor by remember { mutableIntStateOf(pageDoc.paperColor) }
    var zoomLabel by remember { mutableIntStateOf(100) }
    var historyTick by remember { mutableIntStateOf(0) }
    var hasSelection by remember { mutableStateOf(false) }

    // El yazısı -> metin tanıma durumu
    val scope = rememberCoroutineScope()
    var isRecognizing by remember { mutableStateOf(false) }
    var recognizeError by remember { mutableStateOf<String?>(null) }
    var recognizeResult by remember { mutableStateOf<String?>(null) }
    var recognitionLang by remember { mutableStateOf(HandwritingRecognizer.Lang.TURKISH) }

    // Yazarken kelime kelime otomatik metne çevirme
    var autoConvert by remember { mutableStateOf(false) }
    var autoFont by remember { mutableStateOf(com.inknote.model.TextFontFamily.SANS) }
    var showFontSheet by remember { mutableStateOf(false) }
    var autoConvertBusy by remember { mutableStateOf(false) }
    var modelReady by remember { mutableStateOf(false) }
    var hasImageSelected by remember { mutableStateOf(false) }

    var modelDownloading by remember { mutableStateOf(false) }

    // Otomatik çevirme açıldığında dil modeli hazır değilse arka planda indirilir
    // (~20 MB, cihazda kalır; sonraki açılışlarda anında hazırdır).
    LaunchedEffect(autoConvert, recognitionLang) {
        if (!autoConvert) { modelReady = false; return@LaunchedEffect }
        modelDownloading = true
        modelReady = try {
            HandwritingRecognizer.isModelDownloaded(recognitionLang) ||
                    HandwritingRecognizer.ensureModelDownloaded(recognitionLang)
        } catch (e: Exception) { false }
        modelDownloading = false
        if (!modelReady) {
            recognizeError = "Yazı tanıma modeli indirilemedi. İnternete bağlanıp tekrar deneyin."
            autoConvert = false
        }
    }

    var showColorPicker by remember { mutableStateOf(false) }
    var showPaperSheet by remember { mutableStateOf(false) }
    var textTarget by remember { mutableStateOf<Triple<TextItem?, Float, Float>?>(null) }

    // Her kalem türü kendi kalınlığını hatırlasın
    val widthMemory = remember { mutableMapOf<PenType, Float>() }

    val pdfPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            val local = PdfCache.importToLocal(context, uri)
            if (local != null) canvas?.addPdf(local.absolutePath)
        }
    }

    val imagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            val local = com.inknote.pdf.ImageStore.importToLocal(context, uri)
            if (local != null) {
                canvas?.addImage(local.absolutePath)
                // Eklenen görsel hemen seçili gelir; kement aracıyla tutamaklar kullanılabilir.
                tool = ToolMode.LASSO
            }
        }
    }

    // --- yazma yumuşatma seviyesi değiştiğinde motoru güncelle ve önbelleği temizle ---
    LaunchedEffect(smoothingLevel) {
        com.inknote.ink.StrokeRenderer.smoothingLevel = smoothingLevel
        com.inknote.ink.StrokeRenderer.clearCache()
        canvas?.invalidateCache()
    }

    // --- otomatik kayıt ---
    LaunchedEffect(pageId) {
        while (true) {
            delay(6000)
            canvas?.saveViewport()
            repo.savePage(pageDoc)
        }
    }
    DisposableEffect(pageId) {
        onDispose {
            canvas?.saveViewport()
            pageDoc.paper = paper
            pageDoc.paperColor = paperColor
            repo.savePage(pageDoc)
        }
    }

    Box(Modifier.fillMaxSize()) {

        // ------------------------------------------------ tuval
        AndroidView(
            factory = { ctx ->
                InkCanvasView(ctx).apply {
                    this.doc = pageDoc
                    onContentChanged = { historyTick++ }
                    onTransformChanged = { s -> zoomLabel = (s * 100).toInt() }
                    onTextRequested = { existing, x, y -> textTarget = Triple(existing, x, y) }
                    onSelectionChanged = { has -> hasSelection = has }
                    onImageSelectionChanged = { img -> hasImageSelected = img != null }
                    // Kelime tamamlandığında tanıma burada, arka planda yapılır.
                    onAutoConvertRequest = { strokes ->
                        val view = this
                        autoConvertBusy = true
                        scope.launch {
                            val text = try {
                                HandwritingRecognizer.recognize(strokes, recognitionLang)
                            } catch (e: Exception) { null }
                            autoConvertBusy = false
                            if (!text.isNullOrBlank()) view.applyAutoConvert(strokes, text)
                        }
                    }
                    canvas = this
                }
            },
            modifier = Modifier.fillMaxSize(),
            update = { v ->
                v.toolMode = tool
                v.penType = penType
                v.penColor = penColor
                v.penWidth = penWidth
                v.eraserMode = eraserMode
                v.eraserRadius = eraserRadius
                v.shapeType = shape
                v.fingerDrawEnabled = fingerDraw
                v.autoConvertEnabled = autoConvert && modelReady
                v.autoConvertFont = autoFont.id
                if (v.doc.paper != paper) { v.doc.paper = paper; v.invalidateCache() }
            }
        )

        // ------------------------------------------------ araç çubuğu (istek 3)
        Column(Modifier.fillMaxWidth().align(Alignment.TopCenter)) {

            AnimatedVisibility(
                visible = toolbarOpen,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                val toolbarBg = remember(paperColor) { toolbarColorFor(paperColor) }
                val toolbarAccent = remember(paperColor) { toolbarAccentSurfaceFor(paperColor) }
                val toolbarOnColor = remember(paperColor) { toolbarOnColorFor(paperColor) }
                Surface(
                    tonalElevation = 4.dp,
                    shadowElevation = 8.dp,
                    color = toolbarBg,
                    shape = RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp)
                ) {
                    Column {
                        // Aktif kalem rengini yansıtan ince accent şerit
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .background(Color(penColor))
                        )
                        Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 10.dp)) {

                        // ---- Satır 1: geri, kalemler, renkler, geçmiş, paylaşım ----
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = {
                                    canvas?.saveViewport(); pageDoc.paper = paper; pageDoc.paperColor = paperColor
                                    repo.savePage(pageDoc); onBack()
                                },
                                modifier = Modifier.size(34.dp)
                            ) { Icon(Icons.Filled.ArrowBack, "Geri", tint = toolbarOnColor, modifier = Modifier.size(19.dp)) }

                            MiniDivider()

                            // Kalem uçları — tek satırda kaydırılabilir, referans tasarımdaki gibi
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                modifier = Modifier.weight(1f, fill = false)
                            ) {
                                items(PenType.entries.toList()) { p ->
                                    val isSelected = tool == ToolMode.PEN && penType == p
                                    PenTile(
                                        pen = p,
                                        selected = isSelected,
                                        inkColor = penColor
                                    ) {
                                        widthMemory[penType] = penWidth
                                        tool = ToolMode.PEN
                                        penType = p
                                        penWidth = widthMemory[p] ?: p.defaultWidth
                                    }
                                }
                            }

                            MiniDivider()

                            // Hızlı renkler — kalemi bırakmadan renk değiştirmek için
                            val quickTop = RecentColors.list.value.take(3)
                                .ifEmpty { listOf(0xFF111111.toInt(), 0xFFFFFFFF.toInt(), 0xFFE53935.toInt()) }
                            Row(horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                                quickTop.forEach { cVal ->
                                    Box(
                                        Modifier
                                            .size(30.dp)
                                            .clickable { penColor = cVal; if (tool != ToolMode.PEN) tool = ToolMode.PEN },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Box(
                                            Modifier
                                                .size(20.dp)
                                                .clip(CircleShape)
                                                .background(Color(cVal))
                                                .border(
                                                    if (penColor == cVal) 2.dp else 1.dp,
                                                    if (penColor == cVal) MaterialTheme.colorScheme.primary else Color(0x33000000),
                                                    CircleShape
                                                )
                                        )
                                    }
                                }
                                // Tam renk seçiciyi açan "+" benzeri küçük düğme
                                Box(
                                    Modifier
                                        .size(30.dp)
                                        .clickable { showColorPicker = true },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Box(
                                        Modifier
                                            .size(20.dp)
                                            .clip(CircleShape)
                                            .background(Color(penColor))
                                            .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                                    )
                                }
                            }

                            Spacer(Modifier.weight(1f))

                            val tick = historyTick // yeniden çizim tetikleyicisi
                            IconButton(
                                onClick = { canvas?.undo() },
                                enabled = tick >= 0 && canvas?.canUndo == true,
                                modifier = Modifier.size(34.dp)
                            ) { Icon(Icons.Filled.Undo, "Geri al", tint = toolbarOnColor.copy(alpha = if (canvas?.canUndo == true) 1f else 0.35f), modifier = Modifier.size(18.dp)) }
                            IconButton(
                                onClick = { canvas?.redo() },
                                enabled = tick >= 0 && canvas?.canRedo == true,
                                modifier = Modifier.size(34.dp)
                            ) { Icon(Icons.Filled.Redo, "İleri al", tint = toolbarOnColor.copy(alpha = if (canvas?.canRedo == true) 1f else 0.35f), modifier = Modifier.size(18.dp)) }
                            IconButton(
                                onClick = {
                                    canvas?.saveViewport()
                                    exportPdf(context, repo, pageDoc, meta?.name ?: "Sayfa")
                                },
                                modifier = Modifier.size(34.dp)
                            ) { Icon(Icons.Filled.Share, "PDF olarak dışa aktar", tint = toolbarOnColor, modifier = Modifier.size(18.dp)) }
                        }

                        HorizontalDivider(
                            modifier = Modifier.padding(top = 6.dp, bottom = 6.dp),
                            color = toolbarOnColor.copy(alpha = 0.1f)
                        )

                        // ---- Satır 1b: sayfa adı, yakınlaştırma, kağıt türü, araç çubuğunu kapat ----
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                meta?.name ?: "Sayfa",
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelLarge,
                                color = toolbarOnColor.copy(alpha = 0.85f),
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { canvas?.zoomBy(1f / 1.25f) },
                                modifier = Modifier.size(30.dp)
                            ) { Icon(Icons.Filled.ZoomOut, "Uzaklaş", tint = toolbarOnColor, modifier = Modifier.size(17.dp)) }
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = toolbarAccent,
                                modifier = Modifier.clickable { canvas?.resetView() }
                            ) {
                                Text(
                                    "%$zoomLabel", fontSize = 11.sp,
                                    color = toolbarOnColor,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                )
                            }
                            IconButton(
                                onClick = { canvas?.zoomBy(1.25f) },
                                modifier = Modifier.size(30.dp)
                            ) { Icon(Icons.Filled.ZoomIn, "Yakınlaş", tint = toolbarOnColor, modifier = Modifier.size(17.dp)) }
                            Spacer(Modifier.width(4.dp))
                            AssistChip(
                                onClick = { showPaperSheet = true },
                                label = { Text(paper.label, fontSize = 11.sp, color = toolbarOnColor) },
                                colors = AssistChipDefaults.assistChipColors(containerColor = toolbarAccent),
                                modifier = Modifier.height(28.dp)
                            )
                            IconButton(
                                onClick = { toolbarOpen = false },
                                modifier = Modifier.size(30.dp)
                            ) { Icon(Icons.Filled.ExpandLess, "Araç çubuğunu kapat", tint = toolbarOnColor, modifier = Modifier.size(18.dp)) }
                        }

                        HorizontalDivider(
                            modifier = Modifier.padding(top = 6.dp, bottom = 8.dp),
                            color = toolbarOnColor.copy(alpha = 0.1f)
                        )

                        // ---- Satır 2: diğer araçlar (tek parça segmented control) ----
                        Row(
                            Modifier.padding(top = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = toolbarAccent
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    SegmentButton(Icons.Filled.Delete, "Silgi", tool == ToolMode.ERASER) { tool = ToolMode.ERASER }
                                    SegmentDivider()
                                    SegmentButton(Icons.Filled.Category, "Şekil", tool == ToolMode.SHAPE) { tool = ToolMode.SHAPE }
                                    SegmentDivider()
                                    SegmentButton(Icons.Filled.TextFields, "Metin", tool == ToolMode.TEXT) { tool = ToolMode.TEXT }
                                    SegmentDivider()
                                    SegmentButton(Icons.Filled.HighlightAlt, "Kement", tool == ToolMode.LASSO) { tool = ToolMode.LASSO }
                                    SegmentDivider()
                                    SegmentButton(Icons.Filled.PictureAsPdf, "PDF", false) {
                                        pdfPicker.launch(arrayOf("application/pdf"))
                                    }
                                    SegmentDivider()
                                    SegmentButton(Icons.Filled.Image, "Görsel ekle", false) {
                                        imagePicker.launch(
                                            androidx.activity.result.PickVisualMediaRequest(
                                                ActivityResultContracts.PickVisualMedia.ImageOnly
                                            )
                                        )
                                    }
                                }
                            }

                            Spacer(Modifier.weight(1f))

                            // İstek 6: parmakla çizim anahtarı
                            Row(verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { fingerDraw = !fingerDraw }
                                    .padding(horizontal = 4.dp, vertical = 4.dp)) {
                                Icon(
                                    if (fingerDraw) Icons.Filled.Gesture else Icons.Filled.TouchApp,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                    tint = if (fingerDraw) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                                )
                                Text(
                                    if (fingerDraw) "Parmak: çizer" else "Parmak: gezer",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                                    modifier = Modifier.padding(start = 4.dp, end = 8.dp)
                                )
                            }
                        }

                        // ---- Satır 2b: yazarken otomatik metne çevirme + yazı tipi ----
                        Row(
                            Modifier.padding(top = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (autoConvert) MaterialTheme.colorScheme.primaryContainer else toolbarAccent,
                                modifier = Modifier.clickable { autoConvert = !autoConvert }
                            ) {
                                Row(
                                    Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        if (autoConvert) Icons.Filled.AutoFixHigh else Icons.Filled.AutoFixOff,
                                        contentDescription = null,
                                        modifier = Modifier.size(17.dp),
                                        tint = if (autoConvert) MaterialTheme.colorScheme.onPrimaryContainer
                                        else toolbarOnColor.copy(alpha = 0.7f)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        "Otomatik metin",
                                        fontSize = 12.sp,
                                        color = if (autoConvert) MaterialTheme.colorScheme.onPrimaryContainer
                                        else toolbarOnColor.copy(alpha = 0.8f)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        if (autoConvert) "AÇIK" else "KAPALI",
                                        fontSize = 11.sp,
                                        color = if (autoConvert) MaterialTheme.colorScheme.onPrimaryContainer
                                        else toolbarOnColor.copy(alpha = 0.45f)
                                    )
                                }
                            }

                            Spacer(Modifier.width(8.dp))

                            // Yazı tipi seçici — çevrilen metnin görünümünü belirler
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = toolbarAccent,
                                modifier = Modifier.clickable { showFontSheet = true }
                            ) {
                                Row(
                                    Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Filled.FontDownload,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                        tint = toolbarOnColor.copy(alpha = 0.7f)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        autoFont.label,
                                        fontSize = 13.sp,
                                        fontFamily = composeFontFor(autoFont),
                                        color = toolbarOnColor
                                    )
                                    Icon(
                                        Icons.Filled.ExpandMore,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp),
                                        tint = toolbarOnColor.copy(alpha = 0.6f)
                                    )
                                }
                            }

                            Spacer(Modifier.width(8.dp))
                            Text(
                                when {
                                    modelDownloading -> "yazı tanıma hazırlanıyor…"
                                    autoConvertBusy -> "çevriliyor…"
                                    autoConvert -> "yazdıkça kelimeler metne dönüşür"
                                    else -> ""
                                },
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = toolbarOnColor.copy(alpha = 0.55f)
                            )
                        }

                        // ---- Satır 2c: seçili görselin boyut denetimleri ----
                        if (hasImageSelected) {
                            Row(
                                Modifier.padding(top = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Filled.Image, contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "Görsel seçili — köşelerden sürükleyerek boyutlandırın",
                                    fontSize = 12.sp,
                                    color = toolbarOnColor.copy(alpha = 0.75f)
                                )
                                Spacer(Modifier.width(10.dp))
                                TextButton(onClick = { canvas?.scaleActiveImage(0.8f) }) { Text("Küçült") }
                                TextButton(onClick = { canvas?.scaleActiveImage(1.25f) }) { Text("Büyüt") }
                                TextButton(onClick = { canvas?.deleteActiveImage() }) {
                                    Text("Sil", color = Color(0xFFD32F2F))
                                }
                                TextButton(onClick = { canvas?.selectImage(null) }) { Text("Bitti") }
                            }
                        }

                        // ---- Satır 3: seçilen aracın ayarları ----
                        when (tool) {
                            ToolMode.PEN, ToolMode.SHAPE -> {
                                if (tool == ToolMode.SHAPE) {
                                    LazyRow(
                                        Modifier.padding(top = 4.dp),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        items(ShapeType.entries.toList()) { s ->
                                            FilterChip(
                                                selected = shape == s,
                                                onClick = { shape = s },
                                                label = { Text(s.label, fontSize = 12.sp) }
                                            )
                                        }
                                    }
                                }

                                Row(
                                    Modifier.padding(top = 2.dp, bottom = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    // renk düğmesi (istek 5) — seçili rengi yansıtan hafif dış halka
                                    Box(
                                        Modifier
                                            .size(36.dp)
                                            .clip(CircleShape)
                                            .background(Color(penColor).copy(alpha = 0.18f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Box(
                                            Modifier
                                                .size(28.dp)
                                                .clip(CircleShape)
                                                .background(Color(penColor))
                                                .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape)
                                                .clickable { showColorPicker = true }
                                        )
                                    }
                                    MiniDivider()
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier.width(150.dp)) {
                                        items(RecentColors.list.value) { c ->
                                            Box(
                                                Modifier
                                                    .size(24.dp)
                                                    .clip(CircleShape)
                                                    .background(Color(c))
                                                    .border(1.dp, Color(0x33000000), CircleShape)
                                                    .clickable { penColor = c }
                                            )
                                        }
                                    }
                                    MiniDivider()
                                    Text(
                                        "Kalınlık", fontSize = 12.sp,
                                        color = toolbarOnColor.copy(alpha = 0.75f)
                                    )
                                    Slider(
                                        value = penWidth,
                                        onValueChange = { penWidth = it },
                                        valueRange = 0.5f..48f,
                                        colors = SliderDefaults.colors(
                                            thumbColor = Color(penColor),
                                            activeTrackColor = Color(penColor).copy(alpha = 0.85f),
                                            inactiveTrackColor = toolbarOnColor.copy(alpha = 0.18f)
                                        ),
                                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = toolbarAccent
                                    ) {
                                        Text(
                                            String.format("%.1f", penWidth), fontSize = 12.sp,
                                            color = toolbarOnColor,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }

                                if (tool == ToolMode.PEN) {
                                    Row(
                                        Modifier.padding(bottom = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            "Yazma hissi", fontSize = 12.sp,
                                            color = toolbarOnColor.copy(alpha = 0.75f)
                                        )
                                        Slider(
                                            value = smoothingLevel.toFloat(),
                                            onValueChange = { smoothingLevel = it.toInt() },
                                            valueRange = 0f..3f,
                                            steps = 2,
                                            colors = SliderDefaults.colors(
                                                thumbColor = toolbarOnColor,
                                                activeTrackColor = toolbarOnColor.copy(alpha = 0.7f),
                                                inactiveTrackColor = toolbarOnColor.copy(alpha = 0.18f)
                                            ),
                                            modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                                        )
                                        Text(
                                            when (smoothingLevel) {
                                                0 -> "Ham"
                                                1 -> "Doğal"
                                                2 -> "Akıcı"
                                                else -> "Çok Akıcı"
                                            },
                                            fontSize = 11.sp,
                                            color = toolbarOnColor.copy(alpha = 0.75f)
                                        )
                                    }
                                }
                            }

                            ToolMode.ERASER -> {
                                Row(
                                    Modifier.padding(top = 4.dp, bottom = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    EraserMode.entries.forEach { m ->
                                        FilterChip(
                                            selected = eraserMode == m,
                                            onClick = { eraserMode = m },
                                            label = { Text(m.label, fontSize = 12.sp) }
                                        )
                                    }
                                    Text("Boyut", fontSize = 12.sp)
                                    Slider(
                                        value = eraserRadius,
                                        onValueChange = { eraserRadius = it },
                                        valueRange = 6f..90f,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(onClick = { canvas?.clearPage() }) { Text("Sayfayı temizle") }
                                }
                            }

                            ToolMode.LASSO -> {
                                Row(
                                    Modifier.padding(top = 4.dp, bottom = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (hasSelection) {
                                        Text("Seçim yapıldı", fontSize = 12.sp)
                                        TextButton(onClick = {
                                            recognizeError = null
                                            isRecognizing = true
                                            val strokes = canvas?.selectedStrokes?.toList() ?: emptyList()
                                            scope.launch {
                                                try {
                                                    val ok = HandwritingRecognizer.isModelDownloaded(recognitionLang)
                                                    if (!ok) HandwritingRecognizer.ensureModelDownloaded(recognitionLang)
                                                    val text = HandwritingRecognizer.recognize(strokes, recognitionLang)
                                                    isRecognizing = false
                                                    if (text.isNullOrBlank()) {
                                                        recognizeError = "Yazı tanınamadı, tekrar deneyin."
                                                    } else {
                                                        recognizeResult = text
                                                    }
                                                } catch (e: Exception) {
                                                    isRecognizing = false
                                                    recognizeError = "Tanıma başarısız oldu: ${e.message ?: "bilinmeyen hata"}"
                                                }
                                            }
                                        }, enabled = !isRecognizing) {
                                            Icon(Icons.Filled.TextFields, contentDescription = null,
                                                modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(if (isRecognizing) "Tanınıyor…" else "Metne çevir")
                                        }
                                        TextButton(onClick = { canvas?.duplicateSelection() }) { Text("Kopyala") }
                                        TextButton(onClick = { canvas?.deleteSelection() }) {
                                            Text("Sil", color = Color(0xFFD32F2F))
                                        }
                                        TextButton(onClick = { canvas?.clearSelection() }) { Text("Seçimi kaldır") }
                                    } else {
                                        Text(
                                            "Seçmek için bir alan çevirin; seçileni sürükleyerek taşıyın. " +
                                                    "Bir görsele dokunmak onu seçer — köşe tutamaklarından boyutlandırabilirsiniz.",
                                            fontSize = 12.sp
                                        )
                                    }
                                }
                            }

                            else -> {
                                Text(
                                    "Metin eklemek için kalemle sayfaya dokunun.",
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(vertical = 8.dp)
                                )
                            }
                        }
                    }
                    }
                }
            }

            if (!toolbarOpen) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    shadowElevation = 5.dp,
                    tonalElevation = 2.dp,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
                    modifier = Modifier
                        .padding(top = 8.dp, start = 12.dp)
                        .width(IntrinsicSize.Min)
                ) {
                    Row(
                        Modifier
                            .width(IntrinsicSize.Min)
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        // Aktif aracın küçük göstergesi — tıklanınca çubuğu tam açar
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { toolbarOpen = true }
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                        ) {
                            Icon(
                                when (tool) {
                                    ToolMode.ERASER -> Icons.Filled.Delete
                                    ToolMode.SHAPE -> Icons.Filled.Category
                                    ToolMode.TEXT -> Icons.Filled.TextFields
                                    else -> Icons.Filled.Edit
                                },
                                contentDescription = null,
                                modifier = Modifier.size(17.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Icon(Icons.Filled.ExpandMore, "Araç çubuğunu aç",
                                modifier = Modifier.size(15.dp))
                        }

                        MiniDivider()

                        // Hızlı silgi kısayolu — çubuk kapalıyken de tek dokunuşla silgiye geçilebilir
                        IconButton(
                            onClick = { tool = ToolMode.ERASER },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                Icons.Filled.Delete,
                                contentDescription = "Silgi",
                                modifier = Modifier.size(17.dp),
                                tint = if (tool == ToolMode.ERASER) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
                            )
                        }

                        MiniDivider()

                        // En hızlı erişilen 3 renk — kalemi bırakmadan renk değiştirmek için
                        val quick = RecentColors.list.value.take(3)
                            .ifEmpty { listOf(0xFF111111.toInt(), 0xFFE53935.toInt(), 0xFF1E88E5.toInt()) }
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.padding(start = 2.dp)) {
                            quick.forEach { c ->
                                Box(
                                    Modifier
                                        .size(36.dp) // dokunma hedefi tablette rahat kullanılabilsin diye büyük
                                        .clickable { penColor = c; if (tool == ToolMode.ERASER) tool = ToolMode.PEN },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Box(
                                        Modifier
                                            .size(22.dp)
                                            .clip(CircleShape)
                                            .background(Color(c))
                                            .border(
                                                if (penColor == c) 2.dp else 1.dp,
                                                if (penColor == c) MaterialTheme.colorScheme.primary else Color(0x33000000),
                                                CircleShape
                                            )
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // ---------------------------------------------------- renk seçici
    if (showColorPicker) {
        ModalBottomSheet(
            onDismissRequest = { showColorPicker = false },
            sheetState = rememberModalBottomSheetState()
        ) {
            ColorPickerPanel(
                initial = penColor,
                onColor = { penColor = it; showColorPicker = false },
                onDismiss = { showColorPicker = false }
            )
        }
    }

    // ---------------------------------------------------- yazı tipi seçici
    if (showFontSheet) {
        ModalBottomSheet(
            onDismissRequest = { showFontSheet = false },
            sheetState = rememberModalBottomSheetState()
        ) {
            Column(
                Modifier
                    .padding(start = 20.dp, end = 20.dp, bottom = 28.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text("Yazı dili", style = MaterialTheme.typography.titleMedium)
                Text(
                    "El yazısı bu dile göre tanınır. Yanlış dil, yanlış kelime demektir.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                    modifier = Modifier.padding(top = 4.dp, bottom = 10.dp)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HandwritingRecognizer.Lang.entries.forEach { lang ->
                        FilterChip(
                            selected = recognitionLang == lang,
                            onClick = { recognitionLang = lang },
                            label = { Text(lang.label, fontSize = 13.sp) }
                        )
                    }
                }

                Spacer(Modifier.height(20.dp))
                Text("Yazı tipi", style = MaterialTheme.typography.titleMedium)
                Text(
                    "El yazınız otomatik metne çevrilirken bu yazı tipi kullanılır.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                    modifier = Modifier.padding(top = 4.dp, bottom = 14.dp)
                )
                com.inknote.model.TextFontFamily.entries.forEach { f ->
                    val selected = autoFont == f
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                            .clickable { autoFont = f; showFontSheet = false }
                    ) {
                        Row(
                            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                // Her yazı tipi kendi karakteriyle önizlenir
                                Text(
                                    "Merhaba, notlarım",
                                    fontSize = 20.sp,
                                    fontFamily = composeFontFor(f),
                                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                                    else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    f.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                                )
                            }
                            if (selected) {
                                Icon(
                                    Icons.Filled.Check, contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // ---------------------------------------------------- kağıt türü ve rengi
    if (showPaperSheet) {
        ModalBottomSheet(
            onDismissRequest = { showPaperSheet = false },
            sheetState = rememberModalBottomSheetState()
        ) {
            Column(Modifier.padding(20.dp)) {
                Text("Kağıt türü", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(10.dp))
                PaperType.entries.forEach { p ->
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            paper = p; pageDoc.paper = p; canvas?.invalidateCache()
                        }.padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = paper == p, onCheckedChange = null)
                        Spacer(Modifier.width(10.dp))
                        Text(p.label)
                    }
                }

                Spacer(Modifier.height(6.dp))
                Text("Kağıt rengi", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(10.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(PAPER_COLORS) { c ->
                        Box(
                            Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Color(c))
                                .border(
                                    if (paperColor == c) 3.dp else 1.dp,
                                    if (paperColor == c) MaterialTheme.colorScheme.primary else Color(0x33000000),
                                    CircleShape
                                )
                                .clickable {
                                    paperColor = c; pageDoc.paperColor = c; canvas?.invalidateCache()
                                }
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    // ---------------------------------------------------- metin diyaloğu
    textTarget?.let { (existing, wx, wy) ->
        var value by remember(existing, wx, wy) { mutableStateOf(existing?.text ?: "") }
        var fontSize by remember(existing, wx, wy) { mutableFloatStateOf(existing?.size ?: 28f) }
        AlertDialog(
            onDismissRequest = { textTarget = null },
            title = { Text(if (existing == null) "Metin ekle" else "Metni düzenle") },
            text = {
                Column {
                    OutlinedTextField(
                        value = value,
                        onValueChange = { value = it },
                        label = { Text("Metin") },
                        modifier = Modifier.fillMaxWidth().height(160.dp)
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Punto", fontSize = 12.sp)
                        Slider(
                            value = fontSize, onValueChange = { fontSize = it },
                            valueRange = 10f..120f, modifier = Modifier.weight(1f).padding(start = 8.dp)
                        )
                        Text(fontSize.toInt().toString(), fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (value.isNotBlank()) {
                        val item = (existing?.copy() ?: TextItem(x = wx, y = wy)).apply {
                            text = value
                            size = fontSize
                            color = penColor
                        }
                        canvas?.commitText(existing, item)
                    } else if (existing != null) {
                        canvas?.deleteText(existing)
                    }
                    textTarget = null
                }) { Text("Tamam") }
            },
            dismissButton = {
                Row {
                    if (existing != null) {
                        TextButton(onClick = { canvas?.deleteText(existing); textTarget = null }) {
                            Text("Sil", color = Color(0xFFD32F2F))
                        }
                    }
                    TextButton(onClick = { textTarget = null }) { Text("Vazgeç") }
                }
            }
        )
    }

    // ---------------------------------------------------- el yazısı tanıma sonucu ve font seçimi
    recognizeResult?.let { rawText ->
        var editedText by remember(rawText) { mutableStateOf(rawText) }
        var chosenFont by remember { mutableStateOf(com.inknote.model.TextFontFamily.SANS) }
        var chosenSize by remember { mutableFloatStateOf(32f) }
        AlertDialog(
            onDismissRequest = { recognizeResult = null },
            title = { Text("Tanınan yazı") },
            text = {
                Column {
                    OutlinedTextField(
                        value = editedText,
                        onValueChange = { editedText = it },
                        label = { Text("Metin (gerekirse düzeltin)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(12.dp))
                    Text("Yazı tipi", style = MaterialTheme.typography.labelMedium)
                    LazyRow(
                        Modifier.padding(top = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(com.inknote.model.TextFontFamily.entries.toList()) { f ->
                            FilterChip(
                                selected = chosenFont == f,
                                onClick = { chosenFont = f },
                                label = {
                                    Text(f.label, fontFamily = composeFontFor(f))
                                }
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    // Seçilen yazı tipiyle önizleme
                    Text(
                        editedText.ifBlank { "Önizleme" },
                        fontSize = chosenSize.sp,
                        fontFamily = composeFontFor(chosenFont),
                        modifier = Modifier.padding(top = 4.dp)
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                        Text("Punto", fontSize = 12.sp)
                        Slider(
                            value = chosenSize, onValueChange = { chosenSize = it },
                            valueRange = 12f..96f, modifier = Modifier.weight(1f).padding(start = 8.dp)
                        )
                        Text(chosenSize.toInt().toString(), fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    canvas?.replaceSelectionWithText(
                        editedText, fontSize = chosenSize, color = penColor, fontFamily = chosenFont.id
                    )
                    recognizeResult = null
                }) { Text("Metne çevir") }
            },
            dismissButton = {
                TextButton(onClick = { recognizeResult = null }) { Text("Vazgeç") }
            }
        )
    }

    recognizeError?.let { err ->
        AlertDialog(
            onDismissRequest = { recognizeError = null },
            title = { Text("Tanıma başarısız") },
            text = { Text(err) },
            confirmButton = { TextButton(onClick = { recognizeError = null }) { Text("Tamam") } }
        )
    }
}

private val PAPER_COLORS = listOf(
    0xFFFDFDFB.toInt(), // kırık beyaz (varsayılan)
    0xFFFFFFFF.toInt(), // saf beyaz
    0xFFF7F1E3.toInt(), // krem
    0xFFFBEFD9.toInt(), // fildişi
    0xFFF0F4F8.toInt(), // soğuk gri-mavi
    0xFFE8F5E9.toInt(), // soluk yeşil
    0xFFFFF3E0.toInt(), // soluk turuncu
    0xFF2B2B2B.toInt(), // koyu (gece modu kağıdı)
)

/**
 * Kağıt renginden araç çubuğu için uyumlu bir yüzey rengi türetir.
 * Kağıt açıksa araç çubuğu biraz daha koyu/doygun bir tonu, kağıt koyuysa
 * (gece modu vb.) biraz daha açık bir tonu kullanır — böylece her zaman
 * kağıtla aynı renk ailesinde ama görsel olarak ayırt edilebilir kalır.
 */
private fun toolbarColorFor(paperColor: Int): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(paperColor, hsv)
    val isDark = hsv[2] < 0.5f
    val hue = hsv[0]
    val sat = (hsv[1] * 0.35f + 0.06f).coerceIn(0.04f, 0.22f) // hafif doygunluk, aşırıya kaçmadan
    val value = if (isDark) (hsv[2] + 0.14f).coerceAtMost(0.92f) else (hsv[2] - 0.06f).coerceAtLeast(0.90f)
    return Color.hsv(hue, sat, value)
}

/** Araç çubuğu üzerindeki ikincil yüzeyler (chip'ler, segment arka planları) için biraz daha belirgin ton. */
private fun toolbarAccentSurfaceFor(paperColor: Int): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(paperColor, hsv)
    val isDark = hsv[2] < 0.5f
    val hue = hsv[0]
    val sat = (hsv[1] * 0.45f + 0.1f).coerceIn(0.06f, 0.28f)
    val value = if (isDark) (hsv[2] + 0.22f).coerceAtMost(0.96f) else (hsv[2] - 0.13f).coerceAtLeast(0.82f)
    return Color.hsv(hue, sat, value)
}

/** Araç çubuğu üzerindeki metin/ikonların okunabilir kalması için zıt renk. */
private fun toolbarOnColorFor(paperColor: Int): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(paperColor, hsv)
    return if (hsv[2] < 0.5f) Color(0xFFF2F2F2) else Color(0xFF1C1C1C)
}

private fun exportPdf(context: android.content.Context, repo: LibraryRepository, doc: com.inknote.model.PageDoc, name: String) {
    try {
        val dir = java.io.File(context.cacheDir, "exports").apply { mkdirs() }
        val safeName = name.ifBlank { "Sayfa" }.replace(Regex("[^A-Za-z0-9ığüşöçİĞÜŞÖÇ _-]"), "")
        val out = java.io.File(dir, "$safeName.pdf")
        val ok = PdfCache.exportPageToPdf(context, doc, out)
        if (!ok) return
        val uri = androidx.core.content.FileProvider.getUriForFile(
            context, "${context.packageName}.fileprovider", out
        )
        val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(android.content.Intent.EXTRA_STREAM, uri)
            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(android.content.Intent.createChooser(intent, "PDF olarak paylaş"))
    } catch (_: Exception) { }
}

/**
 * Model katmanındaki yazı tipini Compose'un kullanabileceği FontFamily'ye çevirir.
 * Android'in kendi aile adları (sans-serif-condensed, casual, serif-monospace…)
 * doğrudan Typeface üzerinden alınır; böylece tuvalde çizilen metinle önizleme
 * birebir aynı görünür. Cihazda olmayan bir aile sessizce varsayılana düşer.
 */
private val fontFamilyCache = mutableMapOf<String, androidx.compose.ui.text.font.FontFamily>()

private fun composeFontFor(f: com.inknote.model.TextFontFamily): androidx.compose.ui.text.font.FontFamily =
    fontFamilyCache.getOrPut(f.id) {
        androidx.compose.ui.text.font.FontFamily(
            android.graphics.Typeface.create(f.typefaceFamily, android.graphics.Typeface.NORMAL)
        )
    }

@Composable
private fun SegmentButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Box(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon,
            contentDescription = label,
            modifier = Modifier.size(19.dp),
            tint = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
            else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
        )
    }
}

@Composable
private fun SegmentDivider() {
    Box(
        Modifier
            .width(1.dp)
            .height(18.dp)
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f))
    )
}

@Composable
private fun MiniDivider() {
    Box(
        Modifier
            .padding(horizontal = 4.dp)
            .width(1.dp)
            .height(20.dp)
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.15f))
    )
}

/** Kalem seçicide her tür için kısa, tanıdık ad. */
private fun shortPenLabel(pen: PenType): String = when (pen) {
    PenType.PENCIL -> "Kurşun"
    PenType.BALLPOINT -> "Tükenmez"
    PenType.GEL -> "Jel"
    PenType.FINELINER -> "Liner"
    PenType.FOUNTAIN -> "Dolma"
    PenType.BRUSH -> "Fırça"
    PenType.MARKER -> "Keçeli"
    PenType.HIGHLIGHTER -> "Fosforlu"
    PenType.CRAYON -> "Pastel"
    PenType.DASHED -> "Kesik"
}

/**
 * Kalem seçici kutucuğu: üstte o kalemin gerçekçi gövdesi, altında adı.
 * İkonun tek başına ayırt edilmesi zor olduğu için ad her zaman gösterilir —
 * on farklı kalem arasında hangisinin seçildiği tereddütsüz anlaşılır.
 */
@Composable
private fun PenTile(pen: PenType, selected: Boolean, inkColor: Int, onClick: () -> Unit) {
    Column(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                else Color.Transparent
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 5.dp, vertical = 4.dp)
            .width(44.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        PenPreviewIcon(pen, inkColor, selected)
        Text(
            shortPenLabel(pen),
            fontSize = 9.sp,
            maxLines = 1,
            overflow = TextOverflow.Visible,
            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
            else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
            modifier = Modifier.padding(top = 1.dp)
        )
    }
}

/**
 * Kalem türünün tanınabilir bir çizimi. Her tür kendi gerçek gövde oranı,
 * uç biçimi ve malzeme rengiyle çizilir; mürekkep rengi sadece o kalemin
 * gerçekten renk gösteren parçalarına (uç, mürekkep haznesi, gövde) uygulanır.
 */
@Composable
private fun PenPreviewIcon(pen: PenType, inkColor: Int, selected: Boolean) {
    val ink = Color(inkColor)
    val dim = if (selected) 1f else 0.75f
    androidx.compose.foundation.Canvas(Modifier.size(width = 20.dp, height = 30.dp)) {
        val w = size.width; val h = size.height
        val cx = w / 2f
        val outline = Color.Black.copy(alpha = 0.22f * dim)

        /** Gövde: dikdörtgen bir çubuk. */
        fun barrel(widthFrac: Float, top: Float, bottom: Float, fill: Color, fill2: Color? = null) {
            val bw = w * widthFrac
            val rect = androidx.compose.ui.geometry.Rect(cx - bw / 2f, top, cx + bw / 2f, bottom)
            val path = Path().apply { addRect(rect) }
            if (fill2 != null) drawPath(path, Brush.verticalGradient(listOf(fill, fill2)))
            else drawPath(path, fill)
            drawPath(path, outline, style = Stroke(width = 1f))
        }

        /** Sivri uç konisi. */
        fun cone(widthFrac: Float, tipY: Float, baseY: Float, fill: Color) {
            val bw = w * widthFrac
            val path = Path().apply {
                moveTo(cx - bw / 2f, baseY); lineTo(cx, tipY); lineTo(cx + bw / 2f, baseY); close()
            }
            drawPath(path, fill)
            drawPath(path, outline, style = Stroke(width = 1f))
        }

        when (pen) {
            PenType.PENCIL -> {
                // Altıgen sarı gövde + yontulmuş ahşap koni + grafit uç + metal bilezik ve silgi
                barrel(0.60f, h * 0.30f, h * 0.84f, Color(0xFFF7C948).copy(alpha = dim), Color(0xFFE0A82E).copy(alpha = dim))
                drawLine(Color.White.copy(alpha = 0.45f * dim),
                    Offset(cx - w * 0.10f, h * 0.30f), Offset(cx - w * 0.10f, h * 0.84f), strokeWidth = 1f)
                cone(0.60f, h * 0.06f, h * 0.30f, Color(0xFFD9B382).copy(alpha = dim))
                cone(0.20f, h * 0.06f, h * 0.17f, Color(0xFF3A3A3A).copy(alpha = dim))
                barrel(0.60f, h * 0.84f, h * 0.89f, Color(0xFFB9BDC2).copy(alpha = dim))
                barrel(0.56f, h * 0.89f, h * 0.98f, Color(0xFFEE8FA4).copy(alpha = dim))
            }
            PenType.BALLPOINT -> {
                // İnce beyaz gövde, konik metal uç, üstte renkli tıklama başı
                barrel(0.44f, h * 0.26f, h * 0.90f, Color(0xFFF2F2F2).copy(alpha = dim), Color(0xFFD8D8D8).copy(alpha = dim))
                cone(0.44f, h * 0.04f, h * 0.26f, Color(0xFFA8ADB3).copy(alpha = dim))
                drawCircle(ink.copy(alpha = dim), radius = w * 0.05f, center = Offset(cx, h * 0.06f))
                barrel(0.30f, h * 0.90f, h * 0.99f, ink.copy(alpha = dim))
            }
            PenType.GEL -> {
                // Şeffaf gövdeden görünen renkli mürekkep haznesi
                barrel(0.46f, h * 0.24f, h * 0.94f, Color(0xFFEDEFF2).copy(alpha = 0.85f * dim))
                barrel(0.22f, h * 0.30f, h * 0.90f, ink.copy(alpha = dim))
                cone(0.46f, h * 0.05f, h * 0.24f, Color(0xFF6E7378).copy(alpha = dim))
                cone(0.14f, h * 0.05f, h * 0.16f, ink.copy(alpha = dim))
            }
            PenType.FINELINER -> {
                // Dar koyu gövde ve iğne gibi ince uç — en ince çizgi
                barrel(0.34f, h * 0.22f, h * 0.96f, Color(0xFF33383D).copy(alpha = dim))
                barrel(0.34f, h * 0.22f, h * 0.30f, ink.copy(alpha = dim))
                drawLine(ink.copy(alpha = dim), Offset(cx, h * 0.03f), Offset(cx, h * 0.22f), strokeWidth = w * 0.09f)
            }
            PenType.FOUNTAIN -> {
                // Lake gövde, altın bilezik, yarıklı uç (nib)
                barrel(0.46f, h * 0.34f, h * 0.96f, Color(0xFF223A4E).copy(alpha = dim), Color(0xFF162836).copy(alpha = dim))
                barrel(0.48f, h * 0.30f, h * 0.36f, Color(0xFFCBA24C).copy(alpha = dim))
                cone(0.44f, h * 0.04f, h * 0.30f, Color(0xFFD9B45B).copy(alpha = dim))
                drawLine(Color(0xFF3A2F14).copy(alpha = dim),
                    Offset(cx, h * 0.06f), Offset(cx, h * 0.24f), strokeWidth = 1.4f)
                drawCircle(Color(0xFF3A2F14).copy(alpha = dim), radius = w * 0.05f, center = Offset(cx, h * 0.24f))
            }
            PenType.BRUSH -> {
                // Ahşap sap + metal bilezik + yayvan kıl demeti
                barrel(0.34f, h * 0.42f, h * 0.98f, Color(0xFF9A6B3C).copy(alpha = dim), Color(0xFF7A5228).copy(alpha = dim))
                barrel(0.38f, h * 0.36f, h * 0.44f, Color(0xFFBFC4C9).copy(alpha = dim))
                val bristles = Path().apply {
                    moveTo(cx - w * 0.19f, h * 0.36f)
                    cubicTo(cx - w * 0.16f, h * 0.18f, cx - w * 0.04f, h * 0.08f, cx, h * 0.03f)
                    cubicTo(cx + w * 0.04f, h * 0.08f, cx + w * 0.16f, h * 0.18f, cx + w * 0.19f, h * 0.36f)
                    close()
                }
                drawPath(bristles, ink.copy(alpha = 0.9f * dim))
                drawPath(bristles, outline, style = Stroke(width = 1f))
            }
            PenType.MARKER -> {
                // Kalın gövde, omuzlu geçiş, geniş kesik uç
                barrel(0.72f, h * 0.34f, h * 0.98f, ink.copy(alpha = dim), ink.copy(alpha = 0.75f * dim))
                barrel(0.72f, h * 0.34f, h * 0.42f, Color.Black.copy(alpha = 0.18f * dim))
                cone(0.72f, h * 0.20f, h * 0.34f, Color(0xFF4A4A4A).copy(alpha = dim))
                barrel(0.40f, h * 0.04f, h * 0.21f, Color(0xFF2E2E2E).copy(alpha = dim))
            }
            PenType.HIGHLIGHTER -> {
                // Yassı şeffaf gövde + çok geniş düz kesik uç
                barrel(0.78f, h * 0.32f, h * 0.98f, ink.copy(alpha = 0.45f * dim), ink.copy(alpha = 0.30f * dim))
                barrel(0.78f, h * 0.32f, h * 0.40f, ink.copy(alpha = 0.65f * dim))
                val chisel = Path().apply {
                    moveTo(cx - w * 0.34f, h * 0.32f)
                    lineTo(cx - w * 0.30f, h * 0.05f)
                    lineTo(cx + w * 0.30f, h * 0.12f)
                    lineTo(cx + w * 0.34f, h * 0.32f)
                    close()
                }
                drawPath(chisel, ink.copy(alpha = 0.95f * dim))
                drawPath(chisel, outline, style = Stroke(width = 1f))
            }
            PenType.CRAYON -> {
                // Kısa kalın mum çubuk + sarma kağıt bandı + küt yuvarlak uç
                barrel(0.62f, h * 0.26f, h * 0.98f, ink.copy(alpha = 0.95f * dim), ink.copy(alpha = 0.78f * dim))
                cone(0.62f, h * 0.08f, h * 0.26f, ink.copy(alpha = dim))
                drawCircle(ink.copy(alpha = dim), radius = w * 0.10f, center = Offset(cx, h * 0.10f))
                // sarma kağıt: gövdenin ortasında açık renkli bant
                barrel(0.64f, h * 0.42f, h * 0.72f, Color.White.copy(alpha = 0.55f * dim))
                for (i in 0..1) {
                    val y = h * (0.50f + i * 0.12f)
                    drawLine(ink.copy(alpha = 0.55f * dim),
                        Offset(cx - w * 0.30f, y), Offset(cx + w * 0.30f, y), strokeWidth = 1.2f)
                }
            }
            PenType.DASHED -> {
                // Sade gövde + ucundan çıkan kesikli çizgi (ne çizdiği doğrudan görünsün)
                barrel(0.38f, h * 0.34f, h * 0.98f, Color(0xFF50565C).copy(alpha = dim))
                cone(0.38f, h * 0.20f, h * 0.34f, Color(0xFF9AA0A6).copy(alpha = dim))
                var y = h * 0.02f
                while (y < h * 0.20f) {
                    drawLine(ink.copy(alpha = dim), Offset(cx, y), Offset(cx, y + h * 0.045f),
                        strokeWidth = w * 0.14f)
                    y += h * 0.08f
                }
            }
        }
    }
}

@Composable
private fun ToolChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp)) },
        label = { Text(label, fontSize = 12.sp) },
        elevation = FilterChipDefaults.filterChipElevation(
            elevation = if (selected) 3.dp else 0.dp
        ),
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
            selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer
        ),
        modifier = Modifier.height(38.dp)
    )
}
