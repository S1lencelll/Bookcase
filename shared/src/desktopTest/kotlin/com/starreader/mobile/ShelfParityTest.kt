package com.starreader.mobile

import com.starreader.app.ui.bookshelf.*
import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.serialization.encodeToString

class ShelfParityTest {
    private val medium = ShelfMedium.NOVELS
    private val novels = listOf(
        Volume(1,"前篇","one.txt",TXT,20,chapter=9, offset=17, progress=.43f,
            group="甲", readAt=20, added=10, visited=setOf(0,9)),
        Volume(2,"后篇","two.epub",EPUB,12,readAt=22,added=12),
        Volume(3,"别卷","else.cbz",COMIC,1,group="甲",offset=4)
    )
    private val original = Library(books=novels,folders=listOf(Folder("甲",false),Folder("甲",true)))
    @Test fun moveAndUndoSurviveReadingOneMorePage() {
        val (moved, record) = original.moveBooks(medium,setOf(1,2),"乙",true)
        val afterRead = moved.change(1) { it.copy(offset=117) }
        val restored = assertNotNull(record).undo(afterRead)
        assertEquals(original.books.map { it.group },restored.books.map { it.group })
        assertEquals(original.folders,restored.folders)
        assertEquals(117,restored.book(1)?.offset)
        assertEquals(setOf(0,9),restored.book(1)?.visited)
        assertFails { original.moveBooks(medium,setOf(1,3),"跨类",true) }
        assertFails { record.undo(afterRead.change(2){it.copy(group="甲")}) }
    }
    @Test fun manualOrderAndAppearancePersistPerShelf() {
        val look=ShelfLook(FolderStyle.STARS,3,5)
        val saved=original.ordered(medium,ShelfOrder(listOf(2,1),listOf("甲"),listOf("甲"),
            ShelfSort.MANUAL,mapOf("甲" to look)))
        val library=codec.decodeFromString<Library>(codec.encodeToString(saved))
        val idx=library.catalogFor(medium,library.ordered(medium),30)
        assertEquals(listOf(2L,1L),idx.books.map{it.id})
        assertEquals(look,idx.folders.single().look)
        assertEquals(ShelfOrder(),library.ordered(ShelfMedium.COMICS))
        val state=ShelfViewState<Volume>()
        assertEquals(listOf(2L),idx.page(state).books.map{it.id})
        assertEquals(listOf(1L),idx.page(state.copy(selectedGroup="甲")).books.map{it.id})
        assertEquals(2,idx.page(state.copy(batchMode=true)).books.size)
        assertEquals(1,idx.page(state.copy(query="前",isSearching=true)).books.size)
    }
    @Test fun renameDissolveAndRestoreKeepProgress() = inLibrary { store ->
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
        try {
            val app=LibraryState(Bridge(FakeService(),"test",""),store,store.root/"test",scope)
            app.loading=false
            app.edit { original }
            val control=ShelfController(app)
            control.enter("甲")
            control.actions().decorate("甲",ShelfLook(FolderStyle.LEAD,2,4))
            control.edit("甲","古典")
            assertEquals("古典",app.shelfView.selectedGroup)
            assertEquals(FolderStyle.LEAD,app.data.ordered(medium).looks["古典"]?.style)
            control.edit("古典","")
            assertFalse(app.shelfView.inside)
            assertEquals(novels.first().copy(group=""),app.data.book(1))
            assertEquals(novels.last(),app.data.book(3))
        } finally { scope.cancel() }
    }
}
