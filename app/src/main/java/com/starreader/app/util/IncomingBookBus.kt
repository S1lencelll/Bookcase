package com.starreader.app.util

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.starreader.app.data.repo.LibraryRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

/** Activity 级队列在界面重建时继续导入，独立于当前显示的书架、阅读页或聊天页。 */
class IncomingBookBus(private val repository: LibraryRepository) : ViewModel() {
    data class Result(val openBook: Long?, val message: String)

    private val batches = Channel<List<Uri>>(Channel.UNLIMITED)
    private val completed = Channel<Result>(Channel.UNLIMITED)
    val results = completed.receiveAsFlow()

    init {
        viewModelScope.launch {
            for (batch in batches) {
                val imported = mutableListOf<Long>()
                var firstError: String? = null
                for (uri in batch) {
                    try {
                        imported.add(repository.importBook(uri, external = true))
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: SecurityException) {
                        firstError = firstError ?: "未获得读取权限，请从原应用重新分享文件"
                    } catch (error: Exception) {
                        firstError = firstError ?: error.message?.take(100) ?: "无法读取电子书或漫画"
                    }
                }
                val failed = batch.size - imported.size
                val message = when {
                    failed == 0 -> "已导入 ${imported.size} 本书"
                    imported.isEmpty() -> firstError ?: "导入失败"
                    else -> "已导入 ${imported.size} 本，失败 $failed 本。$firstError"
                }
                completed.send(Result(imported.singleOrNull()?.takeIf { batch.size == 1 }, message))
            }
        }
    }

    fun enqueue(uris: List<Uri>) {
        if (uris.isNotEmpty()) batches.trySend(uris.distinct())
    }
}
