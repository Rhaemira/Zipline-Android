package com.example.model

import kotlin.math.abs
import kotlin.random.Random

data class GridPoint(
    val row: Int,
    val column: Int
) {
    val neighbors: List<GridPoint>
        get() = listOf(
            GridPoint(row - 1, column),
            GridPoint(row + 1, column),
            GridPoint(row, column - 1),
            GridPoint(row, column + 1)
        )

    fun isAdjacent(to: GridPoint): Boolean =
        abs(row - to.row) + abs(column - to.column) == 1

    fun isWithin(boardSize: Int): Boolean =
        row in 0 until boardSize && column in 0 until boardSize
}

@ConsistentCopyVisibility
data class ZipWall private constructor(
    val first: GridPoint,
    val second: GridPoint
) {
    fun isWithin(boardSize: Int): Boolean =
        first.isWithin(boardSize) && second.isWithin(boardSize)

    companion object {
        operator fun invoke(a: GridPoint, b: GridPoint): ZipWall {
            return if (a.row < b.row || (a.row == b.row && a.column <= b.column)) {
                ZipWall(a, b)
            } else {
                ZipWall(b, a)
            }
        }
    }
}

enum class ZipDifficulty(val rawValue: String) {
    EASY("Easy"),
    MEDIUM("Medium"),
    HARD("Hard");

    fun checkpointCount(forSize: Int): Int = when (this) {
        EASY -> maxOf(2, forSize + 3)
        MEDIUM -> maxOf(2, forSize + 1)
        HARD -> maxOf(4, forSize - 1)
    }

    fun wallCount(forSize: Int): Int = when (this) {
        EASY -> maxOf(2, forSize / 2)
        MEDIUM -> forSize
        HARD -> forSize + forSize / 2
    }

    companion object {
        fun fromRawValue(value: String?): ZipDifficulty? =
            entries.firstOrNull { it.rawValue == value }
    }
}

data class ZipPuzzle(
    val size: Int,
    val checkpoints: Map<Int, GridPoint>,
    val solution: List<GridPoint>,
    val walls: Set<ZipWall> = emptySet(),
    val seed: ULong,
    val difficulty: ZipDifficulty? = null
) {
    private val checkpointNumbers: Map<GridPoint, Int> =
        checkpoints.entries.associate { (k, v) -> v to k }

    val cellCount: Int
        get() = size * size

    fun numberAt(point: GridPoint): Int? = checkpointNumbers[point]

    fun contains(point: GridPoint): Boolean = point.isWithin(size)

    fun hasWall(between: GridPoint, and: GridPoint): Boolean =
        walls.contains(ZipWall(between, and))

    companion object {
        fun randomSeed(): ULong {
            val raw = Random.nextLong().toULong()
            return if (raw == 0UL) 1UL else raw
        }

        fun generate(
            size: Int = 6,
            difficulty: ZipDifficulty = ZipDifficulty.MEDIUM,
            seed: ULong = randomSeed(),
            wallsEnabled: Boolean = true,
            deterministicBudget: Boolean = false
        ): ZipPuzzle {
            val boardSize = size.coerceIn(4, 8)
            val cellCount = boardSize * boardSize
            val generator = SeededGenerator(seed)

            val route = makeRandomHamiltonianPath(boardSize, generator)
            val checkpointCount = difficulty.checkpointCount(boardSize).coerceIn(2, cellCount)
            val checkpointIndices = chooseCheckpointIndices(checkpointCount, cellCount, generator)

            fun checkpointsFor(indices: Set<Int>): Map<Int, GridPoint> {
                val result = LinkedHashMap<Int, GridPoint>()
                indices.sorted().forEachIndexed { offset, routeIndex ->
                    result[offset + 1] = route[routeIndex]
                }
                return result
            }

            val routeEdges = route.zipWithNext { a, b -> ZipWall(a, b) }.toSet()
            val candidates = ArrayList<ZipWall>()

            for (row in 0 until boardSize) {
                for (column in 0 until boardSize) {
                    val point = GridPoint(row, column)
                    if (column + 1 < boardSize) {
                        val wall = ZipWall(point, GridPoint(row, column + 1))
                        if (!routeEdges.contains(wall)) {
                            candidates.add(wall)
                        }
                    }
                    if (row + 1 < boardSize) {
                        val wall = ZipWall(point, GridPoint(row + 1, column))
                        if (!routeEdges.contains(wall)) {
                            candidates.add(wall)
                        }
                    }
                }
            }

            for (index in candidates.indices.reversed()) {
                val other = generator.integer(0, index)
                if (other != index) {
                    val tmp = candidates[index]
                    candidates[index] = candidates[other]
                    candidates[other] = tmp
                }
            }

            val walls = if (wallsEnabled) {
                candidates.take(minOf(difficulty.wallCount(boardSize), candidates.size)).toMutableSet()
            } else {
                mutableSetOf()
            }

            val timeBudgetNs = if (wallsEnabled) 1_200_000_000L else 700_000_000L
            val deadlineNs = if (deterministicBudget) null else System.nanoTime() + timeBudgetNs
            var remainingNodes = if (wallsEnabled) 400_000 else 150_000
            val maximumExtraCheckpoints = cellCount / 4
            var extraCheckpoints = 0

            for (attemptIndex in 0 until 120) {
                if (remainingNodes <= 0) break
                if (deadlineNs != null && System.nanoTime() >= deadlineNs) break

                val attempt = ZipSolver.search(
                    size = boardSize,
                    checkpoints = checkpointsFor(checkpointIndices),
                    walls = walls,
                    nodeLimit = minOf(60_000, remainingNodes),
                    maxSolutions = 2
                )

                remainingNodes -= maxOf(attempt.nodes, 1)
                if (attempt.hitLimit) break

                val alternative = attempt.solutions.firstOrNull { it != route } ?: break

                if (wallsEnabled) {
                    val usable = alternative.zipWithNext { a, b -> ZipWall(a, b) }
                        .filter { !routeEdges.contains(it) && !walls.contains(it) }
                    if (usable.isEmpty()) break
                    val wall = usable[generator.integer(0, usable.size - 1)]
                    walls.add(wall)
                } else {
                    if (extraCheckpoints >= maximumExtraCheckpoints) break
                    val differing = alternative.indices.firstOrNull {
                        alternative[it] != route[it] && !checkpointIndices.contains(it)
                    } ?: break
                    checkpointIndices.add(differing)
                    extraCheckpoints += 1
                }
            }

            return ZipPuzzle(
                size = boardSize,
                checkpoints = checkpointsFor(checkpointIndices),
                solution = route,
                walls = walls.toSet(),
                seed = seed,
                difficulty = difficulty
            )
        }

        private fun chooseCheckpointIndices(
            count: Int,
            routeLength: Int,
            generator: SeededGenerator
        ): MutableSet<Int> {
            val indices = mutableSetOf(0, routeLength - 1)
            val slices = count - 2
            if (slices <= 0) return indices

            for (slice in 0 until slices) {
                val lower = 1 + (routeLength - 2) * slice / slices
                val upper = maxOf(lower, 1 + (routeLength - 2) * (slice + 1) / slices - 1)
                indices.add(generator.integer(lower, upper))
            }
            return indices
        }

        private fun makeRandomHamiltonianPath(
            size: Int,
            generator: SeededGenerator
        ): List<GridPoint> {
            val cellCount = size * size
            val path = IntArray(cellCount)
            var idx = 0
            for (row in 0 until size) {
                if (row % 2 == 0) {
                    for (col in 0 until size) {
                        path[idx++] = row * size + col
                    }
                } else {
                    for (col in (size - 1) downTo 0) {
                        path[idx++] = row * size + col
                    }
                }
            }

            val position = IntArray(cellCount)
            for (index in 0 until cellCount) {
                position[path[index]] = index
            }

            val neighborBuffer = IntArray(4)
            fun neighborsOf(cell: Int): Int {
                val row = cell / size
                val col = cell % size
                var count = 0
                if (row > 0) neighborBuffer[count++] = cell - size
                if (row + 1 < size) neighborBuffer[count++] = cell + size
                if (col > 0) neighborBuffer[count++] = cell - 1
                if (col + 1 < size) neighborBuffer[count++] = cell + 1
                return count
            }

            for (step in 0 until cellCount * 60) {
                if (generator.boolean()) {
                    val count = neighborsOf(path[0])
                    val target = neighborBuffer[generator.integer(0, count - 1)]
                    val index = position[target]
                    if (index <= 1) continue

                    var l = 0
                    var r = index - 1
                    while (l < r) {
                        val tmp = path[l]
                        path[l] = path[r]
                        path[r] = tmp
                        l++
                        r--
                    }
                    for (offset in 0 until index) {
                        position[path[offset]] = offset
                    }
                } else {
                    val count = neighborsOf(path[cellCount - 1])
                    val target = neighborBuffer[generator.integer(0, count - 1)]
                    val index = position[target]
                    if (index >= cellCount - 2) continue

                    var l = index + 1
                    var r = cellCount - 1
                    while (l < r) {
                        val tmp = path[l]
                        path[l] = path[r]
                        path[r] = tmp
                        l++
                        r--
                    }
                    for (offset in (index + 1) until cellCount) {
                        position[path[offset]] = offset
                    }
                }
            }

            return path.map { GridPoint(it / size, it % size) }
        }
    }
}

class SeededGenerator(seed: ULong) {
    private var state: ULong = if (seed == 0UL) 0x9E3779B97F4A7C15UL else seed

    fun next(): ULong {
        state += 0x9E3779B97F4A7C15UL
        var value = state
        value = (value xor (value shr 30)) * 0xBF58476D1CE4E5B9UL
        value = (value xor (value shr 27)) * 0x94D049BB133111EBUL
        return value xor (value shr 31)
    }

    fun integer(min: Int, max: Int): Int {
        val width = (max - min + 1).toULong()
        return min + (next() % width).toInt()
    }

    fun boolean(): Boolean = (next() and 1UL) == 0UL
}

enum class MoveResult {
    ACCEPTED,
    BACKTRACKED,
    REJECTED,
    COMPLETED
}

class ZipGame(val puzzle: ZipPuzzle) {
    private val _path = ArrayList<GridPoint>(puzzle.cellCount)
    private val visitedCells = HashSet<GridPoint>()

    val path: List<GridPoint>
        get() = _path.toList()

    var isComplete: Boolean = false
        private set

    val progress: Double
        get() = _path.size.toDouble() / puzzle.cellCount.toDouble()

    val nextCheckpoint: Int
        get() {
            var maxCp = 0
            for (pt in _path) {
                val n = puzzle.numberAt(pt)
                if (n != null && n > maxCp) maxCp = n
            }
            return maxCp + 1
        }

    fun isVisited(point: GridPoint): Boolean = visitedCells.contains(point)

    fun move(to: GridPoint): MoveResult {
        if (isComplete || !puzzle.contains(to)) return MoveResult.REJECTED

        val last = _path.lastOrNull()
        if (_path.size > 1 && _path[_path.size - 2] == to) {
            val removed = _path.removeAt(_path.size - 1)
            visitedCells.remove(removed)
            return MoveResult.BACKTRACKED
        }

        if (_path.size > 2 &&
            _path[_path.size - 3] == to &&
            last != null &&
            abs(last.row - to.row) == 1 &&
            abs(last.column - to.column) == 1
        ) {
            repeat(2) {
                val removed = _path.removeAt(_path.size - 1)
                visitedCells.remove(removed)
            }
            return MoveResult.BACKTRACKED
        }

        if (last == null) {
            if (puzzle.numberAt(to) != 1) return MoveResult.REJECTED
            _path.add(to)
            visitedCells.add(to)
            return MoveResult.ACCEPTED
        }

        if (!last.isAdjacent(to) ||
            visitedCells.contains(to) ||
            puzzle.hasWall(last, to)
        ) {
            return MoveResult.REJECTED
        }

        val number = puzzle.numberAt(to)
        if (number != null && number != nextCheckpoint) {
            return MoveResult.REJECTED
        }

        val finalCheckpoint = puzzle.checkpoints.size
        val completesBoard = _path.size + 1 == puzzle.cellCount
        if (number == finalCheckpoint && !completesBoard) {
            return MoveResult.REJECTED
        }
        if (completesBoard && number != finalCheckpoint) {
            return MoveResult.REJECTED
        }

        _path.add(to)
        visitedCells.add(to)

        if (completesBoard) {
            isComplete = true
            return MoveResult.COMPLETED
        }

        return MoveResult.ACCEPTED
    }

    fun undo() {
        if (_path.isEmpty() || isComplete) return
        val removed = _path.removeAt(_path.size - 1)
        visitedCells.remove(removed)
    }

    fun truncate(toLength: Int) {
        if (isComplete || toLength < 0 || toLength >= _path.size) return
        while (_path.size > toLength) {
            val removed = _path.removeAt(_path.size - 1)
            visitedCells.remove(removed)
        }
    }

    fun rewind(to: GridPoint): Boolean {
        if (isComplete) return false
        val index = _path.indexOf(to)
        if (index < 0 || index >= _path.size - 1) return false
        truncate(index + 1)
        return true
    }

    fun reset() {
        _path.clear()
        visitedCells.clear()
        isComplete = false
    }
}
