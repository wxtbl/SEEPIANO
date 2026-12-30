package com.seepiano.app.core.document

interface EditCommand {
    fun apply()
    fun undo()
    val label: String
}

class MoveNoteCommand(
    val note: Note,
    val deltaTick: Int,
    val deltaKey: Int,
) : EditCommand {
    init {
        require(note.key + deltaKey in 0..127) { "目标音高超出 MIDI 范围 (0..127)" }
        require(note.tickOn + deltaTick >= 0) { "目标时间早于乐曲起点" }
    }

    override val label: String = "移动音符"

    override fun apply() {
        note.tickOn += deltaTick
        note.tickOff += deltaTick
        note.key += deltaKey
    }

    override fun undo() {
        note.tickOn -= deltaTick
        note.tickOff -= deltaTick
        note.key -= deltaKey
    }
}

class ResizeNoteCommand(
    val note: Note,
    val newTickOff: Int,
) : EditCommand {
    val oldTickOff: Int = note.tickOff

    init {
        require(newTickOff >= note.tickOn + 1) { "时值必须至少为 1 tick" }
    }

    override val label: String = "调整时值"

    override fun apply() {
        note.tickOff = newTickOff
    }

    override fun undo() {
        note.tickOff = oldTickOff
    }
}

class AssignHandFingerCommand(
    val note: Note,
    val newHand: Hand?,
    val newFinger: Int?,
) : EditCommand {
    val oldHand: Hand? = note.hand
    val oldFinger: Int? = note.finger

    init {
        if (newFinger != null) {
            require(newFinger in 1..5) { "手指编号必须为 1..5" }
        }
    }

    override val label: String = "手/指分配"

    override fun apply() {
        note.hand = newHand
        note.finger = newFinger
    }

    override fun undo() {
        note.hand = oldHand
        note.finger = oldFinger
    }
}

class AssignTrackCommand(
    val note: Note,
    val newTrack: Int,
) : EditCommand {
    val oldTrack: Int = note.track

    init {
        require(newTrack == 0 || newTrack == 1) { "轨道只能是 0 或 1" }
    }

    override val label: String = "切换轨道"

    override fun apply() {
        note.track = newTrack
    }

    override fun undo() {
        note.track = oldTrack
    }
}

class AddNoteCommand(
    val song: Song,
    val note: Note,
) : EditCommand {
    override val label: String = "添加音符"

    override fun apply() {
        var i = 0
        while (i < song.notes.size &&
            (song.notes[i].tickOn < note.tickOn ||
                (song.notes[i].tickOn == note.tickOn && song.notes[i].id < note.id))
        ) {
            i++
        }
        song.notes.add(i, note)
    }

    override fun undo() {
        song.notes.remove(note)
    }
}

class DeleteNoteCommand(
    val song: Song,
    val note: Note,
) : EditCommand {
    private var index: Int = -1
    override val label: String = "删除音符"

    override fun apply() {
        index = song.notes.indexOf(note)
        if (index >= 0) song.notes.removeAt(index)
    }

    override fun undo() {
        if (index in 0..song.notes.size) {
            song.notes.add(index, note)
        } else {
            song.notes.add(note)
        }
    }
}

class CommandHistory {
    private val undoStack = ArrayDeque<EditCommand>()
    private val redoStack = ArrayDeque<EditCommand>()

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    fun execute(command: EditCommand) {
        command.apply()
        undoStack.addLast(command)
        redoStack.clear()
    }

    fun undo(): Boolean {
        if (undoStack.isEmpty()) return false
        val c = undoStack.removeLast()
        c.undo()
        redoStack.addLast(c)
        return true
    }

    fun redo(): Boolean {
        if (redoStack.isEmpty()) return false
        val c = redoStack.removeLast()
        c.apply()
        undoStack.addLast(c)
        return true
    }
}

class SongDocument(val song: Song) {
    val history = CommandHistory()
    private val listeners = mutableListOf<() -> Unit>()
    var dirty: Boolean = false
        private set

    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    fun apply(command: EditCommand) {
        history.execute(command)
        dirty = true
        notifyListeners()
    }

    fun undo(): Boolean {
        val ok = history.undo()
        if (ok) {
            dirty = true
            notifyListeners()
        }
        return ok
    }

    fun redo(): Boolean {
        val ok = history.redo()
        if (ok) {
            dirty = true
            notifyListeners()
        }
        return ok
    }

    fun markClean() {
        dirty = false
        notifyListeners()
    }

    private fun notifyListeners() {
        song.invalidateTimingCache()
        for (l in listeners.toList()) l()
    }
}
