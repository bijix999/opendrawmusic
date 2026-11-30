package com.opendrawmusic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SoundFontAdditionalTest {

    private val coreSf2 = File("src/main/assets/core.sf2")

    @Test
    fun `T1 and T2 coreAllOptions contains exactly 287 unique GS presets mapped 1-to-1 into 17 categories`() {
        val presets = Sf2Parser.parsePresets(coreSf2)
        val options = InstrumentCatalog.coreAllOptions(presets)

        assertEquals("GS preset count must be 287", 287, options.size)
        assertTrue("All options belong to CORE_SOUNDFONT_ID", options.all { it.soundFontId == CORE_SOUNDFONT_ID })
        assertTrue("All options belong to the 17 presetCategories without Core: prefix", options.all {
            it.group in presetCategories && !it.group.startsWith("Core:")
        })

        // Verify strict 1-to-1 audio mapping: no duplicate (soundFontId, bank, program)
        val keys = options.map { Triple(it.soundFontId, it.bank, it.program) }
        assertEquals("No duplicate (soundFontId, bank, program) pairs", 287, keys.toSet().size)
    }
}
