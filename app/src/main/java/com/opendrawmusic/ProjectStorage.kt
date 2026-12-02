package com.opendrawmusic

import android.content.ContentResolver
import android.net.Uri
import org.json.JSONException
import java.io.File
import java.io.IOException

interface DocumentPort {
    fun readText(uriString: String): String?
    fun readBytes(uriString: String): ByteArray?
    fun writeBytes(uriString: String, bytes: ByteArray): Boolean
}

class AndroidDocumentPort(private val contentResolver: ContentResolver) : DocumentPort {
    override fun readText(uriString: String): String? =
        contentResolver.openInputStream(Uri.parse(uriString))?.bufferedReader()?.use { it.readText() }

    override fun readBytes(uriString: String): ByteArray? =
        contentResolver.openInputStream(Uri.parse(uriString))?.use { it.readBytes() }

    override fun writeBytes(uriString: String, bytes: ByteArray): Boolean {
        val output = contentResolver.openOutputStream(Uri.parse(uriString)) ?: return false
        output.use { it.write(bytes) }
        return true
    }
}

data class PreparedExport(
    val bytes: ByteArray,
    val suggestedFileName: String,
    val statusMessage: String
)

/**
 * Owns private JSON project library persistence and SAF document import/export
 * (JSON, MIDI, WAV) behind a [DocumentPort] seam.
 */
class ProjectStorage(
    private val projectsDir: File,
    private val documents: DocumentPort
) {
    fun saveProject(project: MusicProject, nowMs: Long = System.currentTimeMillis()): Result<String> {
        if (!projectsDir.exists() && !projectsDir.mkdirs()) {
            return Result.failure(IOException("Could not create project storage"))
        }
        val safeId = project.id
            .filter { it.isLetterOrDigit() || it == '-' || it == '_' }
            .take(64)
            .ifBlank { "project-$nowMs" }
        return try {
            File(projectsDir, "$safeId.json").writeText(project.toJson())
            Result.success("Saved privately in app storage")
        } catch (error: IOException) {
            Result.failure(error)
        }
    }

    fun savedProjects(): List<MusicProject> {
        val files = projectsDir.listFiles { file ->
            file.isFile && file.extension.equals("json", ignoreCase = true)
        } ?: return emptyList()
        return files.sortedByDescending { it.lastModified() }.mapNotNull { file ->
            try {
                MusicProject.fromJson(file.readText())
            } catch (_: Exception) {
                null
            }
        }
    }

    fun prepareMidiExport(
        project: MusicProject,
        resolveBankProgram: (String) -> Pair<Int, Int>?
    ): Result<PreparedExport> = try {
        val bytes = MidiExporter.export(project, resolveBankProgram)
        Result.success(
            PreparedExport(
                bytes = bytes,
                suggestedFileName = "${project.title.sanitizedFileName()}.mid",
                statusMessage = "Choose a location for the MIDI file (${project.frames.size} frames, ${project.steps * project.frames.size} steps)"
            )
        )
    } catch (error: IllegalArgumentException) {
        Result.failure(error)
    }

    fun writeExport(uriString: String, bytes: ByteArray): Result<String> = try {
        if (!documents.writeBytes(uriString, bytes)) {
            Result.failure(IOException("destination could not be opened"))
        } else {
            Result.success("Export complete (${bytes.size} bytes)")
        }
    } catch (error: IOException) {
        Result.failure(error)
    }

    fun importProjectJson(uriString: String, nowMs: Long = System.currentTimeMillis()): Result<MusicProject> = try {
        val json = documents.readText(uriString)
            ?: return Result.failure(IOException("file could not be opened"))
        val imported = MusicProject.fromJson(json).copy(id = "import-$nowMs")
        Result.success(imported)
    } catch (error: IOException) {
        Result.failure(error)
    } catch (error: JSONException) {
        Result.failure(IllegalArgumentException("invalid project JSON (${error.message ?: "parse error"})", error))
    }

    fun importMidiProject(
        uriString: String,
        displayTitle: String,
        instrumentOptions: List<InstrumentOption>
    ): Result<MidiImportResult> = try {
        val bytes = documents.readBytes(uriString)
            ?: return Result.failure(IOException("file could not be opened"))
        Result.success(MidiImporter.import(bytes, title = displayTitle, instrumentOptions = instrumentOptions))
    } catch (error: IOException) {
        Result.failure(error)
    } catch (error: IllegalArgumentException) {
        Result.failure(error)
    }

    fun importMidiAsLayers(
        uriString: String,
        project: MusicProject,
        instrumentOptions: List<InstrumentOption>
    ): Result<MidiLayerImportResult> = try {
        val bytes = documents.readBytes(uriString)
            ?: return Result.failure(IOException("file could not be opened"))
        Result.success(MidiImporter.importAsLayers(bytes, project = project, instrumentOptions = instrumentOptions))
    } catch (error: IOException) {
        Result.failure(error)
    } catch (error: IllegalArgumentException) {
        Result.failure(error)
    }
}

fun String.sanitizedFileName(): String =
    filter { it.isLetterOrDigit() || it == '-' || it == '_' }.take(40).ifBlank { "project" }
