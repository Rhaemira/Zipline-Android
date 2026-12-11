package com.example.ui.screens

import android.content.Intent
import androidx.core.net.toUri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CenterFocusWeak
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.ViewColumn
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.StateFlow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.ZipDailyChallengeState
import com.example.data.ZipSettingsState
import com.example.model.GridPoint
import com.example.model.MoveResult
import com.example.model.ZipDifficulty
import com.example.model.ZipHintKind
import com.example.model.ZipSolveMode
import com.example.model.ZipWorkerPool
import com.example.ui.components.ZipBoardSurface
import com.example.ui.components.ZipWorkerColors
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalZipPalette
import com.example.ui.theme.SpaceGroteskFontFamily
import com.example.viewmodel.ZipGameUiState
import com.example.viewmodel.ZipGameViewModel
import com.example.viewmodel.ZipResult
import com.example.viewmodel.ZipSessionPhase
import com.example.viewmodel.ZipSolutionSpeed

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ZiplineHomeScreen(
    uiState: ZipGameUiState,
    settings: ZipSettingsState,
    dailyState: ZipDailyChallengeState,
    onTouchBegan: (GridPoint) -> MoveResult,
    onMove: (GridPoint) -> MoveResult,
    onTogglePause: () -> Unit,
    onUndo: () -> Unit,
    onRequestHint: () -> Unit,
    onApplyHintRewind: () -> Unit,
    onDismissHint: () -> Unit,
    onReset: () -> Unit,
    onToggleSolution: () -> Unit,
    onRevealSolution: (ZipSolveMode) -> Unit,
    onReplaySolution: () -> Unit,
    onCycleSolutionSpeed: () -> Unit,
    onSetSolutionSpeed: (ZipSolutionSpeed) -> Unit,
    onBoardSizeChange: (Int) -> Unit,
    onDifficultyChange: (ZipDifficulty) -> Unit,
    onWallsEnabledChange: (Boolean) -> Unit,
    onGenerateNewPuzzle: () -> Unit,
    onDismissCompletion: () -> Unit,
    onDismissError: () -> Unit,
    onOpenManualEditor: () -> Unit,
    onOpenPhotoImport: () -> Unit,
    onOpenDailyChallenge: () -> Unit,
    onOpenSettings: () -> Unit,
    elapsedSecondsFlow: StateFlow<Double>? = null
) {
    val palette = LocalZipPalette.current
    val context = LocalContext.current

    var showCreateMenu by remember { mutableStateOf(false) }
    var showNewPuzzleSheet by remember { mutableStateOf(false) }
    var confirmNewPuzzle by remember { mutableStateOf(false) }
    var showSolveMenu by remember { mutableStateOf(false) }
    var showSpeedSubmenu by remember { mutableStateOf(false) }

    val accent = settings.accent.color
    val accentLight = settings.accent.lightColor
    val accentGradient = remember(accentLight, accent) {
        Brush.linearGradient(listOf(accentLight, accent))
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .drawWithCache {
                val radial = Brush.radialGradient(
                    colors = listOf(
                        accent.copy(alpha = if (palette.isDark) 0.18f else 0.10f),
                        Color.Transparent
                    ),
                    center = Offset(0f, 0f),
                    radius = maxOf(1f, size.maxDimension * 0.75f)
                )
                val vertical = Brush.verticalGradient(
                    colors = listOf(
                        accent.copy(alpha = if (palette.isDark) 0.20f else 0.12f),
                        Color.Transparent
                    ),
                    startY = 0f,
                    endY = size.height * 0.45f
                )
                onDrawBehind {
                    if (size.width <= 0f || size.height <= 0f) return@onDrawBehind
                    drawRect(brush = radial)
                    drawRect(brush = vertical)
                }
            }
    ) {
        Scaffold(
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onBackground,
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                CenterAlignedTopAppBar(
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = Color.Transparent,
                        titleContentColor = MaterialTheme.colorScheme.onBackground,
                        navigationIconContentColor = MaterialTheme.colorScheme.onBackground,
                        actionIconContentColor = MaterialTheme.colorScheme.onBackground
                    ),
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(accentGradient),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Route,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Text(
                                text = "Zipline",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = { showCreateMenu = true },
                            modifier = Modifier.testTag("create_board_menu_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = "Create a board"
                            )
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = onOpenDailyChallenge,
                            modifier = Modifier.testTag("daily_toolbar_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CalendarMonth,
                                contentDescription = "Daily Challenge"
                            )
                        }
                        TextButton(
                            onClick = { showNewPuzzleSheet = true },
                            enabled = !uiState.isGenerating,
                            modifier = Modifier.testTag("new_puzzle_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("New")
                        }
                        IconButton(
                            onClick = onOpenSettings,
                            modifier = Modifier.testTag("settings_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Settings,
                                contentDescription = "Settings"
                            )
                        }
                    }
                )
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.TopCenter
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 620.dp)
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    StatusHudCard(
                        uiState = uiState,
                        elapsedSecondsFlow = elapsedSecondsFlow,
                        accent = accent,
                        onTogglePause = onTogglePause
                    )

                    DailyChallengeShortcutCard(
                        dailyState = dailyState,
                        accent = accent,
                        accentLight = accentLight,
                        onClick = onOpenDailyChallenge
                    )

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        ZipBoardSurface(
                            uiState = uiState,
                            hapticsEnabled = settings.hapticsEnabled,
                            onTouchBegan = onTouchBegan,
                            onMove = onMove,
                            onTogglePause = onTogglePause,
                            modifier = Modifier.widthIn(max = 540.dp)
                        )
                    }

                    AnimatedVisibility(
                        visible = uiState.isShowingSolution || uiState.hint != null,
                        enter = fadeIn() + slideInVertically(
                            spring(stiffness = Spring.StiffnessMediumLow)
                        ) { it / 4 },
                        exit = fadeOut() + slideOutVertically { it / 4 }
                    ) {
                        HintOrSolutionBanner(
                            uiState = uiState,
                            accent = accent,
                            onSelectSolveMode = onRevealSolution,
                            onReplaySolution = onReplaySolution,
                            onCycleSpeed = onCycleSolutionSpeed,
                            onApplyRewind = onApplyHintRewind,
                            onDismissHint = onDismissHint
                        )
                    }

                    ActionDock(
                        uiState = uiState,
                        showSolveMenu = showSolveMenu,
                        showSpeedSubmenu = showSpeedSubmenu,
                        onOpenSolveMenu = { showSolveMenu = true },
                        onDismissSolveMenu = {
                            showSolveMenu = false
                            showSpeedSubmenu = false
                        },
                        onToggleSpeedSubmenu = { showSpeedSubmenu = !showSpeedSubmenu },
                        onUndo = onUndo,
                        onHint = onRequestHint,
                        onReset = onReset,
                        onToggleSolution = onToggleSolution,
                        onRevealSolution = onRevealSolution,
                        onSetSolutionSpeed = onSetSolutionSpeed
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = uiState.isGenerating,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(150))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    tonalElevation = 8.dp
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator()
                        Text(
                            text = "Creating your puzzle…",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }

    if (showCreateMenu) {
        ModalBottomSheet(
            onDismissRequest = { showCreateMenu = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Add a board",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Build your own puzzle or import a screenshot to solve.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(4.dp))
                CreateBoardOptionRow(
                    icon = Icons.Rounded.GridOn,
                    title = "Enter a board",
                    subtitle = "Place numbers and walls on a custom grid",
                    accent = accent,
                    testTag = "create_option_manual",
                    onClick = {
                        showCreateMenu = false
                        onOpenManualEditor()
                    }
                )
                CreateBoardOptionRow(
                    icon = Icons.Rounded.CenterFocusWeak,
                    title = "Scan a puzzle screenshot",
                    subtitle = "Detect checkpoints and walls from photos or camera",
                    accent = accent,
                    testTag = "create_option_scan",
                    onClick = {
                        showCreateMenu = false
                        onOpenPhotoImport()
                    }
                )
                CreateBoardOptionRow(
                    icon = Icons.AutoMirrored.Rounded.OpenInNew,
                    title = "Open LinkedIn Daily Zip",
                    subtitle = "Launch LinkedIn's daily Zip game in your browser",
                    accent = accent,
                    testTag = "create_option_linkedin",
                    onClick = {
                        showCreateMenu = false
                        val intent = Intent(
                            Intent.ACTION_VIEW,
                            "https://www.linkedin.com/games/zip".toUri()
                        )
                        context.startActivity(intent)
                    }
                )
            }
        }
    }

    if (showNewPuzzleSheet) {
        ModalBottomSheet(
            onDismissRequest = { showNewPuzzleSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            NewPuzzleSheetContent(
                boardSize = uiState.boardSizeOption,
                difficulty = uiState.difficultyOption,
                wallsEnabled = uiState.wallsEnabledOption,
                onBoardSizeChange = onBoardSizeChange,
                onDifficultyChange = onDifficultyChange,
                onWallsEnabledChange = onWallsEnabledChange,
                onGenerate = {
                    if (uiState.hasStarted && !uiState.isComplete) {
                        confirmNewPuzzle = true
                    } else {
                        showNewPuzzleSheet = false
                        onGenerateNewPuzzle()
                    }
                },
                onCancel = { showNewPuzzleSheet = false }
            )
        }
    }

    if (uiState.showCompletion && uiState.lastResult != null) {
        val result = uiState.lastResult
        ModalBottomSheet(
            onDismissRequest = onDismissCompletion,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            CompletionSheetContent(
                result = result,
                accent = accent,
                accentLight = accentLight,
                dailyStreak = dailyState.currentStreak,
                dailyBestStreak = dailyState.longestStreak,
                onNewPuzzle = {
                    onDismissCompletion()
                    onGenerateNewPuzzle()
                },
                onShareDaily = {
                    val dateLabel = result.dailyDateKey ?: "Today's challenge"
                    val status = if (result.hintsUsed == 0 && !result.usedSolution) {
                        "Clean solve"
                    } else {
                        "Assisted solve"
                    }
                    val shareText = "Zipline Daily · $dateLabel\n" +
                        "Solved in ${ZipGameViewModel.formatDuration(result.timeSeconds)} · $status\n" +
                        "Streak: ${dailyState.currentStreak} days (best: ${dailyState.longestStreak})\n" +
                        "Can you beat my time?"
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, shareText)
                    }
                    context.startActivity(Intent.createChooser(sendIntent, "Share daily result"))
                },
                onClose = onDismissCompletion
            )
        }
    }

    if (confirmNewPuzzle) {
        AlertDialog(
            onDismissRequest = { confirmNewPuzzle = false },
            title = { Text("Start a new puzzle?") },
            text = { Text("Your progress on this puzzle will be lost.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmNewPuzzle = false
                        showNewPuzzleSheet = false
                        onGenerateNewPuzzle()
                    }
                ) {
                    Text("New puzzle", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmNewPuzzle = false }) {
                    Text("Keep playing")
                }
            }
        )
    }

    if (uiState.errorMessage != null) {
        AlertDialog(
            onDismissRequest = onDismissError,
            title = { Text("Zipline") },
            text = { Text(uiState.errorMessage) },
            confirmButton = {
                TextButton(onClick = onDismissError) { Text("OK") }
            }
        )
    }
}

@Composable
private fun StatusHudCard(
    uiState: ZipGameUiState,
    elapsedSecondsFlow: StateFlow<Double>?,
    accent: Color,
    onTogglePause: () -> Unit
) {
    val palette = LocalZipPalette.current
    val animatedProgress by animateFloatAsState(
        targetValue = uiState.progress,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "boardProgress"
    )
    val canTogglePause = uiState.hasStarted && !uiState.isComplete && !uiState.isShowingSolution

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = if (palette.isDark) 0.84f else 0.90f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .border(
                1.dp,
                Color.White.copy(alpha = if (palette.isDark) 0.08f else 0.55f),
                RoundedCornerShape(20.dp)
            )
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                onClick = onTogglePause,
                enabled = canTogglePause,
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f),
                contentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.testTag("timer_pause_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = if (uiState.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Timer,
                        contentDescription = if (uiState.isPaused) "Resume timer" else "Pause timer",
                        tint = accent,
                        modifier = Modifier.size(18.dp)
                    )
                    TimerLabel(
                        elapsedSecondsFlow = elapsedSecondsFlow,
                        fallbackSeconds = uiState.elapsedSeconds
                    )
                    if (uiState.phase == ZipSessionPhase.PLAYING) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF22C55E))
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${uiState.path.size} / ${uiState.puzzle.cellCount}",
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp,
                            fontFeatureSettings = "tnum"
                        )
                    )
                    if (!uiState.isComplete && !uiState.isShowingSolution) {
                        Spacer(modifier = Modifier.width(6.dp))
                        val nextCp = minOf(uiState.nextCheckpoint, uiState.puzzle.checkpoints.size)
                        Text(
                            text = "· Next #$nextCp",
                            style = MaterialTheme.typography.labelMedium,
                            color = accent
                        )
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        text = uiState.puzzleDescription,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                LinearProgressIndicator(
                    progress = { animatedProgress },
                    color = if (uiState.isComplete) Color(0xFF22C55E) else accent,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    strokeCap = StrokeCap.Round,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(CircleShape)
                )
            }
        }
    }
}

@Composable
private fun TimerLabel(
    elapsedSecondsFlow: StateFlow<Double>?,
    fallbackSeconds: Double
) {
    val liveSeconds = if (elapsedSecondsFlow != null) {
        elapsedSecondsFlow.collectAsStateWithLifecycle().value
    } else {
        fallbackSeconds
    }
    Text(
        text = ZipGameViewModel.formatDuration(liveSeconds),
        color = MaterialTheme.colorScheme.onSurface,
        style = MaterialTheme.typography.titleMedium.copy(
            fontFamily = JetBrainsMonoFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 18.sp,
            fontFeatureSettings = "tnum"
        )
    )
}

@Composable
private fun DailyChallengeShortcutCard(
    dailyState: ZipDailyChallengeState,
    accent: Color,
    accentLight: Color,
    onClick: () -> Unit
) {
    val palette = LocalZipPalette.current
    val challenge = dailyState.today

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(21.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = if (palette.isDark) 0.84f else 0.90f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, accent.copy(alpha = 0.22f), RoundedCornerShape(21.dp))
            .testTag("daily_shortcut_card")
    ) {
        Row(
            modifier = Modifier
                .background(accent.copy(alpha = if (palette.isDark) 0.10f else 0.045f))
                .padding(horizontal = 13.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Brush.linearGradient(listOf(accentLight, accent))),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (dailyState.completedToday) {
                        Icons.Rounded.Verified
                    } else {
                        Icons.Rounded.CalendarMonth
                    },
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "DAILY CHALLENGE",
                        style = MaterialTheme.typography.labelSmall,
                        color = accent
                    )
                    if (challenge != null) {
                        Text(
                            text = "#${challenge.number}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Text(
                    text = if (dailyState.completedToday) {
                        "Today's route is complete"
                    } else {
                        "A fresh route is waiting"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (challenge != null) {
                        "${challenge.puzzle.size} × ${challenge.puzzle.size} · ${challenge.puzzle.difficulty?.rawValue ?: "Daily"}"
                    } else {
                        "New puzzle every day"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (dailyState.currentStreak > 0) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.LocalFireDepartment,
                            contentDescription = "Streak",
                            tint = Color(0xFFFF9800),
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "${dailyState.currentStreak}",
                            fontFamily = SpaceGroteskFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = Color(0xFFFF9800)
                        )
                    }
                } else {
                    Icon(
                        imageVector = Icons.Rounded.NorthEast,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Text(
                    text = "PLAY",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun HintOrSolutionBanner(
    uiState: ZipGameUiState,
    accent: Color,
    onSelectSolveMode: (ZipSolveMode) -> Unit,
    onReplaySolution: () -> Unit,
    onCycleSpeed: () -> Unit,
    onApplyRewind: () -> Unit,
    onDismissHint: () -> Unit
) {
    val palette = LocalZipPalette.current
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = if (palette.isDark) 0.92f else 0.96f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 3.dp,
        modifier = Modifier
            .fillMaxWidth()
            .border(
                1.dp,
                Color.White.copy(alpha = if (palette.isDark) 0.08f else 0.55f),
                RoundedCornerShape(18.dp)
            )
            .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow))
    ) {
        if (uiState.isShowingSolution) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        ZipSolveMode.entries.forEach { mode ->
                            val selected = uiState.activeSolveMode == mode
                            Surface(
                                onClick = { onSelectSolveMode(mode) },
                                enabled = !uiState.isSolvingSolution,
                                shape = CircleShape,
                                color = if (selected) accent else Color.Transparent,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("banner_mode_${mode.rawValue.lowercase()}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = if (mode == ZipSolveMode.PARALLEL) {
                                            Icons.Rounded.Bolt
                                        } else {
                                            Icons.Rounded.Schedule
                                        },
                                        contentDescription = null,
                                        tint = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = mode.rawValue,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    Surface(
                        onClick = onCycleSpeed,
                        shape = CircleShape,
                        color = accent.copy(alpha = 0.16f),
                        modifier = Modifier.testTag("banner_speed_pill")
                    ) {
                        Text(
                            text = uiState.solutionSpeed.label,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFamily = JetBrainsMonoFontFamily
                            ),
                            color = accent,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                        )
                    }

                    Surface(
                        onClick = onReplaySolution,
                        enabled = !uiState.isSolvingSolution && uiState.revealedRoute.isNotEmpty(),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.70f),
                        modifier = Modifier
                            .size(34.dp)
                            .testTag("banner_replay_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Replay,
                                contentDescription = "Replay solution",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                }

                if (uiState.isSolvingSolution) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(15.dp),
                            strokeWidth = 2.dp
                        )
                        Text(
                            text = if (uiState.activeSolveMode == ZipSolveMode.PARALLEL) {
                                "Solving across ${ZipWorkerPool.workerCount} parallel workers…"
                            } else {
                                "Solving sequentially with 1 worker…"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else if (uiState.solveMetrics != null) {
                    val metrics = uiState.solveMetrics
                    val workerWord = if (metrics.workerCount == 1) "worker" else "workers"
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "${metrics.mode.rawValue} (${metrics.workerCount} $workerWord) · ${metrics.formattedDuration} · ${metrics.nodesExplored} nodes",
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 12.sp,
                                fontFeatureSettings = "tnum"
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (metrics.workerTraces.isNotEmpty()) {
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                metrics.workerTraces.forEach { trace ->
                                    val wColor = ZipWorkerColors[trace.workerIndex % ZipWorkerColors.size]
                                    Surface(
                                        shape = CircleShape,
                                        color = wColor.copy(alpha = if (trace.isWinner) 0.22f else 0.12f),
                                        contentColor = wColor
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(7.dp)
                                                    .clip(CircleShape)
                                                    .background(wColor)
                                            )
                                            Text(
                                                text = if (trace.isWinner) "W${trace.workerIndex + 1} solved" else "W${trace.workerIndex + 1}",
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                color = wColor
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else if (uiState.hint != null) {
            val hint = uiState.hint
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = if (hint.kind == ZipHintKind.REWIND) {
                        Icons.Rounded.Warning
                    } else {
                        Icons.Rounded.Lightbulb
                    },
                    contentDescription = null,
                    tint = if (hint.kind == ZipHintKind.REWIND) Color(0xFFFF9800) else Color(0xFFFACC15)
                )
                Text(
                    text = hint.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                if (hint.rewindLength != null) {
                    Button(
                        onClick = onApplyRewind,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text("Rewind")
                    }
                }
                IconButton(
                    onClick = onDismissHint,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Dismiss hint",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ActionDock(
    uiState: ZipGameUiState,
    showSolveMenu: Boolean,
    showSpeedSubmenu: Boolean,
    onOpenSolveMenu: () -> Unit,
    onDismissSolveMenu: () -> Unit,
    onToggleSpeedSubmenu: () -> Unit,
    onUndo: () -> Unit,
    onHint: () -> Unit,
    onReset: () -> Unit,
    onToggleSolution: () -> Unit,
    onRevealSolution: (ZipSolveMode) -> Unit,
    onSetSolutionSpeed: (ZipSolutionSpeed) -> Unit
) {
    val palette = LocalZipPalette.current
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = if (palette.isDark) 0.84f else 0.90f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .border(
                1.dp,
                Color.White.copy(alpha = if (palette.isDark) 0.08f else 0.55f),
                RoundedCornerShape(22.dp)
            )
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    onClick = onUndo,
                    enabled = uiState.canUndo,
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(
                        alpha = if (uiState.canUndo) 0.85f else 0.38f
                    ),
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("undo_button")
                ) {
                    Row(
                        modifier = Modifier.padding(vertical = 13.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Undo,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = if (uiState.canUndo) palette.accent else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Undo",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (uiState.canUndo) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                        )
                    }
                }

                val hintEnabled = uiState.canPlay && !uiState.isComputingHint
                Surface(
                    onClick = onHint,
                    enabled = hintEnabled,
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(
                        alpha = if (hintEnabled) 0.85f else 0.38f
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("hint_button")
                ) {
                    Row(
                        modifier = Modifier.padding(vertical = 13.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (uiState.isComputingHint) Icons.Rounded.HourglassTop else Icons.Rounded.Lightbulb,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = if (hintEnabled) palette.accent else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (uiState.isComputingHint) "Thinking…" else "Hint",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (hintEnabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val restartEnabled = uiState.hasStarted || uiState.isShowingSolution
                Surface(
                    onClick = onReset,
                    enabled = restartEnabled,
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(
                        alpha = if (restartEnabled) 0.55f else 0.25f
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("restart_button")
                ) {
                    Row(
                        modifier = Modifier.padding(vertical = 11.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                                alpha = if (restartEnabled) 1f else 0.45f
                            )
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Restart",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                                alpha = if (restartEnabled) 1f else 0.45f
                            )
                        )
                    }
                }

                if (uiState.isShowingSolution) {
                    Surface(
                        onClick = onToggleSolution,
                        enabled = !uiState.isGenerating,
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("hide_solution_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(vertical = 11.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.VisibilityOff,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Hide Solution",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    Box(modifier = Modifier.weight(1f)) {
                        Surface(
                            onClick = onOpenSolveMenu,
                            enabled = !uiState.isGenerating,
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("reveal_solution_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(vertical = 11.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Reveal Solution",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        DropdownMenu(
                            expanded = showSolveMenu,
                            onDismissRequest = onDismissSolveMenu
                        ) {
                            val workerLabel = if (ZipWorkerPool.workerCount == 1) "worker" else "workers"
                            DropdownMenuItem(
                                text = { Text("Solve in Parallel (${ZipWorkerPool.workerCount} $workerLabel)") },
                                leadingIcon = { Icon(Icons.Rounded.Bolt, contentDescription = null) },
                                onClick = {
                                    onDismissSolveMenu()
                                    onRevealSolution(ZipSolveMode.PARALLEL)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Solve Sequentially (1 worker)") },
                                leadingIcon = { Icon(Icons.Rounded.Schedule, contentDescription = null) },
                                onClick = {
                                    onDismissSolveMenu()
                                    onRevealSolution(ZipSolveMode.SEQUENTIAL)
                                }
                            )
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("Playback Speed: ${uiState.solutionSpeed.label}") },
                                leadingIcon = { Icon(Icons.Rounded.Speed, contentDescription = null) },
                                trailingIcon = {
                                    Icon(
                                        imageVector = if (showSpeedSubmenu) {
                                            Icons.Rounded.ExpandLess
                                        } else {
                                            Icons.Rounded.ExpandMore
                                        },
                                        contentDescription = null
                                    )
                                },
                                onClick = onToggleSpeedSubmenu
                            )
                            if (showSpeedSubmenu) {
                                Row(
                                    modifier = Modifier
                                        .horizontalScroll(rememberScrollState())
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    ZipSolutionSpeed.entries.forEach { speed ->
                                        val selected = uiState.solutionSpeed == speed
                                        Surface(
                                            onClick = { onSetSolutionSpeed(speed) },
                                            shape = CircleShape,
                                            color = if (selected) {
                                                palette.accent
                                            } else {
                                                MaterialTheme.colorScheme.surfaceVariant
                                            }
                                        ) {
                                            Text(
                                                text = speed.label,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = if (selected) {
                                                    Color.White
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NewPuzzleSheetContent(
    boardSize: Int,
    difficulty: ZipDifficulty,
    wallsEnabled: Boolean,
    onBoardSizeChange: (Int) -> Unit,
    onDifficultyChange: (ZipDifficulty) -> Unit,
    onWallsEnabledChange: (Boolean) -> Unit,
    onGenerate: () -> Unit,
    onCancel: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "New Puzzle",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onCancel) {
                Text("Cancel")
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Grid size",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                val sizes = (4..8).toList()
                sizes.forEachIndexed { index, size ->
                    SegmentedButton(
                        selected = boardSize == size,
                        onClick = { onBoardSizeChange(size) },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = sizes.size)
                    ) {
                        Text("${size}×${size}")
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Difficulty",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                val levels = ZipDifficulty.entries
                levels.forEachIndexed { index, level ->
                    SegmentedButton(
                        selected = difficulty == level,
                        onClick = { onDifficultyChange(level) },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = levels.size)
                    ) {
                        Text(level.rawValue)
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onWallsEnabledChange(!wallsEnabled) }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.ViewColumn,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = "Include walls",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f)
            )
            Switch(
                checked = wallsEnabled,
                onCheckedChange = onWallsEnabledChange
            )
        }

        Button(
            onClick = onGenerate,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .testTag("generate_puzzle_confirm_button"),
            shape = RoundedCornerShape(16.dp)
        ) {
            Icon(Icons.Rounded.AutoAwesome, contentDescription = null)
            Spacer(modifier = Modifier.width(8.dp))
            Text("Generate Puzzle", style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun CompletionSheetContent(
    result: ZipResult,
    accent: Color,
    accentLight: Color,
    dailyStreak: Int,
    dailyBestStreak: Int,
    onNewPuzzle: () -> Unit,
    onShareDaily: () -> Unit,
    onClose: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(Brush.verticalGradient(listOf(accentLight, accent))),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (result.isNewBest) Icons.Rounded.EmojiEvents else Icons.Rounded.Verified,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(34.dp)
            )
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = when {
                    result.isDaily -> "Daily challenge complete"
                    result.isNewBest -> "New best time!"
                    else -> "Puzzle solved"
                },
                style = MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center
            )
            Text(
                text = ZipGameViewModel.formatDuration(result.timeSeconds),
                style = MaterialTheme.typography.displayLarge.copy(
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 38.sp,
                    color = accent,
                    fontFeatureSettings = "tnum"
                )
            )
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (result.isDaily) {
                CompletionStatRow("Current streak", "$dailyStreak days")
                CompletionStatRow("Best streak", "$dailyBestStreak days")
            }
            if (result.bestTimeSeconds != null && !result.isNewBest) {
                CompletionStatRow(
                    "Best time",
                    ZipGameViewModel.formatDuration(result.bestTimeSeconds)
                )
            }
            CompletionStatRow("Hints used", "${result.hintsUsed}")
        }

        val noteText = when {
            result.usedSolution -> "Solution was revealed, so this solve doesn't count toward best times."
            result.hintsUsed > 0 -> "Solve without hints to set a best time."
            result.isCustom -> "Custom boards don't record best times."
            else -> null
        }
        if (noteText != null) {
            Text(
                text = noteText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }

        Button(
            onClick = onNewPuzzle,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .testTag("completion_new_puzzle_button"),
            shape = RoundedCornerShape(16.dp)
        ) {
            Icon(Icons.Rounded.AutoAwesome, contentDescription = null)
            Spacer(modifier = Modifier.width(8.dp))
            Text("New Puzzle", style = MaterialTheme.typography.titleMedium)
        }

        if (result.isDaily) {
            OutlinedButton(
                onClick = onShareDaily,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Share result")
            }
        }

        TextButton(onClick = onClose) {
            Text("Close")
        }
    }
}

@Composable
private fun CompletionStatRow(title: String, value: String) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = value,
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun CreateBoardOptionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    accent: Color,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
