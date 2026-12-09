package com.starreader.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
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

@Composable
fun StarReaderNavHost() {
    val navController = rememberNavController()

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
