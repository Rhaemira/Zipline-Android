package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import com.example.data.ZipSettingsState
import com.example.model.GridPoint
import com.example.model.RecognizedBoard
import com.example.model.ZipPuzzle
import com.example.model.ZipSolver
import com.example.model.ZipWall
import com.example.ui.components.ZipBoardCanvas
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalZipPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

private enum class ZipEditorMode(val label: String) {
    NUMBERS("Numbers"),
    WALLS("Walls")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BoardEditorScreen(
    initialBoard: RecognizedBoard?,
    settings: ZipSettingsState,
    onCreatePuzzle: (ZipPuzzle) -> Unit,
    onBack: () -> Unit
) {
    val palette = LocalZipPalette.current
    val accent = settings.accent.color
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var boardSize by remember(initialBoard?.id) {
        mutableIntStateOf((initialBoard?.size ?: 6).coerceIn(4, 8))
    }
    var checkpoints by remember(initialBoard?.id) {
        mutableStateOf(initialBoard?.checkpoints ?: emptyMap())
    }
    var walls by remember(initialBoard?.id) {
        mutableStateOf(initialBoard?.walls ?: emptySet())
    }
    val notes = remember(initialBoard?.id) {
        initialBoard?.notes ?: emptyList()
    }

    var mode by remember { mutableStateOf(ZipEditorMode.NUMBERS) }
    var showSizeMenu by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var confirmClearAll by remember { mutableStateOf(false) }
    var isSolving by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val nextMissingNumber = remember(checkpoints) {
        var n = 1
        while (checkpoints.containsKey(n)) n++
        n
    }

    val validationMessage = remember(checkpoints, boardSize) {
        when {
            checkpoints.size < 2 -> "Place at least checkpoints 1 and 2."
            !checkpoints.containsKey(1) -> "Checkpoint #1 is missing."
            else -> {
                val maxNum = checkpoints.keys.maxOrNull() ?: 0
                val missing = (1..maxNum).firstOrNull { !checkpoints.containsKey(it) }
                when {
                    missing != null -> "Missing checkpoint #$missing before #$maxNum."
                    maxNum > boardSize * boardSize -> "Too many checkpoints for a ${boardSize}×${boardSize} grid."
                    else -> null
                }
            }
        }
    }

    val canSolve = validationMessage == null && !isSolving

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = { Text("Create a board") },
                navigationIcon = {
                    IconButton(onClick = onBack, enabled = !isSolving) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                },
                actions = {
                    Box {
                        OutlinedButton(
                            onClick = { showSizeMenu = true },
                            enabled = !isSolving,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.testTag("editor_size_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.GridOn,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("${boardSize}×${boardSize}")
                        }
                        DropdownMenu(
                            expanded = showSizeMenu,
                            onDismissRequest = { showSizeMenu = false }
                        ) {
                            (4..8).forEach { candidate ->
                                DropdownMenuItem(
                                    text = { Text("${candidate}×${candidate}") },
                                    onClick = {
                                        showSizeMenu = false
                                        if (candidate != boardSize) {
                                            boardSize = candidate
                                            val keptCheckpoints = checkpoints
                                                .filterValues { it.row < candidate && it.column < candidate }
                                                .toSortedMap()
                                            val reindexed = LinkedHashMap<Int, GridPoint>()
                                            var idx = 1
                                            for ((_, pt) in keptCheckpoints) {
                                                reindexed[idx++] = pt
                                            }
                                            checkpoints = reindexed
                                            walls = walls.filter {
                                                it.first.row < candidate && it.first.column < candidate &&
                                                    it.second.row < candidate && it.second.column < candidate
                                            }.toSet()
                                        }
                                    }
                                )
                            }
                        }
                    }

                    Box {
                        IconButton(
                            onClick = { showOverflowMenu = true },
                            enabled = !isSolving,
                            modifier = Modifier.testTag("editor_more_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = "More board options"
                            )
                        }
                        DropdownMenu(
                            expanded = showOverflowMenu,
                            onDismissRequest = { showOverflowMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Remove last number") },
                                leadingIcon = {
                                    Icon(Icons.AutoMirrored.Rounded.Backspace, contentDescription = null)
                                },
                                enabled = checkpoints.isNotEmpty(),
                                onClick = {
                                    showOverflowMenu = false
                                    val highest = checkpoints.keys.maxOrNull()
                                    if (highest != null) {
                                        checkpoints = checkpoints - highest
                                    }
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Clear walls") },
                                leadingIcon = {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = null)
                                },
                                enabled = walls.isNotEmpty(),
                                onClick = {
                                    showOverflowMenu = false
                                    walls = emptySet()
                                }
                            )
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("Clear everything", color = MaterialTheme.colorScheme.error) },
                                leadingIcon = {
                                    Icon(
                                        Icons.Rounded.DeleteOutline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                },
                                enabled = checkpoints.isNotEmpty() || walls.isNotEmpty(),
                                onClick = {
                                    showOverflowMenu = false
                                    confirmClearAll = true
                                }
                            )
                        }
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
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                SingleChoiceSegmentedButtonRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("editor_mode_toggle")
                ) {
                    ZipEditorMode.entries.forEachIndexed { index, item ->
                        SegmentedButton(
                            selected = mode == item,
                            onClick = { mode = item },
                            shape = SegmentedButtonDefaults.itemShape(
                                index = index,
                                count = ZipEditorMode.entries.size
                            )
                        ) {
                            Text(item.label)
                        }
                    }
                }

                if (notes.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = accent.copy(alpha = if (palette.isDark) 0.16f else 0.08f),
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, accent.copy(alpha = 0.24f), RoundedCornerShape(16.dp))
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Info,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(18.dp)
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                notes.forEach { note ->
                                    Text(
                                        text = note,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                            }
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(horizontalAlignment = Alignment.Start) {
                            Text(
                                text = "CHECKPOINTS",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "${checkpoints.size}",
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "WALLS",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "${walls.size}",
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = if (mode == ZipEditorMode.NUMBERS) "NEXT TAP" else "MODE",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = if (mode == ZipEditorMode.NUMBERS) "#$nextMissingNumber" else "Toggle edge",
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = accent,
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                    }
                }

                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    val boardSide = min(min(maxWidth, 440.dp), 460.dp)
                    Box(
                        modifier = Modifier
                            .size(boardSide)
                            .pointerInput(boardSize, mode, checkpoints, walls) {
                                detectTapGestures { offset ->
                                    val sidePx = min(size.width, size.height).toFloat()
                                    if (sidePx <= 0f) return@detectTapGestures
                                    val cellPx = sidePx / boardSize.toFloat()

                                    if (mode == ZipEditorMode.NUMBERS) {
                                        val col = (offset.x / cellPx).toInt().coerceIn(0, boardSize - 1)
                                        val row = (offset.y / cellPx).toInt().coerceIn(0, boardSize - 1)
                                        val tapped = GridPoint(row, col)
                                        val existingNumber = checkpoints.entries
                                            .firstOrNull { it.value == tapped }?.key

                                        if (existingNumber != null) {
                                            checkpoints = checkpoints - existingNumber
                                        } else if (nextMissingNumber <= boardSize * boardSize) {
                                            checkpoints = checkpoints + (nextMissingNumber to tapped)
                                        }
                                        if (settings.hapticsEnabled) {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                    } else {
                                        val edge = findNearestEdge(
                                            x = offset.x,
                                            y = offset.y,
                                            cellSize = cellPx,
                                            boardSize = boardSize
                                        )
                                        if (edge != null) {
                                            walls = if (walls.contains(edge)) walls - edge else walls + edge
                                            if (settings.hapticsEnabled) {
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                        }
                                    }
                                }
                            }
                            .testTag("editor_board_canvas")
                    ) {
                        ZipBoardCanvas(
                            boardSize = boardSize,
                            walls = walls,
                            checkpoints = checkpoints,
                            palette = palette,
                            allMarkersFilled = true,
                            showsEdgeHandles = mode == ZipEditorMode.WALLS,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                Text(
                    text = if (mode == ZipEditorMode.NUMBERS) {
                        "Tap any cell to place #$nextMissingNumber, or tap an existing number to remove it."
                    } else {
                        "Tap along the dotted handles between cells to add or remove walls."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (validationMessage == null) {
                        Color(0xFF22C55E).copy(alpha = 0.12f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                    },
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = if (validationMessage == null) {
                                Icons.Rounded.CheckCircle
                            } else {
                                Icons.Rounded.Warning
                            },
                            contentDescription = null,
                            tint = if (validationMessage == null) {
                                Color(0xFF22C55E)
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = validationMessage ?: "Ready to verify and play",
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (validationMessage == null) {
                                Color(0xFF22C55E)
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }

                Button(
                    onClick = {
                        isSolving = true
                        errorMessage = null
                        val snapshotSize = boardSize
                        val snapshotCheckpoints = checkpoints
                        val snapshotWalls = walls
                        scope.launch {
                            try {
                                val solutionResult = withContext(Dispatchers.Default) {
                                    ZipSolver.solveParallel(
                                        size = snapshotSize,
                                        checkpoints = snapshotCheckpoints,
                                        walls = snapshotWalls
                                    )
                                }
                                val puzzle = ZipPuzzle(
                                    size = snapshotSize,
                                    checkpoints = snapshotCheckpoints,
                                    solution = solutionResult.first,
                                    walls = snapshotWalls,
                                    seed = ZipPuzzle.randomSeed(),
                                    difficulty = null
                                )
                                isSolving = false
                                onCreatePuzzle(puzzle)
                            } catch (e: Exception) {
                                isSolving = false
                                errorMessage = e.message ?: "No valid route exists for this board."
                            }
                        }
                    },
                    enabled = canSolve,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("editor_solve_and_play_button")
                ) {
                    if (isSolving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.5.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("Checking puzzle…")
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Solve and Play",
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                }
            }
        }
    }

    if (confirmClearAll) {
        AlertDialog(
            onDismissRequest = { confirmClearAll = false },
            title = { Text("Clear the board?") },
            text = { Text("This removes all placed numbers and walls.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClearAll = false
                        checkpoints = emptyMap()
                        walls = emptySet()
                    }
                ) {
                    Text("Clear", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearAll = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (errorMessage != null) {
        AlertDialog(
            onDismissRequest = { errorMessage = null },
            title = { Text("Board couldn't be solved") },
            text = { Text(errorMessage ?: "") },
            confirmButton = {
                TextButton(onClick = { errorMessage = null }) {
                    Text("OK")
                }
            }
        )
    }
}

private fun findNearestEdge(
    x: Float,
    y: Float,
    cellSize: Float,
    boardSize: Int
): ZipWall? {
    if (cellSize <= 0f || boardSize < 2) return null
    val colF = x / cellSize
    val rowF = y / cellSize

    val verticalCol = colF.roundToInt()
    val horizontalRow = rowF.roundToInt()

    val verticalDist = if (verticalCol in 1 until boardSize) {
        abs(colF - verticalCol.toFloat())
    } else {
        Float.MAX_VALUE
    }
    val horizontalDist = if (horizontalRow in 1 until boardSize) {
        abs(rowF - horizontalRow.toFloat())
    } else {
        Float.MAX_VALUE
    }

    val threshold = 0.34f
    val minDist = min(verticalDist, horizontalDist)
    if (minDist > threshold) return null

    return if (verticalDist <= horizontalDist) {
        val row = rowF.toInt().coerceIn(0, boardSize - 1)
        ZipWall(GridPoint(row, verticalCol - 1), GridPoint(row, verticalCol))
    } else {
        val col = colF.toInt().coerceIn(0, boardSize - 1)
        ZipWall(GridPoint(horizontalRow - 1, col), GridPoint(horizontalRow, col))
    }
}
