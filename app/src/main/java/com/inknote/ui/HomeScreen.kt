package com.inknote.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.layout.offset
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.inknote.data.ItemType
import com.inknote.data.LibraryItem
import com.inknote.data.LibraryRepository
import com.inknote.pdf.PdfCache
import androidx.compose.material3.ExperimentalMaterial3Api
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    folderId: String?,
    onNavigateFolder: (String?) -> Unit,
    onOpenPage: (String) -> Unit
) {
    val context = LocalContext.current
    val repo = remember { LibraryRepository.get(context) }
    var refresh by remember { mutableIntStateOf(0) }
    val items = remember(folderId, refresh) { repo.children(folderId) }
    val path = remember(folderId, refresh) { repo.pathOf(folderId) }

    var showCreateSheet by remember { mutableStateOf(false) }
    var nameDialog by remember { mutableStateOf<Pair<String, (String) -> Unit>?>(null) }
    var contextItem by remember { mutableStateOf<LibraryItem?>(null) }
    var moveTarget by remember { mutableStateOf<LibraryItem?>(null) }

    // --- basılı tutup sürükleyerek taşıma durumu ---
    // Konumlar, ızgarayı saran kutunun sol-üst köşesine göre tutulur.
    val cardBounds = remember { mutableStateMapOf<String, Rect>() }
    var dragItem by remember { mutableStateOf<LibraryItem?>(null) }
    var dragPos by remember { mutableStateOf(Offset.Zero) }
    var dragMoved by remember { mutableFloatStateOf(0f) }
    var gridOrigin by remember { mutableStateOf(Offset.Zero) }
    val density = LocalDensity.current

    // Bırakma hedefi her çağrıldığında güncel durumdan hesaplanır. Sürükleme
    // dinleyicisi tek sefer kurulduğu için, hedefi hazır bir değer olarak
    // yakalamak eski veriyi dondururdu — bu yüzden fonksiyon olarak tutuluyor.
    val currentItems by rememberUpdatedState(items)

    /** Sürüklenen öğenin o an üzerinde durduğu klasör (varsa). */
    fun hoverFolderId(): String? {
        val d = dragItem ?: return null
        return cardBounds.entries.firstOrNull { (id, r) ->
            id != d.id && r.contains(dragPos) && repo.get(id)?.type == ItemType.FOLDER
        }?.key
    }

    /** Klasör üzerinde değilken, bırakılırsa ekleneceği sıra konumu. */
    fun hoverIndex(): Int? {
        val d = dragItem ?: return null
        if (hoverFolderId() != null) return null
        val hit = currentItems.indexOfFirst {
            it.id != d.id && cardBounds[it.id]?.contains(dragPos) == true
        }
        return if (hit >= 0) hit else null
    }

    val hoveredFolder = hoverFolderId()

    // Uzun basış ile gerçek sürüklemeyi ayıran eşik. Bu kadar bile hareket
    // etmemişse kullanıcı taşımak değil menüyü açmak istemiştir.
    val dragSlopPx = with(density) { 12.dp.toPx() }
    val isDragging = dragItem != null && dragMoved >= dragSlopPx

    /**
     * Sürükleme bitişi. Compose, parmak hiç kıpırdamadan kalkarsa `onDragEnd`
     * yerine `onDragCancel` çağırdığı için ikisi de buraya bağlanır;
     * [committed] yalnızca gerçek bir bırakma olduğunda true'dur.
     */
    fun finishDrag(committed: Boolean) {
        val dragged = dragItem
        if (dragged != null) {
            if (dragMoved < dragSlopPx) {
                contextItem = dragged
            } else if (committed) {
                val folder = hoverFolderId()
                val index = hoverIndex()
                val upZone = dragPos.y < with(density) { 64.dp.toPx() }
                when {
                    folder != null -> if (repo.move(dragged.id, folder)) refresh++
                    // Üstteki şeride bırakma: bir üst klasöre taşı
                    upZone && folderId != null -> {
                        val parent = repo.get(folderId)?.parentId
                        if (repo.move(dragged.id, parent)) refresh++
                    }
                    index != null -> { repo.reorder(dragged.id, index); refresh++ }
                }
            }
        }
        dragItem = null
        dragMoved = 0f
    }

    val pdfPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            val local = PdfCache.importToLocal(context, uri)
            if (local != null) {
                val name = uri.lastPathSegment?.substringAfterLast('/')?.removeSuffix(".pdf") ?: "PDF"
                val item = repo.createPage(folderId, name)
                val doc = repo.loadPage(item.id)
                doc.pdfs.addAll(PdfCache.buildLayers(local.absolutePath, 1240f, 0f))
                repo.get(item.id)?.pdfPageCount = doc.pdfs.size
                repo.savePage(doc)
                refresh++
                onOpenPage(item.id)
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            if (path.isEmpty()) "Fenris" else path.last().name,
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                        if (path.isNotEmpty()) {
                            LazyRow {
                                item {
                                    Text(
                                        "Ana ekran / ",
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.clickable { onNavigateFolder(null) }
                                    )
                                }
                                items(path) { p ->
                                    Text(
                                        p.name + " / ",
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.clickable { onNavigateFolder(p.id) }
                                    )
                                }
                            }
                        }
                    }
                },
                navigationIcon = {
                    if (folderId != null) {
                        IconButton(onClick = {
                            onNavigateFolder(repo.get(folderId)?.parentId)
                        }) { Icon(Icons.Filled.ArrowBack, contentDescription = "Geri") }
                    } else {
                        IconButton(onClick = {}) { Icon(Icons.Filled.Home, contentDescription = null) }
                    }
                }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showCreateSheet = true },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("Yeni") }
            )
        }
    ) { pad ->

        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(pad), contentAlignment = Alignment.Center) {
                Text(
                    "Burası boş.\n\"Yeni\" ile dosya, sayfa veya PDF ekleyin.",
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                )
            }
        } else {
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(pad)
                    .onGloballyPositioned { gridOrigin = it.positionInRoot() }
            ) {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(158.dp),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    // Bir öğe sürüklenirken ızgara kaymasın
                    userScrollEnabled = dragItem == null
                ) {
                    items(items, key = { it.id }) { item ->
                        LibraryCard(
                            item = item,
                            isDragging = isDragging && dragItem?.id == item.id,
                            isDropTarget = isDragging && hoveredFolder == item.id,
                            modifier = Modifier
                                .onGloballyPositioned { coords ->
                                    val p = coords.positionInRoot() - gridOrigin
                                    cardBounds[item.id] = Rect(p, coords.size.toSize())
                                }
                                .pointerInput(item.id) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = { local ->
                                            dragItem = item
                                            dragMoved = 0f
                                            dragPos = (cardBounds[item.id]?.topLeft ?: Offset.Zero) + local
                                        },
                                        onDrag = { change, delta ->
                                            change.consume()
                                            dragPos += delta
                                            dragMoved += delta.getDistance()
                                        },
                                        onDragEnd = { finishDrag(committed = true) },
                                        onDragCancel = { finishDrag(committed = false) }
                                    )
                                },
                            onClick = {
                                if (item.type == ItemType.FOLDER) onNavigateFolder(item.id)
                                else onOpenPage(item.id)
                            }
                        )
                    }
                }

                // Sürükleme sırasında üstte beliren "üst klasöre taşı" hedefi
                dragItem?.takeIf { isDragging }?.let { dragged ->
                    if (folderId != null) {
                        val parentName = repo.get(folderId)?.parentId?.let { repo.get(it)?.name } ?: "Ana ekran"
                        val overUp = dragPos.y < with(density) { 64.dp.toPx() }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (overUp) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.surfaceVariant,
                            shadowElevation = 6.dp,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 8.dp)
                        ) {
                            Row(
                                Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Filled.DriveFileMove, contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                    tint = if (overUp) MaterialTheme.colorScheme.onPrimary
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "\"$parentName\" klasörüne taşımak için buraya bırakın",
                                    fontSize = 12.sp,
                                    color = if (overUp) MaterialTheme.colorScheme.onPrimary
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    // Parmağın altında süzülen kart kopyası
                    val bounds = cardBounds[dragged.id]
                    if (bounds != null) {
                        Box(
                            Modifier
                                .offset {
                                    IntOffset(
                                        (dragPos.x - bounds.width / 2f).toInt(),
                                        (dragPos.y - bounds.height / 2f).toInt()
                                    )
                                }
                                .size(
                                    with(density) { bounds.width.toDp() },
                                    with(density) { bounds.height.toDp() }
                                )
                                .alpha(0.9f)
                        ) {
                            LibraryCard(
                                item = dragged,
                                isDragging = false,
                                isDropTarget = false,
                                elevation = 12.dp,
                                onClick = {}
                            )
                        }
                    }
                }
            }
        }
    }

    // ---- Yeni oluştur menüsü ----
    if (showCreateSheet) {
        ModalBottomSheet(
            onDismissRequest = { showCreateSheet = false },
            sheetState = rememberModalBottomSheetState()
        ) {
            Column(Modifier.padding(bottom = 28.dp)) {
                SheetRow(Icons.Filled.Folder, "Yeni dosya", "İçine dosya, sayfa ve PDF koyabilirsiniz") {
                    showCreateSheet = false
                    nameDialog = "Yeni dosya" to { name ->
                        repo.createFolder(folderId, name, 0xFF6C8AE4.toInt()); refresh++
                    }
                }
                SheetRow(Icons.Filled.Description, "Yeni sayfa", "Sonsuz tuval") {
                    showCreateSheet = false
                    nameDialog = "Yeni sayfa" to { name ->
                        val item = repo.createPage(folderId, name); refresh++; onOpenPage(item.id)
                    }
                }
                SheetRow(Icons.Filled.PictureAsPdf, "PDF aç", "Cihazdan PDF seçip üzerine yazın") {
                    showCreateSheet = false
                    pdfPicker.launch(arrayOf("application/pdf"))
                }
            }
        }
    }

    // ---- İsim diyaloğu ----
    nameDialog?.let { (title, action) ->
        var text by remember(title) { mutableStateOf(defaultName(title)) }
        AlertDialog(
            onDismissRequest = { nameDialog = null },
            title = { Text(title) },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    label = { Text("İsim") }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    action(text.ifBlank { defaultName(title) })
                    nameDialog = null
                }) { Text("Oluştur") }
            },
            dismissButton = { TextButton(onClick = { nameDialog = null }) { Text("Vazgeç") } }
        )
    }

    // ---- Uzun basınca çıkan menü ----
    contextItem?.let { item ->
        AlertDialog(
            onDismissRequest = { contextItem = null },
            title = { Text(item.name) },
            text = {
                Text(
                    "Taşımak için karta basılı tutup sürükleyebilirsiniz. " +
                            "Klasörün üstüne bırakınca içine girer."
                )
            },
            confirmButton = {
                Column {
                    TextButton(onClick = {
                        contextItem = null
                        nameDialog = "Yeniden adlandır" to { n -> repo.rename(item.id, n); refresh++ }
                    }) { Text("Yeniden adlandır") }
                    TextButton(onClick = {
                        moveTarget = item; contextItem = null
                    }) { Text("Başka klasöre taşı…") }
                    if (item.type == ItemType.PAGE) {
                        TextButton(onClick = {
                            repo.duplicatePage(item.id); refresh++; contextItem = null
                        }) { Text("Çoğalt") }
                    }
                    TextButton(onClick = {
                        repo.delete(item.id); refresh++; contextItem = null
                    }) { Text("Sil", color = Color(0xFFD32F2F)) }
                }
            },
            dismissButton = { TextButton(onClick = { contextItem = null }) { Text("Kapat") } }
        )
    }

    // ---- Klasör seçerek taşıma (sürüklemeye alternatif, uzak klasörler için) ----
    moveTarget?.let { item ->
        val destinations = remember(item.id) { repo.allFoldersFor(item.id) }
        ModalBottomSheet(
            onDismissRequest = { moveTarget = null },
            sheetState = rememberModalBottomSheetState()
        ) {
            Column(Modifier.padding(bottom = 28.dp)) {
                Text(
                    "\"${item.name}\" nereye taşınsın?",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 4.dp)
                )
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                SheetRow(Icons.Filled.Home, "Ana ekran", "En üst seviye") {
                    if (repo.move(item.id, null)) refresh++
                    moveTarget = null
                }
                destinations.forEach { folder ->
                    val depth = repo.pathOf(folder.id).size
                    SheetRow(
                        Icons.Filled.Folder,
                        folder.name,
                        repo.pathOf(folder.parentId).joinToString(" / ") { it.name }
                            .ifBlank { "Ana ekran" },
                        indent = ((depth - 1) * 12).dp
                    ) {
                        if (repo.move(item.id, folder.id)) refresh++
                        moveTarget = null
                    }
                }
            }
        }
    }
}

private fun defaultName(title: String): String {
    val stamp = SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()).format(Date())
    return when {
        title.contains("dosya") -> "Dosya $stamp"
        title.contains("sayfa") -> "Sayfa $stamp"
        else -> "Adsız"
    }
}

@Composable
private fun SheetRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    indent: androidx.compose.ui.unit.Dp = 0.dp,
    onClick: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 20.dp + indent, top = 14.dp, bottom = 14.dp, end = 20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(16.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
        }
    }
}

@Composable
private fun LibraryCard(
    item: LibraryItem,
    isDragging: Boolean,
    isDropTarget: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    elevation: androidx.compose.ui.unit.Dp = 2.dp
) {
    val context = LocalContext.current
    var thumb by remember(item.id, item.updatedAt) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }

    // Sayfalar için gerçek içerik önizlemesi, arka planda üretilir; dosyalar için gerek yok.
    LaunchedEffect(item.id, item.updatedAt) {
        if (item.type == ItemType.PAGE) {
            thumb = withContext(Dispatchers.IO) {
                try {
                    val repo = LibraryRepository.get(context)
                    val doc = repo.loadPage(item.id)
                    if (doc.strokes.isEmpty() && doc.pdfs.isEmpty() && doc.texts.isEmpty()) null
                    else PdfCache.renderThumbnail(doc, 480, 330).asImageBitmap()
                } catch (e: Exception) { null }
            }
        }
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            // Sürüklenen kartın kendisi yerinde soluk bir boşluk olarak kalır
            .alpha(if (isDragging) 0.3f else 1f)
            .then(
                if (isDropTarget) Modifier.border(
                    2.5.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(14.dp)
                ) else Modifier
            )
            .clickable(onClick = onClick),
        elevation = CardDefaults.cardElevation(
            defaultElevation = if (isDropTarget) 8.dp else elevation
        ),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(112.dp)
                    .background(
                        if (item.type == ItemType.FOLDER) Color(item.color).copy(alpha = 0.16f)
                        else Color(0xFFFFFFFF)
                    ),
                contentAlignment = Alignment.Center
            ) {
                val bmp = thumb
                if (bmp != null) {
                    Image(
                        bitmap = bmp,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                    if (item.pdfPageCount > 0) {
                        Icon(
                            Icons.Filled.PictureAsPdf,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(6.dp)
                                .size(18.dp)
                        )
                    }
                } else {
                    Icon(
                        if (item.type == ItemType.FOLDER) Icons.Filled.Folder
                        else if (item.pdfPageCount > 0) Icons.Filled.PictureAsPdf
                        else Icons.Filled.Description,
                        contentDescription = null,
                        tint = if (item.type == ItemType.FOLDER) Color(item.color)
                        else MaterialTheme.colorScheme.primary.copy(alpha = 0.75f),
                        modifier = Modifier.size(46.dp)
                    )
                }
            }
            Column(Modifier.padding(10.dp)) {
                Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium)
                Text(
                    SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(Date(item.updatedAt)),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                )
            }
        }
    }
}
