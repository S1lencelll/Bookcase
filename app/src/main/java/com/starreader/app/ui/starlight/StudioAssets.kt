package com.starreader.app.ui.starlight

import android.content.*
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import java.io.File

/** Internal read-only media handles remain stable between launches. */
class StudioAssets:ContentProvider() {
    companion object {
        internal fun uri(ctx:Context,f:File):Uri=Uri.Builder().scheme("content").authority(ctx.packageName+".studio")
            .appendPath(f.parentFile!!.name).appendPath(f.name).build()
    }
    override fun onCreate()=true
    private fun file(uri:Uri):File {
        val path=uri.pathSegments
        require(path.size==2 && path[0].matches(Regex("[a-f0-9-]{36}")) && path[1].matches(Regex("[0-9]{1,4}[.][a-z0-9]{1,8}")))
        val base=File(context!!.filesDir,"studio-assets").canonicalFile
        val f=File(File(base,path[0]),path[1]).canonicalFile
        require(f.parentFile?.parentFile==base && f.isFile)
        return f
    }
    override fun openFile(uri:Uri,mode:String):ParcelFileDescriptor {
        require(mode=="r")
        return ParcelFileDescriptor.open(file(uri),ParcelFileDescriptor.MODE_READ_ONLY)
    }
    override fun getType(uri:Uri)=MimeTypeMap.getSingleton().getMimeTypeFromExtension(file(uri).extension) ?: "application/octet-stream"
    override fun query(uri:Uri,projection:Array<out String>?,selection:String?,args:Array<out String>?,sort:String?):MatrixCursor {
        val f=file(uri)
        val keys=projection ?: arrayOf(OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE)
        return MatrixCursor(keys).apply {
            val row=newRow()
            keys.forEach {row.add(when(it){OpenableColumns.DISPLAY_NAME->f.name;OpenableColumns.SIZE->f.length();else->null})}
        }
    }
    override fun insert(uri:Uri,values:ContentValues?):Uri?=null
    override fun update(uri:Uri,values:ContentValues?,selection:String?,args:Array<out String>?)=0
    override fun delete(uri:Uri,selection:String?,args:Array<out String>?)=0
}
