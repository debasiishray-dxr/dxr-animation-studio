package studio.dxr.animation.core

import studio.dxr.animation.animation.SceneData

/**
 * Lightweight, bounded command-history stack for editor undo/redo.
 * Stores immutable scene metadata snapshots (layers, keyframes, playback range) —
 * NEVER duplicates bitmap memory.
 */
data class SceneHistoryEntry(
    val label: String,
    val before: SceneData,
    val after: SceneData,
)

class CommandHistory(private val maxEntries: Int = 80) {
    private val undoStack = ArrayDeque<SceneHistoryEntry>()
    private val redoStack = ArrayDeque<SceneHistoryEntry>()

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()
    val undoLabel: String? get() = undoStack.lastOrNull()?.label
    val redoLabel: String? get() = redoStack.lastOrNull()?.label
    val undoCount: Int get() = undoStack.size
    val redoCount: Int get() = redoStack.size

    fun record(label: String, before: SceneData, after: SceneData) {
        if (before == after) return
        if (undoStack.size >= maxEntries) {
            undoStack.removeFirst()
        }
        undoStack.addLast(SceneHistoryEntry(label, before, after))
        redoStack.clear()
    }

    fun undo(): SceneData? {
        if (undoStack.isEmpty()) return null
        val entry = undoStack.removeLast()
        redoStack.addLast(entry)
        return entry.before
    }

    fun redo(): SceneData? {
        if (redoStack.isEmpty()) return null
        val entry = redoStack.removeLast()
        undoStack.addLast(entry)
        return entry.after
    }

    fun clear() {
        undoStack.clear()
        redoStack.clear()
    }
}
