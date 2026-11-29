package com.opendrawmusic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

class MidiImporterTest {

    @Test
    fun `imports first melodic track, clamps tempo, skips drums and out-of-range notes, splits frames`() {
        val track0 = buildTrack {
            // Tempo 300 BPM (200_000 us/quarter) -> clamped to 200 BPM
            writeVarLen(0)
            write(0xFF)
            write(0x51)
            write(0x03)
            write(0x03)
            write(0x0D)
            write(0x40)
            // Drum note on channel 10 (0x99) in track 0 — must be ignored when picking melodic track
            writeVarLen(0)
            write(0x99)
            write(36)
            write(100)
            writeEndOfTrack()
        }
        val track1 = buildTrack {
            // Program change 24 (Acoustic Guitar / Nylon) on ch 0
            writeVarLen(0)
            write(0xC0)
            write(24)
            // Note at tick 0: C4 (MIDI 60)
            writeVarLen(0)
            write(0x90)
            write(60)
            write(100)
            // Running status Note-On at tick 96 (step 4): G4 (MIDI 67)
            writeVarLen(96)
            write(67)
            write(90)
            // Out-of-range note (MIDI 12) at tick 96 — skipped and counted
            writeVarLen(0)
            write(12)
            write(80)
            // Note at tick 24 * 32 = 768 (step 32 -> frame 1, localStep 0): E4 (MIDI 64)
            writeVarLen(672)
            write(64)
            write(100)
            writeEndOfTrack()
        }
        val smf = buildSmf(format = 1, tpq = 96, tracks = listOf(track0, track1))

        val result = MidiImporter.import(smf, title = "Test Song")
        assertEquals(200, result.project.bpm)
        assertEquals(48, result.project.rootMidi)
        assertEquals("CHROMATIC", result.project.scale)
        assertEquals(DEFAULT_STEPS, result.project.steps)
        assertEquals(PITCH_LINES, result.project.rows)
        assertEquals(2, result.project.frames.size)
        assertEquals(3, result.importedNotes)
        assertEquals(1, result.skippedNotes)
        assertEquals(2, result.project.frames[0].strokes.first().cells.size)
        assertEquals(1, result.project.frames[1].strokes.first().cells.size)
    }

    @Test
    fun `imports extended high and low notes onto 48-row grid`() {
        val track = buildTrack {
            // Note at step 0: A#6 (MIDI 94, line 1 in top extension of 48-row chromatic grid)
            writeVarLen(0)
            write(0x90)
            write(94)
            write(100)
            // Note at step 1: F#2 (MIDI 42, line 48 in bottom extension of 48-row chromatic grid)
            writeVarLen(24)
            write(42)
            write(100)
            writeEndOfTrack()
        }
        val smf = buildSmf(format = 0, tpq = 96, tracks = listOf(track))
        val result = MidiImporter.import(smf, title = "Extended Range")
        assertEquals(2, result.importedNotes)
        assertEquals(0, result.skippedNotes)
        assertEquals(listOf(0 * DEFAULT_STEPS + 0, 47 * DEFAULT_STEPS + 1), result.project.frames[0].strokes.first().cells)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `rejects invalid or non-MThd bytes cleanly`() {
        MidiImporter.import("not-a-midi-file".toByteArray())
    }

    @Test(expected = IllegalArgumentException::class)
    fun `rejects SMPTE negative division`() {
        val emptyTrack = buildTrack { writeEndOfTrack() }
        val smf = buildSmf(format = 0, tpq = 0xE728, tracks = listOf(emptyTrack))
        MidiImporter.import(smf)
    }

    private fun buildSmf(format: Int, tpq: Int, tracks: List<ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        val data = DataOutputStream(out)
        data.writeBytes("MThd")
        data.writeInt(6)
        data.writeShort(format)
        data.writeShort(tracks.size)
        data.writeShort(tpq)
        tracks.forEach { track ->
            data.writeBytes("MTrk")
            data.writeInt(track.size)
            data.write(track)
        }
        data.flush()
        return out.toByteArray()
    }

    private fun buildTrack(block: ByteArrayOutputStream.() -> Unit): ByteArray {
        val out = ByteArrayOutputStream()
        out.block()
        return out.toByteArray()
    }

    private fun ByteArrayOutputStream.writeVarLen(value: Int) {
        var buffer = value and 0x7F
        var v = value ushr 7
        while (v > 0) {
            buffer = (buffer shl 8) or ((v and 0x7F) or 0x80)
            v = v ushr 7
        }
        while (true) {
            write(buffer and 0xFF)
            if ((buffer and 0x80) != 0) buffer = buffer ushr 8 else break
        }
    }

    private fun ByteArrayOutputStream.writeEndOfTrack() {
        writeVarLen(0)
        write(0xFF)
        write(0x2F)
        write(0x00)
    }
}
