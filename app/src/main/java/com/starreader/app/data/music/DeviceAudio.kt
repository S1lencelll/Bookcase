package com.starreader.app.data.music

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.DocumentsContract
import java.util.ArrayDeque

internal data class DeviceSong(val uri:Uri, val name:String, val folder:String, val artist:String, val blocked:Boolean)
internal val audioPermission get() = if(Build.VERSION.SDK_INT >= 33) "android.permission.READ_MEDIA_AUDIO" else "android.permission.READ_EXTERNAL_STORAGE"
internal fun lockedSong(name:String):Boolean {
    val ext=name.trim().substringAfterLast('.',"").lowercase()
    return ext in setOf("ncm","kgm","kgma","vpr","kwm","mflac","mgg","mflac0","mgg1","mggl","tkm","kgg") || ext.startsWith("qmc")
}

internal fun deviceSongs(
    ctx: Context, tree: Uri? = null,
    onCloudFile: ((directoryId: String, uri: Uri, name: String) -> Unit)? = null,
    skipped: () -> Unit = {}
): List<DeviceSong> {
    val resolver=ctx.contentResolver
    val result=mutableListOf<DeviceSong>()
    if(tree==null) {
        val uri=MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val folder=if(Build.VERSION.SDK_INT>=29) "relative_path" else "_data"
        val cursor = runCatching {
            resolver.query(uri,arrayOf("_id","_display_name",folder,"artist"),null,null,"_display_name ASC")
        }.getOrNull() ?: resolver.query(uri,arrayOf("_id","_display_name"),null,null,null)
        requireNotNull(cursor).use { c ->
            val pathIndex = c.getColumnIndex(folder)
            val artistIndex = c.getColumnIndex("artist")
            while(c.moveToNext() && result.size<20000) {
                val name=c.getString(1) ?: continue
                val path=pathIndex.takeIf { it >= 0 }?.let { c.getString(it) }.orEmpty().substringBeforeLast('/').trimEnd('/').takeLast(96)
                result.add(DeviceSong(ContentUris.withAppendedId(uri,c.getLong(0)),name,path.ifBlank {"其他音乐"},
                    artistIndex.takeIf { it >= 0 }?.let { c.getString(it) }?.takeIf {it!="<unknown>"}.orEmpty(),lockedSong(name)))
            }
        }
    } else {
        val pending=ArrayDeque<Pair<String,String>>()
        val seen=hashSetOf<String>()
        pending.add(DocumentsContract.getTreeDocumentId(tree) to "所选文件夹")
        while(pending.isNotEmpty() && seen.size<1000 && result.size<20000) {
            val (id,dir)=pending.removeFirst()
            if(!seen.add(id)) continue
            val children=DocumentsContract.buildChildDocumentsUriUsingTree(tree,id)
            try {
                val cursor = resolver.query(children,arrayOf("document_id","_display_name","mime_type"),null,null,null)
                requireNotNull(cursor).use { c ->
                while(c.moveToNext() && result.size<20000) {
                    val child=c.getString(0) ?: continue
                    val name=c.getString(1) ?: continue
                    val mime=c.getString(2).orEmpty()
                    if(mime==DocumentsContract.Document.MIME_TYPE_DIR) {
                        if(pending.size<1000) pending.add(child to name)
                    } else {
                        val audio = audioCandidate(name, mime)
                        val cloudFile = onCloudFile != null && (name.trim().endsWith(".ncm",true) || name.trim().endsWith(".lrc",true))
                        if (!audio && !cloudFile) continue
                        val uri = DocumentsContract.buildDocumentUriUsingTree(tree, child)
                        if (cloudFile) onCloudFile?.invoke(id, uri, name)
                        if (audio) result.add(DeviceSong(uri, name, dir, "", lockedSong(name)))
                    }
                }
                }
            } catch (e: Exception) {
                if (id == DocumentsContract.getTreeDocumentId(tree)) throw e
                skipped()
            }
        }
        if (pending.isNotEmpty()) skipped()
    }
    return result.distinctBy { it.uri }
}

internal data class ImportReport(
    val added: Int, val duplicate: Int, val protected: Int, val failed: Int,
    val unreadable: Int = 0, val temporary: Int = 0, val importedIds: Set<String> = emptySet(),
    val neteaseFiles: Map<Uri,String> = emptyMap()
) {
    override fun toString() = buildList {
        add("已添加 $added 首")
        if (duplicate > 0) add("已有 $duplicate 首")
        if (protected > 0) add("$protected 首专用格式需在原应用播放")
        if (unreadable > 0) add("$unreadable 首无法访问，请重新选文件授权")
        if (failed > unreadable) add("${failed - unreadable} 首不支持或文件不完整")
        if (temporary > 0) add("$temporary 首仅获临时授权，建议改选下载目录")
    }.joinToString(" · ")
}
