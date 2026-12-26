package com.starreader.app.ui.stats

import android.content.Intent
import android.graphics.*
import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import java.io.File
import java.time.LocalDate

@Composable
internal fun ReadingCardDialog(state: StatsUiState, close: () -> Unit) {
    val context = LocalContext.current
    ReadingPoster(state, LocalDate.now().toString(), close) { bitmap, share ->
        val image = bitmap.asAndroidBitmap()
        try {
            val name="StarReader_Card_"+System.currentTimeMillis()+".png"
            if(share) {
                val uri=withContext(Dispatchers.IO) {
                    val folder=File(context.cacheDir,"badge_cards").apply {mkdirs()}
                    folder.listFiles()?.filter {it.name.startsWith("StarReader_Card_") && System.currentTimeMillis()-it.lastModified()>86400000}?.forEach {it.delete()}
                    val file=File(folder,name)
                    file.outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG,100,it)) }
                    FileProvider.getUriForFile(context,context.packageName+".fileprovider",file)
                }
                val intent=Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM,uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                context.startActivity(Intent.createChooser(intent,"分享阅历名片"))
            } else {
                withContext(Dispatchers.IO) {
                    check(saveBitmapToGallery(context,image.copy(Bitmap.Config.ARGB_8888,false),name))
                }
                Toast.makeText(context,"已保存至相册 Pictures/StarReader",Toast.LENGTH_SHORT).show()
            }
        } catch(e:CancellationException) {throw e}
          catch(_:Exception) { Toast.makeText(context,"导出失败，请检查存储空间和分享应用",Toast.LENGTH_SHORT).show() }
    }
}
