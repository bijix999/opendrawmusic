package com.opendrawmusic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ProjectStorageTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeDocumentPort : DocumentPort {
        val textFiles = mutableMapOf<String, String>()
        val binaryFiles = mutableMapOf<String, ByteArray>()
        val written = mutableMapOf<String, ByteArray>()

        override fun readText(uriString: String): String? = textFiles[uriString]
        override fun readBytes(uriString: String): ByteArray? = binaryFiles[uriString]
        override fun writeBytes(uriString: String, bytes: ByteArray): Boolean {
            if (uriString == "content://unwritable") return false
            written[uriString] = bytes
            return true
        }
    }

    @Test
    fun saveAndLoadProjectsSkipsMalformedJsonFiles() {
        val dir = tempFolder.newFolder("projects")
        val storage = ProjectStorage(dir, FakeDocumentPort())
        val p1 = MusicProject(id = "proj-1", title = "Song One")
        val p2 = MusicProject(id = "proj-2", title = "Song Two")

        assertTrue(storage.saveProject(p1).isSuccess)
        assertTrue(storage.saveProject(p2).isSuccess)
        File(dir, "broken.json").writeText("{not valid json")

        val loaded = storage.savedProjects()
        assertEquals(2, loaded.size)
        assertEquals(setOf("proj-1", "proj-2"), loaded.map { it.id }.toSet())
    }

    @Test
    fun prepareMidiExportWriteAndImportJsonRoundTrip() {
        val dir = tempFolder.newFolder("projects")
        val docs = FakeDocumentPort()
        val storage = ProjectStorage(dir, docs)
        val project = MusicProject(
            id = "src-1",
            title = "My Song!",
            frames = listOf(
                ProjectFrame(
                    strokes = listOf(ProjectStroke("SF_SOFT_KEY", "BRUSH", emptyList(), listOf(644)))
                )
            )
        )

        val prepared = storage.prepareMidiExport(project) { 0 to 4 }.getOrThrow()
        assertEquals("MySong.mid", prepared.suggestedFileName)
        assertTrue(prepared.bytes.isNotEmpty())

        val writeOk = storage.writeExport("content://out/song.mid", prepared.bytes)
        assertTrue(writeOk.isSuccess)
        assertEquals(prepared.bytes.size, docs.written["content://out/song.mid"]?.size)
        assertTrue(storage.writeExport("content://unwritable", prepared.bytes).isFailure)

        docs.textFiles["content://in/project.json"] = project.toJson()
        val imported = storage.importProjectJson("content://in/project.json", nowMs = 999L).getOrThrow()
        assertEquals("import-999", imported.id)
        assertEquals("My Song!", imported.title)

        docs.textFiles["content://in/bad.json"] = "{bad"
        assertTrue(storage.importProjectJson("content://in/bad.json").isFailure)

        docs.binaryFiles["content://in/song.mid"] = prepared.bytes
        val midiResult = storage.importMidiProject("content://in/song.mid", "Song", InstrumentCatalog.coreOptions()).getOrThrow()
        assertEquals("Song", midiResult.project.title)
        assertTrue(midiResult.importedNotes > 0)

        val layerResult = storage.importMidiAsLayers("content://in/song.mid", project, InstrumentCatalog.coreOptions()).getOrThrow()
        assertTrue(layerResult.layersByFrame.isNotEmpty())
    }
}
