package com.mediastudio.core

/** Immutable undo/redo history of editor states. */
data class Undo<T>(val present: T, val past: List<T> = emptyList(), val future: List<T> = emptyList()) {
    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()

    fun push(next: T): Undo<T> =
        if (next == present) this else Undo(next, (past + present).takeLast(LIMIT), emptyList())

    fun undo(): Undo<T> =
        if (!canUndo) this else Undo(past.last(), past.dropLast(1), listOf(present) + future)

    fun redo(): Undo<T> =
        if (!canRedo) this else Undo(future.first(), past + present, future.drop(1))

    private companion object {
        const val LIMIT = 60
    }
}
