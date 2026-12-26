@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.starreader.mobile

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asComposeCanvas
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.platform.PlatformContext
import androidx.compose.ui.scene.CanvasLayersComposeScene
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.IntSize
import kotlin.test.*
import kotlinx.coroutines.*
import org.jetbrains.skia.Surface

/** Check the shared reader controls on Linux, before the more expensive Mac UI test. */
class MobileInteractionTest {
    @Test fun jumpFromContentsAndResume() = inLibrary { store ->
        runBlocking(Dispatchers.Main) {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            val app = LibraryState(Bridge(FakeService(), "2.5.2", ""), store, store.staged("none.jpg"), scope)
            val text = (1..10).joinToString("") { "第${it}章 风的方向\n清晨，海面升起一束柔和的光。\n" }
            store.write(store.staged("intro.txt"), text)
            val book = store.importDocument("intro.txt", "星阅试读.txt")
            app.loading = false
            app.reduced = true
            app.edit { it.copy(books = listOf(book)) }
            val phone = PhoneScreen(app)
            try {
                phone.tap("星阅试读")
                phone.visible("海面升起")
                phone.menu()
                phone.tap("目录")
                phone.tap("正倒序")
                phone.checkRow("第10章")
                phone.tap("正倒序")
                phone.checkRow("第1章")
                phone.tap("正倒序")
                phone.checkRow("第10章")
                phone.tap("第10章")
                phone.visible("第10章")
                phone.visible("海面升起")
                phone.menu()
                phone.tap("目录")
                phone.visible("未读 8")
                phone.visible("读过 2")
                phone.tap("未读 8")
                phone.checkRow("第2章")
                phone.visible("第9章")
                assertEquals(setOf(0, 9), app.data.book(book.id)!!.visited)
                phone.tap(Offset(195f, 67f)) // outside the sheet
                phone.menu()
                phone.tap("返回")
                phone.tap("星阅试读")
                phone.visible("海面升起")
                assertEquals(9, app.reader?.index)
                phone.menu()
                phone.tap("返回")
                phone.tap("我的")
                phone.visible("搜索设置")
                phone.tap("主题工坊")
                phone.tap("恢复默认")
                phone.visible("使用中")
                Unit
            } finally {
                phone.close()
                scope.cancel()
            }
        }
    }
}

internal suspend fun checkScreenNavigation(app: LibraryState) {
    app.page = Panel.SHELF
    val phone = PhoneScreen(app)
    try {
        phone.visible("睡前书单")
        phone.visible("继续阅读")
        phone.tap("发现")
        phone.visible("海风邮局")
        phone.tap("书圈")
        phone.visible("星光周榜")
        phone.visible("九月")
        phone.tap("阅历")
        phone.visible("阅读日历")
        phone.tap("我的")
        phone.visible("南风")
        phone.tap("主题工坊")
        phone.visible("实时预览")
    } finally {
        phone.close()
    }
}

private class PhoneScreen(app: LibraryState) {
    private val owners = mutableListOf<SemanticsOwner>()
    private val context = object : PlatformContext by PlatformContext.Empty {
        override val semanticsOwnerListener = object : PlatformContext.SemanticsOwnerListener {
            override fun onSemanticsOwnerAppended(semanticsOwner: SemanticsOwner) { owners.add(semanticsOwner) }
            override fun onSemanticsOwnerRemoved(semanticsOwner: SemanticsOwner) { owners.remove(semanticsOwner) }
            override fun onSemanticsChange(semanticsOwner: SemanticsOwner) {}
            override fun onLayoutChange(semanticsOwner: SemanticsOwner, semanticsNodeId: Int) {}
        }
    }
    private val surface = Surface.makeRasterN32Premul(390, 844)
    private val scene = CanvasLayersComposeScene(size = IntSize(390, 844),
        coroutineContext = Dispatchers.Main.immediate, platformContext = context)
    private var nanos = 0L

    init { scene.setContent { StarShell(app) } }

    private suspend fun frames(n: Int = 8) {
        repeat(n) {
            nanos += 80_000_000L
            scene.render(surface.canvas.asComposeCanvas(), nanos)
            delay(12)
        }
    }

    // The iOS bridge presents content descriptions in preference to text.
    private fun SemanticsNode.label(): String = with(config) {
        getOrNull(SemanticsProperties.ContentDescription)?.joinToString("\n")
            ?: getOrNull(SemanticsProperties.EditableText)?.text
            ?: getOrNull(SemanticsProperties.Text)?.joinToString("\n") { it.text }.orEmpty()
    }

    private fun nodes(): List<SemanticsNode> = owners.asReversed()
        .flatMap { it.getAllSemanticsNodes(mergingEnabled = true) }
        .filter { !it.boundsInRoot.isEmpty }

    suspend fun visible(word: String): SemanticsNode {
        repeat(35) {
            frames(2)
            nodes().firstOrNull { word in it.label() }?.let { return it }
        }
        fail("Missing $word. Visible: " + nodes().map { it.label() }.filter { it.isNotBlank() })
    }

    suspend fun checkRow(title: String) {
        // The same chapter title also appears in the reader HUD behind the sheet.
        val row = nodes().singleOrNull { node ->
            title in node.label() && node.config.getOrNull(SemanticsProperties.StateDescription) != null &&
                node.config.getOrNull(SemanticsActions.OnClick) != null
        } ?: fail("Missing interactive chapter row $title: " + nodes().map { it.label() })
        val rect = row.boundsInRoot
        assertTrue(rect.height >= 48f && rect.width >= 44f, "Clipped $title at $rect")
    }

    suspend fun menu() {
        if (nodes().none { "目录" in it.label() }) tap(Offset(195f, 465f))
        visible("目录")
    }

    suspend fun tap(word: String) = tap(visible(word).boundsInRoot.center)

    suspend fun tap(at: Offset) {
        scene.sendPointerEvent(PointerEventType.Press, at)
        scene.sendPointerEvent(PointerEventType.Release, at)
        frames()
    }

    fun close() {
        scene.close()
        surface.close()
    }
}
