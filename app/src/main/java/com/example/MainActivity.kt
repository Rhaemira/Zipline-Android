package com.example

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.notifications.ZipReminderScheduler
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
    private val deepLinkTarget = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        checkDeepLink(intent)

        setContent {
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            val settings by viewModel.settingsState.collectAsStateWithLifecycle()
            val stats by viewModel.statsState.collectAsStateWithLifecycle()
            val dailyState by viewModel.dailyState.collectAsStateWithLifecycle()
            val pendingEditorBoard by viewModel.pendingEditorBoard.collectAsStateWithLifecycle()
            val pendingDeepLink by deepLinkTarget.collectAsStateWithLifecycle()

            val livePermissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission()
            ) { granted ->
                if (granted) {
                    viewModel.onNotificationPermissionGranted()
                }
            }

            LaunchedEffect(uiState.hasStarted, settings.liveActivityEnabled, settings.notificationPrompted) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    uiState.hasStarted &&
                    settings.liveActivityEnabled &&
                    !settings.notificationPrompted &&
                    !ZipReminderScheduler.hasNotificationPermission(this@MainActivity)
                ) {
                    viewModel.markNotificationPrompted()
                    livePermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }

            ZiplineTheme(
                accent = settings.accent,
                appearance = settings.appearance
            ) {
                val navController = rememberNavController()

                LaunchedEffect(pendingDeepLink) {
                    when (pendingDeepLink) {
                        "daily" -> {
                            deepLinkTarget.value = null
                            viewModel.refreshTodayDaily()
                            navController.navigate(Routes.DAILY) {
                                launchSingleTop = true
                            }
                        }
                        "play" -> {
                            deepLinkTarget.value = null
                            if (uiState.isComplete) {
                                viewModel.generateNewPuzzle()
                            }
                            navController.popBackStack(Routes.HOME, inclusive = false)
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
                            onResetStats = viewModel::resetStats,
                            onBack = { navController.popBackStack() }
                        )
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.onAppForegrounded()
    }

    override fun onStop() {
        super.onStop()
        viewModel.onAppBackgrounded()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        checkDeepLink(intent)
    }

    private fun checkDeepLink(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme == "zipline" && (data.host == "daily" || data.host == "play")) {
            deepLinkTarget.value = data.host
        }
    }
}
