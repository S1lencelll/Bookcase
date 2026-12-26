package com.starreader.app.ui.circle

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starreader.app.data.circle.*
import com.starreader.app.ui.circle.CircleUiTokens as T

@Composable
internal fun CircleHub(vm: CircleViewModel, state: CircleUiState, local: CirclePersonal, user: String,
                       book: (String) -> Unit, comic: (String) -> Unit, anime: (String) -> Unit) {
    var active by remember(user) { mutableStateOf<HubTab?>(null) }
    CircleShortcuts { active=it; vm.prepareHub() }
    val tab = active ?: return
    var query by remember { mutableStateOf("") }
    val blocked = local.blocked + state.profiles.filter { it.removed }.map { it.userId }
    val followed = local.followed - blocked
    val entries = remember(state.posts, state.hubPosts, state.filter, state.hasMore, tab, blocked, followed, query) {
        val extra = if (state.filter == CircleFeedFilter.ALL && !state.hasMore) emptyList() else state.hubPosts
        hubEntries(state.posts + extra, tab, blocked, followed, query)
    }
    HubPage(tab,state.profiles,followed,state.hubLoading,query,{query=it},entries,
        {local.toggle("follow",it)},book,comic,anime,{active=null},{vm.openHubPost(it)}) {
        WorkActions(vm,it,discussion=false)
    }
}
