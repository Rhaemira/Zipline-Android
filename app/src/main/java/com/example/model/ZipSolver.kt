package com.example.model

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

data class ZipSolverResult(
    val solutions: List<List<GridPoint>>,
    val hitLimit: Boolean,
    val nodes: Int
)

enum class ZipSolveMode(val rawValue: String) {
    PARALLEL("Parallel"),
    SEQUENTIAL("Sequential")
}

data class ZipWorkerTrace(
    val workerIndex: Int,
    val frames: List<List<GridPoint>>,
    val isWinner: Boolean,
    val nodesExplored: Int
)

data class ZipSolveMetrics(
    val mode: ZipSolveMode,
    val workerCount: Int,
    val elapsedMilliseconds: Double,
    val nodesExplored: Int,
    val workerTraces: List<ZipWorkerTrace> = emptyList()
) {
    val formattedDuration: String
        get() = when {
            elapsedMilliseconds < 1.0 -> String.format(Locale.US, "%.2f ms", elapsedMilliseconds)
            elapsedMilliseconds < 1000.0 -> String.format(Locale.US, "%.1f ms", elapsedMilliseconds)
            else -> String.format(Locale.US, "%.2f s", elapsedMilliseconds / 1000.0)
        }
}

sealed class ZipSolverException(message: String) : Exception(message) {
    class InvalidBoard(message: String) : ZipSolverException(message)
    class NoSolution : ZipSolverException(
        "No valid route exists for this board. Check the numbers and walls."
    )
    class SearchLimitReached : ZipSolverException(
        "This board is too open-ended to solve quickly. Try adding more numbers or walls."
    )
}

object ZipWorkerPool {
    val workerCount: Int
        get() = 4

    suspend fun <T> raceFirstSuccess(
        items: List<List<GridPoint>>,
        maxWorkers: Int = workerCount,
        operation: (branch: List<GridPoint>, isCancelled: () -> Boolean) -> T?
    ): T? {
        if (items.isEmpty()) return null
        val limit = maxWorkers.coerceIn(1, items.size)

        return coroutineScope {
            val queue = Channel<List<GridPoint>>(Channel.UNLIMITED)
            items.forEach { queue.trySend(it) }
            queue.close()

            val resultChannel = Channel<T>(1)
            val found = AtomicBoolean(false)

            val jobs = List(limit) {
                launch(Dispatchers.Default) {
                    val cancelSignal = { !isActive || found.get() }
                    for (branch in queue) {
                        if (cancelSignal()) break
                        val res = operation(branch, cancelSignal)
                        if (res != null && found.compareAndSet(false, true)) {
                            resultChannel.trySend(res)
                            break
                        }
                    }
                }
            }

            val watcher = launch {
                jobs.forEach { it.join() }
                resultChannel.close()
            }

            val answer = resultChannel.receiveCatching().getOrNull()
            found.set(true)
            jobs.forEach { it.cancel() }
            watcher.cancel()
            answer
        }
    }
}

object ZipSolver {

    fun validate(size: Int, checkpoints: Map<Int, GridPoint>) {
        if (size !in 4..8) {
            throw ZipSolverException.InvalidBoard("Board size must be between 4×4 and 8×8.")
        }
        if (checkpoints.size < 2) {
            throw ZipSolverException.InvalidBoard("Add at least two numbered checkpoints.")
        }
        val missing = (1..checkpoints.size).firstOrNull { checkpoints[it] == null }
        if (missing != null) {
            throw ZipSolverException.InvalidBoard(
                "Checkpoint $missing is missing. Numbers must run 1, 2, 3… with no gaps."
            )
        }
        val occupied = HashSet<GridPoint>()
        for ((number, point) in checkpoints) {
            if (!point.isWithin(size)) {
                throw ZipSolverException.InvalidBoard("Checkpoint $number is outside the board.")
            }
            if (!occupied.add(point)) {
                throw ZipSolverException.InvalidBoard("Two checkpoints cannot occupy the same cell.")
            }
        }
    }

    fun solve(
        size: Int,
        checkpoints: Map<Int, GridPoint>,
        walls: Set<ZipWall> = emptySet(),
        nodeLimit: Int = 2_000_000
    ): List<GridPoint> {
        validate(size, checkpoints)
        val result = search(
            size = size,
            checkpoints = checkpoints,
            walls = walls,
            nodeLimit = nodeLimit,
            maxSolutions = 1
        )
        result.solutions.firstOrNull()?.let { return it }
        throw if (result.hitLimit) {
            ZipSolverException.SearchLimitReached()
        } else {
            ZipSolverException.NoSolution()
        }
    }

    fun search(
        size: Int,
        checkpoints: Map<Int, GridPoint>,
        walls: Set<ZipWall> = emptySet(),
        prefix: List<GridPoint> = emptyList(),
        nodeLimit: Int,
        maxSolutions: Int,
        traceFrames: MutableList<List<GridPoint>>? = null,
        maxTraceFrames: Int = 140,
        isCancelled: () -> Boolean = { false }
    ): ZipSolverResult {
        val emptyOutcome = ZipSolverResult(emptyList(), hitLimit = false, nodes = 0)
        if (size !in 2..8 || checkpoints.size < 2) return emptyOutcome
        for (i in 1..checkpoints.size) {
            if (!checkpoints.containsKey(i)) return emptyOutcome
        }

        val cellCount = size * size
        fun indexOf(point: GridPoint): Int? {
            if (!point.isWithin(size)) return null
            return point.row * size + point.column
        }

        val neighbors = Array(cellCount) { IntArray(0) }
        val tmpNeighbors = IntArray(4)
        for (row in 0 until size) {
            for (col in 0 until size) {
                val point = GridPoint(row, col)
                val cell = row * size + col
                var count = 0
                for (other in point.neighbors) {
                    val otherIdx = indexOf(other) ?: continue
                    if (!walls.contains(ZipWall(point, other))) {
                        tmpNeighbors[count++] = otherIdx
                    }
                }
                neighbors[cell] = tmpNeighbors.copyOf(count)
            }
        }

        val checkpointAt = IntArray(cellCount)
        for ((number, point) in checkpoints) {
            val cell = indexOf(point) ?: return emptyOutcome
            if (checkpointAt[cell] != 0) return emptyOutcome
            checkpointAt[cell] = number
        }

        val total = checkpoints.size
        val start = indexOf(checkpoints[1]!!) ?: return emptyOutcome
        val end = indexOf(checkpoints[total]!!) ?: return emptyOutcome

        val color = IntArray(cellCount) { cell -> ((cell / size) + (cell % size)) and 1 }
        fun bit(cell: Int): ULong = 1UL shl cell
        val fullMask: ULong = if (cellCount == 64) ULong.MAX_VALUE else (1UL shl cellCount) - 1UL

        val neighborMask = LongArray(cellCount)
        var blackMask = 0UL
        for (cell in 0 until cellCount) {
            var m = 0UL
            for (other in neighbors[cell]) {
                m = m or bit(other)
            }
            neighborMask[cell] = m.toLong()
            if (color[cell] == 1) {
                blackMask = blackMask or bit(cell)
            }
        }

        val path = IntArray(cellCount)
        var pathLen = 0

        if (prefix.isEmpty()) {
            path[0] = start
            pathLen = 1
        } else {
            for (point in prefix) {
                val cell = indexOf(point) ?: return emptyOutcome
                path[pathLen++] = cell
            }
        }

        var initialMask = 0UL
        var expected = 1
        for (offset in 0 until pathLen) {
            val cell = path[offset]
            if ((initialMask and bit(cell)) != 0UL) return emptyOutcome
            if (offset > 0 && !neighbors[path[offset - 1]].contains(cell)) return emptyOutcome
            initialMask = initialMask or bit(cell)
            val cp = checkpointAt[cell]
            if (cp != 0) {
                if (cp != expected) return emptyOutcome
                expected += 1
            }
        }

        if (pathLen == 0 || checkpointAt[path[0]] != 1) return emptyOutcome

        var visitedCount = pathLen
        var nodes = 0
        var hitLimit = false
        var stop = false
        val solutions = ArrayList<IntArray>()

        fun snapshotPath(): List<GridPoint> = List(visitedCount) { i ->
            val cell = path[i]
            GridPoint(cell / size, cell % size)
        }

        if (traceFrames != null && traceFrames.isEmpty()) {
            traceFrames.add(snapshotPath())
        }

        fun recordTrace(stepNode: Int) {
            if (traceFrames == null) return
            if (traceFrames.size >= maxTraceFrames) return
            if (traceFrames.size < 68 || (stepNode and 1) == 0) {
                traceFrames.add(snapshotPath())
            }
        }

        fun isViable(current: Int, mask: ULong, previous: Int): Boolean {
            val free = mask.inv() and fullMask
            val currentBit = bit(current)

            var toCheck = if (previous >= 0) {
                neighborMask[previous].toULong() and free
            } else {
                free
            }

            while (toCheck != 0UL) {
                val cell = toCheck.countTrailingZeroBits()
                toCheck = toCheck and (toCheck - 1UL)
                val degree = (neighborMask[cell].toULong() and (free or currentBit)).countOneBits()
                if (cell == end) {
                    if (degree < 1) return false
                } else if (degree < 2) {
                    return false
                }
            }

            val freeBlack = (free and blackMask).countOneBits()
            val unvisited = free.countOneBits()
            var black = freeBlack
            var white = unvisited - freeBlack
            if (color[current] == 1) black += 1 else white += 1

            if ((black + white) % 2 == 0) {
                if (black != white || color[current] == color[end]) return false
            } else {
                val majority = if (black > white) 1 else 0
                if (abs(black - white) != 1 || color[current] != majority || color[end] != majority) {
                    return false
                }
            }

            if (unvisited > 0) {
                var seen = currentBit
                var frontier = currentBit
                while (frontier != 0UL) {
                    val cell = frontier.countTrailingZeroBits()
                    frontier = frontier and (frontier - 1UL)
                    val fresh = neighborMask[cell].toULong() and free and seen.inv()
                    seen = seen or fresh
                    frontier = frontier or fresh
                }
                if ((seen and free).countOneBits() != unvisited) return false
            }

            return true
        }

        val effectiveLimit = maxOf(1, nodeLimit)

        fun recurse(current: Int, mask: ULong, nextCheckpoint: Int) {
            if (stop) return
            if (visitedCount == cellCount) {
                if (current == end && nextCheckpoint == total + 1) {
                    solutions.add(path.copyOf(visitedCount))
                    if (traceFrames != null) {
                        traceFrames.add(snapshotPath())
                    }
                    if (solutions.size >= maxSolutions) stop = true
                }
                return
            }

            nodes += 1
            if ((nodes and 511) == 0 && isCancelled()) {
                hitLimit = true
                stop = true
                return
            }
            if (nodes > effectiveLimit) {
                hitLimit = true
                stop = true
                return
            }

            val candIndex = IntArray(4)
            val candDegree = IntArray(4)
            val candUpcoming = IntArray(4)
            var candCount = 0

            for (candidate in neighbors[current]) {
                if ((mask and bit(candidate)) != 0UL) continue
                val number = checkpointAt[candidate]
                if (number != 0 && number != nextCheckpoint) continue
                if (candidate == end && visitedCount + 1 != cellCount) continue

                val upcoming = if (number == nextCheckpoint) nextCheckpoint + 1 else nextCheckpoint
                val newMask = mask or bit(candidate)
                var degree = 0
                for (other in neighbors[candidate]) {
                    if ((newMask and bit(other)) != 0UL) continue
                    val otherNumber = checkpointAt[other]
                    if (otherNumber != 0 && otherNumber != upcoming) continue
                    degree += 1
                }

                candIndex[candCount] = candidate
                candDegree[candCount] = degree
                candUpcoming[candCount] = upcoming
                candCount += 1
            }

            for (i in 1 until candCount) {
                val ci = candIndex[i]
                val cd = candDegree[i]
                val cu = candUpcoming[i]
                var j = i - 1
                while (j >= 0 && (candDegree[j] > cd || (candDegree[j] == cd && candIndex[j] > ci))) {
                    candIndex[j + 1] = candIndex[j]
                    candDegree[j + 1] = candDegree[j]
                    candUpcoming[j + 1] = candUpcoming[j]
                    j--
                }
                candIndex[j + 1] = ci
                candDegree[j + 1] = cd
                candUpcoming[j + 1] = cu
            }

            for (i in 0 until candCount) {
                val cIdx = candIndex[i]
                val newMask = mask or bit(cIdx)
                path[visitedCount++] = cIdx
                recordTrace(nodes)
                if (isViable(cIdx, newMask, current)) {
                    recurse(cIdx, newMask, candUpcoming[i])
                }
                if (stop) return
                visitedCount--
                if (traceFrames != null && traceFrames.size < maxTraceFrames && i + 1 < candCount) {
                    traceFrames.add(snapshotPath())
                }
            }
        }

        val lastCell = path[pathLen - 1]
        if (isViable(lastCell, initialMask, -1)) {
            recurse(lastCell, initialMask, expected)
        }

        val gridSolutions = solutions.map { cells ->
            cells.map { GridPoint(it / size, it % size) }
        }
        return ZipSolverResult(gridSolutions, hitLimit, nodes)
    }

    private data class FrontierExpansion(
        val frontier: List<List<GridPoint>>,
        val solvedImmediately: List<GridPoint>?,
        val expansionNodes: Int,
        val immediateTrace: List<List<GridPoint>>
    )

    private fun expandInitialBranches(
        size: Int,
        checkpoints: Map<Int, GridPoint>,
        walls: Set<ZipWall>,
        targetBranches: Int,
        minWorkersForShrinkStop: Int,
        isCancelled: () -> Boolean
    ): FrontierExpansion {
        val startPoint = checkpoints[1] ?: return FrontierExpansion(emptyList(), null, 0, emptyList())
        val cellCount = size * size
        val checkpointByPoint = checkpoints.entries.associate { (k, v) -> v to k }
        var frontier = listOf(listOf(startPoint))
        var expansionNodes = 0
        val trace = ArrayList<List<GridPoint>>(32).apply {
            add(listOf(startPoint))
        }

        for (depth in 0 until (cellCount - 1)) {
            if (frontier.size >= targetBranches || frontier.isEmpty()) break
            val nextFrontier = ArrayList<List<GridPoint>>()

            for (prefix in frontier) {
                if (isCancelled()) {
                    return FrontierExpansion(frontier, null, expansionNodes, trace)
                }
                val last = prefix.lastOrNull() ?: continue
                val visited = prefix.toHashSet()
                val nextExpected = (prefix.mapNotNull { checkpointByPoint[it] }.maxOrNull() ?: 0) + 1

                for (neighbor in last.neighbors) {
                    if (!neighbor.isWithin(size)) continue
                    if (isCancelled()) {
                        return FrontierExpansion(frontier, null, expansionNodes, trace)
                    }
                    if (visited.contains(neighbor)) continue
                    if (walls.contains(ZipWall(last, neighbor))) continue
                    val cp = checkpointByPoint[neighbor]
                    if (cp != null && cp != nextExpected) continue

                    expansionNodes += 1
                    val candidate = prefix + neighbor
                    trace.add(candidate)
                    val viability = search(
                        size = size,
                        checkpoints = checkpoints,
                        walls = walls,
                        prefix = candidate,
                        nodeLimit = 1,
                        maxSolutions = 1,
                        isCancelled = isCancelled
                    )
                    viability.solutions.firstOrNull()?.let { solution ->
                        trace.add(solution)
                        return FrontierExpansion(
                            frontier = listOf(candidate),
                            solvedImmediately = solution,
                            expansionNodes = expansionNodes + viability.nodes,
                            immediateTrace = trace
                        )
                    }
                    if (viability.hitLimit) {
                        nextFrontier.add(candidate)
                    }
                }
            }
            if (nextFrontier.isEmpty()) break
            if (frontier.size >= 2 && nextFrontier.size < frontier.size && nextFrontier.size < minWorkersForShrinkStop) {
                break
            }
            frontier = nextFrontier
        }

        return FrontierExpansion(
            frontier = frontier,
            solvedImmediately = null,
            expansionNodes = expansionNodes,
            immediateTrace = trace
        )
    }

    fun solveSequential(
        size: Int,
        checkpoints: Map<Int, GridPoint>,
        walls: Set<ZipWall> = emptySet(),
        nodeLimit: Int = 2_000_000,
        isCancelled: () -> Boolean = { false }
    ): Pair<List<GridPoint>, ZipSolveMetrics> {
        validate(size, checkpoints)
        val start = System.nanoTime()

        val expansion = expandInitialBranches(
            size = size,
            checkpoints = checkpoints,
            walls = walls,
            targetBranches = maxOf(ZipWorkerPool.workerCount * 2, 8),
            minWorkersForShrinkStop = 1,
            isCancelled = isCancelled
        )

        expansion.solvedImmediately?.let { sol ->
            val elapsedMs = (System.nanoTime() - start) / 1_000_000.0
            val frames = normalizeWorkerFrames(expansion.immediateTrace, maxFrames = 84)
            return sol to ZipSolveMetrics(
                mode = ZipSolveMode.SEQUENTIAL,
                workerCount = 1,
                elapsedMilliseconds = elapsedMs,
                nodesExplored = expansion.expansionNodes,
                workerTraces = listOf(
                    ZipWorkerTrace(
                        workerIndex = 0,
                        frames = frames,
                        isWinner = true,
                        nodesExplored = expansion.expansionNodes
                    )
                )
            )
        }

        val trace = ArrayList<List<GridPoint>>(200)
        var totalNodes = expansion.expansionNodes
        var hitLimit = false
        var solution: List<GridPoint>? = null
        val branches = expansion.frontier

        if (branches.isNotEmpty()) {
            val perBranchLimit = maxOf(100_000, nodeLimit / maxOf(1, branches.size))
            for (branch in branches) {
                if (isCancelled()) {
                    hitLimit = true
                    break
                }
                for (len in 1..branch.size) {
                    trace.add(branch.subList(0, len))
                }
                val result = search(
                    size = size,
                    checkpoints = checkpoints,
                    walls = walls,
                    prefix = branch,
                    nodeLimit = perBranchLimit,
                    maxSolutions = 1,
                    traceFrames = trace,
                    maxTraceFrames = 220,
                    isCancelled = isCancelled
                )
                totalNodes += result.nodes
                if (result.hitLimit) hitLimit = true
                val sol = result.solutions.firstOrNull()
                if (sol != null) {
                    solution = sol
                    if (trace.lastOrNull() != sol) trace.add(sol)
                    break
                }
            }
        }

        if (solution == null && !isCancelled()) {
            val fallback = search(
                size = size,
                checkpoints = checkpoints,
                walls = walls,
                nodeLimit = nodeLimit,
                maxSolutions = 1,
                traceFrames = trace,
                maxTraceFrames = 220,
                isCancelled = isCancelled
            )
            totalNodes += fallback.nodes
            if (fallback.hitLimit) hitLimit = true
            solution = fallback.solutions.firstOrNull()
            if (solution != null && trace.lastOrNull() != solution) {
                trace.add(solution)
            }
        }

        val elapsedMs = (System.nanoTime() - start) / 1_000_000.0
        val found = solution ?: throw if (hitLimit) {
            ZipSolverException.SearchLimitReached()
        } else {
            ZipSolverException.NoSolution()
        }

        return found to ZipSolveMetrics(
            mode = ZipSolveMode.SEQUENTIAL,
            workerCount = 1,
            elapsedMilliseconds = elapsedMs,
            nodesExplored = totalNodes,
            workerTraces = listOf(
                ZipWorkerTrace(
                    workerIndex = 0,
                    frames = normalizeWorkerFrames(trace, maxFrames = 84),
                    isWinner = true,
                    nodesExplored = totalNodes
                )
            )
        )
    }

    suspend fun solveParallel(
        size: Int,
        checkpoints: Map<Int, GridPoint>,
        walls: Set<ZipWall> = emptySet(),
        workerCount: Int = ZipWorkerPool.workerCount,
        nodeLimit: Int = 2_000_000
    ): Pair<List<GridPoint>, ZipSolveMetrics> {
        validate(size, checkpoints)
        val ctx = currentCoroutineContext()
        val start = System.nanoTime()
        val workers = maxOf(1, workerCount)
        val targetBranches = maxOf(workers * 2, 8)

        val expansion = expandInitialBranches(
            size = size,
            checkpoints = checkpoints,
            walls = walls,
            targetBranches = targetBranches,
            minWorkersForShrinkStop = workers,
            isCancelled = { !ctx.isActive }
        )

        expansion.solvedImmediately?.let { sol ->
            val elapsed = (System.nanoTime() - start) / 1_000_000.0
            val trace = ZipWorkerTrace(
                workerIndex = 0,
                frames = normalizeWorkerFrames(expansion.immediateTrace, maxFrames = 44),
                isWinner = true,
                nodesExplored = expansion.expansionNodes
            )
            return sol to ZipSolveMetrics(
                mode = ZipSolveMode.SEQUENTIAL,
                workerCount = 1,
                elapsedMilliseconds = elapsed,
                nodesExplored = expansion.expansionNodes,
                workerTraces = listOf(trace)
            )
        }

        val frontier = expansion.frontier
        if (frontier.isEmpty()) throw ZipSolverException.NoSolution()

        if (frontier.size < 2 || workers < 2) {
            val (solution, metrics) = solveSequential(
                size = size,
                checkpoints = checkpoints,
                walls = walls,
                nodeLimit = nodeLimit,
                isCancelled = { !ctx.isActive }
            )
            val elapsed = (System.nanoTime() - start) / 1_000_000.0
            return solution to metrics.copy(
                elapsedMilliseconds = elapsed,
                nodesExplored = expansion.expansionNodes + metrics.nodesExplored
            )
        }

        val activeWorkers = minOf(workers, frontier.size)
        val perBranchLimit = maxOf(100_000, nodeLimit / maxOf(1, frontier.size))
        val buckets = List(activeWorkers) { ArrayList<List<GridPoint>>() }
        frontier.forEachIndexed { idx, branch ->
            buckets[idx % activeWorkers].add(branch)
        }

        return runParallelRaceWithTraces(
            size = size,
            checkpoints = checkpoints,
            walls = walls,
            buckets = buckets,
            perBranchLimit = perBranchLimit,
            expansionNodes = expansion.expansionNodes,
            startNano = start
        )
    }

    private suspend fun runParallelRaceWithTraces(
        size: Int,
        checkpoints: Map<Int, GridPoint>,
        walls: Set<ZipWall>,
        buckets: List<List<List<GridPoint>>>,
        perBranchLimit: Int,
        expansionNodes: Int,
        startNano: Long
    ): Pair<List<GridPoint>, ZipSolveMetrics> = coroutineScope {
        val activeWorkers = buckets.size
        val exploredNodes = AtomicInteger(0)
        val exhaustedBudget = AtomicBoolean(false)
        val winnerFound = AtomicBoolean(false)
        val winnerIndex = AtomicInteger(-1)
        val winningSolution = arrayOfNulls<List<GridPoint>>(1)
        val finishNanos = longArrayOf(0L)

        val workerTracesArray = arrayOfNulls<ZipWorkerTrace>(activeWorkers)

        val jobs = buckets.mapIndexed { wIdx, assignedBranches ->
            launch(Dispatchers.Default) {
                val trace = ArrayList<List<GridPoint>>(160)
                assignedBranches.firstOrNull()?.let { firstPrefix ->
                    for (len in 1..firstPrefix.size) {
                        trace.add(firstPrefix.subList(0, len))
                    }
                }
                var workerNodes = 0
                var didWin = false

                for (branch in assignedBranches) {
                    if (!isActive || winnerFound.get()) break
                    val result = search(
                        size = size,
                        checkpoints = checkpoints,
                        walls = walls,
                        prefix = branch,
                        nodeLimit = perBranchLimit,
                        maxSolutions = 1,
                        traceFrames = trace,
                        maxTraceFrames = 140,
                        isCancelled = { !isActive || winnerFound.get() }
                    )
                    workerNodes += result.nodes
                    exploredNodes.addAndGet(result.nodes)
                    if (result.hitLimit && !winnerFound.get()) {
                        exhaustedBudget.set(true)
                    }
                    val sol = result.solutions.firstOrNull()
                    if (sol != null && winnerFound.compareAndSet(false, true)) {
                        winningSolution[0] = sol
                        finishNanos[0] = System.nanoTime()
                        winnerIndex.set(wIdx)
                        didWin = true
                        if (trace.lastOrNull() != sol) {
                            trace.add(sol)
                        }
                        break
                    }
                }

                // Ensure non-winning workers also display a brief authentic maze walk if winner finished in < 20 steps
                if (!didWin && trace.size < 22 && isActive) {
                    val sampleBranch = assignedBranches.firstOrNull()
                    if (sampleBranch != null) {
                        search(
                            size = size,
                            checkpoints = checkpoints,
                            walls = walls,
                            prefix = sampleBranch,
                            nodeLimit = 36,
                            maxSolutions = 1,
                            traceFrames = trace,
                            maxTraceFrames = 48,
                            isCancelled = { !isActive }
                        )
                    }
                }

                workerTracesArray[wIdx] = ZipWorkerTrace(
                    workerIndex = wIdx,
                    frames = normalizeWorkerFrames(trace, maxFrames = 44),
                    isWinner = didWin,
                    nodesExplored = workerNodes
                )
            }
        }

        jobs.forEach { it.join() }

        val endNano = if (finishNanos[0] > 0L) finishNanos[0] else System.nanoTime()
        val elapsed = (endNano - startNano) / 1_000_000.0
        val found = winningSolution[0]
            ?: throw if (exhaustedBudget.get()) {
                ZipSolverException.SearchLimitReached()
            } else {
                ZipSolverException.NoSolution()
            }

        val traces = (0 until activeWorkers).mapNotNull { workerTracesArray[it] }
        found to ZipSolveMetrics(
            mode = ZipSolveMode.PARALLEL,
            workerCount = activeWorkers,
            elapsedMilliseconds = elapsed,
            nodesExplored = expansionNodes + exploredNodes.get(),
            workerTraces = traces
        )
    }

    private fun normalizeWorkerFrames(
        raw: List<List<GridPoint>>,
        maxFrames: Int = 48
    ): List<List<GridPoint>> {
        if (raw.size <= 1) return raw
        val deduped = ArrayList<List<GridPoint>>(raw.size)
        for (frame in raw) {
            if (deduped.isEmpty() || deduped.last() != frame) {
                deduped.add(frame)
            }
        }
        val cap = maxOf(2, maxFrames)
        if (deduped.size <= cap) return deduped
        val sampled = ArrayList<List<GridPoint>>(cap)
        val lastIdx = deduped.lastIndex
        for (i in 0 until (cap - 1)) {
            val srcIdx = ((i.toDouble() / (cap - 1).toDouble()) * lastIdx).toInt().coerceIn(0, lastIdx)
            sampled.add(deduped[srcIdx])
        }
        sampled.add(deduped.last())
        return sampled
    }
}

enum class ZipHintKind {
    NEXT,
    REWIND,
    START
}

data class ZipHint(
    val kind: ZipHintKind,
    val cells: List<GridPoint>,
    val message: String,
    val rewindLength: Int?,
    val target: GridPoint?
)

object ZipHintEngine {
    const val LOOKAHEAD = 3

    fun makeHint(
        puzzle: ZipPuzzle,
        path: List<GridPoint>,
        isCancelled: () -> Boolean = { false }
    ): ZipHint {
        val head = path.lastOrNull()
        if (head == null) {
            val start = puzzle.checkpoints[1] ?: puzzle.solution.first()
            return ZipHint(
                kind = ZipHintKind.START,
                cells = listOf(start),
                message = "Start on checkpoint 1.",
                rewindLength = null,
                target = start
            )
        }

        if (path.size <= puzzle.solution.size &&
            puzzle.solution.subList(0, path.size) == path
        ) {
            return nextHint(
                head = head,
                upcoming = puzzle.solution.drop(path.size),
                puzzle = puzzle
            )
        }

        val attempt = ZipSolver.search(
            size = puzzle.size,
            checkpoints = puzzle.checkpoints,
            walls = puzzle.walls,
            prefix = path,
            nodeLimit = 45_000,
            maxSolutions = 1,
            isCancelled = isCancelled
        )

        attempt.solutions.firstOrNull()?.let { solution ->
            return nextHint(
                head = head,
                upcoming = solution.drop(path.size),
                puzzle = puzzle
            )
        }

        var keep: Int
        if (attempt.hitLimit) {
            keep = commonPrefixLength(path, puzzle.solution)
        } else {
            var low = 0
            var high = path.size
            var undecided = false

            while (high - low > 1) {
                if (isCancelled()) {
                    undecided = true
                    break
                }
                val middle = (low + high) / 2
                val check = ZipSolver.search(
                    size = puzzle.size,
                    checkpoints = puzzle.checkpoints,
                    walls = puzzle.walls,
                    prefix = path.subList(0, middle),
                    nodeLimit = 25_000,
                    maxSolutions = 1,
                    isCancelled = isCancelled
                )
                if (check.solutions.isNotEmpty()) {
                    low = middle
                } else if (check.hitLimit) {
                    undecided = true
                    break
                } else {
                    high = middle
                }
            }

            keep = if (undecided) commonPrefixLength(path, puzzle.solution) else low
        }

        keep = keep.coerceIn(0, path.size - 1)
        if (keep == 0) {
            return ZipHint(
                kind = ZipHintKind.REWIND,
                cells = emptyList(),
                message = "This route can't be finished. Start over from checkpoint 1.",
                rewindLength = 0,
                target = path.firstOrNull()
            )
        }

        val target = path[keep - 1]
        return ZipHint(
            kind = ZipHintKind.REWIND,
            cells = emptyList(),
            message = "This route can't be finished. Rewind to the highlighted cell.",
            rewindLength = keep,
            target = target
        )
    }

    private fun nextHint(
        head: GridPoint,
        upcoming: List<GridPoint>,
        puzzle: ZipPuzzle
    ): ZipHint {
        val steps = upcoming.take(LOOKAHEAD)
        val cp = steps.firstNotNullOfOrNull { puzzle.numberAt(it) }
        val message = if (cp != null) {
            "Next up: checkpoint $cp."
        } else {
            "Follow the glowing dots."
        }
        return ZipHint(
            kind = ZipHintKind.NEXT,
            cells = listOf(head) + steps,
            message = message,
            rewindLength = null,
            target = null
        )
    }

    private fun commonPrefixLength(first: List<GridPoint>, second: List<GridPoint>): Int {
        var length = 0
        while (length < first.size && length < second.size && first[length] == second[length]) {
            length++
        }
        return length
    }
}
