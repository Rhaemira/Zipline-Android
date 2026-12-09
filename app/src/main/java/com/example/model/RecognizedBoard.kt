package com.example.model

import java.util.UUID

data class RecognizedBoard(
    val id: String = UUID.randomUUID().toString(),
    val size: Int,
    val checkpoints: Map<Int, GridPoint>,
    val walls: Set<ZipWall> = emptySet(),
    val notes: List<String> = emptyList()
)
