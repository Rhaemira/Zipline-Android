package com.example.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.daily.ZipDailyCalendar
import com.example.daily.ZipDailyChallenge
import com.example.data.ZipAccent
import com.example.data.ZipAppearance
import com.example.data.ZipDailyChallengeState
import com.example.data.ZipDailyChallengeStore
import com.example.data.ZipSettingsState
import com.example.data.ZipSettingsStore
import com.example.data.ZipStatsState
import com.example.data.ZipStatsStore
import com.example.data.ZipWidgetBridge
import com.example.model.GridPoint
import com.example.model.MoveResult
import com.example.model.RecognizedBoard
import com.example.model.ZipDifficulty
import com.example.model.ZipGame
import com.example.model.ZipHint
import com.example.model.ZipHintEngine
import com.example.model.ZipHintKind
import com.example.model.ZipPuzzle
import com.example.model.ZipSolveMetrics
import com.example.model.ZipSolveMode
import com.example.model.ZipSolver
import com.example.notifications.ZipLiveAction
import com.example.notifications.ZipLiveActivityController
import com.example.notifications.ZipLiveSessionBus
import com.example.notifications.ZipReminderScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.util.Locale
import java.util.UUID

enum class ZipSessionPhase {
    GENERATING,
    READY,
    PLAYING,
    PAUSED,
    PEEKING_SOLUTION,
    COMPLETED
}

enum class ZipSolutionSpeed(
    val label: String,
    val stepMillis: Long
) {
    SLOW("0.5×", 110L),
    NORMAL("1×", 55L),
    FAST("2×", 28L),
    TURBO("4×", 14L),
    INSTANT("Instant", 0L);

    val cellsPerSecond: Float
        get() = if (stepMillis <= 0L) 0f else 1000f / stepMillis.toFloat()

    fun next(): ZipSolutionSpeed {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }
}

data class ZipResult(
    val id: String = UUID.randomUUID().toString(),
    val timeSeconds: Double,
    val hintsUsed: Int,
    val usedSolution: Boolean,
    val isNewBest: Boolean,
    val bestTimeSeconds: Double?,
    val isCustom: Boolean,
    val isDaily: Boolean,
    val dailyDateKey: String?
)

data class ZipGameUiState(
    val puzzle: ZipPuzzle,
    val path: List<GridPoint> = emptyList(),
    val isGameComplete: Boolean = false,
    val nextCheckpoint: Int = 1,
    val phase: ZipSessionPhase = ZipSessionPhase.READY,
    val isComputingHint: Boolean = false,
    val hint: ZipHint? = null,
    val hintsUsed: Int = 0,
    val rejectionCount: Int = 0,
    val usedSolution: Boolean = false,
    val activeSolveMode: ZipSolveMode = ZipSolveMode.PARALLEL,
    val solutionSpeed: ZipSolutionSpeed = ZipSolutionSpeed.NORMAL,
    val solutionPlaybackId: Int = 0,
    val isSolvingSolution: Boolean = false,
    val solveMetrics: ZipSolveMetrics? = null,
    val revealedRoute: List<GridPoint> = emptyList(),
    val lastResult: ZipResult? = null,
    val showCompletion: Boolean = false,
    val errorMessage: String? = null,
    val boardSizeOption: Int = 6,
    val difficultyOption: ZipDifficulty = ZipDifficulty.MEDIUM,
    val wallsEnabledOption: Boolean = true,
    val activeDailyDateKey: String? = null,
    val elapsedSeconds: Double = 0.0
) {
    val isGenerating: Boolean get() = phase == ZipSessionPhase.GENERATING
    val isPaused: Boolean get() = phase == ZipSessionPhase.PAUSED
    val isShowingSolution: Boolean get() = phase == ZipSessionPhase.PEEKING_SOLUTION
    val isComplete: Boolean get() = phase == ZipSessionPhase.COMPLETED || isGameComplete
    val progress: Float get() = path.size.toFloat() / maxOf(1, puzzle.cellCount).toFloat()
    val hasStarted: Boolean get() = path.isNotEmpty()
    val canPlay: Boolean get() = phase == ZipSessionPhase.READY || phase == ZipSessionPhase.PLAYING
    val canUndo: Boolean get() = phase == ZipSessionPhase.PLAYING && path.isNotEmpty()
    val displayedRoute: List<GridPoint>
        get() = if (phase == ZipSessionPhase.PEEKING_SOLUTION) revealedRoute else path
    val puzzleDescription: String
        get() = if (activeDailyDateKey != null) {
            "Daily · ${puzzle.size}×${puzzle.size}"
        } else {
            val label = puzzle.difficulty?.rawValue ?: "Custom"
            "${puzzle.size}×${puzzle.size} · $label"
        }
}

class ZipGameViewModel(application: Application) : AndroidViewModel(application) {
    val settingsStore = ZipSettingsStore(application)
    val statsStore = ZipStatsStore(application)
    val dailyChallengeStore = ZipDailyChallengeStore(application)

    val settingsState: StateFlow<ZipSettingsState> = settingsStore.state
    val statsState: StateFlow<ZipStatsState> = statsStore.state
    val dailyState: StateFlow<ZipDailyChallengeState> = dailyChallengeStore.state

    private val _pendingEditorBoard = MutableStateFlow<RecognizedBoard?>(null)
    val pendingEditorBoard: StateFlow<RecognizedBoard?> = _pendingEditorBoard.asStateFlow()

    fun setPendingEditorBoard(board: RecognizedBoard?) {
        _pendingEditorBoard.value = board
    }

    private var game: ZipGame
    private val _uiState: MutableStateFlow<ZipGameUiState>
    val uiState: StateFlow<ZipGameUiState>

    private val _elapsedSecondsFlow = MutableStateFlow(0.0)
    val elapsedSecondsFlow: StateFlow<Double> = _elapsedSecondsFlow.asStateFlow()

    private var accumulatedSeconds: Double = 0.0
    private var runningSinceMillis: Long? = null
    private var liveDismissedForSession: Boolean = false
    private var isAppForeground: Boolean = true

    private var hintJob: Job? = null
    private var hintClearJob: Job? = null
    private var solutionJob: Job? = null
    private var tickerJob: Job? = null

    init {
        val initialPuzzle = ZipPuzzle.generate()
        game = ZipGame(initialPuzzle)
        _uiState = MutableStateFlow(ZipGameUiState(puzzle = initialPuzzle))
        uiState = _uiState.asStateFlow()

        ZipWidgetBridge.publishAccent(application, settingsStore.state.value.accent)
        publishWidgetStats()

        viewModelScope.launch {
            ZipLiveSessionBus.actions.collect { action ->
                when (action) {
                    ZipLiveAction.PAUSE -> {
                        if (_uiState.value.phase == ZipSessionPhase.PLAYING && _uiState.value.hasStarted) {
                            togglePause()
                        }
                    }
                    ZipLiveAction.RESUME -> {
                        if (_uiState.value.phase == ZipSessionPhase.PAUSED) {
                            togglePause()
                        }
                    }
                    ZipLiveAction.DISMISSED -> {
                        liveDismissedForSession = true
                    }
                }
            }
        }

        viewModelScope.launch {
            dailyChallengeStore.loadToday()
            while (isActive) {
                val nextMidnight = ZipDailyCalendar.nextMidnightInstant()
                val delayMs = maxOf(1_000L, nextMidnight.toEpochMilli() - Instant.now().toEpochMilli() + 1_000L)
                delay(delayMs)
                dailyChallengeStore.loadToday()
            }
        }

        startClockTicker()
    }

    private fun startClockTicker() {
        tickerJob?.cancel()
        tickerJob = viewModelScope.launch {
            while (isActive) {
                delay(250L)
                if (runningSinceMillis != null) {
                    _elapsedSecondsFlow.value = currentElapsed().toInt().toDouble()
                }
            }
        }
    }

    private fun currentElapsed(): Double {
        val running = runningSinceMillis?.let {
            (System.currentTimeMillis() - it).toDouble() / 1000.0
        } ?: 0.0
        return maxOf(0.0, accumulatedSeconds + running)
    }

    private fun pushLiveActivityUpdate(clearDismissal: Boolean = false) {
        if (clearDismissal) {
            liveDismissedForSession = false
        }
        if (liveDismissedForSession) return
        val elapsedNow = currentElapsed()
        val liveState = _uiState.value.copy(elapsedSeconds = elapsedNow)
        val settings = settingsStore.state.value
        ZipLiveActivityController.update(
            context = getApplication(),
            state = liveState,
            accent = settings.accent,
            liveActivityEnabled = settings.liveActivityEnabled,
            isAppInForeground = isAppForeground
        )
    }

    private fun publishWidgetStats() {
        val currentStats = statsStore.state.value
        val best = statsStore.bestTime(6, ZipDifficulty.MEDIUM, true)
            ?: currentStats.bestTimes.values.minOrNull()
        ZipWidgetBridge.publishStats(getApplication(), currentStats.solvedCount, best)
    }

    private fun syncGameState(
        phase: ZipSessionPhase = _uiState.value.phase,
        rejectionIncrement: Int = 0
    ) {
        val prev = _uiState.value
        val snapElapsed = if (phase == ZipSessionPhase.PAUSED || phase == ZipSessionPhase.READY) {
            accumulatedSeconds
        } else {
            prev.elapsedSeconds
        }
        _uiState.value = prev.copy(
            puzzle = game.puzzle,
            path = game.path,
            isGameComplete = game.isComplete,
            nextCheckpoint = game.nextCheckpoint,
            phase = phase,
            rejectionCount = prev.rejectionCount + rejectionIncrement,
            elapsedSeconds = snapElapsed
        )
        if (prev.phase != phase ||
            prev.path.size != game.path.size ||
            prev.nextCheckpoint != game.nextCheckpoint ||
            prev.puzzle != game.puzzle
        ) {
            pushLiveActivityUpdate()
        }
    }

    fun touchBegan(point: GridPoint): MoveResult {
        if (!_uiState.value.canPlay) return MoveResult.REJECTED
        if (game.path.lastOrNull() == point) return MoveResult.REJECTED
        if (game.isVisited(point)) {
            if (game.rewind(point)) {
                afterRouteShortened()
                return MoveResult.BACKTRACKED
            }
            return MoveResult.REJECTED
        }
        return move(point)
    }

    fun move(point: GridPoint): MoveResult {
        if (!_uiState.value.canPlay) return MoveResult.REJECTED
        val head = game.path.lastOrNull()
        val result = game.move(point)

        when (result) {
            MoveResult.ACCEPTED, MoveResult.BACKTRACKED -> {
                clearHint()
                if (game.path.isEmpty()) {
                    resetClock()
                    syncGameState(phase = ZipSessionPhase.READY)
                } else {
                    startTimer()
                    syncGameState(phase = ZipSessionPhase.PLAYING)
                }
            }
            MoveResult.COMPLETED -> {
                clearHint()
                finishGame()
            }
            MoveResult.REJECTED -> {
                if (head != null && head.isAdjacent(point) && !game.isVisited(point)) {
                    syncGameState(rejectionIncrement = 1)
                }
            }
        }
        return result
    }

    fun undo() {
        if (!_uiState.value.canUndo) return
        game.undo()
        afterRouteShortened()
    }

    fun rewind(toLength: Int) {
        if (!_uiState.value.canPlay) return
        game.truncate(toLength)
        afterRouteShortened()
    }

    fun reset() {
        resetSession()
        game.reset()
        syncGameState(phase = ZipSessionPhase.READY)
    }

    private fun afterRouteShortened() {
        clearHint()
        if (game.path.isEmpty()) {
            resetClock()
            syncGameState(phase = ZipSessionPhase.READY)
        } else {
            syncGameState(phase = ZipSessionPhase.PLAYING)
        }
    }

    fun togglePause() {
        val st = _uiState.value
        when {
            st.phase == ZipSessionPhase.PLAYING && st.hasStarted -> {
                freezeClock()
                clearHint()
                syncGameState(phase = ZipSessionPhase.PAUSED)
            }
            st.phase == ZipSessionPhase.PAUSED -> {
                _uiState.value = _uiState.value.copy(phase = ZipSessionPhase.PLAYING)
                startTimer()
                syncGameState(phase = ZipSessionPhase.PLAYING)
            }
        }
    }

    fun toggleSolution() {
        val st = _uiState.value
        if (st.phase == ZipSessionPhase.GENERATING) return
        if (st.phase == ZipSessionPhase.PEEKING_SOLUTION) {
            clearSolutionPlayback()
            val nextPhase = when {
                game.isComplete -> ZipSessionPhase.COMPLETED
                st.hasStarted -> {
                    _uiState.value = _uiState.value.copy(phase = ZipSessionPhase.PLAYING)
                    startTimer()
                    ZipSessionPhase.PLAYING
                }
                else -> ZipSessionPhase.READY
            }
            syncGameState(phase = nextPhase)
        } else {
            revealSolution(ZipSolveMode.PARALLEL)
        }
    }

    fun revealSolution(mode: ZipSolveMode) {
        if (_uiState.value.phase == ZipSessionPhase.GENERATING) return
        freezeClock()
        clearHint()
        clearSolutionPlayback()

        _uiState.value = _uiState.value.copy(
            usedSolution = true,
            activeSolveMode = mode,
            phase = ZipSessionPhase.PEEKING_SOLUTION,
            isSolvingSolution = true,
            revealedRoute = emptyList(),
            solveMetrics = null,
            elapsedSeconds = currentElapsed()
        )

        val snapshotPuzzle = game.puzzle
        solutionJob = viewModelScope.launch {
            try {
                val (solution, metrics) = withContext(Dispatchers.Default) {
                    when (mode) {
                        ZipSolveMode.PARALLEL -> ZipSolver.solveParallel(
                            size = snapshotPuzzle.size,
                            checkpoints = snapshotPuzzle.checkpoints,
                            walls = snapshotPuzzle.walls
                        )
                        ZipSolveMode.SEQUENTIAL -> ZipSolver.solveSequential(
                            size = snapshotPuzzle.size,
                            checkpoints = snapshotPuzzle.checkpoints,
                            walls = snapshotPuzzle.walls,
                            isCancelled = { !isActive }
                        )
                    }
                }

                if (!isActive || _uiState.value.phase != ZipSessionPhase.PEEKING_SOLUTION) return@launch

                _uiState.value = _uiState.value.copy(
                    isSolvingSolution = false,
                    solveMetrics = metrics,
                    revealedRoute = solution,
                    solutionPlaybackId = _uiState.value.solutionPlaybackId + 1
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!isActive) return@launch
                _uiState.value = _uiState.value.copy(
                    isSolvingSolution = false,
                    revealedRoute = snapshotPuzzle.solution,
                    solutionPlaybackId = _uiState.value.solutionPlaybackId + 1,
                    errorMessage = e.message ?: "Could not solve puzzle."
                )
            }
        }
    }

    fun replaySolution() {
        val st = _uiState.value
        if (st.phase != ZipSessionPhase.PEEKING_SOLUTION || st.revealedRoute.isEmpty()) return
        _uiState.value = st.copy(
            solutionPlaybackId = st.solutionPlaybackId + 1
        )
    }

    fun cycleSolutionSpeed() {
        _uiState.value = _uiState.value.copy(
            solutionSpeed = _uiState.value.solutionSpeed.next()
        )
    }

    fun setSolutionSpeed(speed: ZipSolutionSpeed) {
        _uiState.value = _uiState.value.copy(solutionSpeed = speed)
    }

    private fun clearSolutionPlayback() {
        solutionJob?.cancel()
        solutionJob = null
        _uiState.value = _uiState.value.copy(
            isSolvingSolution = false,
            solveMetrics = null,
            revealedRoute = emptyList()
        )
    }

    fun requestHint() {
        val st = _uiState.value
        if (!st.canPlay || st.isComputingHint) return

        _uiState.value = st.copy(isComputingHint = true)
        hintJob?.cancel()

        val snapshotPuzzle = game.puzzle
        val snapshotPath = game.path

        hintJob = viewModelScope.launch {
            val result = withContext(Dispatchers.Default) {
                ZipHintEngine.makeHint(
                    puzzle = snapshotPuzzle,
                    path = snapshotPath,
                    isCancelled = { !isActive }
                )
            }

            if (!isActive ||
                !_uiState.value.canPlay ||
                game.path != snapshotPath ||
                game.puzzle != snapshotPuzzle
            ) {
                _uiState.value = _uiState.value.copy(isComputingHint = false)
                return@launch
            }

            val updatedHintsUsed = if (result.kind != ZipHintKind.START) {
                _uiState.value.hintsUsed + 1
            } else {
                _uiState.value.hintsUsed
            }
            _uiState.value = _uiState.value.copy(
                isComputingHint = false,
                hintsUsed = updatedHintsUsed
            )
            presentHint(result)
        }
    }

    fun applyHintRewind() {
        val len = _uiState.value.hint?.rewindLength ?: return
        rewind(len)
    }

    fun dismissHint() {
        clearHint()
    }

    private fun presentHint(newHint: ZipHint) {
        hintClearJob?.cancel()
        _uiState.value = _uiState.value.copy(hint = newHint)
        val lifetimeMs = if (newHint.kind == ZipHintKind.REWIND) 12_000L else 6_000L
        hintClearJob = viewModelScope.launch {
            delay(lifetimeMs)
            _uiState.value = _uiState.value.copy(hint = null)
        }
    }

    private fun clearHint() {
        hintJob?.cancel()
        hintJob = null
        hintClearJob?.cancel()
        hintClearJob = null
        if (_uiState.value.hint != null || _uiState.value.isComputingHint) {
            _uiState.value = _uiState.value.copy(hint = null, isComputingHint = false)
        }
    }

    fun setBoardSizeOption(size: Int) {
        _uiState.value = _uiState.value.copy(boardSizeOption = size)
    }

    fun setDifficultyOption(difficulty: ZipDifficulty) {
        _uiState.value = _uiState.value.copy(difficultyOption = difficulty)
    }

    fun setWallsEnabledOption(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(wallsEnabledOption = enabled)
    }

    fun generateNewPuzzle() {
        if (_uiState.value.phase == ZipSessionPhase.GENERATING) return
        resetSession()
        val size = _uiState.value.boardSizeOption
        val diff = _uiState.value.difficultyOption
        val wallsEnabled = _uiState.value.wallsEnabledOption

        _uiState.value = _uiState.value.copy(
            activeDailyDateKey = null,
            phase = ZipSessionPhase.GENERATING,
            errorMessage = null
        )

        viewModelScope.launch {
            val generated = withContext(Dispatchers.Default) {
                ZipPuzzle.generate(
                    size = size,
                    difficulty = diff,
                    wallsEnabled = wallsEnabled
                )
            }
            game = ZipGame(generated)
            syncGameState(phase = ZipSessionPhase.READY)
        }
    }

    fun loadDailyChallenge(challenge: ZipDailyChallenge) {
        resetSession()
        game = ZipGame(challenge.puzzle)
        _uiState.value = _uiState.value.copy(
            puzzle = challenge.puzzle,
            path = emptyList(),
            isGameComplete = false,
            nextCheckpoint = 1,
            phase = ZipSessionPhase.READY,
            activeDailyDateKey = challenge.dateKey,
            boardSizeOption = challenge.puzzle.size,
            difficultyOption = challenge.puzzle.difficulty ?: ZipDifficulty.MEDIUM,
            wallsEnabledOption = challenge.puzzle.walls.isNotEmpty(),
            elapsedSeconds = 0.0
        )
    }

    fun loadCustomPuzzle(puzzle: ZipPuzzle) {
        resetSession()
        game = ZipGame(puzzle)
        _uiState.value = _uiState.value.copy(
            puzzle = puzzle,
            path = emptyList(),
            isGameComplete = false,
            nextCheckpoint = 1,
            phase = ZipSessionPhase.READY,
            activeDailyDateKey = null,
            boardSizeOption = puzzle.size,
            elapsedSeconds = 0.0
        )
    }

    fun dismissCompletion() {
        _uiState.value = _uiState.value.copy(showCompletion = false)
    }

    fun dismissError() {
        _uiState.value = _uiState.value.copy(errorMessage = null)
    }

    fun refreshTodayDaily() {
        viewModelScope.launch {
            dailyChallengeStore.loadToday()
        }
    }

    fun setAccent(accent: ZipAccent) {
        settingsStore.setAccent(accent)
        ZipWidgetBridge.publishAccent(getApplication(), accent)
        pushLiveActivityUpdate()
    }

    fun setAppearance(appearance: ZipAppearance) {
        settingsStore.setAppearance(appearance)
    }

    fun setHapticsEnabled(enabled: Boolean) {
        settingsStore.setHapticsEnabled(enabled)
    }

    fun setLiveActivityEnabled(enabled: Boolean) {
        liveDismissedForSession = false
        settingsStore.setLiveActivityEnabled(enabled)
        if (enabled) {
            pushLiveActivityUpdate(clearDismissal = true)
        } else {
            ZipLiveActivityController.clear(getApplication())
        }
    }

    fun markNotificationPrompted() {
        settingsStore.setNotificationPrompted()
    }

    fun onNotificationPermissionGranted() {
        pushLiveActivityUpdate(clearDismissal = true)
    }

    fun onAppBackgrounded() {
        isAppForeground = false
        val st = _uiState.value
        if (st.hasStarted && (st.phase == ZipSessionPhase.PLAYING || st.phase == ZipSessionPhase.PAUSED)) {
            pushLiveActivityUpdate()
        }
    }

    fun onAppForegrounded() {
        isAppForeground = true
        val st = _uiState.value
        if (st.hasStarted && (st.phase == ZipSessionPhase.PLAYING || st.phase == ZipSessionPhase.PAUSED)) {
            pushLiveActivityUpdate()
        }
        ZipWidgetBridge.notifyWidgets(getApplication())
    }

    fun resetStats() {
        statsStore.reset()
        publishWidgetStats()
    }

    fun configureDailyReminder(enabled: Boolean, hour: Int, minute: Int): Boolean {
        val ok = ZipReminderScheduler.configure(getApplication(), enabled, hour, minute)
        if (ok) {
            settingsStore.setDailyReminder(enabled, hour, minute)
        } else if (enabled) {
            settingsStore.setDailyReminder(false, hour, minute)
        }
        return ok
    }

    private fun resetSession() {
        liveDismissedForSession = false
        resetClock()
        clearHint()
        clearSolutionPlayback()
        _uiState.value = _uiState.value.copy(
            hintsUsed = 0,
            usedSolution = false,
            showCompletion = false,
            lastResult = null,
            elapsedSeconds = 0.0
        )
        ZipLiveActivityController.clear(getApplication())
    }

    private fun finishGame() {
        freezeClock()
        val time = accumulatedSeconds
        val st = _uiState.value
        val eligible = st.hintsUsed == 0 && !st.usedSolution

        var isNewBest = false
        var best: Double? = null
        val level = game.puzzle.difficulty
        if (level != null) {
            val outcome = statsStore.recordCompletion(
                size = game.puzzle.size,
                difficulty = level,
                hasWalls = game.puzzle.walls.isNotEmpty(),
                timeSeconds = time,
                isEligibleForBest = eligible
            )
            isNewBest = outcome.isNewBest
            best = outcome.best
        }

        val dailyKey = st.activeDailyDateKey
        if (dailyKey != null) {
            dailyChallengeStore.recordCompletion(
                dateKey = dailyKey,
                elapsedSeconds = time,
                hintsUsed = st.hintsUsed,
                usedSolution = st.usedSolution
            )
        }

        val result = ZipResult(
            timeSeconds = time,
            hintsUsed = st.hintsUsed,
            usedSolution = st.usedSolution,
            isNewBest = isNewBest,
            bestTimeSeconds = best,
            isCustom = game.puzzle.difficulty == null,
            isDaily = dailyKey != null,
            dailyDateKey = dailyKey
        )

        _uiState.value = _uiState.value.copy(
            puzzle = game.puzzle,
            path = game.path,
            isGameComplete = true,
            nextCheckpoint = game.nextCheckpoint,
            phase = ZipSessionPhase.COMPLETED,
            lastResult = result,
            showCompletion = true,
            elapsedSeconds = time
        )
        _elapsedSecondsFlow.value = time
        publishWidgetStats()
        pushLiveActivityUpdate()
    }

    private fun startTimer() {
        if (runningSinceMillis != null || game.path.isEmpty()) return
        runningSinceMillis = System.currentTimeMillis()
        _elapsedSecondsFlow.value = currentElapsed().toInt().toDouble()
    }

    private fun freezeClock() {
        val start = runningSinceMillis ?: return
        accumulatedSeconds += (System.currentTimeMillis() - start).toDouble() / 1000.0
        runningSinceMillis = null
        _elapsedSecondsFlow.value = accumulatedSeconds
    }

    private fun resetClock() {
        accumulatedSeconds = 0.0
        runningSinceMillis = null
        _elapsedSecondsFlow.value = 0.0
    }

    companion object {
        fun formatDuration(seconds: Double): String {
            val total = maxOf(0, seconds.toInt())
            val hours = total / 3600
            val minutes = (total % 3600) / 60
            val secs = total % 60
            return if (hours > 0) {
                String.format(Locale.US, "%d:%02d:%02d", hours, minutes, secs)
            } else {
                String.format(Locale.US, "%02d:%02d", minutes, secs)
            }
        }
    }
}
