package com.starreader.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.starreader.app.StarReaderApp
import com.starreader.app.ui.ai.AiChatScreen
import com.starreader.app.ui.ai.AiChatViewModel
import com.starreader.app.ui.main.MainScaffold
import com.starreader.app.ui.reader.ReaderRoute
import com.starreader.app.ui.update.UpdateDialog
import kotlinx.coroutines.delay

@Composable
fun StarReaderNavHost() {
    val navController = rememberNavController()
    val app = LocalContext.current.applicationContext as StarReaderApp
    val updateManager = app.container.updateManager
    val updateState by updateManager.state.collectAsStateWithLifecycle()
    val updateDialogVisible by updateManager.dialogVisible.collectAsStateWithLifecycle()

    // 每次打开进入 App 自动检测一次云端版本，有新版自动弹窗供用户选择是否更新
    LaunchedEffect(Unit) {
        delay(800L)
        updateManager.check(manual = false, onLaunch = true)
    }

    if (updateDialogVisible) {
        UpdateDialog(
            manager = updateManager,
            state = updateState,
            onDismiss = { updateManager.dismissDialog() }
        )
    }

    NavHost(
        navController = navController,
        startDestination = "main"
    ) {
        composable("main") {
            MainScaffold(
                onOpenBook = { bookId -> navController.navigate("reader/$bookId") },
                onOpenBookmark = { bookId, chapterIndex, charOffset ->
                    navController.navigate("reader/$bookId?chapter=$chapterIndex&offset=$charOffset")
                },
                onOpenAiChat = { navController.navigate("ai_chat") }
            )
        }

        composable("ai_chat") {
            val app = LocalContext.current.applicationContext as StarReaderApp
            val viewModel: AiChatViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        AiChatViewModel(
                            aiClient = app.container.aiClient,
                            aiRepository = app.container.aiRepository,
                            aiPreferences = app.container.aiPreferences
                        )
                    }
                }
            )
            AiChatScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
        }

        composable(
            route = "reader/{bookId}?chapter={chapter}&offset={offset}",
            arguments = listOf(
                navArgument("bookId") { type = NavType.LongType },
                navArgument("chapter") {
                    type = NavType.IntType
                    defaultValue = -1
                },
                navArgument("offset") {
                    type = NavType.IntType
                    defaultValue = -1
                }
            )
        ) { entry ->
            val bookId = entry.arguments?.getLong("bookId") ?: 0L
            val initialChapter = entry.arguments?.getInt("chapter") ?: -1
            val initialOffset = entry.arguments?.getInt("offset") ?: -1
            ReaderRoute(
                bookId = bookId,
                initialChapter = initialChapter,
                initialOffset = initialOffset,
                onBack = { navController.popBackStack() }
            )
        }
    }
}
