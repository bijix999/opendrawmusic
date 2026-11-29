package com.opendrawmusic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GridDensityAndPitchTest {

    @Test
    fun defaultProjectUses32ColumnsAnd48Rows() {
        val project = MusicProject()
        assertEquals(32, DEFAULT_STEPS)
        assertEquals(48, PITCH_LINES)
        assertEquals(32, project.steps)
        assertEquals(48, project.rows)
    }

    @Test
    fun midiForLine48CentersLegacy36AndExtendsTopAndBottom() {
        // Middle zone: lines 7..42 must match legacy 36-line lines 1..36 identically across all scales & keys.
        musicalScales.forEach { scale ->
            musicalKeys.forEach { (_, root) ->
                (1..36).forEach { legacyLine ->
                    assertEquals(
                        "scale=${scale.id} root=$root legacyLine=$legacyLine",
                        midiForLine(legacyLine, root, scale.id, LEGACY_PITCH_LINES),
                        midiForLine(legacyLine + 6, root, scale.id, 48)
                    )
                }
            }
        }

        // Top 6 lines (C Pentatonic, root 48): C7(96), D7(98), E7(100), G7(103), A7(105), C8(108)
        assertEquals(108, midiForLine(1, 48, "PENTATONIC", 48))
        assertEquals(105, midiForLine(2, 48, "PENTATONIC", 48))
        assertEquals(103, midiForLine(3, 48, "PENTATONIC", 48))
        assertEquals(100, midiForLine(4, 48, "PENTATONIC", 48))
        assertEquals(98, midiForLine(5, 48, "PENTATONIC", 48))
        assertEquals(96, midiForLine(6, 48, "PENTATONIC", 48))

        // Bottom 6 lines (C Pentatonic, root 48): A2(45), G2(43), E2(40), D2(38), C2(36), A1(33)
        assertEquals(45, midiForLine(43, 48, "PENTATONIC", 48))
        assertEquals(43, midiForLine(44, 48, "PENTATONIC", 48))
        assertEquals(40, midiForLine(45, 48, "PENTATONIC", 48))
        assertEquals(38, midiForLine(46, 48, "PENTATONIC", 48))
        assertEquals(36, midiForLine(47, 48, "PENTATONIC", 48))
        assertEquals(33, midiForLine(48, 48, "PENTATONIC", 48))
    }

    @Test
    fun midiForLine48IsMonotonicallyDecreasingFromTopToBottomAndInMidiRange() {
        musicalScales.forEach { scale ->
            musicalKeys.forEach { (_, root) ->
                val pitches = (1..48).map { midiForLine(it, root, scale.id, 48)!! }
                assertTrue("All pitches in 0..127", pitches.all { it in 0..127 })
                for (i in 0 until pitches.lastIndex) {
                    assertTrue(
                        "Non-increasing pitch at scale=${scale.id} root=$root line=${i + 1}: ${pitches[i]} -> ${pitches[i + 1]}",
                        pitches[i] >= pitches[i + 1]
                    )
                }
            }
        }
    }

    @Test
    fun fromJsonRoundTrips32x48AndPreserves24x36() {
        val modern = MusicProject(title = "32x48")
        val reloadedModern = MusicProject.fromJson(modern.toJson())
        assertEquals(32, reloadedModern.steps)
        assertEquals(48, reloadedModern.rows)

        val oldV2 = MusicProject(title = "old24x36", steps = 24, rows = 36)
        val reloadedOldV2 = MusicProject.fromJson(oldV2.toJson())
        assertEquals(24, reloadedOldV2.steps)
        assertEquals(36, reloadedOldV2.rows)
    }
}
