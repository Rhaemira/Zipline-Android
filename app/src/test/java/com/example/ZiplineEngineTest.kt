package com.example

import com.example.daily.ZipDailyCalendar
import com.example.daily.ZipDailyPuzzleFactory
import com.example.model.MoveResult
import com.example.model.ZipDifficulty
import com.example.model.ZipGame
import com.example.model.ZipHintEngine
import com.example.model.ZipHintKind
import com.example.model.ZipPuzzle
import com.example.model.ZipSolver
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ZiplineEngineTest {

    @Test
    fun generatedPuzzlesAreValidAndUniquelySolvable() = runBlocking {
        for (size in listOf(4, 5, 6)) {
            for (difficulty in ZipDifficulty.entries) {
                val puzzle = ZipPuzzle.generate(
                    size = size,
                    difficulty = difficulty,
                    seed = (size * 100 + difficulty.ordinal + 1).toULong(),
                    wallsEnabled = true,
                    deterministicBudget = true
                )
                assertEquals(size * size, puzzle.solution.size)
                assertEquals(puzzle.cellCount, puzzle.solution.toSet().size)
                assertEquals(puzzle.checkpoints[1], puzzle.solution.first())

                val maxCheckpoint = puzzle.checkpoints.keys.max()
                assertEquals(puzzle.checkpoints[maxCheckpoint], puzzle.solution.last())

                val (seqPath, seqMetrics) = ZipSolver.solveSequential(size, puzzle.checkpoints, puzzle.walls)
                val (parPath, parMetrics) = ZipSolver.solveParallel(size, puzzle.checkpoints, puzzle.walls)
                assertEquals(puzzle.cellCount, seqPath.size)
                assertEquals(puzzle.cellCount, parPath.size)
                assertEquals(com.example.model.ZipSolveMode.SEQUENTIAL, seqMetrics.mode)
                assertEquals(1, seqMetrics.workerCount)
                assertEquals(1, seqMetrics.workerTraces.size)
                assertTrue(seqMetrics.workerTraces.first().isWinner)
                assertTrue(seqMetrics.workerTraces.first().frames.isNotEmpty())
                if (size >= 6) {
                    assertEquals(
                        "Expected PARALLEL on ${size}x${size} ${difficulty.rawValue}, got $parMetrics",
                        com.example.model.ZipSolveMode.PARALLEL,
                        parMetrics.mode
                    )
                    assertTrue(
                        "Expected >= 2 workers on ${size}x${size} ${difficulty.rawValue}, got $parMetrics",
                        parMetrics.workerCount >= 2
                    )
                    assertTrue(
                        "Expected workerTraces on ${size}x${size} ${difficulty.rawValue}",
                        parMetrics.workerTraces.size == parMetrics.workerCount
                    )
                }
            }
        }
    }

    @Test
    fun dailyPuzzleGenerationIsDeterministicAcrossCalls() {
        val date = LocalDate.of(2026, 5, 14)
        val first = ZipDailyPuzzleFactory.makeChallenge(date)
        val second = ZipDailyPuzzleFactory.makeChallenge(date)

        assertEquals(first.dateKey, second.dateKey)
        assertEquals(first.number, second.number)
        assertEquals(first.puzzle.size, second.puzzle.size)
        assertEquals(first.puzzle.checkpoints, second.puzzle.checkpoints)
        assertEquals(first.puzzle.walls, second.puzzle.walls)
        assertEquals(first.puzzle.solution, second.puzzle.solution)
        assertTrue(first.number > 0)
        assertEquals(ZipDailyCalendar.dateKey(date), first.dateKey)
    }

    @Test
    fun finalCheckpointIsRejectedUntilAllCellsVisited() {
        // Simple 4x4 grid where checkpoint 2 is placed adjacent to checkpoint 1
        // so it can be reached on step 2 (long before all 16 squares are crossed).
        val checkpoints = mapOf(
            1 to com.example.model.GridPoint(0, 0),
            2 to com.example.model.GridPoint(0, 1)
        )
        val solution = ZipSolver.solve(4, checkpoints)
        val puzzle = ZipPuzzle(
            size = 4,
            checkpoints = checkpoints,
            solution = solution,
            seed = 1UL,
            difficulty = ZipDifficulty.HARD
        )
        val game = ZipGame(puzzle)

        assertEquals(MoveResult.ACCEPTED, game.move(com.example.model.GridPoint(0, 0)))
        assertEquals(MoveResult.REJECTED, game.move(com.example.model.GridPoint(0, 1)))
        assertEquals(1, game.path.size)
        assertFalse(game.isComplete)
    }

    @Test
    fun gameMovementBacktrackAndCompletionWork() {
        val puzzle = ZipPuzzle.generate(
            size = 4,
            difficulty = ZipDifficulty.EASY,
            seed = 77UL,
            wallsEnabled = true
        )
        val game = ZipGame(puzzle)

        val wrongStart = puzzle.solution[1]
        assertEquals(MoveResult.REJECTED, game.move(wrongStart))

        for (i in 0 until puzzle.solution.size - 1) {
            assertEquals(MoveResult.ACCEPTED, game.move(puzzle.solution[i]))
        }
        assertFalse(game.isComplete)

        game.undo()
        assertEquals(puzzle.solution.size - 2, game.path.size)
        assertEquals(
            MoveResult.ACCEPTED,
            game.move(puzzle.solution[puzzle.solution.size - 2])
        )
        assertEquals(MoveResult.COMPLETED, game.move(puzzle.solution.last()))
        assertTrue(game.isComplete)
    }

    @Test
    fun hintEngineGuidesStartAndNextStep() {
        val puzzle = ZipPuzzle.generate(
            size = 4,
            difficulty = ZipDifficulty.MEDIUM,
            seed = 999UL,
            wallsEnabled = false
        )
        val startHint = ZipHintEngine.makeHint(puzzle, emptyList())
        assertEquals(ZipHintKind.START, startHint.kind)
        assertEquals(puzzle.checkpoints[1], startHint.target)

        val partial = puzzle.solution.subList(0, 3)
        val nextHint = ZipHintEngine.makeHint(puzzle, partial)
        assertEquals(ZipHintKind.NEXT, nextHint.kind)
        assertTrue(nextHint.cells.size >= 2)
        assertEquals(puzzle.solution[3], nextHint.cells[1])
    }

    @Test
    fun continuousBacktrackAndForwardAcrossCheckpointsWorks() {
        val puzzle = ZipPuzzle.generate(
            size = 4,
            difficulty = ZipDifficulty.EASY,
            seed = 105UL,
            wallsEnabled = false
        )
        val game = ZipGame(puzzle)
        val secondCpPos = puzzle.solution.indexOf(puzzle.checkpoints[2])
        assertTrue(secondCpPos >= 1)

        // Advance past checkpoint #2
        val reachIdx = minOf(puzzle.solution.size - 2, secondCpPos + 2)
        for (i in 0..reachIdx) {
            assertEquals(MoveResult.ACCEPTED, game.move(puzzle.solution[i]))
        }
        val cpAfterAdvance = game.nextCheckpoint
        assertTrue(cpAfterAdvance >= 3)

        // Continuously backtrack back before checkpoint #2
        val rewindTarget = maxOf(0, secondCpPos - 1)
        for (i in (reachIdx - 1) downTo rewindTarget) {
            assertEquals(MoveResult.BACKTRACKED, game.move(puzzle.solution[i]))
        }
        assertEquals(rewindTarget + 1, game.path.size)
        assertEquals(2, game.nextCheckpoint)

        // Immediately advance forward again past checkpoint #2 through completion
        for (i in (rewindTarget + 1) until puzzle.solution.size - 1) {
            assertEquals(MoveResult.ACCEPTED, game.move(puzzle.solution[i]))
        }
        assertEquals(MoveResult.COMPLETED, game.move(puzzle.solution.last()))
        assertTrue(game.isComplete)
    }

    @Test
    fun diagonalCornerCutBacktrackWorksAroundTurn() {
        val p1 = com.example.model.GridPoint(0, 0)
        val corner = com.example.model.GridPoint(0, 1)
        val p2 = com.example.model.GridPoint(1, 1)
        val p3 = com.example.model.GridPoint(3, 2)
        val solution = ZipSolver.solve(
            size = 4,
            checkpoints = mapOf(1 to p1, 2 to p2, 3 to p3)
        )
        val puzzle = ZipPuzzle(
            size = 4,
            checkpoints = mapOf(1 to p1, 2 to p2, 3 to p3),
            solution = solution,
            seed = 1UL,
            difficulty = ZipDifficulty.EASY
        )
        val game = ZipGame(puzzle)
        assertEquals(MoveResult.ACCEPTED, game.move(p1))
        assertEquals(MoveResult.ACCEPTED, game.move(corner))
        assertEquals(MoveResult.ACCEPTED, game.move(p2))
        assertEquals(3, game.nextCheckpoint)

        // Drag diagonally across corner straight from p2 back to p1
        assertEquals(MoveResult.BACKTRACKED, game.move(p1))
        assertEquals(listOf(p1), game.path)
        assertEquals(2, game.nextCheckpoint)

        // Forward again through corner -> p2
        assertEquals(MoveResult.ACCEPTED, game.move(corner))
        assertEquals(MoveResult.ACCEPTED, game.move(p2))
        assertEquals(3, game.nextCheckpoint)
    }
}
