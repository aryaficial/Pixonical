package com.mediastudio.core

/**
 * The steps taken inside one tool of an editor, from opening it to pressing Apply. The editor's own
 * [Undo] history sees none of them until the tool is applied, and then sees one: [result]. Cancelling
 * simply drops the session. Inside the tool, undo and redo walk back and forth through these steps.
 *
 * [trail] starts with the state the tool found; [at] says which entry is showing.
 */
data class ToolSession<T>(val trail: List<T>, val at: Int = 0) {
    /** What the tool has done so far, or null when it has changed nothing (or everything was undone). */
    val working: T? get() = if (at > 0) trail[at] else null

    /** The state to show: the tool's latest, or the one it started from. */
    val present: T get() = trail[at]

    val canUndo get() = at > 0
    val canRedo get() = at < trail.size - 1

    /** Adds a step after the one showing; steps that had been undone are forgotten. */
    fun record(next: T): ToolSession<T> =
        if (next == present) this else ToolSession(trail.take(at + 1) + next, at + 1)

    fun undo(): ToolSession<T> = if (canUndo) copy(at = at - 1) else this

    fun redo(): ToolSession<T> = if (canRedo) copy(at = at + 1) else this

    companion object {
        fun <T> begin(start: T) = ToolSession(listOf(start))
    }
}
