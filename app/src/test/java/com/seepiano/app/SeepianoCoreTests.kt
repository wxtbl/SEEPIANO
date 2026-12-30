package com.seepiano.app

import com.seepiano.app.core.demo.DemoSong
import com.seepiano.app.core.document.AddNoteCommand
import com.seepiano.app.core.document.AssignHandFingerCommand
import com.seepiano.app.core.document.AssignTrackCommand
import com.seepiano.app.core.document.DeleteNoteCommand
import com.seepiano.app.core.document.Hand
import com.seepiano.app.core.document.MoveNoteCommand
import com.seepiano.app.core.document.Note
import com.seepiano.app.core.document.ResizeNoteCommand
import com.seepiano.app.core.document.SongBuilder
import com.seepiano.app.core.document.SongDocument
import com.seepiano.app.core.hand.HandAssigner
import com.seepiano.app.core.hand.HandsSidecar
import com.seepiano.app.core.midi.MidiEvent
import com.seepiano.app.core.midi.MidiEventKind
import com.seepiano.app.core.midi.MidiFile
import com.seepiano.app.core.midi.MidiFormatException
import com.seepiano.app.core.midi.MidiTrack
import com.seepiano.app.core.midi.MidiExport
import com.seepiano.app.core.midi.SmfParser
import com.seepiano.app.core.midi.SmfWriter
import com.seepiano.app.core.time.TempoEvent
import com.seepiano.app.core.time.TempoMap
import com.seepiano.app.core.time.TimeSigEvent
import com.seepiano.app.render.AppearanceConfig
import com.seepiano.app.render.HandPoseCalculator
import com.seepiano.app.render.NoteColorRule
import com.seepiano.app.render.NoteWindow
import com.seepiano.app.render.VerticalLayout
import com.seepiano.app.render.WaterfallConfig
import java.io.File
import kotlin.math.abs

/**
 * SEEPIANO 原生 Kotlin 核心单元测试（覆盖 SMF 解析/写入/导出、TempoMap、延音踏板、
 * Command 撤销重做、手/指自动分配、HandsSidecar、瀑布流投影、外观规则与虚拟手姿态）。
 */
object SeepianoCoreTests {
    private fun assertEq(expected: Any?, actual: Any?, msg: String = "") {
        if (expected != actual) {
            throw AssertionError("$msg: expected <$expected>, actual <$actual>")
        }
    }

    private fun assertTrue(cond: Boolean, msg: String = "") {
        if (!cond) throw AssertionError("Assertion failed: $msg")
    }

    private fun assertNear(expected: Double, actual: Double, eps: Double = 1e-6, msg: String = "") {
        if (abs(expected - actual) > eps) {
            throw AssertionError("$msg: expected <$expected> ± $eps, actual <$actual>")
        }
    }

    fun testSmfRoundTripAndExport() {
        val demo = DemoSong.build()
        assertEq(27, demo.notes.size, "DemoSong note count")
        val bytes = MidiExport.exportEditedMidiBytes(demo)
        val parsed = SmfParser.parse(bytes)
        assertEq(1, parsed.format, "Exported SMF format")
        assertEq(2, parsed.trackCount, "Exported SMF track count")
        assertEq(480, parsed.ppq, "Exported PPQ")
        val rebuilt = SongBuilder.build(parsed)
        assertEq(demo.notes.size, rebuilt.notes.size, "Round-trip note count")
        val origPairs = demo.notes.map { it.tickOn to it.key }.sortedWith(compareBy({ it.first }, { it.second }))
        val rebuiltPairs = rebuilt.notes.map { it.tickOn to it.key }.sortedWith(compareBy({ it.first }, { it.second }))
        assertEq(origPairs, rebuiltPairs, "Round-trip (tickOn, key) pairs")
    }

    fun testSmfInvalidHeaderThrows() {
        var threw = false
        try {
            SmfParser.parse(byteArrayOf(0, 1, 2, 3, 4, 5, 6, 7))
        } catch (e: MidiFormatException) {
            threw = true
            assertEq(0, e.offset, "Invalid header offset")
        }
        assertTrue(threw, "Expected MidiFormatException for invalid header")
    }

    fun testTempoMapPiecewiseIntegration() {
        // 0..480 @ 120 BPM (0.5s/beat -> 0.5s), 480..960 @ 60 BPM (1.0s/beat -> +1.0s = 1.5s)
        val tm = TempoMap(
            ppq = 480,
            tempoList = listOf(TempoEvent(0, 0.5), TempoEvent(480, 1.0)),
            timeSigList = listOf(TimeSigEvent(0, 4, 4)),
        )
        assertNear(0.5, tm.tickToSeconds(480), msg = "tick 480")
        assertNear(1.5, tm.tickToSeconds(960), msg = "tick 960")
        assertEq(480, tm.secondsToTick(0.5), "sec 0.5 -> tick")
        assertEq(960, tm.secondsToTick(1.5), "sec 1.5 -> tick")
        assertNear(120.0, tm.bpmAtTick(0), msg = "BPM at 0")
        assertNear(60.0, tm.bpmAtTick(480), msg = "BPM at 480")
        assertEq(0, tm.barAtTick(0), "bar 0")
        assertEq(1, tm.barAtTick(1920), "bar 1")
        assertEq(1920, tm.barStartTick(1), "barStartTick(1)")
    }

    fun testSustainPedalExtendsSoundingEndTick() {
        val file = MidiFile(
            format = 1,
            ppq = 480,
            tracks = listOf(
                MidiTrack(
                    mutableListOf(
                        MidiEvent(0, MidiEventKind.NOTE_ON, channel = 0, note = 60, velocity = 100),
                        MidiEvent(100, MidiEventKind.CONTROL_CHANGE, channel = 0, controlNumber = 64, controlValue = 127),
                        MidiEvent(240, MidiEventKind.NOTE_OFF, channel = 0, note = 60, velocity = 0),
                        MidiEvent(960, MidiEventKind.CONTROL_CHANGE, channel = 0, controlNumber = 64, controlValue = 0),
                    )
                )
            ),
        )
        val song = SongBuilder.build(file)
        assertEq(1, song.notes.size, "Single note")
        assertEq(960, song.soundingEndTick(song.notes[0]), "Pedal extends soundingEndTick to 960")
    }

    fun testEditCommandsUndoRedo() {
        val song = DemoSong.build()
        val doc = SongDocument(song)
        val n0 = song.notes[0]
        val origKey = n0.key
        val origOn = n0.tickOn
        val origOff = n0.tickOff

        doc.apply(MoveNoteCommand(n0, 120, 2))
        assertEq(origKey + 2, n0.key, "Moved key")
        assertEq(origOn + 120, n0.tickOn, "Moved tickOn")
        assertTrue(doc.dirty, "Dirty after apply")

        doc.apply(ResizeNoteCommand(n0, n0.tickOff + 240))
        assertEq(origOff + 120 + 240, n0.tickOff, "Resized tickOff")

        doc.apply(AssignTrackCommand(n0, 1))
        assertEq(1, n0.track, "Switched track")

        doc.apply(AssignHandFingerCommand(n0, Hand.LEFT, 4))
        assertEq(Hand.LEFT, n0.hand, "Assigned hand")
        assertEq(4, n0.finger, "Assigned finger")

        val extra = Note(id = song.nextNoteId(), track = 0, channel = 0, key = 72, tickOn = 0, tickOff = 240, velocity = 90)
        doc.apply(AddNoteCommand(song, extra))
        assertEq(28, song.notes.size, "Added note")

        doc.apply(DeleteNoteCommand(song, extra))
        assertEq(27, song.notes.size, "Deleted note")

        assertTrue(doc.undo(), "Undo delete")
        assertEq(28, song.notes.size, "Restored after undo delete")
        assertTrue(doc.undo(), "Undo add")
        assertEq(27, song.notes.size, "Removed after undo add")
        assertTrue(doc.redo(), "Redo add")
        assertEq(28, song.notes.size, "Re-added after redo")
    }

    fun testHandAssignerAndSidecar() {
        val song = DemoSong.build()
        val result = HandAssigner.assign(song)
        assertEq(song.notes.size, result.assignment.size, "All notes assigned")
        assertTrue(song.notes.all { it.hand != null && it.finger in 1..5 }, "Valid hand & finger 1..5")

        val tmpDir = File(System.getProperty("java.io.tmpdir"), "seepiano_test_sidecar")
        tmpDir.deleteRecursively()
        HandsSidecar.save(song, tmpDir)
        val loaded = HandsSidecar.load(song, tmpDir)
        assertTrue(loaded != null, "Sidecar loaded")
        assertEq(song.notes.size, loaded!!.size, "Sidecar note count")
        tmpDir.deleteRecursively()
    }

    fun testWaterfallLayoutAppearanceAndHandPose() {
        val song = DemoSong.build()
        HandAssigner.assign(song)
        val cfg = WaterfallConfig(pixelsPerSecond = 150f)
        assertEq(88, cfg.keyCount, "88 keys")
        assertEq(52, cfg.whiteKeyCount, "52 white keys")
        assertTrue(WaterfallConfig.isBlackPitch(61), "C#4 is black")
        assertTrue(!WaterfallConfig.isBlackPitch(60), "C4 is white")

        val rect = VerticalLayout.noteRect(
            note = song.notes.first(),
            onSeconds = 0.0,
            offSeconds = 0.5,
            nowSeconds = 0.0,
            width = 1040f,
            height = 1000f,
            config = cfg,
        )
        assertTrue(rect != null && rect.width > 0f && rect.height > 0f, "Note rect visible")

        val visible = NoteWindow.visibleNotes(song, 0, 1920)
        assertTrue(visible.isNotEmpty(), "Visible notes non-empty")

        val app = AppearanceConfig(
            rules = listOf(NoteColorRule(hand = "left", color = 0xFF1A73E8)),
        )
        val leftNote = song.notes.first { it.hand == Hand.LEFT }
        assertEq(0xFF1A73E8, app.colorFor(leftNote), "Appearance rule matched left hand")

        val pose = HandPoseCalculator.handPoseAt(song, 0, Hand.RIGHT)
        assertTrue(pose != null, "HandPose computed for right hand")
    }

    @JvmStatic
    fun main(args: Array<String>) {
        val tests = listOf(
            "testSmfRoundTripAndExport" to ::testSmfRoundTripAndExport,
            "testSmfInvalidHeaderThrows" to ::testSmfInvalidHeaderThrows,
            "testTempoMapPiecewiseIntegration" to ::testTempoMapPiecewiseIntegration,
            "testSustainPedalExtendsSoundingEndTick" to ::testSustainPedalExtendsSoundingEndTick,
            "testEditCommandsUndoRedo" to ::testEditCommandsUndoRedo,
            "testHandAssignerAndSidecar" to ::testHandAssignerAndSidecar,
            "testWaterfallLayoutAppearanceAndHandPose" to ::testWaterfallLayoutAppearanceAndHandPose,
        )
        for ((name, fn) in tests) {
            fn()
            println("PASS: $name")
        }
        println("ALL ${tests.size} TESTS PASSED")
    }
}
