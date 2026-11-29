package com.opendrawmusic

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.foundation.Image
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import org.json.JSONException
import java.io.File
import java.io.IOException
import android.util.Log
import kotlin.concurrent.thread
import kotlin.math.abs

class MainActivity : ComponentActivity() {
    private var project by mutableStateOf(MusicProject())
    private var status by mutableStateOf("Loading SoundFont")
    private var volume by mutableFloatStateOf(0.8f)
    private var isPlaying by mutableStateOf(false)
    private var loopPlayback by mutableStateOf(false)
    @Volatile private var loopPlaybackEnabled = false
    private var playColumn by mutableIntStateOf(-1)
    @Volatile private var playStepIndex = -1
    @Volatile private var playStepStartNs = 0L
    @Volatile private var playStepDurationNs = 125_000_000L
    private var playheadStepPosition by mutableFloatStateOf(-1f)
    /** Frame currently being played back; -1 when playback is stopped (strip highlight). */
    private var playbackFrame by mutableIntStateOf(-1)
    /** Set while playing to jump the sequencer to a frame immediately (§3.2.4). */
    @Volatile private var playbackJumpFrame = -1
    private var selectedRow by mutableIntStateOf(20)
    private var picker by mutableStateOf<String?>(null)
    /** Frame strip long-press menu: index of the thumbnail whose menu is open, -1 = none. */
    private var stripMenuFrame by mutableIntStateOf(-1)
    /** Frame strip clipboard for Copy / Paste (Fix 16B: holds one copied frame in memory). */
    private var copiedFrame by mutableStateOf<ProjectFrame?>(null)
    /** Frame strip delete confirmation dialog: index awaiting confirm, -1 = none. */
    private var confirmDeleteFrame by mutableIntStateOf(-1)
    /** Export format popup (Figma "Export" frame: "Choose a format"). */
    private var exportPopup by mutableStateOf(false)
    /** Tempo slider popup opened by long-pressing the BPM number in the tempo pill. */
    private var showTempoPopup by mutableStateOf(false)
    @Volatile private var livePlaybackBpm = 120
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
    private var testTrack: AudioTrack? = null
    private var playbackTrack: AudioTrack? = null
    @Volatile private var playbackGeneration = 0
    private var playbackThread: Thread? = null
    private var pendingExport: ByteArray? = null

    /**
     * Per-frame undo/redo (Run 7 §3.1.5): every frame has its own independent stacks,
     * held in memory only - never saved to the project JSON. Undo/Redo always acts on
     * the currently selected frame.
     */
    private val frameHistory = FrameHistory()

    private val loadedSoundFonts = linkedMapOf<String, LoadedSoundFont>()
    private var coreExtraOptions: List<InstrumentOption> = emptyList()
    private var hiddenSampleNames by mutableStateOf(emptySet<String>())
    private var soundFontRevision by mutableIntStateOf(0)
    private var instrumentOptions by mutableStateOf(InstrumentCatalog.coreOptions())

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

    override fun onCreate(savedInstanceState: Bundle?) {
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
                        EditorScreen()
                    }
                }
            }
        }
        if (coreSfid >= 0) {
            thread(name = "soundfont-init") { initializeSoundFonts() }
        }
    }

    override fun onDestroy() {
        stopPlayback()
        testTrack?.release()
        testTrack = null
        stopSynth()
        super.onDestroy()
    }

    private fun initializeSoundFonts() {
        Log.i("OpenDrawMusic", "initializeSoundFonts start")
        try {
            // Remove old bundled entries now merged into the single core bundle
            try {
                val current = SoundFontRegistry.loadEntries(this)
                val cleaned = current.filterNot {
                    it.bundledAsset?.contains("merlin_orchestra", ignoreCase = true) == true ||
                        it.fileName.contains("merlin_orchestra", ignoreCase = true) ||
                        it.bundledAsset?.contains("GeneralUser-GS", ignoreCase = true) == true ||
                        it.fileName.equals("GeneralUser-GS.sf2", ignoreCase = true)
                }
                if (cleaned.size != current.size) {
                    current.filter { it !in cleaned }.forEach { e -> try { SoundFontRegistry.fileFor(this, e).delete() } catch (_: Exception) {} }
                    SoundFontRegistry.saveEntries(this, cleaned)
                    Log.i("OpenDrawMusic", "Removed old bundled extra SoundFont entries (merged into core bundle)")
                }
            } catch (e: Exception) {
                Log.w("OpenDrawMusic", "Bundled-entry migration skipped", e)
            }

            // Parse presets from the single bundled core SoundFont (core.sf2 = merged bundle)
            val corePath = File(filesDir, "core.sf2")
            val corePresets = try { Sf2Parser.parsePresets(corePath) } catch (e: Exception) {
                Log.e("OpenDrawMusic", "Failed to parse core bundle presets", e)
                emptyList()
            }
            val curatedIds = instruments.map { it.id }.toSet()
            val curatedPairs = instruments.map { 0 to it.program }.toSet()
            val coreCurated = InstrumentCatalog.coreOptions()
            val coreExtras = corePresets
                .filterNot { (it.bank to it.program) in curatedPairs }
                .map { p ->
                    InstrumentOption(
                        id = InstrumentCatalog.customId(CORE_SOUNDFONT_ID, p.bank, p.program),
                        name = p.name,
                        group = categoryForPreset(p.bank, p.program),
                        soundFontId = CORE_SOUNDFONT_ID,
                        bank = p.bank,
                        program = p.program
                    )
                }

            // Load any user-added extra SoundFonts
            val entries = SoundFontRegistry.loadEntries(this)
            Log.i("OpenDrawMusic", "User SoundFont registry entries=${entries.size}")
            val loaded = linkedMapOf<String, LoadedSoundFont>()
            val custom = mutableListOf<InstrumentOption>()
            var loadedCount = 0
            for (entry in entries) {
                val file = SoundFontRegistry.fileFor(this, entry)
                if (!file.exists() && entry.bundledAsset != null) {
                    try {
                        assets.open(entry.bundledAsset).use { input -> file.outputStream().use { input.copyTo(it) } }
                    } catch (e: Exception) {
                        Log.e("OpenDrawMusic", "Failed to restore bundled asset ${entry.displayName}", e)
                    }
                }
                if (!file.exists()) {
                    Log.w("OpenDrawMusic", "SoundFont file missing: ${file.absolutePath}")
                    continue
                }
                val presets = try { Sf2Parser.parsePresets(file) } catch (e: Exception) {
                    Log.e("OpenDrawMusic", "Preset parse failed for ${entry.displayName}", e)
                    emptyList()
                }
                Log.i("OpenDrawMusic", "Loading extra SoundFont ${entry.displayName} presets=${presets.size} path=${file.absolutePath}")
                val sfid = loadExtraSoundFont(file.absolutePath)
                Log.i("OpenDrawMusic", "Loaded extra SoundFont ${entry.displayName} sfid=$sfid")
                if (sfid >= 0) {
                    loaded[entry.id] = LoadedSoundFont(entry, sfid, presets)
                    custom += InstrumentCatalog.customOptions(entry, presets)
                    loadedCount++
                } else {
                    Log.w("OpenDrawMusic", "Synth failed to load ${entry.displayName}")
                }
            }

            val hiddenSamples = SoundFontRegistry.hiddenSampleNames(this)
            val options = coreCurated + coreExtras + custom
            runOnUiThread {
                coreExtraOptions = coreExtras
                hiddenSampleNames = hiddenSamples
                loadedSoundFonts.clear()
                loadedSoundFonts.putAll(loaded)
                soundFontRevision++
                instrumentOptions = options
                status = "Bundle loaded: ${corePresets.size} preset(s) + $loadedCount user SoundFont(s)"
            }
            Log.i("OpenDrawMusic", "initializeSoundFonts done corePresets=${corePresets.size} coreExtras=${coreExtras.size} userLoaded=$loadedCount")
        } catch (error: Throwable) {
            Log.e("OpenDrawMusic", "initializeSoundFonts failed", error)
            runOnUiThread { status = "SoundFont init failed: ${error.message ?: error::class.java.simpleName}" }
        }
    }

    private fun resolveOption(id: String): InstrumentOption? {
        instrumentOptions.firstOrNull { it.id == id }?.let { return it }
        return resolveInstrument(id, instrumentOptions)
    }

    private fun resolveBankProgram(id: String): Pair<Int, Int>? {
        instruments.firstOrNull { it.id == id }?.let { return 0 to it.program }
        if (InstrumentCatalog.isCustomId(id)) {
            val parts = id.split(":")
            if (parts.size >= 4) {
                val bank = parts[parts.size - 2].toIntOrNull()
                val program = parts.last().toIntOrNull()
                if (bank != null && program != null) return bank to program
            }
        }
        return null
    }

    private fun sfidFor(option: InstrumentOption): Int {
        if (option.soundFontId == CORE_SOUNDFONT_ID) return -1
        return loadedSoundFonts[option.soundFontId]?.sfid ?: -1
    }

    private fun instrumentLabel(id: String): String = resolveOption(id)?.name ?: id

    @OptIn(ExperimentalFoundationApi::class)
    @Composable
    private fun EditorScreen() {
        val displayedPitch = midiForLine(selectedRow + 1, project.rootMidi, project.scale, project.rows)
        // Live brush overlay (§3.5): fed by the grid gesture, cleared when the finger lifts.
        var liveCells by remember { mutableStateOf<Set<Int>>(emptySet()) }
        var livePath by remember { mutableStateOf<List<Offset>>(emptyList()) }
        var showLayerPanel by remember { mutableStateOf(false) }
        var confirmDeleteLayerIndex by remember { mutableIntStateOf(-1) }
        // Part C: 150 ms linear fade-in for newly committed Free-draw stroke blocks.
        var fadeInCells by remember { mutableStateOf<Set<Int>>(emptySet()) }
        var fadeInAlpha by remember { mutableFloatStateOf(1f) }
        var fadeInGeneration by remember { mutableIntStateOf(0) }
        LaunchedEffect(fadeInGeneration) {
            if (fadeInGeneration == 0 || fadeInCells.isEmpty()) return@LaunchedEffect
            val startNs = System.nanoTime()
            while (true) {
                val finished = withFrameNanos { nowNs ->
                    val elapsedMs = ((nowNs - startNs) / 1_000_000L).coerceAtLeast(0L)
                    fadeInAlpha = strokeFadeInAlpha(elapsedMs)
                    elapsedMs >= STROKE_FADE_IN_DURATION_MS
                }
                if (finished) break
            }
            fadeInAlpha = 1f
            fadeInCells = emptySet()
        }
        // Part A: Choreographer-driven continuous playhead position from the playback clock.
        LaunchedEffect(isPlaying) {
            if (!isPlaying) {
                if (playColumn < 0) playheadStepPosition = -1f
                return@LaunchedEffect
            }
            while (isPlaying) {
                withFrameNanos { nowNs ->
                    val idx = playStepIndex
                    val durNs = playStepDurationNs
                    if (idx in 0 until project.steps && durNs > 0L) {
                        val elapsedMs = ((nowNs - playStepStartNs).coerceAtLeast(0L)) / 1_000_000.0
                        val durMs = durNs / 1_000_000.0
                        playheadStepPosition = continuousPlayheadStep(idx, elapsedMs, durMs, project.steps)
                    }
                }
            }
        }
        val palette = LocalAppPalette.current
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.background)
        ) {
            val compactWidth = maxWidth < 320.dp
            val horizontalPadding = if (compactWidth) 10.dp else 12.5.dp
            val contentWidth = (maxWidth - horizontalPadding * 2).coerceAtLeast(240.dp)
            val s = (contentWidth / 422.dp).coerceIn(0.70f, 1.05f)
            val primaryButtonColors = ButtonDefaults.buttonColors(
                containerColor = palette.primary,
                contentColor = Color.White
            )
            val isLandscape = isLandscapeLayout(maxWidth.value, maxHeight.value)
            val onCellsPaintedAction: (Set<Int>, List<Pair<Float, Float>>) -> Unit = { cells, points ->
                selectedRow = (cells.lastOrNull()?.div(project.steps) ?: selectedRow).coerceIn(0, project.rows - 1)
                editCells(cells, points)
            }
            if (isLandscape) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        EditorGridSection(
                            displayedPitch = displayedPitch,
                            liveCells = liveCells,
                            livePath = livePath,
                            fadeInCells = fadeInCells,
                            fadeInAlpha = fadeInAlpha,
                            onClearFadeIn = {
                                if (fadeInCells.isNotEmpty()) {
                                    fadeInAlpha = 1f
                                    fadeInCells = emptySet()
                                }
                            },
                            onLiveChange = { cells, path -> liveCells = cells; livePath = path },
                            onCellsPainted = onCellsPaintedAction,
                            onAdvanceFrame = {
                                fadeInCells = emptySet()
                                advanceFrameOnEdge()
                            },
                            modifier = Modifier.fillMaxWidth().weight(1f),
                            readoutHeight = 28.dp,
                            showLayerPanel = showLayerPanel,
                            onToggleLayerPanel = { showLayerPanel = !showLayerPanel },
                            onDismissLayerPanel = { showLayerPanel = false },
                            onRequestDeleteLayer = { confirmDeleteLayerIndex = it },
                            onImportMidiAsLayer = {
                                showLayerPanel = false
                                importMidiAsLayerLauncher.launch(arrayOf("audio/midi", "audio/x-midi", "application/x-midi", "*/*"))
                            }
                        )
                        FrameStrip(s = 0.85f, stripHeight = 56.dp)
                    }
                    Column(
                        modifier = Modifier
                            .width(268.dp)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            "Untitled",
                            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
                            fontWeight = FontWeight.Medium,
                            color = palette.textPrimary
                        )
                        TopControlsRow(
                            s = 0.8f,
                            primaryButtonColors = primaryButtonColors,
                            compact = true,
                            onOpenTempoPopup = { showTempoPopup = true },
                            onOpenExportPopup = { exportPopup = true }
                        )
                        EditorToolbarRow(
                            s = 0.8f,
                            primaryButtonColors = primaryButtonColors,
                            compact = true,
                            loopPlayback = loopPlayback,
                            onToggleLoop = {
                                loopPlayback = !loopPlayback
                                loopPlaybackEnabled = loopPlayback
                            },
                            onOpenPicker = { picker = it }
                        )
                        BottomRailRow(
                            s = 0.8f,
                            primaryButtonColors = primaryButtonColors,
                            compact = true,
                            onOpenLibrary = { libraryProjects = savedProjects(); showLibrary = true },
                            onOpenSettings = { showSettings = true }
                        )
                    }
                }
            } else {
                val sectionGap = if (compactWidth) 8.dp else (21f * s).dp
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = horizontalPadding, vertical = 0.dp)
                ) {
                    Text(
                        "Untitled",
                        modifier = Modifier.fillMaxWidth().height(40.dp).padding(top = 10.dp),
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 20.sp),
                        fontWeight = FontWeight.Medium,
                        color = palette.textPrimary
                    )
                    Spacer(Modifier.height(sectionGap))
                    TopControlsRow(
                        s = s,
                        primaryButtonColors = primaryButtonColors,
                        compact = false,
                        onOpenTempoPopup = { showTempoPopup = true },
                        onOpenExportPopup = { exportPopup = true }
                    )
                    Spacer(Modifier.height(sectionGap))
                    EditorToolbarRow(
                        s = s,
                        primaryButtonColors = primaryButtonColors,
                        compact = false,
                        loopPlayback = loopPlayback,
                        onToggleLoop = {
                            loopPlayback = !loopPlayback
                            loopPlaybackEnabled = loopPlayback
                        },
                        onOpenPicker = { picker = it }
                    )
                    Spacer(Modifier.height(sectionGap))
                    EditorGridSection(
                        displayedPitch = displayedPitch,
                        liveCells = liveCells,
                        livePath = livePath,
                        fadeInCells = fadeInCells,
                        fadeInAlpha = fadeInAlpha,
                        onClearFadeIn = {
                            if (fadeInCells.isNotEmpty()) {
                                fadeInAlpha = 1f
                                fadeInCells = emptySet()
                            }
                        },
                        onLiveChange = { cells, path -> liveCells = cells; livePath = path },
                        onCellsPainted = onCellsPaintedAction,
                        onAdvanceFrame = {
                            fadeInCells = emptySet()
                            advanceFrameOnEdge()
                        },
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        readoutHeight = 28.dp,
                        showLayerPanel = showLayerPanel,
                        onToggleLayerPanel = { showLayerPanel = !showLayerPanel },
                        onDismissLayerPanel = { showLayerPanel = false },
                        onRequestDeleteLayer = { confirmDeleteLayerIndex = it },
                        onImportMidiAsLayer = {
                            showLayerPanel = false
                            importMidiAsLayerLauncher.launch(arrayOf("audio/midi", "audio/x-midi", "application/x-midi", "*/*"))
                        }
                    )
                    Spacer(Modifier.height(sectionGap))
                    FrameStrip(s)
                    Spacer(Modifier.height(sectionGap))
                    BottomRailRow(
                        s = s,
                        primaryButtonColors = primaryButtonColors,
                        compact = false,
                        onOpenLibrary = { libraryProjects = savedProjects(); showLibrary = true },
                        onOpenSettings = { showSettings = true }
                    )
                }
            }
        picker?.let { kind ->
            when (kind) {
                "instrument" -> InstrumentPickerDialog(
                    options = instrumentOptions,
                    selected = project.selectedInstrument,
                    onDismiss = { picker = null },
                    onSelect = { id ->
                        val frame = project.selectedFrameObj
                        val activeIdx = frame.safeActiveLayerIndex
                        val updatedLayers = frame.layers.toMutableList()
                        if (activeIdx in updatedLayers.indices) {
                            updatedLayers[activeIdx] = updatedLayers[activeIdx].copy(instrument = id)
                        }
                        changeProject(project.withFrameLayers(project.selectedFrame, updatedLayers, activeIdx).copy(selectedInstrument = id))
                        picker = null
                    }
                )
                "key" -> PickerDialog("Key", musicalKeys.map { it.first to it.second.toString() }, project.rootMidi.toString(), { picker = null }) { root -> changeProject(project.copy(rootMidi = root.toInt())); picker = null }
                "scale" -> PickerDialog("Musical Scale", musicalScales.map { it.label to it.id }, project.scale, { picker = null }) { scale -> changeProject(project.copy(scale = scale)); picker = null }
            }
        }
        if (showSettings) {
            SettingsPopup(
                brushType = brushType,
                brushSize = brushSize,
                volume = volume,
                darkMode = darkMode,
                onBrushTypeChange = { brushType = it },
                onBrushSizeChange = { brushSize = it },
                onVolumeChange = { v ->
                    volume = v
                    testTrack?.setVolume(v)
                    playbackTrack?.setVolume(v)
                },
                onDarkModeChange = { enabled ->
                    darkMode = enabled
                    getSharedPreferences("opendrawmusic_prefs", MODE_PRIVATE)
                        .edit()
                        .putBoolean("dark_mode", enabled)
                        .apply()
                },
                onImportSoundFont = {
                    showSettings = false
                    addSoundFontLauncher.launch(arrayOf("audio/*", "application/octet-stream", "*/*"))
                },
                onOpenSoundFontConfig = {
                    showSettings = false
                    showSoundFonts = true
                },
                onOpenInfo = {
                    showSettings = false
                    showHelp = true
                },
                onDismiss = { showSettings = false }
            )
        }
        if (showTempoPopup) {
            TempoPopup(
                bpm = project.bpm,
                onBpmChange = { nextBpm -> changeProject(project.copy(bpm = nextBpm)) },
                onDismiss = { showTempoPopup = false }
            )
        }
        if (exportPopup) {
            ExportPopup(
                onWav = { exportPopup = false; exportWav() },
                onMidi = { exportPopup = false; exportMidi() },
                onDismiss = { exportPopup = false }
            )
        }
        if (confirmDeleteLayerIndex in project.selectedFrameObj.layers.indices && project.selectedFrameObj.layers.size > 1) {
            val targetIdx = confirmDeleteLayerIndex
            val targetLayer = project.selectedFrameObj.layers[targetIdx]
            AlertDialog(
                onDismissRequest = { confirmDeleteLayerIndex = -1 },
                title = { Text("Delete ${targetLayer.name}?") },
                text = { Text("Removes this layer and its notes from frame ${project.selectedFrame + 1}.") },
                confirmButton = {
                    TextButton(onClick = {
                        confirmDeleteLayerIndex = -1
                        deleteLayer(targetIdx)
                    }) { Text("Delete") }
                },
                dismissButton = {
                    TextButton(onClick = { confirmDeleteLayerIndex = -1 }) { Text("Cancel") }
                }
            )
        }
        if (showLibrary) {
            LibraryDialog(
                savedProjects = libraryProjects,
                onDismiss = { showLibrary = false },
                onImportMidi = {
                    showLibrary = false
                    importMidiLauncher.launch(arrayOf("audio/midi", "audio/x-midi", "application/x-midi", "*/*"))
                },
                onLoad = { selected ->
                    loadProject(selected)
                    showLibrary = false
                    status = "Loaded ${selected.title}"
                }
            )
        }
        if (showSoundFonts) {
            val loadedEntries = remember(soundFontRevision) { loadedSoundFonts.values.map { it.entry } }
            val configItems = remember(hiddenSampleNames, loadedEntries) {
                SoundFontRegistry.buildConfigItems(hiddenSampleNames, loadedEntries)
            }
            SoundFontDialog(
                items = configItems,
                onDismiss = { showSoundFonts = false },
                onDelete = { item -> deleteSoundFontConfigItem(item) }
            )
        }
        if (showHelp) {
            AlertDialog(
                onDismissRequest = { showHelp = false },
                title = { Text("Editor notes") },
                text = {
                    Text(
                        "Grid: 24 steps by 36 pitch lines, all visible at once. Lines 5-36 use the original app's scale/key mapping (line 5 is C6 in C major pentatonic); lines 1-4 rise above it. Single bundled SoundFont: GeneralUser GS v2.0.3 (merged bundle, personal use) loaded as core.sf2 with all its presets available; the 17 core instrument IDs are mapped to the same bank/program slots in GS. Extra user SoundFonts can still be added via the SoundFonts menu (stored privately in app storage)."
                    )
                },
                confirmButton = { TextButton(onClick = { showHelp = false }) { Text("Close") } }
            )
        }
        }
    }

    @Composable
    private fun DropdownToolbarButton(
        label: String,
        modifier: Modifier = Modifier,
        fontSize: androidx.compose.ui.unit.TextUnit = 16.sp,
        onClick: () -> Unit
    ) {
        val palette = LocalAppPalette.current
        Button(
            onClick = onClick,
            modifier = modifier.height(36.dp),
            shape = RoundedCornerShape(18.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = palette.primary,
                contentColor = Color.White
            ),
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
        ) {
            Text(
                label,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelMedium.copy(fontSize = fontSize),
                fontWeight = FontWeight.Medium
            )
        }
    }

    /**
     * Per-instrument cell colour: each instrument's OWN stored colour from the original
     * app's color map (Run 7 §3.7, verbatim - never re-hued). The 13 bank-120 kits carry
     * the labelled PROPOSAL colour (reused from the matching bank-128 kit). Instruments
     * with no original colour (user-added SoundFont presets - outside the original data)
     * keep the pre-existing family palette. Shared by the grid and the frame-strip
     * thumbnails so they always agree.
     */
    private fun strokeColorFor(stroke: ProjectStroke): Color {
        val option = resolveOption(stroke.instrument)
        if (option != null) {
            InstrumentPalette.colorHex(option.bank, option.program)?.let { hex ->
                return Color(InstrumentPalette.parseColor(hex))
            }
        }
        return when (option?.group) {
            "Chromatic percussion" -> Color(0xFFEEA63A)
            "Guitar", "Bass" -> Color(0xFF4F9D8F)
            "Synth lead" -> Color(0xFFE56B6F)
            "Organ", "Brass" -> Color(0xFF8269C6)
            else -> if (option?.soundFontId != CORE_SOUNDFONT_ID) Color(0xFF2E8B57) else Color(0xFF5146A5)
        }
    }

    /**
     * Frame strip (§3.3): sits directly below the note grid. One thumbnail per frame in
     * order with its frame number, purple border on the highlighted frame (the PLAYING
     * frame during playback, otherwise the selected one), a purple + button after the
     * last thumbnail, and a large purple Play button at the right end. The row scrolls
     * horizontally (LazyRow) so 10+ frames never clip. Long-press (>= 500 ms, no
     * movement - a swipe just scrolls) opens the "Delete frame" menu + confirm dialog.
     * NO floating piano button (§3.3.7).
     */
    @OptIn(ExperimentalFoundationApi::class)
    @Composable
    private fun TopControlsRow(
        s: Float,
        primaryButtonColors: ButtonColors,
        compact: Boolean,
        onOpenTempoPopup: () -> Unit,
        onOpenExportPopup: () -> Unit
    ) {
        val palette = LocalAppPalette.current
        val rowHeight = if (compact) 48.dp else 56.dp
        val corner = if (compact) 16.dp else 18.dp
        val btnRadius = if (compact) 24.dp else 28.dp
        val stepBtnSize = if (compact) 24.dp else (32f * s).dp
        val stepBtnHeight = if (compact) 24.dp else 28.dp
        val bpmTextSize = if (compact) 18.sp else (26f * s).coerceAtLeast(19f).sp
        val actionTextSize = if (compact) 13.sp else (20f * s).coerceAtLeast(14f).sp
        Row(
            modifier = Modifier.fillMaxWidth().height(rowHeight),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (compact) Arrangement.spacedBy(6.dp) else Arrangement.SpaceBetween
        ) {
            Row(
                modifier = (if (compact) Modifier.weight(1.35f) else Modifier.width((172f * s).dp))
                    .height(rowHeight)
                    .shadow(2.dp, RoundedCornerShape(corner), ambientColor = Color(0x1F1C1724), spotColor = Color(0x1F1C1724))
                    .clip(RoundedCornerShape(corner))
                    .background(palette.surface)
                    .border(1.dp, palette.border, RoundedCornerShape(corner)),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Button(
                    onClick = { changeProject(project.copy(bpm = (project.bpm - 5).coerceAtLeast(40))) },
                    modifier = Modifier.padding(start = if (compact) 6.dp else (12f * s).dp).size(stepBtnSize, stepBtnHeight),
                    shape = RoundedCornerShape(14.dp),
                    colors = primaryButtonColors,
                    contentPadding = PaddingValues(0.dp)
                ) { Text("\u2212", fontSize = if (compact) 15.sp else (20f * s).coerceAtLeast(16f).sp, fontWeight = FontWeight.Medium, color = Color.White) }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .combinedClickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                            onLongClick = onOpenTempoPopup
                        )
                        .semantics { contentDescription = "BPM ${project.bpm}" },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "${project.bpm}",
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = bpmTextSize),
                        fontWeight = FontWeight.Medium,
                        color = palette.textPrimary
                    )
                }
                Button(
                    onClick = { changeProject(project.copy(bpm = (project.bpm + 5).coerceAtMost(240))) },
                    modifier = Modifier.padding(end = if (compact) 6.dp else (12f * s).dp).size(stepBtnSize, stepBtnHeight),
                    shape = RoundedCornerShape(14.dp),
                    colors = primaryButtonColors,
                    contentPadding = PaddingValues(0.dp)
                ) { Text("+", fontSize = if (compact) 15.sp else (20f * s).coerceAtLeast(16f).sp, fontWeight = FontWeight.Medium, color = Color.White) }
            }
            Button(
                onClick = { clearProject() },
                modifier = (if (compact) Modifier.weight(0.75f) else Modifier.width((76f * s).dp)).height(rowHeight),
                shape = RoundedCornerShape(btnRadius),
                colors = primaryButtonColors,
                contentPadding = PaddingValues(0.dp)
            ) { Text("Clear", maxLines = 1, softWrap = false, fontSize = actionTextSize, fontWeight = FontWeight.Medium, color = Color.White) }
            Button(
                onClick = onOpenExportPopup,
                modifier = (if (compact) Modifier.weight(1.05f) else Modifier.width((128f * s).dp)).height(rowHeight),
                shape = RoundedCornerShape(btnRadius),
                colors = primaryButtonColors,
                contentPadding = PaddingValues(horizontal = if (compact) 8.dp else (12f * s).dp, vertical = 0.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else (6f * s).dp)
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_export_folder),
                        contentDescription = null,
                        modifier = Modifier.size(if (compact) 16.dp else (22f * s).coerceAtLeast(16f).dp)
                    )
                    Text("Export", maxLines = 1, softWrap = false, fontSize = actionTextSize, fontWeight = FontWeight.Medium, color = Color.White)
                }
            }
        }
    }

    @Composable
    private fun EditorToolbarRow(
        s: Float,
        primaryButtonColors: ButtonColors,
        compact: Boolean,
        loopPlayback: Boolean,
        onToggleLoop: () -> Unit,
        onOpenPicker: (String) -> Unit
    ) {
        val palette = LocalAppPalette.current
        val toolButton: @Composable (Dp, Dp) -> Unit = { w, h ->
            Button(
                onClick = {
                    val nextTool = if (project.selectedTool == "BRUSH") "ERASER" else "BRUSH"
                    changeProject(project.copy(selectedTool = nextTool))
                },
                colors = primaryButtonColors,
                modifier = Modifier.size(w, h),
                shape = RoundedCornerShape(20.dp),
                contentPadding = PaddingValues(0.dp)
            ) {
                Image(
                    painterResource(if (project.selectedTool == "ERASER") R.drawable.ic_eraser else R.drawable.ic_pencil),
                    contentDescription = if (project.selectedTool == "ERASER") "Eraser" else "Pencil",
                    modifier = Modifier.size(if (compact) 16.dp else (20f * s).coerceAtLeast(16f).dp),
                    colorFilter = ColorFilter.tint(Color.White)
                )
            }
        }
        val loopButton: @Composable (Dp, Dp) -> Unit = { w, h ->
            Button(
                onClick = onToggleLoop,
                modifier = Modifier.size(w, h),
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (loopPlayback) palette.primary else palette.secondaryContainer,
                    contentColor = if (loopPlayback) Color.White else palette.onSecondaryContainer
                ),
                contentPadding = PaddingValues(0.dp)
            ) {
                Image(
                    painterResource(if (loopPlayback) R.drawable.ic_loop_on else R.drawable.ic_loop_off),
                    contentDescription = if (loopPlayback) "Loop on" else "Loop off",
                    modifier = Modifier.size(if (compact) 16.dp else (20f * s).coerceAtLeast(16f).dp),
                    colorFilter = if (!loopPlayback && palette.isDark) ColorFilter.tint(palette.onSecondaryContainer) else null
                )
            }
        }
        if (compact) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.surface)
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    toolButton(40.dp, 36.dp)
                    loopButton(48.dp, 34.dp)
                    DropdownToolbarButton("Instrument", Modifier.weight(1f), 13.sp) { onOpenPicker("instrument") }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.surface)
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    DropdownToolbarButton("C", Modifier.weight(0.45f), 13.sp) { onOpenPicker("key") }
                    DropdownToolbarButton("Musical Scale", Modifier.weight(1f), 13.sp) { onOpenPicker("scale") }
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(palette.surface)
                    .padding(horizontal = (4f * s).dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy((5f * s).dp)
            ) {
                toolButton((44f * s).dp, 40.dp)
                loopButton((56f * s).dp, 36.dp)
                DropdownToolbarButton("Instrument", Modifier.weight(111f), (16f * s).coerceAtLeast(12f).sp) { onOpenPicker("instrument") }
                DropdownToolbarButton("C", Modifier.weight(59f), (16f * s).coerceAtLeast(12f).sp) { onOpenPicker("key") }
                DropdownToolbarButton("Musical Scale", Modifier.weight(132f), (16f * s).coerceAtLeast(12f).sp) { onOpenPicker("scale") }
            }
        }
    }

    @Composable
    private fun EditorGridSection(
        displayedPitch: Int?,
        liveCells: Set<Int>,
        livePath: List<Offset>,
        fadeInCells: Set<Int>,
        fadeInAlpha: Float,
        onClearFadeIn: () -> Unit,
        onLiveChange: (Set<Int>, List<Offset>) -> Unit,
        onCellsPainted: (Set<Int>, List<Pair<Float, Float>>) -> Unit,
        onAdvanceFrame: () -> Unit,
        modifier: Modifier = Modifier,
        readoutHeight: Dp = 28.dp,
        showLayerPanel: Boolean = false,
        onToggleLayerPanel: () -> Unit = {},
        onDismissLayerPanel: () -> Unit = {},
        onRequestDeleteLayer: (Int) -> Unit = {},
        onImportMidiAsLayer: () -> Unit = {}
    ) {
        val palette = LocalAppPalette.current
        val currentFrameObj = project.selectedFrameObj
        val currentLayers = currentFrameObj.layers
        val activeLayerIdx = currentFrameObj.safeActiveLayerIndex
        Column(modifier = modifier) {
            Row(
                modifier = Modifier.fillMaxWidth().height(readoutHeight.coerceAtLeast(28.dp)),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    if (displayedPitch == null) "Line ${selectedRow + 1}: Unknown" else "Line ${selectedRow + 1}: ${midiNoteName(displayedPitch)}",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = 0.25.sp,
                        color = palette.textPrimary
                    )
                )
                Box {
                    Box(
                        modifier = Modifier
                            .height(26.dp)
                            .widthIn(min = 96.dp, max = 148.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (palette.isDark) palette.surface else Color(0xFFF3EDF7))
                            .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                            .clickable(onClick = onToggleLayerPanel)
                            .padding(horizontal = 10.dp)
                            .semantics { contentDescription = "Layer ${activeLayerIdx + 1} of ${currentLayers.size}" },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "Layer ${activeLayerIdx + 1}/${currentLayers.size} \u25BE",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.primaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (showLayerPanel) {
                        LayerPanelPopup(
                            layers = currentLayers,
                            activeLayerIndex = activeLayerIdx,
                            steps = project.steps,
                            rows = project.rows,
                            instrumentNameFor = { id -> resolveOption(id)?.name ?: id },
                            strokeColorFor = { stroke -> strokeColorFor(stroke) },
                            onSelectLayer = { idx -> selectLayer(idx) },
                            onToggleVisible = { idx -> toggleLayerVisibility(idx) },
                            onRequestDelete = onRequestDeleteLayer,
                            onReorderLayer = { from, to -> reorderLayer(from, to) },
                            onAddLayer = { addLayer() },
                            onImportMidiAsLayer = onImportMidiAsLayer,
                            onDismiss = onDismissLayerPanel
                        )
                    }
                }
            }
            val displayedFrame = displayedFrameIndex(
                selectedFrame = project.selectedFrame,
                frameCount = project.frames.size,
                isPlaying = isPlaying,
                playbackFrame = playbackFrame
            )
            var currentGridFrame by remember { mutableIntStateOf(displayedFrame) }
            var outgoingGridFrame by remember { mutableIntStateOf(-1) }
            var crossfadeOutgoingAlpha by remember { mutableFloatStateOf(0f) }
            var crossfadeIncomingAlpha by remember { mutableFloatStateOf(1f) }
            LaunchedEffect(displayedFrame) {
                if (displayedFrame == currentGridFrame) return@LaunchedEffect
                outgoingGridFrame = currentGridFrame
                currentGridFrame = displayedFrame
                crossfadeOutgoingAlpha = 1f
                crossfadeIncomingAlpha = 0f
                val startNs = System.nanoTime()
                while (true) {
                    val finished = withFrameNanos { nowNs ->
                        val elapsedMs = ((nowNs - startNs) / 1_000_000L).coerceAtLeast(0L)
                        val (outA, inA) = frameCrossfadeAlphas(elapsedMs)
                        crossfadeOutgoingAlpha = outA
                        crossfadeIncomingAlpha = inA
                        elapsedMs >= FRAME_CROSSFADE_DURATION_MS
                    }
                    if (finished) break
                }
                outgoingGridFrame = -1
                crossfadeOutgoingAlpha = 0f
                crossfadeIncomingAlpha = 1f
            }
            val displayedFrameObj = project.frames.getOrElse(displayedFrame) { ProjectFrame() }
            val outgoingStrokes = if (outgoingGridFrame in project.frames.indices && crossfadeOutgoingAlpha > 0f) {
                project.frames[outgoingGridFrame].strokes
            } else {
                emptyList()
            }
            GridCanvas(
                project = project,
                layers = displayedFrameObj.layers,
                activeLayerIndex = displayedFrameObj.safeActiveLayerIndex,
                outgoingStrokes = outgoingStrokes,
                outgoingAlpha = crossfadeOutgoingAlpha,
                incomingAlpha = crossfadeIncomingAlpha,
                fadeInCells = fadeInCells,
                fadeInAlpha = fadeInAlpha,
                frameIndex = displayedFrame,
                playheadStep = if (playheadStepPosition >= 0f) playheadStepPosition else playColumn.toFloat(),
                liveCells = liveCells,
                livePath = livePath,
                onStrokeStart = onClearFadeIn,
                onLiveChange = onLiveChange,
                onCellsPainted = onCellsPainted,
                onAdvanceFrame = onAdvanceFrame,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
            )
        }
    }

    @Composable
    private fun BottomRailRow(
        s: Float,
        primaryButtonColors: ButtonColors,
        compact: Boolean,
        onOpenLibrary: () -> Unit,
        onOpenSettings: () -> Unit
    ) {
        val palette = LocalAppPalette.current
        val undoButton: @Composable (Modifier, Dp) -> Unit = { mod, h ->
            Button(
                onClick = { undo() },
                enabled = frameHistory.canUndo(project.selectedFrame, project.selectedActiveLayer.id),
                colors = primaryButtonColors,
                modifier = mod.height(h),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(0.dp)
            ) { Image(painterResource(R.drawable.ic_undo), null, Modifier.size(if (compact) 18.dp else 20.dp), colorFilter = ColorFilter.tint(Color.White)) }
        }
        val redoButton: @Composable (Modifier, Dp) -> Unit = { mod, h ->
            Button(
                onClick = { redo() },
                enabled = frameHistory.canRedo(project.selectedFrame, project.selectedActiveLayer.id),
                colors = primaryButtonColors,
                modifier = mod.height(h),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(0.dp)
            ) { Image(painterResource(R.drawable.ic_redo), null, Modifier.size(if (compact) 18.dp else 20.dp), colorFilter = ColorFilter.tint(Color.White)) }
        }
        val saveButton: @Composable (Modifier, Dp, TextStyle) -> Unit = { mod, h, style ->
            Button(
                onClick = { saveProject() },
                colors = primaryButtonColors,
                modifier = mod.height(h),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = if (compact) 6.dp else (8f * s).dp)
            ) { Text("Save to library", maxLines = 1, softWrap = false, style = style, color = Color.White) }
        }
        val libraryButton: @Composable (Modifier, Dp, TextStyle) -> Unit = { mod, h, style ->
            Button(
                onClick = onOpenLibrary,
                colors = primaryButtonColors,
                modifier = mod.height(h),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = if (compact) 6.dp else (8f * s).dp)
            ) { Text("Library", maxLines = 1, softWrap = false, style = style, color = Color.White) }
        }
        val settingsButton: @Composable (Modifier, Dp) -> Unit = { mod, h ->
            Button(
                onClick = onOpenSettings,
                modifier = mod.height(h),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(0.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.secondaryContainer,
                    contentColor = palette.onSecondaryContainer
                )
            ) {
                Image(
                    painterResource(R.drawable.ic_settings),
                    null,
                    Modifier.size(if (compact) 19.dp else 22.dp),
                    colorFilter = if (palette.isDark) ColorFilter.tint(palette.onSecondaryContainer) else null
                )
            }
        }
        if (compact) {
            val labelStyle = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.surface)
                        .padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    undoButton(Modifier.weight(1f), 44.dp)
                    redoButton(Modifier.weight(1f), 44.dp)
                    settingsButton(Modifier.weight(1f), 44.dp)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.surface)
                        .padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    saveButton(Modifier.weight(1.55f), 44.dp, labelStyle)
                    libraryButton(Modifier.weight(1f), 44.dp, labelStyle)
                }
            }
        } else {
            val labelStyle = MaterialTheme.typography.labelLarge.copy(
                fontSize = (18f * s).coerceAtLeast(13f).sp,
                fontWeight = FontWeight.Medium
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(74.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(palette.surface)
                    .padding(horizontal = (4f * s).dp),
                horizontalArrangement = Arrangement.spacedBy((6f * s).dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                undoButton(Modifier.weight(44f), 56.dp)
                redoButton(Modifier.weight(44f), 56.dp)
                saveButton(Modifier.weight(140f), 56.dp, labelStyle)
                libraryButton(Modifier.weight(82f), 56.dp, labelStyle)
                settingsButton(Modifier.weight(80f), 56.dp)
            }
        }
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Composable
    private fun FrameStrip(s: Float = 1f, stripHeight: Dp = 70.dp) {
        val palette = LocalAppPalette.current
        val highlight = displayedFrameIndex(
            selectedFrame = project.selectedFrame,
            frameCount = project.frames.size,
            isPlaying = isPlaying,
            playbackFrame = playbackFrame
        )
        val canDelete = project.frames.size > 1
        val corner = if (stripHeight < 64.dp) 14.dp else 18.dp
        val iconSize = if (stripHeight < 64.dp) 22.dp else (32f * s).coerceAtLeast(24f).dp
        Row(
            modifier = Modifier.fillMaxWidth().height(stripHeight),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy((8f * s).dp)
        ) {
            LazyRow(
                modifier = Modifier
                    .weight(1f)
                    .height(stripHeight)
                    .clip(RoundedCornerShape(corner))
                    .background(palette.surface)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(project.frames.size) { index ->
                    FrameThumbnail(
                        number = index + 1,
                        strokes = project.frames[index].strokes,
                        highlighted = index == highlight,
                        canDelete = canDelete,
                        hasCopiedFrame = copiedFrame != null,
                        menuExpanded = stripMenuFrame == index,
                        onMenuExpand = { stripMenuFrame = index },
                        onMenuDismiss = { stripMenuFrame = -1 },
                        onClick = { selectFrame(index) },
                        onAddBefore = {
                            stripMenuFrame = -1
                            addFrameAt(index)
                        },
                        onAddAfter = {
                            stripMenuFrame = -1
                            addFrameAt(index + 1)
                        },
                        onCopyClick = {
                            stripMenuFrame = -1
                            copyFrame(index)
                        },
                        onPasteBefore = {
                            stripMenuFrame = -1
                            pasteFrame(index)
                        },
                        onPasteAfter = {
                            stripMenuFrame = -1
                            pasteFrame(index + 1)
                        },
                        onDeleteClick = {
                            stripMenuFrame = -1
                            confirmDeleteFrame = index
                        }
                    )
                }
                item(key = "empty-frame-slot") {
                    Box(
                        modifier = Modifier
                            .width(88.dp)
                            .height((stripHeight - 8.dp).coerceAtLeast(40.dp))
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (palette.isDark) palette.surface else palette.background)
                            .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                    )
                }
            }
            Box(
                modifier = Modifier
                    .width((78f * s).coerceAtLeast(50f).dp)
                    .height(stripHeight)
                    .clip(RoundedCornerShape(corner))
                    .background(palette.primary)
                    .semantics { contentDescription = "Add frame" }
                    .clickable { addFrame() },
                contentAlignment = Alignment.Center
            ) {
                Image(painterResource(R.drawable.ic_add_layer), null, Modifier.size(iconSize))
            }
            Box(
                modifier = Modifier
                    .width((70f * s).coerceAtLeast(50f).dp)
                    .height(stripHeight)
                    .clip(RoundedCornerShape(corner))
                    .background(palette.primary)
                    .semantics { contentDescription = if (isPlaying) "Stop" else "Play" }
                    .clickable { if (isPlaying) stopPlayback() else startPlayback() },
                contentAlignment = Alignment.Center
            ) {
                Image(painterResource(R.drawable.ic_play), null, Modifier.size(iconSize))
            }
        }
        if (confirmDeleteFrame in project.frames.indices) {
            val target = confirmDeleteFrame
            AlertDialog(
                onDismissRequest = { confirmDeleteFrame = -1 },
                title = { Text("Delete frame ${target + 1}?") },
                text = { Text("Removes this frame and its notes. Deleting cannot be undone.") },
                confirmButton = {
                    TextButton(onClick = {
                        confirmDeleteFrame = -1
                        deleteFrame(target)
                    }) { Text("Delete frame") }
                },
                dismissButton = { TextButton(onClick = { confirmDeleteFrame = -1 }) { Text("Cancel") } }
            )
        }
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Composable
    private fun FrameThumbnail(
        number: Int,
        strokes: List<ProjectStroke>,
        highlighted: Boolean,
        canDelete: Boolean,
        hasCopiedFrame: Boolean,
        menuExpanded: Boolean,
        onMenuExpand: () -> Unit,
        onMenuDismiss: () -> Unit,
        onClick: () -> Unit,
        onAddBefore: () -> Unit,
        onAddAfter: () -> Unit,
        onCopyClick: () -> Unit,
        onPasteBefore: () -> Unit,
        onPasteAfter: () -> Unit,
        onDeleteClick: () -> Unit
    ) {
        val palette = LocalAppPalette.current
        Box {
            Box(
                modifier = Modifier
                    .width(88.dp)
                    .height(62.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .border(
                        width = if (highlighted) 2.dp else 1.dp,
                        color = if (highlighted) palette.primary else palette.border,
                        shape = RoundedCornerShape(8.dp)
                    )
                    .background(if (palette.isDark) palette.surface else palette.background)
                    .semantics { contentDescription = "Frame $number" }
                    .combinedClickable(
                        onClick = onClick,
                        onLongClickLabel = "Frame actions",
                        onLongClick = onMenuExpand
                    )
            ) {
                Canvas(
                    modifier = Modifier
                        .padding(start = 4.dp, top = 5.dp)
                        .width(76.dp)
                        .height(40.161.dp)
                        .background(palette.gridBackground)
                ) {
                    val cellW = size.width / project.steps
                    val cellH = size.height / project.rows
                    strokes.forEach { stroke ->
                        if (stroke.tool == "TRUE_FREE_DRAW") {
                            drawFreeDrawStroke(stroke, strokeWidth = 2f)
                        } else {
                            val color = strokeColorFor(stroke)
                            stroke.cells.forEach { cell ->
                                val line = cell / project.steps
                                val step = cell % project.steps
                                if (line in 0 until project.rows && step in 0 until project.steps) {
                                    drawRect(
                                        color,
                                        topLeft = Offset(step * cellW, line * cellH),
                                        size = Size(cellW.coerceAtLeast(1f), cellH.coerceAtLeast(1f))
                                    )
                                }
                            }
                        }
                    }
                    drawGridLines(palette, accentBeats = false, steps = project.steps, rows = project.rows)
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 0.dp, bottom = 6.dp)
                        .size(width = 26.dp, height = 18.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(if (highlighted) palette.primary else palette.secondaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "$number",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (highlighted) Color.White else (if (palette.isDark) palette.onSecondaryContainer else palette.textPrimary)
                    )
                }
            }
            if (menuExpanded) {
                Popup(
                    alignment = Alignment.TopCenter,
                    offset = IntOffset(0, -170),
                    onDismissRequest = onMenuDismiss,
                    properties = PopupProperties(focusable = true)
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (palette.isDark) palette.surface else palette.background,
                        border = androidx.compose.foundation.BorderStroke(1.dp, palette.border),
                        shadowElevation = 6.dp
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (hasCopiedFrame) {
                                FrameMenuAction(
                                    label = "Paste",
                                    iconRes = R.drawable.ic_paste_left,
                                    contentDesc = "Paste before",
                                    onClick = onPasteBefore
                                )
                            }
                            FrameMenuAction(
                                label = "Add",
                                iconRes = R.drawable.ic_add_left,
                                contentDesc = "Add before",
                                onClick = onAddBefore
                            )
                            FrameMenuAction(
                                label = "Copy",
                                iconRes = R.drawable.ic_copy,
                                contentDesc = "Copy frame",
                                onClick = onCopyClick
                            )
                            FrameMenuAction(
                                label = "Delete",
                                iconRes = R.drawable.ic_trash_red,
                                contentDesc = "Delete frame",
                                textColor = palette.dangerText,
                                tintIcon = false,
                                enabled = canDelete,
                                onClick = onDeleteClick
                            )
                            FrameMenuAction(
                                label = "Add",
                                iconRes = R.drawable.ic_add_right,
                                contentDesc = "Add after",
                                onClick = onAddAfter
                            )
                            if (hasCopiedFrame) {
                                FrameMenuAction(
                                    label = "Paste",
                                    iconRes = R.drawable.ic_paste_right,
                                    contentDesc = "Paste after",
                                    onClick = onPasteAfter
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun FrameMenuAction(
        label: String,
        iconRes: Int,
        contentDesc: String,
        textColor: Color = LocalAppPalette.current.textPrimary,
        tintIcon: Boolean = true,
        enabled: Boolean = true,
        onClick: () -> Unit
    ) {
        Column(
            modifier = Modifier
                .width(50.dp)
                .height(48.dp)
                .clip(RoundedCornerShape(10.dp))
                .alpha(if (enabled) 1f else 0.38f)
                .clickable(enabled = enabled, onClick = onClick)
                .semantics { contentDescription = contentDesc },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Image(
                painter = painterResource(iconRes),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                colorFilter = if (tintIcon) ColorFilter.tint(textColor) else null
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = label,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = textColor,
                maxLines = 1,
                softWrap = false
            )
        }
    }

    @Composable
    private fun GridCanvas(
        project: MusicProject,
        layers: List<ProjectLayer>,
        activeLayerIndex: Int,
        outgoingStrokes: List<ProjectStroke>,
        outgoingAlpha: Float,
        incomingAlpha: Float,
        fadeInCells: Set<Int>,
        fadeInAlpha: Float,
        frameIndex: Int,
        playheadStep: Float,
        liveCells: Set<Int>,
        livePath: List<Offset>,
        onStrokeStart: () -> Unit,
        onLiveChange: (Set<Int>, List<Offset>) -> Unit,
        onCellsPainted: (Set<Int>, List<Pair<Float, Float>>) -> Unit,
        onAdvanceFrame: () -> Unit,
        modifier: Modifier = Modifier
    ) {
        val currentOnStrokeStart by rememberUpdatedState(onStrokeStart)
        val currentOnLiveChange by rememberUpdatedState(onLiveChange)
        val currentOnCellsPainted by rememberUpdatedState(onCellsPainted)
        val currentOnAdvanceFrame by rememberUpdatedState(onAdvanceFrame)
        val outgoingCellColors = remember(outgoingStrokes, instrumentOptions) {
            if (outgoingStrokes.isEmpty()) emptyMap()
            else buildMap<Int, Color> {
                outgoingStrokes.forEach { stroke ->
                    if (stroke.tool == "TRUE_FREE_DRAW") return@forEach
                    val color = strokeColorFor(stroke)
                    stroke.cells.forEach { put(it, color) }
                }
            }
        }
        val cellColors = remember(layers, activeLayerIndex, instrumentOptions, liveCells) {
            val colors = mutableMapOf<Int, Color>()
            layers.forEachIndexed { layerIdx, layer ->
                if (!layer.visible) return@forEachIndexed
                val layerAlpha = if (layerIdx == activeLayerIndex) 1f else 0.35f
                layer.strokes.forEach { stroke ->
                    if (stroke.tool == "TRUE_FREE_DRAW") return@forEach
                    val color = strokeColorFor(stroke).let { it.copy(alpha = it.alpha * layerAlpha) }
                    stroke.cells.forEach { colors[it] = color }
                }
            }
            // Live brush feedback (§3.5): cells picked up so far, in the brush colour.
            if (liveCells.isNotEmpty() && project.selectedTool == "BRUSH") {
                val live = strokeColorFor(ProjectStroke(project.selectedInstrument, "BRUSH", emptyList(), emptyList()))
                liveCells.forEach { cell -> colors[cell] = live }
            }
            colors
        }
        val palette = LocalAppPalette.current
        Canvas(
            modifier = modifier
                .semantics { contentDescription = "note grid" }
                .background(palette.gridBackground)
                .pointerInput(project.selectedTool, project.selectedInstrument, project.steps, project.rows, brushType, brushSize) {
                    awaitEachGesture {
                        val tracker = CrossFrameStrokeTracker(project.steps, project.rows)
                        val path = mutableListOf<Offset>()
                        val isBrush = project.selectedTool == "BRUSH"
                        try {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            currentOnStrokeStart()
                            fun collect(position: Offset) {
                                if (position.x < 0f || position.y < 0f || position.x >= size.width || position.y >= size.height) return
                                val normX = (position.x / size.width).coerceIn(0f, 1f)
                                val normY = (position.y / size.height).coerceIn(0f, 1f)
                                when (val result = tracker.onPoint(normX, normY, isBrush, brushSize.level)) {
                                    CrossFrameStrokeTracker.EventResult.Ignored -> return
                                    is CrossFrameStrokeTracker.EventResult.AdvanceEdge -> {
                                        // Fix 17 v2 (Opsi B): commit old frame (incl. step 23), advance
                                        // to next/new frame, and show connection cell (step 0, line L)
                                        // while keeping gesture alive with relative ratchet xRef.
                                        path.clear()
                                        currentOnCellsPainted(result.committedCells, result.committedPoints)
                                        currentOnAdvanceFrame()
                                        if (!isBrush) {
                                            currentOnLiveChange(emptySet(), emptyList())
                                        } else {
                                            when (brushType) {
                                                BrushType.FREE_DRAW -> {
                                                    val connY = ((result.connectionLine + 0.5f) / project.rows.toFloat()) * size.height
                                                    path.add(Offset(0f, connY.coerceIn(0f, size.height - 1f)))
                                                    currentOnLiveChange(emptySet(), path.toList())
                                                }
                                                BrushType.BLOCK -> {
                                                    currentOnLiveChange(tracker.cellsForLive.toSet(), emptyList())
                                                }
                                            }
                                        }
                                    }
                                    is CrossFrameStrokeTracker.EventResult.Draw -> {
                                        if (isBrush) {
                                            when (brushType) {
                                                BrushType.FREE_DRAW -> {
                                                    val liveX = if (tracker.relativeMode) {
                                                        ((normX - tracker.xRef).coerceIn(0f, 1f) * size.width)
                                                    } else {
                                                        position.x
                                                    }
                                                    path.add(Offset(
                                                        liveX.coerceIn(0f, size.width - 1f),
                                                        position.y.coerceIn(0f, size.height - 1f)
                                                    ))
                                                    currentOnLiveChange(emptySet(), path.toList())
                                                }
                                                BrushType.BLOCK -> {
                                                    currentOnLiveChange(tracker.cellsForLive.toSet(), emptyList())
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            collect(down.position)
                            down.consume()
                            do {
                                val event = awaitPointerEvent()
                                event.changes.forEach { change ->
                                    if (change.pressed) collect(change.position)
                                    change.consume()
                                }
                            } while (event.changes.any { it.pressed })
                            // Finger lifted: commit any cells painted on the active frame.
                            if (tracker.paintedCells.isNotEmpty()) {
                                currentOnCellsPainted(tracker.paintedCells.toSet(), tracker.points.toList())
                            }
                        } finally {
                            currentOnLiveChange(emptySet(), emptyList())
                        }
                    }
                }
        ) {
            val cellWidth: Float = size.width / project.steps.toFloat()
            val cellHeight: Float = size.height / project.rows.toFloat()
            if (playheadStep >= 0f && playheadStep < project.steps.toFloat()) {
                val playX = playheadXForStep(playheadStep, size.width, project.steps)
                drawRect(Color(0x183A9D7A), topLeft = Offset(playX, 0f), size = Size(cellWidth, size.height))
            }
            if (outgoingAlpha > 0f && outgoingCellColors.isNotEmpty()) {
                outgoingCellColors.forEach { (cell, color) ->
                    val row = cell / project.steps
                    val step = cell % project.steps
                    if (row in 0 until project.rows && step in 0 until project.steps) {
                        drawRect(
                            color.copy(alpha = color.alpha * outgoingAlpha),
                            topLeft = Offset(step.toFloat() * cellWidth + 1f, row.toFloat() * cellHeight + 1f),
                            size = Size((cellWidth - 2f).coerceAtLeast(1f), (cellHeight - 2f).coerceAtLeast(1f))
                        )
                    }
                }
            }
            cellColors.forEach { (cell, color) ->
                val row = cell / project.steps
                val step = cell % project.steps
                if (row in 0 until project.rows && step in 0 until project.steps) {
                    val cellAlpha = if (cell in fadeInCells) incomingAlpha * fadeInAlpha else incomingAlpha
                    drawRect(
                        color.copy(alpha = color.alpha * cellAlpha),
                        topLeft = Offset(step.toFloat() * cellWidth + 1f, row.toFloat() * cellHeight + 1f),
                        size = Size((cellWidth - 2f).coerceAtLeast(1f), (cellHeight - 2f).coerceAtLeast(1f))
                    )
                }
            }
            val liveStrokeWidth = when (brushSize) {
                BrushSize.SMALL -> 3f
                BrushSize.MEDIUM -> 6f
                BrushSize.LARGE -> 10f
            }
            if (outgoingAlpha > 0f) {
                outgoingStrokes.forEach { stroke ->
                    if (stroke.tool == "TRUE_FREE_DRAW") drawFreeDrawStroke(stroke, liveStrokeWidth, outgoingAlpha)
                }
            }
            layers.forEachIndexed { layerIdx, layer ->
                if (!layer.visible) return@forEachIndexed
                val layerAlpha = if (layerIdx == activeLayerIndex) 1f else 0.35f
                layer.strokes.forEach { stroke ->
                    if (stroke.tool == "TRUE_FREE_DRAW") drawFreeDrawStroke(stroke, liveStrokeWidth, incomingAlpha * layerAlpha)
                }
            }
            drawGridLines(palette, accentBeats = true, steps = project.steps, rows = project.rows)
            if (livePath.size == 1) {
                drawCircle(palette.liveStroke, radius = liveStrokeWidth * 0.75f, center = livePath[0])
            } else if (livePath.size > 1) {
                for (i in 0 until livePath.lastIndex) {
                    drawLine(palette.liveStroke, livePath[i], livePath[i + 1], strokeWidth = liveStrokeWidth, cap = StrokeCap.Round)
                }
            }
        }
    }

    private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawFreeDrawStroke(
        stroke: ProjectStroke,
        strokeWidth: Float,
        alpha: Float = 1f
    ) {
        val pts = stroke.points
        if (pts.isEmpty()) return
        val color = strokeColorFor(stroke).let { it.copy(alpha = it.alpha * alpha) }
        if (pts.size == 1) {
            drawCircle(
                color,
                radius = strokeWidth * 0.75f,
                center = Offset(pts[0].first * size.width, pts[0].second * size.height)
            )
            return
        }
        for (i in 0 until pts.lastIndex) {
            drawLine(
                color = color,
                start = Offset(pts[i].first * size.width, pts[i].second * size.height),
                end = Offset(pts[i + 1].first * size.width, pts[i + 1].second * size.height),
                strokeWidth = strokeWidth,
                cap = StrokeCap.Round
            )
        }
    }

    private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawGridLines(
        palette: AppThemePalette,
        accentBeats: Boolean,
        steps: Int,
        rows: Int
    ) {
        val safeSteps = steps.coerceAtLeast(1)
        val verticalSpacing = size.width / safeSteps.toFloat()
        for (line in 0..safeSteps) {
            val x = line * verticalSpacing
            val strong = accentBeats && line % 4 == 0
            drawLine(
                if (strong) palette.gridBeatLine else palette.gridLine,
                Offset(x, 0f),
                Offset(x, size.height),
                strokeWidth = if (strong) 0.7f else 0.45f
            )
        }
        val safeRows = rows.coerceAtLeast(1)
        val horizontalSpacing = size.height / safeRows.toFloat()
        for (line in 0..safeRows) {
            val y = line * horizontalSpacing
            drawLine(palette.gridLine, Offset(0f, y), Offset(size.width, y), strokeWidth = 0.617f)
        }
    }

    private fun addUserSoundFont(uri: Uri) {
        try {
            val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: run {
                status = "Add SoundFont failed: cannot open file"
                return
            }
            val name = uri.lastPathSegment ?: "soundfont.sf2"
            val entry = SoundFontRegistry.addUserSoundFont(this, name, bytes)
            val file = SoundFontRegistry.fileFor(this, entry)
            val presets = Sf2Parser.parsePresets(file)
            val sfid = loadExtraSoundFont(file.absolutePath)
            if (sfid < 0) {
                status = "Added ${entry.displayName} but failed to load in synth"
                return
            }
            loadedSoundFonts[entry.id] = LoadedSoundFont(entry, sfid, presets)
            hiddenSampleNames = SoundFontRegistry.hiddenSampleNames(this)
            soundFontRevision++
            instrumentOptions = InstrumentCatalog.coreOptions() + coreExtraOptions + loadedSoundFonts.values.flatMap { l -> InstrumentCatalog.customOptions(l.entry, l.presets) }
            status = "Loaded ${entry.displayName} (${presets.size} presets)"
        } catch (error: Exception) {
            status = "Add SoundFont failed: ${error.message ?: "error"}"
        }
    }

    private fun deleteSoundFontConfigItem(item: SoundFontConfigItem) {
        if (item.isCore || item.displayName == "GeneralUser GS") return
        val entry = item.entry
        if (entry != null) {
            SoundFontRegistry.removeEntry(this, entry.id)
            loadedSoundFonts.remove(entry.id)
            soundFontRevision++
            instrumentOptions = InstrumentCatalog.coreOptions() + coreExtraOptions + loadedSoundFonts.values.flatMap { l -> InstrumentCatalog.customOptions(l.entry, l.presets) }
            val currentOption = resolveOption(project.selectedInstrument)
            if (currentOption == null || currentOption.soundFontId == entry.id) {
                project = project.copy(selectedInstrument = "SF_SOFT_KEY", updatedAt = System.currentTimeMillis())
            }
            status = "Removed ${item.displayName}; active SoundFont: GeneralUser GS"
        } else {
            SoundFontRegistry.hideSampleName(this, item.displayName)
            hiddenSampleNames = SoundFontRegistry.hiddenSampleNames(this)
            status = "Removed ${item.displayName}"
        }
    }

    private fun verifySoundFont(entry: SoundFontEntry) {
        val loaded = loadedSoundFonts[entry.id] ?: run {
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

    private fun changeProject(updated: MusicProject) {
        // Project-wide settings (BPM, key, scale, instrument, tool, ...). Per the Run 7
        // lock, Undo/Redo acts on the SELECTED FRAME's content only, so setting changes
        // are not undo entries (NOT SPECIFIED by the User; simplest consistent choice).
        if (project != updated) {
            livePlaybackBpm = updated.bpm
            project = updated.copy(updatedAt = System.currentTimeMillis())
        }
    }

    /** Applies an edit to the selected frame's active layer, recording one undo step for it. */
    private fun editSelectedFrame(updated: MusicProject) {
        val index = project.selectedFrame
        val activeLayer = project.selectedActiveLayer
        val before = activeLayer.strokes
        if (updated.selectedActiveLayerStrokes == before && updated.selectedFrame == index) {
            project = updated.copy(updatedAt = System.currentTimeMillis())
            return
        }
        frameHistory.recordEdit(index, activeLayer.id, before)
        project = updated.copy(updatedAt = System.currentTimeMillis())
    }

    private fun loadProject(loaded: MusicProject) {
        livePlaybackBpm = loaded.bpm
        project = loaded
        // History is memory-only: after loading, every frame starts empty (§3.1.5f).
        frameHistory.reset(loaded.frames.size)
    }

    private fun editCells(cells: Set<Int>, points: List<Pair<Float, Float>>) {
        if (cells.isEmpty()) return
        val activeLayer = project.selectedActiveLayer
        val before = activeLayer.strokes
        val brushToolId = brushType.toolId
        val nextStrokes = applyStrokeEdit(
            before = before,
            activeTool = project.selectedTool,
            instrument = activeLayer.instrument,
            brushToolId = brushToolId,
            cells = cells,
            points = points
        )
        if (nextStrokes == before) return
        editSelectedFrame(project.withFrameStrokes(project.selectedFrame, nextStrokes))
    }

    private fun undo() {
        val index = project.selectedFrame
        val activeLayer = project.selectedActiveLayer
        val restored = frameHistory.undo(index, activeLayer.id, activeLayer.strokes)
        if (restored == null) { status = "Undo history is empty"; return }
        project = project.withFrameStrokes(index, restored).copy(updatedAt = System.currentTimeMillis())
        status = "Undo"
    }

    private fun redo() {
        val index = project.selectedFrame
        val activeLayer = project.selectedActiveLayer
        val restored = frameHistory.redo(index, activeLayer.id, activeLayer.strokes)
        if (restored == null) { status = "Redo history is empty"; return }
        project = project.withFrameStrokes(index, restored).copy(updatedAt = System.currentTimeMillis())
        status = "Redo"
    }

    private fun clearProject() {
        // Clear affects ONLY the active layer on the selected frame and is one undoable entry.
        val activeLayer = project.selectedActiveLayer
        val before = activeLayer.strokes
        if (before.isEmpty()) return
        frameHistory.recordEdit(project.selectedFrame, activeLayer.id, before)
        project = project.withFrameStrokes(project.selectedFrame, emptyList())
            .copy(updatedAt = System.currentTimeMillis())
        status = "Cleared ${activeLayer.name} (frame ${project.selectedFrame + 1})"
    }

    private fun selectLayer(layerIndex: Int) {
        val frame = project.selectedFrameObj
        if (layerIndex !in frame.layers.indices) return
        project = project.withFrameLayers(project.selectedFrame, frame.layers, layerIndex)
            .copy(updatedAt = System.currentTimeMillis())
    }

    private fun toggleLayerVisibility(layerIndex: Int) {
        val frame = project.selectedFrameObj
        if (layerIndex !in frame.layers.indices) return
        val nextLayers = frame.layers.toMutableList()
        nextLayers[layerIndex] = nextLayers[layerIndex].copy(visible = !nextLayers[layerIndex].visible)
        project = project.withFrameLayers(project.selectedFrame, nextLayers, frame.safeActiveLayerIndex)
            .copy(updatedAt = System.currentTimeMillis())
    }

    private fun addLayer() {
        val frame = project.selectedFrameObj
        val nextLayer = ProjectLayer(
            name = "Layer ${frame.layers.size + 1}",
            instrument = project.selectedInstrument
        )
        val nextLayers = frame.layers + nextLayer
        project = project.withFrameLayers(project.selectedFrame, nextLayers, nextLayers.lastIndex)
            .copy(updatedAt = System.currentTimeMillis())
        status = "${nextLayer.name} added"
    }

    private fun deleteLayer(layerIndex: Int) {
        val frame = project.selectedFrameObj
        if (frame.layers.size <= 1 || layerIndex !in frame.layers.indices) return
        val removed = frame.layers[layerIndex]
        frameHistory.deleteLayer(project.selectedFrame, removed.id)
        val nextLayers = frame.layers.toMutableList().apply { removeAt(layerIndex) }
        val nextActive = frame.safeActiveLayerIndex.coerceIn(0, nextLayers.lastIndex)
        project = project.withFrameLayers(project.selectedFrame, nextLayers, nextActive)
            .copy(updatedAt = System.currentTimeMillis())
        status = "${removed.name} deleted"
    }

    private fun reorderLayer(fromIndex: Int, toIndex: Int) {
        val frame = project.selectedFrameObj
        if (fromIndex !in frame.layers.indices || toIndex !in frame.layers.indices || fromIndex == toIndex) return
        val nextLayers = frame.layers.toMutableList()
        val moved = nextLayers.removeAt(fromIndex)
        nextLayers.add(toIndex, moved)
        val oldActive = frame.safeActiveLayerIndex
        val nextActive = when (oldActive) {
            fromIndex -> toIndex
            in (fromIndex + 1)..toIndex -> oldActive - 1
            in toIndex until fromIndex -> oldActive + 1
            else -> oldActive
        }
        project = project.withFrameLayers(project.selectedFrame, nextLayers, nextActive)
            .copy(updatedAt = System.currentTimeMillis())
    }

    /** + button (§3.3.3): adds a NEW empty frame and selects it. NOT an undo entry. */
    private fun addFrame() {
        frameHistory.addFrame()
        project = project.copy(
            frames = project.frames + ProjectFrame(),
            selectedFrame = project.frames.size,
            updatedAt = System.currentTimeMillis()
        )
        status = "Frame ${project.frames.size} added"
        // Adding during playback restarts from the same playing position with the fresh
        // frame list (NOT SPECIFIED by the User; simplest consistent behaviour).
        if (isPlaying) {
            val from = playbackFrame.coerceIn(0, project.frames.lastIndex)
            startPlayback(fromFrame = from)
        }
    }

    /** Fix 16A: auto-advance to next frame (or append new empty frame) when drawing reaches step 23. */
    private fun advanceFrameOnEdge() {
        val (nextProject, appended) = project.advanceOrAppendEmptyFrame()
        if (appended) {
            frameHistory.ensureSize(project.frames.size)
            frameHistory.addFrame()
        }
        project = nextProject.copy(updatedAt = System.currentTimeMillis())
        selectedRow = selectedRow.coerceIn(0, project.rows - 1)
        status = if (appended) {
            "Frame ${project.frames.size} added"
        } else {
            "Frame ${project.selectedFrame + 1}/${project.frames.size}"
        }
    }

    /** Fix 16B: copies all grid cells of [index] into the in-memory clipboard. */
    private fun copyFrame(index: Int) {
        if (index !in project.frames.indices) return
        copiedFrame = project.frames[index].deepCopy()
        status = "Frame copied"
        Toast.makeText(this, "Frame copied", Toast.LENGTH_SHORT).show()
    }

    /** Fix 16B: pastes the copied frame at [insertIndex] (before or after) and selects it. */
    private fun pasteFrame(insertIndex: Int) {
        val clip = copiedFrame ?: return
        frameHistory.ensureSize(project.frames.size)
        val pos = insertIndex.coerceIn(0, project.frames.size)
        frameHistory.insertFrame(pos)
        project = project.insertFrameAt(pos, clip.deepCopy()).copy(updatedAt = System.currentTimeMillis())
        selectedRow = selectedRow.coerceIn(0, project.rows - 1)
        status = "Frame pasted"
    }

    /** Fix 16B: inserts a new empty frame at [insertIndex] (before or after) and selects it. */
    private fun addFrameAt(insertIndex: Int) {
        frameHistory.ensureSize(project.frames.size)
        val pos = insertIndex.coerceIn(0, project.frames.size)
        frameHistory.insertFrame(pos)
        project = project.insertFrameAt(pos, ProjectFrame()).copy(updatedAt = System.currentTimeMillis())
        selectedRow = selectedRow.coerceIn(0, project.rows - 1)
        status = "Frame ${pos + 1} added"
    }

    /** Tap a thumbnail (§3.3.5): select that frame; while playing, jump playback to it. */
    private fun selectFrame(index: Int) {
        if (index !in project.frames.indices) return
        if (index == project.selectedFrame && !isPlaying) return
        project = project.copy(selectedFrame = index, updatedAt = System.currentTimeMillis())
        selectedRow = selectedRow.coerceIn(0, project.rows - 1)
        if (isPlaying && index != playbackFrame) {
            // §3.2.4: jump IMMEDIATELY to step 0 of the tapped frame, keep auto-advancing.
            playbackJumpFrame = index
            status = "Playing frame ${index + 1}/${project.frames.size}"
        } else if (!isPlaying) {
            status = "Frame ${index + 1}/${project.frames.size}"
        }
    }

    /**
     * Long-press "Delete frame" confirmed (§3.3.8): removes the frame, discards only its
     * history, renumbers 1..N, and moves the selection to the previous frame when the
     * deleted frame was the selected one (frame 1 if the first frame was deleted); a
     * selection before the deleted frame keeps pointing at the same frame. Not undoable.
     * The last remaining frame is never deleted.
     */
    private fun deleteFrame(index: Int) {
        if (index !in project.frames.indices || project.frames.size <= 1) return
        val nextFrames = project.frames.filterIndexed { i, _ -> i != index }
        val nextSelection = when {
            index < project.selectedFrame -> project.selectedFrame - 1
            index == project.selectedFrame -> (index - 1).coerceAtLeast(0)
            else -> project.selectedFrame
        }.coerceIn(0, nextFrames.lastIndex)
        frameHistory.deleteFrame(index)
        project = project.copy(
            frames = nextFrames,
            selectedFrame = nextSelection,
            updatedAt = System.currentTimeMillis()
        )
        status = "Frame deleted, ${nextFrames.size} frame(s) left"
        // §3.3.8d: if playback was running it continues from step 0 of the new selected frame.
        if (isPlaying) {
            startPlayback(fromFrame = project.selectedFrame)
        }
    }

    private fun saveProject() {
        val directory = File(filesDir, "projects")
        if (!directory.exists() && !directory.mkdirs()) { status = "Error: Could not create project storage"; return }
        val safeId = project.id.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.take(64).ifBlank { "project-${System.currentTimeMillis()}" }
        try {
            File(directory, "$safeId.json").writeText(project.toJson())
            status = "Saved privately in app storage"
        } catch (error: IOException) {
            status = "Save failed: ${error.message ?: "storage error"}"
        }
    }

    private fun savedProjects(): List<MusicProject> {
        val directory = File(filesDir, "projects")
        val files = directory.listFiles { file -> file.isFile && file.extension.equals("json", ignoreCase = true) } ?: return emptyList()
        return files.sortedByDescending { it.lastModified() }.mapNotNull { file ->
            try { MusicProject.fromJson(file.readText()) } catch (_: Exception) { null }
        }
    }

    /**
     * Plays the frame sequence (§3.2): starts at [fromFrame] (default: the selected
     * frame), auto-advances frame by frame, and with Loop ON wraps to frame 1 after the
     * last frame while Loop OFF stops there ("Playback stopped"). A tap on another
     * thumbnail while playing sets [playbackJumpFrame] and the thread jumps to step 0 of
     * that frame immediately (§3.2.4).
     */
    private fun startPlayback(fromFrame: Int = project.selectedFrame) {
        stopPlayback()
        if (playbackThread?.isAlive == true) { status = "Playback is still stopping"; return }
        val snapshot = project
        livePlaybackBpm = snapshot.bpm
        loopPlaybackEnabled = loopPlayback
        val generation = ++playbackGeneration
        val sampleRate = 44100
        val minBuffer = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        val initialFramesPerStep = framesPerStepForBpm(sampleRate, snapshot.bpm)
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(sampleRate).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
            .setBufferSizeInBytes(maxOf(minBuffer, initialFramesPerStep * 8))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        track.setVolume(volume)
        playbackTrack = track
        isPlaying = true
        playbackJumpFrame = -1
        var frameIndex = fromFrame.coerceIn(0, snapshot.frames.lastIndex)
        playbackFrame = frameIndex
        status = "Playing frame ${frameIndex + 1}/${snapshot.frames.size} at ${snapshot.bpm} BPM"
        track.play()
        playbackThread = thread(name = "opendrawmusic-sequencer") {
            var failure: String? = null
            resetPlaybackSynth()
            val channelMap = linkedMapOf<String, Int>()
            var heldNotes = emptySet<SequencerNoteKey>()
            try {
                var step = 0
                while (playbackGeneration == generation) {
                    val jump = playbackJumpFrame
                    if (jump >= 0) {
                        playbackJumpFrame = -1
                        frameIndex = jump.coerceIn(0, snapshot.frames.lastIndex)
                        step = 0
                        val activeBpm = livePlaybackBpm
                        runOnUiThread {
                            if (playbackGeneration == generation) {
                                playbackFrame = frameIndex
                                status = "Playing frame ${frameIndex + 1}/${snapshot.frames.size} at $activeBpm BPM"
                            }
                        }
                    }
                    if (step >= snapshot.steps) {
                        step = 0
                        frameIndex++
                        if (frameIndex >= snapshot.frames.size) {
                            // Loop applies to the WHOLE sequence (§3.2.3).
                            if (loopPlaybackEnabled) frameIndex = 0 else break
                        }
                        val shownFrame = frameIndex
                        val activeBpm = livePlaybackBpm
                        runOnUiThread {
                            if (playbackGeneration == generation) {
                                playbackFrame = shownFrame
                                status = "Playing frame ${shownFrame + 1}/${snapshot.frames.size} at $activeBpm BPM"
                            }
                        }
                    }
                    val stepFrames = framesPerStepForBpm(sampleRate, livePlaybackBpm)
                    val (pcm, nextHeld) = renderSeamlessStep(
                        snapshot = snapshot,
                        strokes = snapshot.frames[frameIndex].strokes,
                        step = step,
                        frames = stepFrames,
                        currentlyHeld = heldNotes,
                        channelMap = channelMap
                    )
                    heldNotes = nextHeld
                    var written = 0
                    while (written < pcm.size && playbackGeneration == generation) {
                        val count = track.write(pcm, written, pcm.size - written)
                        if (count <= 0) { failure = "Audio output failed ($count)"; break }
                        written += count
                    }
                    if (failure != null) break
                    val shownStep = step
                    playStepIndex = shownStep
                    playStepStartNs = System.nanoTime()
                    playStepDurationNs = stepFrames.toLong() * 1_000_000_000L / sampleRate.toLong()
                    runOnUiThread { if (playbackGeneration == generation) playColumn = shownStep }
                    step++
                }
            } catch (error: IllegalStateException) {
                failure = "Playback failed: ${error.message ?: "synthesizer error"}"
            } finally {
                resetPlaybackSynth()
                track.stop()
                track.release()
                runOnUiThread {
                    if (playbackTrack === track) {
                        playbackTrack = null
                        isPlaying = false
                        playColumn = -1
                        playStepIndex = -1
                        playheadStepPosition = -1f
                        playbackFrame = -1
                        status = failure ?: "Playback stopped"
                    }
                }
            }
        }
    }

    private fun stopPlayback() {
        if (isPlaying) {
            playbackGeneration++
            isPlaying = false
            status = "Stopping playback"
        }
        val activeThread = playbackThread
        if (activeThread != null && activeThread !== Thread.currentThread() && activeThread.isAlive) {
            activeThread.join(1000)
        }
        if (activeThread?.isAlive != true) {
            playbackThread = null
            playColumn = -1
            playStepIndex = -1
            playheadStepPosition = -1f
            playbackFrame = -1
        }
    }

    private fun channelForInstrument(instrumentId: String, channelMap: MutableMap<String, Int>): Int {
        return channelMap.getOrPut(instrumentId) { channelMap.size % 16 }
    }

    private fun renderSeamlessStep(
        snapshot: MusicProject,
        strokes: List<ProjectStroke>,
        step: Int,
        frames: Int,
        currentlyHeld: Set<SequencerNoteKey>,
        channelMap: MutableMap<String, Int>,
        gain: Float = 1f
    ): Pair<ShortArray, Set<SequencerNoteKey>> {
        val activeNow = SequencerScheduler.activeNotesAtStep(snapshot, strokes, step)
        val diff = SequencerScheduler.diffStep(currentlyHeld, activeNow)

        val offCh = IntArray(diff.noteOffs.size)
        val offMidi = IntArray(diff.noteOffs.size)
        diff.noteOffs.forEachIndexed { idx, key ->
            offCh[idx] = channelForInstrument(key.instrumentId, channelMap)
            offMidi[idx] = key.midi
        }

        val onChList = mutableListOf<Int>()
        val onMidiList = mutableListOf<Int>()
        val onSfidList = mutableListOf<Int>()
        val onBankList = mutableListOf<Int>()
        val onProgList = mutableListOf<Int>()
        diff.noteOns.forEach { key ->
            val option = resolveOption(key.instrumentId) ?: return@forEach
            onChList.add(channelForInstrument(key.instrumentId, channelMap))
            onMidiList.add(key.midi)
            onSfidList.add(sfidFor(option))
            onBankList.add(option.bank)
            onProgList.add(option.program)
        }

        val output = ShortArray(frames * 2)
        val count = renderSequencerStep(
            noteOffChannels = offCh,
            noteOffMidis = offMidi,
            noteOnChannels = onChList.toIntArray(),
            noteOnMidis = onMidiList.toIntArray(),
            noteOnSfids = onSfidList.toIntArray(),
            noteOnBanks = onBankList.toIntArray(),
            noteOnPrograms = onProgList.toIntArray(),
            frames = frames,
            gain = gain,
            output = output
        )
        if (count <= 0) throw IllegalStateException("renderSequencerStep failed")
        return output to diff.nextHeld
    }

    private fun renderStep(snapshot: MusicProject, strokes: List<ProjectStroke>, step: Int, frames: Int, sampleRate: Int, gain: Float = 1f): ShortArray {
        val output = ShortArray(frames * 2)
        val notesByInstrument = linkedMapOf<InstrumentOption, MutableList<Int>>()
        strokes.forEach { stroke ->
            val option = resolveOption(stroke.instrument) ?: return@forEach
            stroke.cells.forEach { cell ->
                if (cell % snapshot.steps == step) {
                    val lineIndex = cell / snapshot.steps
                    val note = midiForLine(lineIndex + 1, snapshot.rootMidi, snapshot.scale, snapshot.rows)
                    if (note != null) notesByInstrument.getOrPut(option) { mutableListOf() }.add(note)
                }
            }
        }
        val seconds = frames.toFloat() / sampleRate.toFloat()
        notesByInstrument.forEach { (option, notes) ->
            val rendered = ShortArray(frames * 2)
            val sfid = sfidFor(option)
            val count = renderChord(notes.distinct().toIntArray(), seconds, sfid, option.bank, option.program, gain, rendered)
            if (count <= 0) throw IllegalStateException("render failed for ${option.name}")
            for (i in 0 until minOf(count, output.size)) {
                output[i] = (output[i].toInt() + rendered[i].toInt()).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }
        }
        return output
    }

    private fun playTestNote() {
        stopPlayback()
        if (playbackThread?.isAlive == true) { status = "Playback is still stopping"; return }
        val option = resolveOption(project.selectedInstrument) ?: resolveOption("SF_SOFT_KEY")
        status = "Rendering test note"
        thread(name = "opendrawmusic-test-note") {
            val samples = ShortArray(44100 * 2)
            val sfid = option?.let { sfidFor(it) } ?: -1
            val bank = option?.bank ?: 0
            val program = option?.program ?: 4
            val count = renderChord(intArrayOf(60), 1.0f, sfid, bank, program, 1.0f, samples)
            if (count <= 0) { runOnUiThread { status = "Error: test note render failed" }; return@thread }
            val track = createAudioTrack(count * 2)
            track.setVolume(volume)
            testTrack = track
            track.play()
            val written = track.write(samples, 0, count)
            track.stop()
            track.release()
            testTrack = null
            runOnUiThread { status = if (written == count) "Test note complete" else "Test note audio write failed ($written)" }
        }
    }

    private fun exportWav() {
        stopPlayback()
        if (playbackThread?.isAlive == true) { status = "Playback is still stopping"; return }
        val snapshot = project
        val exportVolume = volume
        status = "Rendering WAV"
        thread(name = "opendrawmusic-wav-export") {
            val sampleRate = 44100
            val framesPerStep = framesPerStepForBpm(sampleRate, snapshot.bpm)
            // Full-song export (§3.2.5): every frame in order, single pass, Loop ignored.
            val totalSteps = snapshot.steps * snapshot.frames.size
            val pcm = ShortArray(framesPerStep * totalSteps * 2)
            try {
                resetPlaybackSynth()
                val channelMap = linkedMapOf<String, Int>()
                var heldNotes = emptySet<SequencerNoteKey>()
                snapshot.frames.forEachIndexed { frameIndex, frame ->
                    for (step in 0 until snapshot.steps) {
                        val (rendered, nextHeld) = renderSeamlessStep(
                            snapshot = snapshot,
                            strokes = frame.strokes,
                            step = step,
                            frames = framesPerStep,
                            currentlyHeld = heldNotes,
                            channelMap = channelMap,
                            gain = exportVolume
                        )
                        heldNotes = nextHeld
                        rendered.copyInto(pcm, (frameIndex * snapshot.steps + step) * framesPerStep * 2)
                    }
                }
            } catch (error: IllegalStateException) {
                runOnUiThread { status = "WAV export failed: ${error.message ?: "synthesizer error"}" }
                return@thread
            } finally {
                resetPlaybackSynth()
            }
            val wav = WavExporter.export(pcm, sampleRate)
            runOnUiThread {
                pendingExport = wav
                status = "Choose a location for the WAV file ($totalSteps steps, ${snapshot.frames.size} frames)"
                createExport.launch("${snapshot.title.sanitizedFileName()}.wav")
            }
        }
    }

    private fun exportMidi() {
        try {
            val bytes = MidiExporter.export(project) { id -> resolveBankProgram(id) }
            pendingExport = bytes
            status = "Choose a location for the MIDI file (${project.frames.size} frames, ${project.steps * project.frames.size} steps)"
            createExport.launch("${project.title.sanitizedFileName()}.mid")
        } catch (error: IllegalArgumentException) {
            status = "MIDI export failed: ${error.message ?: "unsupported project"}"
        }
    }

    private fun writeExport(uri: Uri) {
        val bytes = pendingExport ?: run { status = "Export failed: no pending output"; return }
        try {
            val output = contentResolver.openOutputStream(uri) ?: run { status = "Export failed: destination could not be opened"; return }
            output.use { it.write(bytes) }
            status = "Export complete (${bytes.size} bytes)"
        } catch (error: IOException) {
            status = "Export failed: ${error.message ?: "I/O error"}"
        } finally {
            pendingExport = null
        }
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
        try {
            val json = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: run { status = "Import failed: file could not be opened"; return }
            val imported = MusicProject.fromJson(json)
            project = imported.copy(id = "import-${System.currentTimeMillis()}")
            frameHistory.reset(project.frames.size)
            status = "Imported ${project.title}"
        } catch (error: IOException) {
            status = "Import failed: ${error.message ?: "I/O error"}"
        } catch (error: JSONException) {
            status = "Import failed: invalid project JSON (${error.message ?: "parse error"})"
        }
    }

    private fun importMidiFromUri(uri: Uri) {
        try {
            val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: run { status = "MIDI import failed: file could not be opened"; return }
            val rawName = uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.')?.trim().orEmpty()
            val title = rawName.ifBlank { "Imported MIDI" }
            val result = MidiImporter.import(bytes, title = title, instrumentOptions = instrumentOptions)
            loadProject(result.project)
            status = if (result.skippedNotes > 0) {
                "Imported ${result.importedNotes} notes (${result.skippedNotes} out of range skipped)"
            } else {
                "Imported ${result.importedNotes} notes (${result.project.frames.size} frames)"
            }
        } catch (error: IOException) {
            status = "MIDI import failed: ${error.message ?: "I/O error"}"
        } catch (error: IllegalArgumentException) {
            status = "MIDI import failed: ${error.message ?: "invalid MIDI file"}"
        }
    }

    private fun importMidiAsLayerFromUri(uri: Uri) {
        try {
            val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: run { status = "MIDI layer import failed: file could not be opened"; return }
            val result = MidiImporter.importAsLayers(bytes, project = project, instrumentOptions = instrumentOptions)
            val nextFrames = project.frames.toMutableList()
            while (nextFrames.size < result.requiredFrameCount) {
                nextFrames.add(ProjectFrame())
            }
            frameHistory.ensureSize(nextFrames.size)
            for ((frameIdx, importedLayer) in result.layersByFrame) {
                val frame = nextFrames[frameIdx]
                val nextLayers = frame.layers + importedLayer.copy(name = "Layer ${frame.layers.size + 1}")
                val nextActive = if (frameIdx == project.selectedFrame) nextLayers.lastIndex else frame.safeActiveLayerIndex
                nextFrames[frameIdx] = ProjectFrame(layers = nextLayers, activeLayerIndex = nextActive)
            }
            val startFrameActiveInst = nextFrames[project.selectedFrame].activeLayer.instrument
            project = project.copy(
                frames = nextFrames,
                selectedInstrument = startFrameActiveInst,
                updatedAt = System.currentTimeMillis()
            )
            status = if (result.skippedNotes > 0) {
                "Imported MIDI layer: ${result.importedNotes} notes (${result.skippedNotes} out of range skipped)"
            } else {
                "Imported MIDI layer: ${result.importedNotes} notes across ${result.layersByFrame.size} frame(s)"
            }
        } catch (error: IOException) {
            status = "MIDI layer import failed: ${error.message ?: "I/O error"}"
        } catch (error: IllegalArgumentException) {
            status = "MIDI layer import failed: ${error.message ?: "invalid MIDI file"}"
        }
    }

    private fun copyAsset(name: String, force: Boolean = false): String {
        val target = File(filesDir, name)
        target.parentFile?.mkdirs()
        if (force || !target.exists()) {
            assets.open(name).use { input -> target.outputStream().use { output -> input.copyTo(output) } }
        }
        return target.absolutePath
    }

    private fun String.sanitizedFileName(): String =
        filter { it.isLetterOrDigit() || it == '-' || it == '_' }.take(40).ifBlank { "project" }
}
