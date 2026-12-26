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
import kotlinx.coroutines.launch

@Composable
fun StarReaderNavHost(incoming: com.starreader.app.util.IncomingBookBus) {
    val navController = rememberNavController()
    val app = LocalContext.current.applicationContext as StarReaderApp
    val navigation = androidx.compose.runtime.rememberCoroutineScope()
    suspend fun destination(id: Long): String =
        if (app.container.repository.getBook(id)?.isComic == true) "comic_reader/$id" else "reader/$id"
    val updateManager = app.container.updateManager
    val updateState by updateManager.state.collectAsStateWithLifecycle()
    val updateDialogVisible by updateManager.dialogVisible.collectAsStateWithLifecycle()

    LaunchedEffect(incoming) {
        incoming.results.collect { result ->
            android.widget.Toast.makeText(app, result.message, android.widget.Toast.LENGTH_LONG).show()
            result.openBook?.let { id ->
                navController.navigate(destination(id)) {
                    popUpTo("main")
                    launchSingleTop = true
                }
            }
        }
    }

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
        composable("main") { main ->
            val shared by main.savedStateHandle.getStateFlow<com.starreader.app.data.circle.CircleDraft?>("circle_draft",null)
                .collectAsStateWithLifecycle()
            MainScaffold(
                circleDraft = shared,
                clearDraft = { main.savedStateHandle["circle_draft"] = null as com.starreader.app.data.circle.CircleDraft? },
                onOpenBook = { bookId -> navigation.launch { navController.navigate(destination(bookId)) } },
                onOpenBookmark = { bookId, chapterIndex, charOffset ->
                    navigation.launch { navController.navigate("${destination(bookId)}?chapter=$chapterIndex&offset=$charOffset") }
                },
                onOpenAiChat = { navController.navigate("ai_chat") }
            )
        }

        composable(
            "ai_chat?bookId={bookId}&chapter={chapter}&offset={offset}",
            arguments = listOf(
                navArgument("bookId") { type = NavType.LongType; defaultValue = 0L },
                navArgument("chapter") { type = NavType.IntType; defaultValue = -1 },
                navArgument("offset") { type = NavType.IntType; defaultValue = 0 }
            )
        ) { entry ->
            val app = LocalContext.current.applicationContext as StarReaderApp
            val viewModel: AiChatViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        AiChatViewModel(
                            aiClient = app.container.aiClient,
                            aiRepository = app.container.aiRepository,
                            library = app.container.repository,
                            aiPreferences = app.container.aiPreferences
                        )
                    }
                }
            )
            val bookId = entry.arguments?.getLong("bookId") ?: 0L
            val chapter = entry.arguments?.getInt("chapter") ?: -1
            androidx.compose.runtime.LaunchedEffect(bookId, chapter) {
                val summary = navController.previousBackStackEntry?.savedStateHandle?.remove<String>("ai_chat_summary")
                viewModel.mountInitialBook(bookId, chapter, summary, entry.arguments?.getInt("offset") ?: 0)
            }
            AiChatScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
        }

        composable("comic_reader/{bookId}?chapter={chapter}&offset={offset}", arguments = listOf(
            navArgument("bookId") { type = NavType.LongType },
            navArgument("chapter") { type = NavType.IntType; defaultValue = -1 },
            navArgument("offset") { type = NavType.IntType; defaultValue = -1 }
        )) { entry ->
            val args = requireNotNull(entry.arguments)
            val vm = viewModel<com.starreader.app.ui.comic.ComicReaderViewModel>(factory = viewModelFactory {
                initializer { com.starreader.app.ui.comic.ComicReaderViewModel(app,args.getLong("bookId"),args.getInt("chapter"),args.getInt("offset")) }
            })
            com.starreader.app.ui.comic.ComicReaderRoute(vm,{ navController.popBackStack() }) { draft ->
                navController.getBackStackEntry("main").savedStateHandle["circle_draft"] = draft
                navController.popBackStack("main",false)
            }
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
                onShareCircle = { draft ->
                    navController.getBackStackEntry("main").savedStateHandle["circle_draft"] = draft
                    navController.popBackStack("main",false)
                },
                bookId = bookId,
                initialChapter = initialChapter,
                initialOffset = initialOffset,
                onOpenAiChat = { chapter, offset, summary ->
                    navController.currentBackStackEntry?.savedStateHandle?.set("ai_chat_summary", summary?.take(6_000))
                    navController.navigate("ai_chat?bookId=$bookId&chapter=$chapter&offset=$offset")
                },
                onBack = { navController.popBackStack() }
            )
        }
    }
}
