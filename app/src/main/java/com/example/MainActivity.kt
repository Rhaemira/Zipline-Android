package com.example

import android.Manifest
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.data.ZipAppearance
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

private val NavEase = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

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

            val systemDark = isSystemInDarkTheme()
            val isDark = when (settings.appearance) {
                ZipAppearance.SYSTEM -> systemDark
                ZipAppearance.LIGHT -> false
                ZipAppearance.DARK -> true
            }

            DisposableEffect(isDark) {
                val darkScrim = AndroidColor.TRANSPARENT
                val lightScrim = AndroidColor.TRANSPARENT
                enableEdgeToEdge(
                    statusBarStyle = if (isDark) {
                        SystemBarStyle.dark(darkScrim)
                    } else {
                        SystemBarStyle.light(lightScrim, lightScrim)
                    },
                    navigationBarStyle = if (isDark) {
                        SystemBarStyle.dark(darkScrim)
                    } else {
                        SystemBarStyle.light(lightScrim, lightScrim)
                    }
                )
                window.setBackgroundDrawable(
                    ColorDrawable(if (isDark) 0xFF0E0E16.toInt() else 0xFFF3F3F8.toInt())
                )
                onDispose {}
            }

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
                    startDestination = Routes.HOME,
                    modifier = Modifier.fillMaxSize(),
                    enterTransition = {
                        slideIntoContainer(
                            towards = AnimatedContentTransitionScope.SlideDirection.Start,
                            animationSpec = tween(240, easing = NavEase),
                            initialOffset = { fullWidth -> (fullWidth * 0.16f).toInt() }
                        ) + fadeIn(tween(200, easing = NavEase))
                    },
                    exitTransition = {
                        slideOutOfContainer(
                            towards = AnimatedContentTransitionScope.SlideDirection.Start,
                            animationSpec = tween(240, easing = NavEase),
                            targetOffset = { fullWidth -> (fullWidth * 0.08f).toInt() }
                        ) + fadeOut(tween(160))
                    },
                    popEnterTransition = {
                        slideIntoContainer(
                            towards = AnimatedContentTransitionScope.SlideDirection.End,
                            animationSpec = tween(240, easing = NavEase),
                            initialOffset = { fullWidth -> (fullWidth * 0.08f).toInt() }
                        ) + fadeIn(tween(200, easing = NavEase))
                    },
                    popExitTransition = {
                        slideOutOfContainer(
                            towards = AnimatedContentTransitionScope.SlideDirection.End,
                            animationSpec = tween(220, easing = NavEase),
                            targetOffset = { fullWidth -> (fullWidth * 0.16f).toInt() }
                        ) + fadeOut(tween(150))
                    }
                ) {
                    composable(Routes.HOME) {
                        ZiplineHomeScreen(
                            uiState = uiState,
                            elapsedSecondsFlow = viewModel.elapsedSecondsFlow,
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
