package com.opendrawmusic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SoundFontCatalogTest {

    private class FakeStorage : SoundFontStoragePort {
        val entries = mutableListOf<SoundFontEntry>()
        val hidden = mutableSetOf<String>()
        val deletedFiles = mutableListOf<String>()
        var nextUserIndex = 1

        override fun coreSoundFontFile(): File = File("core.sf2")

        override fun loadEntries(): MutableList<SoundFontEntry> = entries.toMutableList()

        override fun saveEntries(entries: List<SoundFontEntry>) {
            this.entries.clear()
            this.entries.addAll(entries)
        }

        override fun fileFor(entry: SoundFontEntry): File = File(entry.fileName)

        override fun hiddenSampleNames(): Set<String> = hidden.toSet()

        override fun hideSampleName(name: String) {
            if (name != "GeneralUser GS") hidden.add(name)
        }

        override fun addUserSoundFont(sourceName: String, bytes: ByteArray): SoundFontEntry {
            val entry = SoundFontEntry(
                id = "user-${nextUserIndex++}",
                displayName = sourceName.removeSuffix(".sf2"),
                fileName = sourceName
            )
            entries.add(entry)
            return entry
        }

        override fun removeEntry(entryId: String): SoundFontEntry? {
            val target = entries.firstOrNull { it.id == entryId } ?: return null
            entries.removeAll { it.id == entryId }
            deletedFiles.add(target.fileName)
            return target
        }
    }

    @Test
    fun initializeMigratesLegacyBundledEntriesAndPopulatesCoreOptions() {
        val storage = FakeStorage().apply {
            entries.add(SoundFontEntry("legacy-1", "Merlin", "merlin_orchestra.sf2", "merlin_orchestra.sf2"))
            entries.add(SoundFontEntry("user-keep", "Custom", "custom.sf2"))
        }
        val catalog = SoundFontCatalog(
            storage = storage,
            synth = SoundFontSynthPort { 1 },
            parseSf2 = {
                Sf2ParseResult(
                    metadata = Sf2Metadata(inam = "GeneralUser GS"),
                    presets = listOf(SoundFontPreset(0, 0, "Grand Piano"), SoundFontPreset(0, 90, "Warm Pad"))
                )
            }
        )

        val snap = catalog.initialize()
        assertEquals(listOf("user-keep"), storage.entries.map { it.id })
        assertTrue(snap.coreOptions.size > InstrumentCatalog.coreOptions().size)
        assertTrue(snap.configItems.any { it.isCore && it.displayName == "GeneralUser GS" })
    }

    @Test
    fun addUserSoundFontLoadsPresetsAndHandlesSynthFailure() {
        val storage = FakeStorage()
        var nextSfid = 42
        val catalog = SoundFontCatalog(
            storage = storage,
            synth = SoundFontSynthPort { nextSfid },
            parseSf2 = {
                Sf2ParseResult(
                    metadata = Sf2Metadata(inam = "8-Bit Synth"),
                    presets = listOf(SoundFontPreset(0, 80, "Square Lead"))
                )
            }
        )
        catalog.initialize()

        val loaded = catalog.addUserSoundFont("chiptune.sf2", byteArrayOf(1, 2, 3))
        assertTrue(loaded is AddSoundFontResult.Loaded)
        val snap = (loaded as AddSoundFontResult.Loaded).snapshot
        assertEquals(1, snap.additionalOptions.size)
        assertEquals("sf:user-1:0:80", snap.additionalOptions.first().id)
        assertTrue(snap.configItems.any { it.id == "user-1" })
        assertNotNull(catalog.loadedFont("user-1"))

        nextSfid = -1
        val failed = catalog.addUserSoundFont("broken.sf2", byteArrayOf(1))
        assertTrue(failed is AddSoundFontResult.Failed)
    }

    @Test
    fun deleteConfigItemRemovesEntryWithFallbackAndHidesSamples() {
        val storage = FakeStorage()
        val catalog = SoundFontCatalog(
            storage = storage,
            synth = SoundFontSynthPort { 7 },
            parseSf2 = {
                Sf2ParseResult(
                    metadata = Sf2Metadata(inam = "MyFont"),
                    presets = listOf(SoundFontPreset(0, 12, "Marimba"))
                )
            }
        )
        catalog.initialize()
        val added = catalog.addUserSoundFont("myfont.sf2", byteArrayOf(1)) as AddSoundFontResult.Loaded
        val item = added.snapshot.configItems.first { it.id == "user-1" }

        val deleted = catalog.deleteConfigItem(item, currentSelectedInstrument = "sf:user-1:0:12")
        assertEquals("SF_SOFT_KEY", deleted.fallbackInstrument)
        assertTrue(deleted.snapshot.additionalOptions.isEmpty())
        assertNull(catalog.loadedFont("user-1"))

        val sampleItem = deleted.snapshot.configItems.first { it.displayName == "FluidR3 GM" }
        val hiddenResult = catalog.deleteConfigItem(sampleItem, currentSelectedInstrument = "SF_SOFT_KEY")
        assertNull(hiddenResult.fallbackInstrument)
        assertTrue(hiddenResult.snapshot.configItems.none { it.displayName == "FluidR3 GM" })
    }

    @Test
    fun resolveBankProgramAndResolveOptionShareUnifiedCustomIdParsing() {
        val catalog = SoundFontCatalog(
            storage = FakeStorage(),
            synth = SoundFontSynthPort { -1 }
        )
        assertEquals(0 to 4, catalog.resolveBankProgram("SF_SOFT_KEY"))
        assertEquals(128 to 25, catalog.resolveBankProgram("sf:user-9:128:25"))
        val fallbackOption = catalog.resolveOption("sf:user-9:128:25")
        assertNotNull(fallbackOption)
        assertEquals("user-9", fallbackOption!!.soundFontId)
        assertEquals(128, fallbackOption.bank)
        assertEquals(25, fallbackOption.program)
    }
}
