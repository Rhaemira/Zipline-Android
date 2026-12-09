package com.example.daily

import com.example.model.GridPoint
import com.example.model.ZipDifficulty
import com.example.model.ZipPuzzle
import com.example.model.ZipWall
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

data class ZipDailyChallenge(
    val dateKey: String,
    val date: LocalDate,
    val puzzle: ZipPuzzle
) {
    val number: Int
        get() = ZipDailyCalendar.puzzleNumber(date)
}

data class ZipDailyPuzzleSnapshot(
    val size: Int,
    val checkpoints: Map<Int, GridPoint>,
    val solution: List<GridPoint>,
    val walls: List<ZipWall>,
    val seed: ULong,
    val difficulty: ZipDifficulty?
) {
    fun toPuzzle(): ZipPuzzle = ZipPuzzle(
        size = size,
        checkpoints = checkpoints,
        solution = solution,
        walls = walls.toSet(),
        seed = seed,
        difficulty = difficulty
    )

    fun toJson(): JSONObject {
        val cpObj = JSONObject()
        for ((num, pt) in checkpoints) {
            cpObj.put(num.toString(), JSONArray().put(pt.row).put(pt.column))
        }
        val solArr = JSONArray()
        for (pt in solution) {
            solArr.put(JSONArray().put(pt.row).put(pt.column))
        }
        val wallArr = JSONArray()
        for (w in walls) {
            wallArr.put(
                JSONArray()
                    .put(w.first.row)
                    .put(w.first.column)
                    .put(w.second.row)
                    .put(w.second.column)
            )
        }
        return JSONObject().apply {
            put("size", size)
            put("checkpoints", cpObj)
            put("solution", solArr)
            put("walls", wallArr)
            put("seed", seed.toString())
            if (difficulty != null) put("difficulty", difficulty.rawValue)
        }
    }

    companion object {
        fun fromPuzzle(puzzle: ZipPuzzle): ZipDailyPuzzleSnapshot {
            val sortedWalls = puzzle.walls.sortedWith(
                compareBy<ZipWall>(
                    { it.first.row },
                    { it.first.column },
                    { it.second.row },
                    { it.second.column }
                )
            )
            return ZipDailyPuzzleSnapshot(
                size = puzzle.size,
                checkpoints = puzzle.checkpoints,
                solution = puzzle.solution,
                walls = sortedWalls,
                seed = puzzle.seed,
                difficulty = puzzle.difficulty
            )
        }

        fun fromJson(obj: JSONObject): ZipDailyPuzzleSnapshot? = try {
            val size = obj.getInt("size")
            val cpObj = obj.getJSONObject("checkpoints")
            val checkpoints = LinkedHashMap<Int, GridPoint>()
            for (k in cpObj.keys()) {
                val arr = cpObj.getJSONArray(k)
                checkpoints[k.toInt()] = GridPoint(arr.getInt(0), arr.getInt(1))
            }
            val solArr = obj.getJSONArray("solution")
            val solution = ArrayList<GridPoint>(solArr.length())
            for (i in 0 until solArr.length()) {
                val arr = solArr.getJSONArray(i)
                solution.add(GridPoint(arr.getInt(0), arr.getInt(1)))
            }
            val wallArr = obj.getJSONArray("walls")
            val walls = ArrayList<ZipWall>(wallArr.length())
            for (i in 0 until wallArr.length()) {
                val arr = wallArr.getJSONArray(i)
                walls.add(
                    ZipWall(
                        GridPoint(arr.getInt(0), arr.getInt(1)),
                        GridPoint(arr.getInt(2), arr.getInt(3))
                    )
                )
            }
            val seed = obj.getString("seed").toULong()
            val diff = ZipDifficulty.fromRawValue(obj.optString("difficulty", ""))
            ZipDailyPuzzleSnapshot(size, checkpoints, solution, walls, seed, diff)
        } catch (_: Exception) {
            null
        }
    }
}

object ZipDailyPuzzleFactory {
    const val GENERATOR_VERSION = 1

    fun makeChallenge(date: LocalDate): ZipDailyChallenge {
        val key = ZipDailyCalendar.dateKey(date)
        val seed = stableSeed("v$GENERATOR_VERSION|$key")
        val size = ZipDailyCalendar.boardSize(date)
        val difficulty = ZipDifficulty.fromRawValue(ZipDailyCalendar.difficulty(date))
            ?: ZipDifficulty.MEDIUM
        val puzzle = ZipPuzzle.generate(
            size = size,
            difficulty = difficulty,
            seed = seed,
            wallsEnabled = true,
            deterministicBudget = true
        )
        return ZipDailyChallenge(dateKey = key, date = date, puzzle = puzzle)
    }

    private fun stableSeed(value: String): ULong {
        var hash = 14_695_981_039_346_656_037UL
        for (byte in value.encodeToByteArray()) {
            hash = hash xor (byte.toUByte().toULong())
            hash *= 1_099_511_628_211UL
        }
        return if (hash == 0UL) 1UL else hash
    }
}
