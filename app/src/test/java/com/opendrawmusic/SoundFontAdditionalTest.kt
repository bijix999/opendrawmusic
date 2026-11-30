package com.opendrawmusic

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SoundFontAdditionalTest {

    private val coreSf2 = File("src/main/assets/core.sf2")
    private val colorMapFile = File("src/main/assets/instrument_color_map.json")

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

    @Test
    fun `T4 Sf2Parser reads INFO metadata INAM IPRD ICMT ISFT alongside 287 phdr presets`() {
        val result = Sf2Parser.parseSoundFont(coreSf2)
        assertEquals("GeneralUser GS 2.0.3 BETA", result.metadata.inam)
        assertEquals("Polyphone", result.metadata.isft)
        assertTrue("ICMT should be populated", result.metadata.icmt.contains("GeneralUser GS"))
        assertEquals(287, result.presets.size)
    }

    @Test
    fun `T4 classifyAdditionalPreset maps non-GM names by keyword and falls back to GM bank-program`() {
        val emptyMeta = Sf2Metadata()
        assertEquals("Synth pad", classifyAdditionalPreset("Warm Analog Pad", 0, 0, emptyMeta))
        assertEquals("Bass", classifyAdditionalPreset("Slap Bass 99", 0, 0, emptyMeta))
        assertEquals("Reed", classifyAdditionalPreset("Alto Sax Solo", 0, 0, emptyMeta))
        assertEquals("Piano", classifyAdditionalPreset("Electric Grand", 0, 12, emptyMeta))
        assertEquals("Drum kits", classifyAdditionalPreset("808 Kit", 128, 0, emptyMeta))
        // Fallback when metadata is empty and preset name is generic: bank 0 / prog 56 -> Brass
        assertEquals("Brass", classifyAdditionalPreset("Preset 01", 0, 56, emptyMeta))
    }

    @Test
    fun `T4 customOptions classifies additional soundfont presets into the 17 presetCategories`() {
        val entry = SoundFontEntry(id = "user-abc", displayName = "Custom Synth", fileName = "custom.sf2")
        val presets = listOf(
            SoundFontPreset(0, 0, "Concert Grand"),
            SoundFontPreset(0, 10, "Warm Pad"),
            SoundFontPreset(128, 0, "Trap Kit")
        )
        val options = InstrumentCatalog.customOptions(entry, presets, Sf2Metadata(inam = "Custom Synth"))
        assertEquals(listOf("Piano", "Synth pad", "Drum kits"), options.map { it.group })
        assertTrue(options.all { it.group in presetCategories && it.soundFontId == "user-abc" })
    }

    @Test
    fun `T5 additionalBrushColorHex is deterministic and distinct from all GS colors`() {
        val gsHexes = loadAllGsHexColors()
        assertTrue("Expected at least 274 GS colors", gsHexes.size >= 274)

        val c1 = InstrumentPalette.additionalBrushColorHex(
            soundFontKey = "CustomSynth",
            bank = 0,
            program = 12,
            presetName = "Dream Marimba",
            category = "Chromatic percussion",
            forbiddenHexes = gsHexes
        )
        val c2 = InstrumentPalette.additionalBrushColorHex(
            soundFontKey = "CustomSynth",
            bank = 0,
            program = 12,
            presetName = "Dream Marimba",
            category = "Chromatic percussion",
            forbiddenHexes = gsHexes
        )
        assertEquals("Color must be deterministic", c1, c2)
        assertFalse("Color $c1 must not match any GS hex", c1.uppercase() in gsHexes)

        // Check across all 17 categories and multiple programs
        presetCategories.forEachIndexed { idx, cat ->
            val hex = InstrumentPalette.additionalBrushColorHex(
                soundFontKey = "UserPack-$idx",
                bank = if (cat == "Drum kits") 128 else 0,
                program = idx * 5,
                presetName = "Custom $cat",
                category = cat,
                forbiddenHexes = gsHexes
            )
            assertTrue("Hex format valid: $hex", hex.matches(Regex("^#[0-9A-F]{6}$")))
            assertFalse("Generated hex $hex for $cat must not collide with GS", hex in gsHexes)
        }
    }

    private fun loadAllGsHexColors(): Set<String> {
        val set = mutableSetOf<String>()
        InstrumentPalette.CATEGORY_MAIN_COLORS.values.forEach { set.add(it.uppercase()) }
        val root = JSONObject(colorMapFile.readText())
        val groups = root.getJSONArray("groups")
        for (gi in 0 until groups.length()) {
            val arr = groups.getJSONObject(gi).getJSONArray("instruments")
            for (ii in 0 until arr.length()) {
                val c = arr.getJSONObject(ii).optString("color", "").trim().uppercase()
                if (c.isNotEmpty()) set.add(c)
            }
        }
        return set
    }
}
