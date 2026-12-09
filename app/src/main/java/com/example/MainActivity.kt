package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.ui.screens.BoardEditorScreen
import com.example.ui.screens.BoardImportScreen
import com.example.ui.screens.DailyChallengeScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.ZiplineHomeScreen
import com.example.ui.theme.ZiplineTheme
import com.example.viewmodel.ZipGameViewModel
import kotlinx.coroutines.flow.MutableStateFlow

private object Routes {
    const val HOME = "home"
    const val DAILY = "daily"
    const val EDITOR = "editor"
    const val IMPORT = "import"
    const val SETTINGS = "settings"
}

class MainActivity : ComponentActivity() {
    private val viewModel: ZipGameViewModel by viewModels()
    private val deepLinkDailyTrigger = MutableStateFlow(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        checkDailyDeepLink(intent)

        setContent {
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            val settings by viewModel.settingsState.collectAsStateWithLifecycle()
            val stats by viewModel.statsState.collectAsStateWithLifecycle()
            val dailyState by viewModel.dailyState.collectAsStateWithLifecycle()
            val pendingEditorBoard by viewModel.pendingEditorBoard.collectAsStateWithLifecycle()
            val openDaily by deepLinkDailyTrigger.collectAsStateWithLifecycle()

            ZiplineTheme(
                accent = settings.accent,
                appearance = settings.appearance
            ) {
                val navController = rememberNavController()

                LaunchedEffect(openDaily) {
                    if (openDaily) {
                        deepLinkDailyTrigger.value = false
                        viewModel.refreshTodayDaily()
                        navController.navigate(Routes.DAILY) {
                            launchSingleTop = true
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = Routes.HOME
                ) {
                    composable(Routes.HOME) {
                        ZiplineHomeScreen(
                            uiState = uiState,
                            settings = settings,
                            dailyState = dailyState,
                            onTouchBegan = viewModel::touchBegan,
                            onMove = viewModel::move,
                            onTogglePause = viewModel::togglePause,
                            onUndo = viewModel::undo,
                            onRequestHint = viewModel::requestHint,
                            onApplyHintRewind = viewModel::applyHintRewind,
                            onDismissHint = viewModel::dismissHint,
                            onReset = viewModel::reset,
                            onToggleSolution = viewModel::toggleSolution,
                            onRevealSolution = viewModel::revealSolution,
                            onReplaySolution = viewModel::replaySolution,
                            onCycleSolutionSpeed = viewModel::cycleSolutionSpeed,
                            onSetSolutionSpeed = viewModel::setSolutionSpeed,
                            onBoardSizeChange = viewModel::setBoardSizeOption,
                            onDifficultyChange = viewModel::setDifficultyOption,
                            onWallsEnabledChange = viewModel::setWallsEnabledOption,
                            onGenerateNewPuzzle = viewModel::generateNewPuzzle,
                            onDismissCompletion = viewModel::dismissCompletion,
                            onDismissError = viewModel::dismissError,
                            onOpenManualEditor = {
                                viewModel.setPendingEditorBoard(null)
                                navController.navigate(Routes.EDITOR)
                            },
                            onOpenPhotoImport = {
                                navController.navigate(Routes.IMPORT)
                            },
                            onOpenDailyChallenge = {
                                viewModel.refreshTodayDaily()
                                navController.navigate(Routes.DAILY)
                            },
                            onOpenSettings = {
                                navController.navigate(Routes.SETTINGS)
                            }
                        )
                    }

                    composable(Routes.DAILY) {
                        DailyChallengeScreen(
                            dailyState = dailyState,
                            dailyStore = viewModel.dailyChallengeStore,
                            settings = settings,
                            onPlayChallenge = { challenge ->
                                viewModel.loadDailyChallenge(challenge)
                                navController.popBackStack(Routes.HOME, inclusive = false)
                            },
                            onBack = { navController.popBackStack() }
                        )
                    }

                    composable(Routes.EDITOR) {
                        BoardEditorScreen(
                            initialBoard = pendingEditorBoard,
                            settings = settings,
                            onCreatePuzzle = { puzzle ->
                                viewModel.setPendingEditorBoard(null)
                                viewModel.loadCustomPuzzle(puzzle)
                                navController.popBackStack(Routes.HOME, inclusive = false)
                            },
                            onBack = {
                                viewModel.setPendingEditorBoard(null)
                                navController.popBackStack()
                            }
                        )
                    }

                    composable(Routes.IMPORT) {
                        BoardImportScreen(
                            settings = settings,
                            onBoardRecognized = { recognized ->
                                viewModel.setPendingEditorBoard(recognized)
                                navController.navigate(Routes.EDITOR)
                            },
                            onEnterManually = {
                                viewModel.setPendingEditorBoard(null)
                                navController.navigate(Routes.EDITOR) {
                                    popUpTo(Routes.IMPORT) { inclusive = true }
                                }
                            },
                            onBack = { navController.popBackStack() }
                        )
                    }

                    composable(Routes.SETTINGS) {
                        SettingsScreen(
                            settings = settings,
                            stats = stats,
                            onSetAppearance = viewModel::setAppearance,
                            onSetAccent = viewModel::setAccent,
                            onSetHaptics = viewModel::setHapticsEnabled,
                            onSetLiveActivity = viewModel::setLiveActivityEnabled,
                            onConfigureReminder = viewModel::configureDailyReminder,
                            onResetStats = { viewModel.statsStore.reset() },
                            onBack = { navController.popBackStack() }
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        com.example.widget.DailyZipWidgetProvider.refreshAll(applicationContext)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        checkDailyDeepLink(intent)
    }

    private fun checkDailyDeepLink(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme == "zipline" && data.host == "daily") {
            deepLinkDailyTrigger.value = true
        }
    }
}
