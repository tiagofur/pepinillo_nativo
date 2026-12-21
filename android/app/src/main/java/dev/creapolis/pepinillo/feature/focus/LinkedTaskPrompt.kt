package dev.creapolis.pepinillo.feature.focus

/** The question asked when a work interval with a linked task ends (#1137). */
data class LinkedTaskPrompt(
    val taskId: String,
    val title: String,
    /** Answered yes: the card confirms and may offer Undo. */
    val isCompleted: Boolean = false,
    /** The task was still linked when completed, so Undo links it again. */
    val wasLinked: Boolean = false,
    val canUndo: Boolean = false,
)
