package com.inknote.data

import android.content.Context
import com.inknote.model.PageDoc
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

@Serializable
enum class ItemType { FOLDER, PAGE }

/**
 * Kütüphanedeki her şey tek bir ağaçta tutulur.
 * FOLDER = "dosya" (içine dosya/sayfa/pdf eklenebilir)
 * PAGE   = sonsuz tuval sayfası (içine PDF gömülebilir)
 */
@Serializable
data class LibraryItem(
    val id: String = UUID.randomUUID().toString(),
    val parentId: String?,          // null = kök (ana ekran)
    val type: ItemType,
    var name: String,
    val createdAt: Long = System.currentTimeMillis(),
    var updatedAt: Long = System.currentTimeMillis(),
    var color: Int = 0xFF6C8AE4.toInt(),   // klasör rengi
    var pdfPageCount: Int = 0,             // PDF'ten oluşturulmuş sayfalar için bilgi
    /**
     * Kullanıcının sürükleyerek belirlediği sıra. -1 = henüz elle sıralanmamış;
     * bu öğeler ada göre, elle sıralananların ardından listelenir.
     */
    var sortIndex: Int = -1
)

@Serializable
data class LibraryIndex(val items: MutableList<LibraryItem> = mutableListOf())

class LibraryRepository(context: Context) {

    private val appCtx = context.applicationContext
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = false }

    private val root: File get() = File(appCtx.filesDir, "inknote").apply { mkdirs() }
    private val indexFile: File get() = File(root, "library.json")
    private val pagesDir: File get() = File(root, "pages").apply { mkdirs() }

    @Volatile private var index: LibraryIndex = load()

    private fun load(): LibraryIndex = try {
        if (indexFile.exists()) json.decodeFromString(indexFile.readText()) else LibraryIndex()
    } catch (e: Exception) {
        LibraryIndex()
    }

    @Synchronized
    private fun persist() {
        try {
            val tmp = File(root, "library.tmp")
            tmp.writeText(json.encodeToString(index))
            tmp.renameTo(indexFile)
        } catch (_: Exception) { }
    }

    // ---------- Ağaç işlemleri ----------

    /**
     * Bir klasörün içeriği. Klasörler önce gelir; her grup içinde kullanıcının
     * elle verdiği sıra (sortIndex) geçerlidir, elle sıralanmamışlar ada göre sona eklenir.
     */
    fun children(parentId: String?): List<LibraryItem> =
        index.items.filter { it.parentId == parentId }
            .sortedWith(
                compareBy(
                    { it.type != ItemType.FOLDER },
                    { if (it.sortIndex >= 0) 0 else 1 },
                    { if (it.sortIndex >= 0) it.sortIndex else 0 },
                    { it.name.lowercase() }
                )
            )

    /**
     * [id]'li öğeyi, bulunduğu klasörde [targetIndex] konumuna taşır ve
     * kardeşlerinin sırasını yeniden numaralandırır.
     */
    fun reorder(id: String, targetIndex: Int) {
        val item = get(id) ?: return
        val siblings = children(item.parentId).toMutableList()
        val from = siblings.indexOfFirst { it.id == id }
        if (from < 0) return
        siblings.removeAt(from)
        siblings.add(targetIndex.coerceIn(0, siblings.size), item)
        siblings.forEachIndexed { i, s -> s.sortIndex = i }
        persist()
    }

    fun get(id: String): LibraryItem? = index.items.firstOrNull { it.id == id }

    fun pathOf(id: String?): List<LibraryItem> {
        val out = ArrayList<LibraryItem>()
        var cur = id?.let { get(it) }
        while (cur != null) {
            out.add(0, cur)
            cur = cur.parentId?.let { get(it) }
        }
        return out
    }

    /**
     * [movingId] öğesinin taşınabileceği tüm klasörler, ağaç sırasında.
     * Öğenin kendisi ve alt klasörleri listeye girmez (döngü oluşmasın),
     * hâlihazırda bulunduğu klasör de gösterilmez.
     */
    fun allFoldersFor(movingId: String): List<LibraryItem> {
        val moving = get(movingId)
        val blocked = HashSet<String>()
        fun collect(id: String) {
            blocked.add(id)
            index.items.filter { it.parentId == id }.forEach { collect(it.id) }
        }
        collect(movingId)

        val out = ArrayList<LibraryItem>()
        fun walk(parentId: String?) {
            index.items.filter { it.parentId == parentId && it.type == ItemType.FOLDER }
                .sortedBy { it.name.lowercase() }
                .forEach {
                    if (it.id !in blocked) {
                        if (it.id != moving?.parentId) out.add(it)
                        walk(it.id)
                    }
                }
        }
        walk(null)
        return out
    }

    fun createFolder(parentId: String?, name: String, color: Int): LibraryItem {
        val item = LibraryItem(parentId = parentId, type = ItemType.FOLDER, name = name, color = color)
        index.items.add(item); persist(); return item
    }

    fun createPage(parentId: String?, name: String): LibraryItem {
        val item = LibraryItem(parentId = parentId, type = ItemType.PAGE, name = name)
        index.items.add(item)
        savePage(PageDoc(id = item.id))
        persist()
        return item
    }

    fun rename(id: String, newName: String) {
        get(id)?.let { it.name = newName; it.updatedAt = System.currentTimeMillis(); persist() }
    }

    fun setColor(id: String, color: Int) {
        get(id)?.let { it.color = color; persist() }
    }

    /**
     * Öğeyi başka bir klasöre taşır. Bir klasörün kendi içine (veya kendi
     * alt klasörüne) taşınması sessizce reddedilir — ağaç bozulmaz.
     * @return taşıma gerçekleştiyse true
     */
    fun move(id: String, newParentId: String?): Boolean {
        val item = get(id) ?: return false
        if (item.parentId == newParentId) return false
        if (id == newParentId) return false
        var p = newParentId
        while (p != null) { if (p == id) return false; p = get(p)?.parentId }
        val idx = index.items.indexOf(item)
        // Yeni klasörde elle sıra yok; ada göre yerine otursun.
        index.items[idx] = item.copy(parentId = newParentId, sortIndex = -1)
        persist()
        return true
    }

    fun delete(id: String) {
        val toRemove = ArrayList<LibraryItem>()
        fun collect(itemId: String) {
            val it = get(itemId) ?: return
            toRemove.add(it)
            index.items.filter { c -> c.parentId == itemId }.forEach { c -> collect(c.id) }
        }
        collect(id)
        toRemove.forEach {
            index.items.remove(it)
            File(pagesDir, "${it.id}.json").delete()
            File(pagesDir, "${it.id}.thumb.png").delete()
        }
        persist()
    }

    fun duplicatePage(id: String): LibraryItem? {
        val src = get(id) ?: return null
        if (src.type != ItemType.PAGE) return null
        val copy = LibraryItem(parentId = src.parentId, type = ItemType.PAGE, name = src.name + " (kopya)")
        index.items.add(copy)
        val doc = loadPage(src.id).copy(id = copy.id)
        savePage(doc)
        persist()
        return copy
    }

    // ---------- Sayfa içeriği ----------

    fun pageFile(id: String) = File(pagesDir, "$id.json")
    fun thumbFile(id: String) = File(pagesDir, "$id.thumb.png")

    fun loadPage(id: String): PageDoc = try {
        val f = pageFile(id)
        if (f.exists()) json.decodeFromString(f.readText()) else PageDoc(id = id)
    } catch (e: Exception) {
        PageDoc(id = id)
    }

    @Synchronized
    fun savePage(doc: PageDoc) {
        try {
            val tmp = File(pagesDir, "${doc.id}.tmp")
            tmp.writeText(json.encodeToString(doc))
            tmp.renameTo(pageFile(doc.id))
            get(doc.id)?.let { it.updatedAt = System.currentTimeMillis() }
            persist()
        } catch (_: Exception) { }
    }

    companion object {
        @Volatile private var INSTANCE: LibraryRepository? = null
        fun get(context: Context): LibraryRepository =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: LibraryRepository(context).also { INSTANCE = it }
            }
    }
}
