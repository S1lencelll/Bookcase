package com.starreader.app.ui.circle

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.starreader.app.StarReaderApp
import com.starreader.app.data.circle.*
import com.starreader.app.ui.circle.CircleUiTokens as T
import kotlinx.coroutines.delay


@Composable
internal fun SavePost(vm:CircleViewModel,post:CirclePost) {
    val local=personal(vm)
    val saved=post.id in local.favorites
    SavePostButton(saved){local.toggle("fav_post",post.id)}
}

@Composable
internal fun ProfileHistory(vm:CircleViewModel,profile:CircleProfile,own:Boolean,close:()->Unit,
                            edit:(()->Unit)?,search:(String)->Unit) {
    var tab by remember(profile.userId){mutableIntStateOf(0)}
    val local=personal(vm)
    if (profile.userId in local.blocked || profile.removed) return
    if (own) Row(Modifier.horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically) {
        if(edit!=null) TextButton(onClick=edit){ Text("编辑名片") }
        WishListButton(vm, onExplore = close)
    }
    ProfileHistoryTabs(own,tab){tab=it}
    val find=LocalFindWork.current
    key(profile.userId,tab) {
        PostResults(vm,user=if(tab==2) "" else profile.userId,books=tab==1,
            favorites=if(tab==2) local.favorites else null,
            open={close();vm.openHubPost(it)}, find={post->
                close()
                if(find==null) search(post.bookTitle) else find(post.mediaKind(),post.bookTitle)
            })
    }
}

@Composable
internal fun PostResults(vm:CircleViewModel, user:String="", books:Boolean=false, favorites:Set<String>?=null,
    query:String="",tag:String="", type:CirclePostType?=null, open:(CirclePost)->Unit,find:((CirclePost)->Unit)?=null) {
    val api=(LocalContext.current.applicationContext as StarReaderApp).container.circleApi
    val state by vm.uiState.collectAsStateWithLifecycle()
    val me by vm.identity.collectAsStateWithLifecycle()
    val cfg by vm.config.collectAsStateWithLifecycle()
    val server=cfg ?: return
    val local=personal(vm)
    val members=state.profiles.associateBy {it.userId}
    val term=query.trim()
    val matched=if(term.isBlank()) emptyList() else state.profiles.filter{it.nickname.contains(term,true)}.map{it.userId}
    val kind=if(books) CirclePostType.RECOMMEND else type
    val blocked=local.blocked
    val first=state.posts.filter { p ->
        (user.isBlank() || user==p.userId) && (favorites==null || p.id in favorites) &&
            (kind==null || p.postType==kind) && (tag.isBlank() || tag in p.tags) &&
            (term.isBlank() || p.userId in matched || listOf(p.bookTitle,p.bookAuthor,p.authorNickname,p.content).any {it.contains(term,true)})
    }
    key(server,me.userId,user,favorites,term,tag,kind) {
        var rows by remember { mutableStateOf(first) }
        var page by remember { mutableIntStateOf(0) }
        var retry by remember { mutableIntStateOf(0) }
        var loading by remember { mutableStateOf(true) }
        var error by remember { mutableStateOf(false) }
        var more by remember { mutableStateOf(false) }
        val ids=favorites?.sorted().orEmpty()
        LaunchedEffect(page,retry,matched) {
            loading=true
            error=false
            if(term.isNotBlank()) delay(320)
            val chunk=ids.drop(page*15).take(15)
            if(favorites!=null && chunk.isEmpty()) { loading=false;return@LaunchedEffect }
            api.fetchPosts(server,me.authToken,kind,15,if(favorites==null) page*15 else 0,user,term,tag,chunk,matched)
                .onSuccess { batch ->
                    rows=if(page==0) batch else (rows+batch).distinctBy{it.id}
                    more=if(favorites==null) batch.size==15 else (page+1)*15<ids.size
                }.onFailure { error=true }
            loading=false
        }
        ProfilePostRows(rows,members,blocked,tag,query,books,favorites!=null,loading,error,more,
            retry={retry++},next={page++},open=open,find=find,save={ SavePost(vm,it) },wish={ WorkActions(vm,it,false) })
    }
}
