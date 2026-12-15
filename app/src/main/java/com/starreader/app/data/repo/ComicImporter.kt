package com.starreader.app.data.repo

import android.content.Context
import android.graphics.*
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract as Docs
import androidx.room.withTransaction
import com.starreader.app.data.local.*
import java.io.File
import java.util.UUID
import java.util.zip.ZipFile
import org.json.JSONArray

internal object ComicOrder : Comparator<String> {
    private val digits = Regex("[0-9]+")
    override fun compare(a: String, b: String): Int {
        val x = a.lowercase()
        val y = b.lowercase()
        var i = 0
        var j = 0
        while (i < x.length && j < y.length) {
            val p = digits.matchAt(x, i)
            val q = digits.matchAt(y, j)
            if (p != null && q != null) {
                val m = p.value.trimStart('0')
                val n = q.value.trimStart('0')
                if (m.length != n.length) return m.length.compareTo(n.length)
                if (m != n) return m.compareTo(n)
                i += p.value.length
                j += q.value.length
            } else {
                if (x[i] != y[j]) return x[i].compareTo(y[j])
                i++; j++
            }
        }
        return (x.length-i).compareTo(y.length-j).takeIf { it != 0 } ?: a.compareTo(b)
    }
}

internal class ComicImporter(private val context: Context, private val db: AppDatabase) {
    companion object {
        private fun image(name: String) = !name.startsWith("__MACOSX/") &&
            !name.substringAfterLast('/').startsWith('.') &&
            name.substringAfterLast('.').lowercase() in setOf("jpg","jpeg","png","webp","gif","bmp","avif")
        private fun zip(file: File): ZipFile = try {
            ZipFile(file, Charsets.UTF_8)
        } catch (e: Exception) { ZipFile(file, charset("GB18030")) }

        fun entries(file: File): Map<String,List<String>> = zip(file).use { z ->
            z.entries().asSequence().filter { !it.isDirectory && image(it.name) }.map { it.name }
                .sortedWith(ComicOrder).groupBy { it.substringBeforeLast('/',"") }.toSortedMap(ComicOrder)
        }

        fun accepts(file: File, name: String): Boolean {
            val signature = file.inputStream().use { input -> ByteArray(5).also { input.read(it) }.decodeToString() }
            if (signature == "%PDF-") return true
            if (!signature.startsWith("PK")) return false
            return zip(file).use { it.getEntry("META-INF/container.xml") == null && !name.endsWith(".epub",true) }
        }

        private fun <T> pdf(file: File, block: (PdfRenderer) -> T) =
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                PdfRenderer(fd).use(block)
            }

        fun bitmap(ctx: Context, path: String, page: String, width: Int): Bitmap {
            val file = File(path)
            if (file.extension == "pdf") return pdf(file) { renderer ->
                renderer.openPage(page.toInt()).use { p ->
                    val scale = minOf(width.toDouble()/p.width, 8192.0/p.height,
                        kotlin.math.sqrt(5000000.0/p.width/p.height))
                    Bitmap.createBitmap((p.width*scale).toInt().coerceAtLeast(1),
                        (p.height*scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888).also {
                        it.eraseColor(Color.WHITE)
                        p.render(it,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    }
                }
            }
            fun decode(open: () -> java.io.InputStream): Bitmap {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                open().use { BitmapFactory.decodeStream(it,null,opts) }
                require(opts.outWidth > 0 && opts.outHeight > 0)
                opts.inJustDecodeBounds = false
                while (opts.outWidth / opts.inSampleSize > width*2 || opts.outHeight / opts.inSampleSize > 8192 ||
                    (opts.outWidth / opts.inSampleSize).toLong() * (opts.outHeight / opts.inSampleSize) > 5000000)
                    opts.inSampleSize *= 2
                return requireNotNull(open().use { BitmapFactory.decodeStream(it,null,opts) })
            }
            if (path.startsWith("content:")) return decode { requireNotNull(ctx.contentResolver.openInputStream(Uri.parse(page))) }
            return zip(file).use { z ->
                val entry = requireNotNull(z.getEntry(page))
                require(entry.size in 1..100000000L)
                decode { z.getInputStream(entry) }
            }
        }

        fun remove(ctx: Context, book: BookEntity) {
            if (book.sourceType == BookEntity.SOURCE_LOCAL_COMIC && !book.filePath.startsWith("content:"))
                File(book.filePath).takeIf { it.canonicalFile.parentFile == File(ctx.filesDir,"comics") }?.delete()
            File(ctx.filesDir,"comic-offline/${book.id}").deleteRecursively()
            File(ctx.cacheDir,"comic-pdf/${book.id}").deleteRecursively()
        }
    }

    suspend fun archive(temp: File, name: String): Long {
        val isPdf = temp.inputStream().use { it.read() == 37 }
        val chapters = if (isPdf) pdf(temp) { doc ->
            mapOf("" to (0 until doc.pageCount).map { it.toString() })
        } else entries(temp)
        val file = File(File(context.filesDir,"comics").apply { mkdirs() },
            UUID.randomUUID().toString() + if (isPdf) ".pdf" else ".cbz")
        try {
            if (!temp.renameTo(file)) temp.copyTo(file)
            return persist(name.substringBeforeLast('.'), name, file.path, file.length(), chapters)
        } catch (e: Throwable) { file.delete(); throw e }
    }

    suspend fun folder(tree: Uri): Long {
        val groups = mutableMapOf<String,List<String>>()
        fun scan(id: String, group: String) {
            val files = mutableListOf<Pair<String,String>>()
            val dirs = mutableListOf<Pair<String,String>>()
            val columns = arrayOf(Docs.Document.COLUMN_DOCUMENT_ID,Docs.Document.COLUMN_DISPLAY_NAME,Docs.Document.COLUMN_MIME_TYPE)
            context.contentResolver.query(Docs.buildChildDocumentsUriUsingTree(tree,id),columns,null,null,null)?.use {
                while (it.moveToNext()) {
                    val name = it.getString(1) ?: continue
                    if (it.getString(2) == Docs.Document.MIME_TYPE_DIR) dirs.add(name to it.getString(0))
                    else if (image(name)) files.add(name to Docs.buildDocumentUriUsingTree(tree,it.getString(0)).toString())
                }
            }
            if (files.isNotEmpty()) groups[group] = files.sortedWith { a,b -> ComicOrder.compare(a.first,b.first) }.map { it.second }
            if (group.isEmpty()) dirs.forEach { scan(it.second,it.first) }
        }
        val root = Docs.getTreeDocumentId(tree)
        scan(root,"")
        val title = root.substringAfterLast('/').substringAfterLast(':').ifBlank { "图片漫画" }
        return persist(title,title,tree.toString(),0L,groups)
    }

    private suspend fun persist(title: String, name: String, path: String, size: Long, groups: Map<String,List<String>>): Long {
        val sorted = groups.filterValues { it.isNotEmpty() }.toSortedMap(ComicOrder)
        require(sorted.isNotEmpty()) { "没有找到漫画图片" }
        val cover = File(context.filesDir,"comic-${UUID.randomUUID()}.jpg")
        val thumb = runCatching {
            val bmp = bitmap(context,path,sorted.values.first().first(),360)
            cover.outputStream().use { check(bmp.compress(Bitmap.CompressFormat.JPEG,85,it)) }
            bmp.recycle()
            cover.path
        }.getOrNull()
        return db.withTransaction {
            val id = db.bookDao().insert(BookEntity(title=title,fileName=name,filePath=path,fileSize=size,
                charCount=0L,chapterCount=sorted.size,sourceType=BookEntity.SOURCE_LOCAL_COMIC,coverPath=thumb))
            db.chapterDao().insertAll(sorted.entries.mapIndexed { i, (chapter,pages) ->
                ChapterEntity(id,i,chapter.ifBlank { "全一话" },0,0,imagePathsJson=JSONArray(pages).toString(),downloadStatus=1)
            })
            id
        }
    }
}
