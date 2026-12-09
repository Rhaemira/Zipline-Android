# Zipline (Android)

Zipline is a single-stroke Hamiltonian path puzzle game built natively for Android with **Kotlin**, **Jetpack Compose**, and **Material 3**.

Draw one continuous path through every cell on the board, visiting numbered checkpoints in ascending order without crossing walls.

## Features

- **Puzzle Generator & Exact Solver:** Supports `4×4` through `8×8` grids across Easy, Medium, and Hard difficulties with optional internal walls. Uses a deterministic SplitMix64 generator, Hamiltonian backbite construction, uniqueness refinement, and a bitmask-pruned exact DFS solver (`Sequential` and multi-worker `Parallel` modes) with adjustable solution playback speed.
- **Smart Hint Engine:** Multi-step lookahead along valid continuations plus binary-search dead-end rewind recovery.
- **Daily Challenge & Streaks:** Synchronized Pacific (`America/Los_Angeles`) daily puzzles with FNV-1a seeded determinism, completion archive, on-time streak tracking, 6 unlockable achievements, and shareable results.
- **Board Editor & Photo Scanner:** Create puzzles manually in Numbers/Walls modes or scan screenshots and photos (such as LinkedIn Daily Zip) using the Android Photo Picker or camera, interactive 4-corner perspective alignment, automatic grid detection, and ML Kit on-device digit + wall recognition.
- **Customization, Reminders & Widget:** System/Light/Dark appearance modes, 7 accent themes, haptic feedback, scheduled daily reminder notifications, and a **Daily Zip** Android Home Screen widget.
