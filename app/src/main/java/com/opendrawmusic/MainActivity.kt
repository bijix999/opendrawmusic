package com.opendrawmusic

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import java.io.File
import kotlin.concurrent.thread
import kotlin.math.abs

class MainActivity : ComponentActivity() {
    private val session = ProjectSession()
    private var sessionState by mutableStateOf(session.state)
    private val project: MusicProject get() = sessionState.project
    private val selectedRow: Int get() = sessionState.selectedRow
    private var status by mutableStateOf("Loading SoundFont")
    private var volume by mutableFloatStateOf(0.8f)
    private var audioState by mutableStateOf(AudioEngineState())
    private val isPlaying: Boolean get() = audioState.isPlaying
    private val playbackFrame: Int get() = audioState.playbackFrame
    private val playColumn: Int get() = audioState.playColumn
    private var loopPlayback by mutableStateOf(false)
    private var playheadStepPosition by mutableFloatStateOf(-1f)
    private var picker by mutableStateOf<String?>(null)
    /** Frame strip long-press menu: index of the thumbnail whose menu is open, -1 = none. */
    private var stripMenuFrame by mutableIntStateOf(-1)
    private var pendingLayerPasteTarget by mutableStateOf<Pair<Int, Int>?>(null)
    /** Frame strip delete confirmation dialog: index awaiting confirm, -1 = none. */
    private var confirmDeleteFrame by mutableIntStateOf(-1)
    /** Export format popup (Figma "Export" frame: "Choose a format"). */
    private var exportPopup by mutableStateOf(false)
    /** Tempo slider popup opened by long-pressing the BPM number in the tempo pill. */
    private var showTempoPopup by mutableStateOf(false)
    private var showLibrary by mutableStateOf(false)
    private var showHelp by mutableStateOf(false)
    private var showSoundFonts by mutableStateOf(false)
    private var showSettings by mutableStateOf(false)
    /**
     * Brush type, per the Figma Settings "Brush type" toggle (§3.5):
     * "FREE_DRAW" (default) = a thin smooth line follows the finger live, blocks appear
     * on finger lift; "BLOCK" = note blocks appear progressively cell by cell during the
     * drag. Both commit the same cells on lift, so the final notes are identical (T27).
     * UI setting only (not a per-project musical setting); in-memory like volume.
     */
    private var brushType by mutableStateOf(BrushType.FREE_DRAW)
    private var brushSize by mutableStateOf(BrushSize.SMALL)
    private var darkMode by mutableStateOf(false)
    private var libraryProjects by mutableStateOf(emptyList<MusicProject>())
    private var pendingExport: ByteArray? = null

    private val projectStorage: ProjectStorage by lazy(LazyThreadSafetyMode.NONE) {
        ProjectStorage(
            projectsDir = File(filesDir, "projects"),
            documents = AndroidDocumentPort(contentResolver)
        )
    }

    private val soundFontCatalog: SoundFontCatalog by lazy(LazyThreadSafetyMode.NONE) {
        SoundFontCatalog(
            storage = AndroidSoundFontStoragePort(this),
            synth = SoundFontSynthPort { path -> loadExtraSoundFont(path) }
        )
    }
    private var catalogSnapshot by mutableStateOf(SoundFontCatalogSnapshot())
    private val coreInstrumentOptions: List<InstrumentOption> get() = catalogSnapshot.coreOptions
    private val additionalInstrumentOptions: List<InstrumentOption> get() = catalogSnapshot.additionalOptions
    private val instrumentOptions: List<InstrumentOption> get() = catalogSnapshot.allOptions

    private val openProject = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importProject(uri)
    }

    private val createExport = registerForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        if (uri != null) writeExport(uri)
    }

    private val addSoundFontLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) addUserSoundFont(uri)
    }

    private val importMidiLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importMidiFromUri(uri)
    }

    private val importMidiAsLayerLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importMidiAsLayerFromUri(uri)
    }

    init {
        System.loadLibrary("opendrawmusic-native")
    }

    external fun loadCoreSoundFont(path: String): Int
    external fun loadExtraSoundFont(path: String): Int
    external fun renderTestNote(midi: Int, seconds: Float, output: ShortArray): Int
    external fun renderChord(midiNotes: IntArray, seconds: Float, sfid: Int, bank: Int, program: Int, gain: Float, output: ShortArray): Int
    external fun previewNoteOn(channel: Int, midi: Int, sfid: Int, bank: Int, program: Int, velocity: Int): Boolean
    external fun previewNoteOff(channel: Int, midi: Int): Boolean
    external fun clearPreviewChannels()
    external fun renderDrawPreviewAudio(frames: Int, output: ShortArray): Int
    external fun resetPlaybackSynth()
    external fun renderSequencerStep(
        noteOffChannels: IntArray,
        noteOffMidis: IntArray,
        noteOnChannels: IntArray,
        noteOnMidis: IntArray,
        noteOnSfids: IntArray,
        noteOnBanks: IntArray,
        noteOnPrograms: IntArray,
        frames: Int,
        gain: Float,
        output: ShortArray
    ): Int
    external fun stopSynth()

    private val audioEngine: AudioEngine by lazy(LazyThreadSafetyMode.NONE) {
        AudioEngine(
            synth = object : SynthPort {
                override fun resetPlaybackSynth() = this@MainActivity.resetPlaybackSynth()
                override fun renderSequencerStep(
                    noteOffChannels: IntArray,
                    noteOffMidis: IntArray,
                    noteOnChannels: IntArray,
                    noteOnMidis: IntArray,
                    noteOnSfids: IntArray,
                    noteOnBanks: IntArray,
                    noteOnPrograms: IntArray,
                    frames: Int,
                    gain: Float,
                    output: ShortArray
                ): Int = this@MainActivity.renderSequencerStep(
                    noteOffChannels,
                    noteOffMidis,
                    noteOnChannels,
                    noteOnMidis,
                    noteOnSfids,
                    noteOnBanks,
                    noteOnPrograms,
                    frames,
                    gain,
                    output
                )

                override fun renderChord(
                    midiNotes: IntArray,
                    seconds: Float,
                    sfid: Int,
                    bank: Int,
                    program: Int,
                    gain: Float,
                    output: ShortArray
                ): Int = this@MainActivity.renderChord(midiNotes, seconds, sfid, bank, program, gain, output)

                override fun previewNoteOn(
                    channel: Int,
                    midi: Int,
                    soundFontId: Int,
                    bank: Int,
                    program: Int,
                    velocity: Int
                ): Boolean = this@MainActivity.previewNoteOn(channel, midi, soundFontId, bank, program, velocity)

                override fun previewNoteOff(channel: Int, midi: Int): Boolean =
                    this@MainActivity.previewNoteOff(channel, midi)

                override fun clearPreviewChannels() = this@MainActivity.clearPreviewChannels()

                override fun renderDrawPreviewAudio(frames: Int, output: ShortArray): Int =
                    this@MainActivity.renderDrawPreviewAudio(frames, output)
            },
            audioOutput = AndroidAudioOutputPort(::createAudioTrack),
            resolveInstrument = { id -> soundFontCatalog.resolveAudioInstrument(id) },
            dispatchUi = { block -> runOnUiThread { block() } },
            onWavReady = { wav, suggestedName ->
                pendingExport = wav
                createExport.launch(suggestedName)
            },
            onStatusChanged = { status = it },
            onStateChanged = { next ->
                audioState = next
                if (!next.isPlaying && next.playColumn < 0) {
                    playheadStepPosition = -1f
                }
            },
            createPreviewAudioTrack = ::createAudioTrack
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Run 7 §3.7: load the original app's verified colour/icon data (read-only copy
        // in assets/) plus the labelled PROPOSALs before any UI is composed.
        InstrumentPalette.init(this)
        darkMode = getSharedPreferences("opendrawmusic_prefs", MODE_PRIVATE).getBoolean("dark_mode", false)
        val corePath = copyAsset("core.sf2", force = true)
        val coreSfid = loadCoreSoundFont(corePath)
        if (coreSfid < 0) {
            status = "Error: Core SoundFont load failed"
        } else {
            status = "Core bundle loaded, preparing instruments..."
        }
        setContent {
            val palette = appPalette(darkMode)
            CompositionLocalProvider(LocalAppPalette provides palette) {
                MaterialTheme(colorScheme = materialColorScheme(palette)) {
                    Surface(modifier = Modifier.fillMaxSize(), color = palette.background) {
                        EditorScreen(
                            state = EditorUiState(
                                session = sessionState,
                                audio = audioState,
                                catalog = catalogSnapshot,
                                volume = volume,
                                loopPlayback = loopPlayback,
                                playheadStepPosition = playheadStepPosition,
                                picker = picker,
                                stripMenuFrame = stripMenuFrame,
                                pendingLayerPasteTarget = pendingLayerPasteTarget,
                                confirmDeleteFrame = confirmDeleteFrame,
                                exportPopup = exportPopup,
                                showTempoPopup = showTempoPopup,
                                showLibrary = showLibrary,
                                showHelp = showHelp,
                                showSoundFonts = showSoundFonts,
                                showSettings = showSettings,
                                brushType = brushType,
                                brushSize = brushSize,
                                darkMode = darkMode,
                                libraryProjects = libraryProjects
                            ),
                            actions = EditorUiActions(
                                onUpdatePlayheadStepPosition = { playheadStepPosition = it },
                                onChangeProject = ::changeProject,
                                onLoadProject = ::loadProject,
                                onClearProject = ::clearProject,
                                onUndo = ::undo,
                                onRedo = ::redo,
                                onSaveProject = ::saveProject,
                                onOpenLibrary = {
                                    libraryProjects = savedProjects()
                                    showLibrary = true
                                },
                                onDismissLibrary = { showLibrary = false },
                                onOpenSettings = { showSettings = true },
                                onDismissSettings = { showSettings = false },
                                onOpenHelp = { showHelp = true },
                                onDismissHelp = { showHelp = false },
                                onOpenSoundFonts = { showSoundFonts = true },
                                onDismissSoundFonts = { showSoundFonts = false },
                                onDeleteSoundFontConfigItem = ::deleteSoundFontConfigItem,
                                onOpenTempoPopup = { showTempoPopup = true },
                                onDismissTempoPopup = { showTempoPopup = false },
                                onOpenExportPopup = { exportPopup = true },
                                onDismissExportPopup = { exportPopup = false },
                                onExportWav = ::exportWav,
                                onExportMidi = ::exportMidi,
                                onToggleLoop = {
                                    loopPlayback = !loopPlayback
                                    audioEngine.setLoop(loopPlayback)
                                },
                                onOpenPicker = { picker = it },
                                onSetActiveLayerInstrument = { id ->
                                    dispatchSession { setActiveLayerInstrument(id) }
                                },
                                onBrushTypeChange = { brushType = it },
                                onBrushSizeChange = { brushSize = it },
                                onVolumeChange = { v ->
                                    volume = v
                                    audioEngine.setVolume(v)
                                },
                                onDarkModeChange = { enabled ->
                                    darkMode = enabled
                                    getSharedPreferences("opendrawmusic_prefs", MODE_PRIVATE)
                                        .edit()
                                        .putBoolean("dark_mode", enabled)
                                        .apply()
                                },
                                onImportSoundFont = {
                                    addSoundFontLauncher.launch(arrayOf("audio/*", "application/octet-stream", "*/*"))
                                },
                                onImportMidi = {
                                    importMidiLauncher.launch(arrayOf("audio/midi", "audio/x-midi", "application/x-midi", "*/*"))
                                },
                                onImportMidiAsLayer = {
                                    importMidiAsLayerLauncher.launch(arrayOf("audio/midi", "audio/x-midi", "application/x-midi", "*/*"))
                                },
                                onPaintCells = { cells, points ->
                                    dispatchSession { paintCells(cells, points, brushType) }
                                },
                                onAdvanceFrameOnEdge = ::advanceFrameOnEdge,
                                onSelectedRowChange = { row ->
                                    dispatchSession { setSelectedRow(row) }
                                },
                                onDrawRowPreview = ::previewDrawRowNote,
                                onCancelDrawPreview = ::cancelDrawRowPreview,
                                onSelectLayer = ::selectLayer,
                                onToggleLayerVisibility = ::toggleLayerVisibility,
                                onAddLayer = ::addLayer,
                                onDeleteLayer = ::deleteLayer,
                                onReorderLayer = ::reorderLayer,
                                onCopyLayer = ::copyLayer,
                                onPasteLayerIntoActiveFrame = ::pasteCopiedLayerIntoActiveFrame,
                                onSetStripMenuFrame = { stripMenuFrame = it },
                                onSelectFrame = ::selectFrame,
                                onAddFrame = ::addFrame,
                                onAddFrameAt = ::addFrameAt,
                                onCopyFrame = ::copyFrame,
                                onHandleFrameBarPaste = ::handleFrameBarPaste,
                                onPasteLayerAsNewFrame = { insertIdx ->
                                    dispatchSession { pasteLayerAsNewFrame(insertIdx) }
                                },
                                onPasteLayerIntoFrame = { targetFrameIdx ->
                                    dispatchSession { pasteLayerIntoFrame(targetFrameIdx) }
                                },
                                onClearPendingLayerPasteTarget = { pendingLayerPasteTarget = null },
                                onSetConfirmDeleteFrame = { confirmDeleteFrame = it },
                                onDeleteFrame = ::deleteFrame,
                                onStartPlayback = { startPlayback() },
                                onStopPlayback = ::stopPlayback,
                                onResolveInstrumentName = ::instrumentLabel,
                                onStrokeColorFor = ::strokeColorFor,
                                onStatusMessage = { status = it }
                            )
                        )
                    }
                }
            }
        }
        if (coreSfid >= 0) {
            thread(name = "soundfont-init") { initializeSoundFonts() }
        }
    }

    override fun onDestroy() {
        audioEngine.close()
        stopSynth()
        super.onDestroy()
    }

    private fun initializeSoundFonts() {
        Log.i("OpenDrawMusic", "initializeSoundFonts start")
        try {
            val next = soundFontCatalog.initialize()
            runOnUiThread {
                catalogSnapshot = next
                status = next.statusMessage
            }
            Log.i("OpenDrawMusic", "initializeSoundFonts done coreAll=${next.coreOptions.size}")
        } catch (error: Throwable) {
            Log.e("OpenDrawMusic", "initializeSoundFonts failed", error)
            runOnUiThread { status = "SoundFont init failed: ${error.message ?: error::class.java.simpleName}" }
        }
    }

    private fun resolveOption(id: String): InstrumentOption? = soundFontCatalog.resolveOption(id)

    private fun resolveBankProgram(id: String): Pair<Int, Int>? = soundFontCatalog.resolveBankProgram(id)

    private fun cancelDrawRowPreview() {
        audioEngine.cancelDrawRowPreview()
    }

    private fun previewDrawRowNote(hit: GridNoteHit, instrumentId: String) {
        audioEngine.previewDrawRowNote(hit, instrumentId)
    }

    private fun instrumentLabel(id: String): String = resolveOption(id)?.name ?: id

    private fun strokeColorFor(stroke: ProjectStroke): Color =
        Color(InstrumentPalette.parseColor(soundFontCatalog.strokeColorHex(stroke.instrument)))

    private fun addUserSoundFont(uri: Uri) {
        try {
            val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: run {
                status = "Add SoundFont failed: cannot open file"
                return
            }
            val name = uri.lastPathSegment ?: "soundfont.sf2"
            when (val result = soundFontCatalog.addUserSoundFont(name, bytes)) {
                is AddSoundFontResult.Loaded -> {
                    catalogSnapshot = result.snapshot
                    status = result.snapshot.statusMessage
                }
                is AddSoundFontResult.Failed -> {
                    status = result.message
                }
            }
        } catch (error: Exception) {
            status = "Add SoundFont failed: ${error.message ?: "error"}"
        }
    }

    private fun deleteSoundFontConfigItem(item: SoundFontConfigItem) {
        val result = soundFontCatalog.deleteConfigItem(item, project.selectedInstrument)
        catalogSnapshot = result.snapshot
        result.fallbackInstrument?.let { fallback ->
            dispatchSession { updateSettings { it.copy(selectedInstrument = fallback) } }
        }
        if (result.snapshot.statusMessage.isNotBlank()) {
            status = result.snapshot.statusMessage
        }
    }

    private fun verifySoundFont(entry: SoundFontEntry) {
        val loaded = soundFontCatalog.loadedFont(entry.id) ?: run {
            status = "SoundFont not loaded: ${entry.displayName}"
            return
        }
        status = "Verifying ${entry.displayName}..."
        thread(name = "verify-sf") {
            val presets = loaded.presets
            var ok = 0
            var silent = 0
            var failed = 0
            val sampleRate = 44100
            val seconds = 0.25f
            val frames = (sampleRate * seconds).toInt()
            val out = ShortArray(frames * 2)
            for (p in presets) {
                try {
                    val count = renderChord(intArrayOf(60), seconds, loaded.sfid, p.bank, p.program, 1.0f, out)
                    if (count <= 0) {
                        failed++
                    } else {
                        var peak = 0
                        for (i in 0 until count) {
                            val v = abs(out[i].toInt())
                            if (v > peak) peak = v
                        }
                        if (peak > 0) ok++ else silent++
                    }
                } catch (_: Exception) {
                    failed++
                }
            }
            runOnUiThread {
                status = "Verify ${entry.displayName}: ${presets.size} presets, nonzero=$ok, silent=$silent, failed=$failed"
            }
        }
    }

    private fun dispatchSession(block: ProjectSession.() -> List<SessionEffect>) {
        val prevStatus = sessionState.statusMessage
        val effects = session.block()
        sessionState = session.state
        val nextStatus = sessionState.statusMessage
        if (nextStatus != null && nextStatus != prevStatus) {
            status = nextStatus
        }
        effects.forEach { effect ->
            when (effect) {
                is SessionEffect.SyncPlaybackBpm -> audioEngine.setBpm(effect.bpm)
                is SessionEffect.JumpPlaybackFrame -> audioEngine.jumpToFrame(effect.frameIndex)
                is SessionEffect.RestartPlayback -> startPlayback(fromFrame = effect.fromFrame)
                is SessionEffect.ToastNotice -> Toast.makeText(this, effect.message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun changeProject(updated: MusicProject) {
        dispatchSession { updateSettings { updated } }
    }

    private fun loadProject(loaded: MusicProject) {
        dispatchSession { loadProject(loaded) }
    }

    private fun undo() {
        dispatchSession { undo() }
    }

    private fun redo() {
        dispatchSession { redo() }
    }

    private fun clearProject() {
        dispatchSession { clearActiveLayer() }
    }

    private fun selectLayer(layerIndex: Int) {
        dispatchSession { selectLayer(layerIndex) }
    }

    private fun toggleLayerVisibility(layerIndex: Int) {
        dispatchSession { toggleLayerVisibility(layerIndex) }
    }

    private fun addLayer() {
        dispatchSession { addLayer() }
    }

    private fun deleteLayer(layerIndex: Int) {
        dispatchSession { deleteLayer(layerIndex) }
    }

    private fun reorderLayer(fromIndex: Int, toIndex: Int) {
        dispatchSession { reorderLayer(fromIndex, toIndex) }
    }

    private fun addFrame() {
        dispatchSession { addFrame(isPlaying = isPlaying, playbackFrame = playbackFrame) }
    }

    private fun advanceFrameOnEdge() {
        dispatchSession { advanceFrameOnEdge() }
    }

    private fun copyFrame(index: Int) {
        dispatchSession { copyFrame(index) }
    }

    private fun copyLayer(layerIndex: Int) {
        dispatchSession { copyLayer(layerIndex) }
    }

    private fun pasteCopiedLayerIntoActiveFrame() {
        dispatchSession { pasteLayerIntoActiveFrame() }
    }

    private fun handleFrameBarPaste(targetFrameIndex: Int, insertIndex: Int) {
        when (sessionState.clipboardType) {
            ClipboardType.FRAME -> dispatchSession { pasteFrame(insertIndex) }
            ClipboardType.LAYER -> pendingLayerPasteTarget = targetFrameIndex to insertIndex
            ClipboardType.NONE -> Unit
        }
    }

    private fun addFrameAt(insertIndex: Int) {
        dispatchSession { addFrameAt(insertIndex) }
    }

    private fun selectFrame(index: Int) {
        dispatchSession { selectFrame(index, isPlaying = isPlaying, playbackFrame = playbackFrame) }
    }

    private fun deleteFrame(index: Int) {
        dispatchSession { deleteFrame(index, isPlaying = isPlaying) }
    }

    private fun saveProject() {
        projectStorage.saveProject(project)
            .onSuccess { status = it }
            .onFailure { error ->
                status = if (error.message == "Could not create project storage") {
                    "Error: Could not create project storage"
                } else {
                    "Save failed: ${error.message ?: "storage error"}"
                }
            }
    }

    private fun savedProjects(): List<MusicProject> = projectStorage.savedProjects()

    /**
     * Plays the frame sequence (§3.2): starts at [fromFrame] (default: the selected
     * frame), auto-advances frame by frame, and with Loop ON wraps to frame 1 after the
     * last frame while Loop OFF stops there ("Playback stopped"). A tap on another
     * thumbnail while playing sets [playbackJumpFrame] and the thread jumps to step 0 of
     * that frame immediately (§3.2.4).
     */
    private fun startPlayback(fromFrame: Int = project.selectedFrame) {
        audioEngine.startPlayback(project, fromFrame, loopPlayback)
    }

    private fun stopPlayback() {
        audioEngine.stopPlayback()
    }

    private fun playTestNote() {
        audioEngine.playTestNote(project.selectedInstrument)
    }

    private fun exportWav() {
        audioEngine.exportWav(project)
    }

    private fun exportMidi() {
        projectStorage.prepareMidiExport(project) { id -> resolveBankProgram(id) }
            .onSuccess { prepared ->
                pendingExport = prepared.bytes
                status = prepared.statusMessage
                createExport.launch(prepared.suggestedFileName)
            }
            .onFailure { error ->
                status = "MIDI export failed: ${error.message ?: "unsupported project"}"
            }
    }

    private fun writeExport(uri: Uri) {
        val bytes = pendingExport ?: run { status = "Export failed: no pending output"; return }
        projectStorage.writeExport(uri.toString(), bytes)
            .onSuccess { status = it }
            .onFailure { error -> status = "Export failed: ${error.message ?: "I/O error"}" }
        pendingExport = null
    }

    private fun createAudioTrack(bufferSize: Int): AudioTrack {
        return AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(44100).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
            .setBufferSizeInBytes(bufferSize)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
    }

    private fun importProject(uri: Uri) {
        projectStorage.importProjectJson(uri.toString())
            .onSuccess { imported ->
                dispatchSession { loadProject(imported, status = "Imported ${imported.title}") }
            }
            .onFailure { error ->
                status = when (error) {
                    is IllegalArgumentException -> "Import failed: ${error.message ?: "parse error"}"
                    else -> "Import failed: ${error.message ?: "I/O error"}"
                }
            }
    }

    private fun importMidiFromUri(uri: Uri) {
        val rawName = uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.')?.trim().orEmpty()
        val title = rawName.ifBlank { "Imported MIDI" }
        projectStorage.importMidiProject(uri.toString(), title, instrumentOptions)
            .onSuccess { result ->
                loadProject(result.project)
                status = if (result.skippedNotes > 0) {
                    "Imported ${result.importedNotes} notes (${result.skippedNotes} out of range skipped)"
                } else {
                    "Imported ${result.importedNotes} notes (${result.project.frames.size} frames)"
                }
            }
            .onFailure { error ->
                status = "MIDI import failed: ${error.message ?: "I/O error"}"
            }
    }

    private fun importMidiAsLayerFromUri(uri: Uri) {
        projectStorage.importMidiAsLayers(uri.toString(), project, instrumentOptions)
            .onSuccess { result -> dispatchSession { importMidiAsLayers(result) } }
            .onFailure { error -> status = "MIDI layer import failed: ${error.message ?: "I/O error"}" }
    }

    private fun copyAsset(name: String, force: Boolean = false): String {
        val target = File(filesDir, name)
        target.parentFile?.mkdirs()
        if (force || !target.exists()) {
            assets.open(name).use { input -> target.outputStream().use { output -> input.copyTo(output) } }
        }
        return target.absolutePath
    }
}
