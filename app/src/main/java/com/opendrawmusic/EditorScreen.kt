package com.opendrawmusic

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import kotlin.math.roundToInt

internal data class EditorUiState(
    val session: ProjectSessionState,
    val audio: AudioEngineState,
    val catalog: SoundFontCatalogSnapshot,
    val volume: Float,
    val loopPlayback: Boolean,
    val playheadStepPosition: Float,
    val picker: String?,
    val stripMenuFrame: Int,
    val pendingLayerPasteTarget: Pair<Int, Int>?,
    val confirmDeleteFrame: Int,
    val exportPopup: Boolean,
    val showTempoPopup: Boolean,
    val showLibrary: Boolean,
    val showHelp: Boolean,
    val showSoundFonts: Boolean,
    val showSettings: Boolean,
    val brushType: BrushType,
    val brushSize: BrushSize,
    val darkMode: Boolean,
    val libraryProjects: List<MusicProject>
)

internal data class EditorUiActions(
    val onUpdatePlayheadStepPosition: (Float) -> Unit,
    val onChangeProject: (MusicProject) -> Unit,
    val onLoadProject: (MusicProject) -> Unit,
    val onClearProject: () -> Unit,
    val onUndo: () -> Unit,
    val onRedo: () -> Unit,
    val onSaveProject: () -> Unit,
    val onOpenLibrary: () -> Unit,
    val onDismissLibrary: () -> Unit,
    val onOpenSettings: () -> Unit,
    val onDismissSettings: () -> Unit,
    val onOpenHelp: () -> Unit,
    val onDismissHelp: () -> Unit,
    val onOpenSoundFonts: () -> Unit,
    val onDismissSoundFonts: () -> Unit,
    val onDeleteSoundFontConfigItem: (SoundFontConfigItem) -> Unit,
    val onOpenTempoPopup: () -> Unit,
    val onDismissTempoPopup: () -> Unit,
    val onOpenExportPopup: () -> Unit,
    val onDismissExportPopup: () -> Unit,
    val onExportWav: () -> Unit,
    val onExportMidi: () -> Unit,
    val onToggleLoop: () -> Unit,
    val onOpenPicker: (String?) -> Unit,
    val onSetActiveLayerInstrument: (String) -> Unit,
    val onBrushTypeChange: (BrushType) -> Unit,
    val onBrushSizeChange: (BrushSize) -> Unit,
    val onVolumeChange: (Float) -> Unit,
    val onDarkModeChange: (Boolean) -> Unit,
    val onImportSoundFont: () -> Unit,
    val onImportMidi: () -> Unit,
    val onImportMidiAsLayer: () -> Unit,
    val onPaintCells: (Set<Int>, List<Pair<Float, Float>>) -> Unit,
    val onAdvanceFrameOnEdge: () -> Unit,
    val onSelectedRowChange: (Int) -> Unit,
    val onDrawRowPreview: (GridNoteHit, String) -> Unit,
    val onCancelDrawPreview: () -> Unit,
    val onSelectLayer: (Int) -> Unit,
    val onToggleLayerVisibility: (Int) -> Unit,
    val onAddLayer: () -> Unit,
    val onDeleteLayer: (Int) -> Unit,
    val onReorderLayer: (Int, Int) -> Unit,
    val onCopyLayer: (Int) -> Unit,
    val onPasteLayerIntoActiveFrame: () -> Unit,
    val onSetStripMenuFrame: (Int) -> Unit,
    val onSelectFrame: (Int) -> Unit,
    val onAddFrame: () -> Unit,
    val onAddFrameAt: (Int) -> Unit,
    val onCopyFrame: (Int) -> Unit,
    val onHandleFrameBarPaste: (Int, Int) -> Unit,
    val onPasteLayerAsNewFrame: (Int) -> Unit,
    val onPasteLayerIntoFrame: (Int) -> Unit,
    val onClearPendingLayerPasteTarget: () -> Unit,
    val onSetConfirmDeleteFrame: (Int) -> Unit,
    val onDeleteFrame: (Int) -> Unit,
    val onStartPlayback: () -> Unit,
    val onStopPlayback: () -> Unit,
    val onResolveInstrumentName: (String) -> String,
    val onStrokeColorFor: (ProjectStroke) -> Color,
    val onStatusMessage: (String) -> Unit
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun EditorScreen(
    state: EditorUiState,
    actions: EditorUiActions
) {
    val project = state.session.project
    val selectedRow = state.session.selectedRow
    val isPlaying = state.audio.isPlaying
    val playColumn = state.audio.playColumn
    val displayedPitch = midiForLine(selectedRow + 1, project.rootMidi, project.scale, project.rows)
    var showLayerPanel by remember { mutableStateOf(false) }
    var confirmDeleteLayerIndex by remember { mutableIntStateOf(-1) }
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

    LaunchedEffect(isPlaying) {
        if (!isPlaying) {
            if (playColumn < 0) actions.onUpdatePlayheadStepPosition(-1f)
            return@LaunchedEffect
        }
        while (isPlaying) {
            withFrameNanos { nowNs ->
                val current = state.audio
                val idx = current.playStepIndex
                val durNs = current.playStepDurationNs
                if (idx in 0 until project.steps && durNs > 0L) {
                    val elapsedMs = ((nowNs - current.playStepStartNs).coerceAtLeast(0L)) / 1_000_000.0
                    val durMs = durNs / 1_000_000.0
                    actions.onUpdatePlayheadStepPosition(
                        continuousPlayheadStep(idx, elapsedMs, durMs, project.steps)
                    )
                }
            }
        }
    }

    val palette = LocalAppPalette.current
    var rootOriginInWindow by remember { mutableStateOf(Offset.Zero) }
    var layerButtonBounds by remember { mutableStateOf(Rect.Zero) }
    BackHandler(enabled = showLayerPanel) {
        showLayerPanel = false
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .onGloballyPositioned { rootOriginInWindow = it.positionInRoot() }
    ) {
        val rootMaxWidth = maxWidth
        val rootMaxHeight = maxHeight
        val compactWidth = rootMaxWidth < 320.dp
        val horizontalPadding = if (compactWidth) 10.dp else 12.5.dp
        val contentWidth = (maxWidth - horizontalPadding * 2).coerceAtLeast(240.dp)
        val s = (contentWidth / 422.dp).coerceIn(0.70f, 1.05f)
        val primaryButtonColors = ButtonDefaults.buttonColors(
            containerColor = palette.primary,
            contentColor = Color.White
        )
        val isLandscape = isLandscapeLayout(maxWidth.value, maxHeight.value)
        val onClearFadeIn: () -> Unit = {
            if (fadeInCells.isNotEmpty()) {
                fadeInAlpha = 1f
                fadeInCells = emptySet()
            }
        }
        val onAdvanceFrame: () -> Unit = {
            fadeInCells = emptySet()
            actions.onAdvanceFrameOnEdge()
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
                        state = state,
                        actions = actions,
                        displayedPitch = displayedPitch,
                        fadeInCells = fadeInCells,
                        fadeInAlpha = fadeInAlpha,
                        onClearFadeIn = onClearFadeIn,
                        onAdvanceFrame = onAdvanceFrame,
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        readoutHeight = 28.dp,
                        showLayerPanel = showLayerPanel,
                        onToggleLayerPanel = { showLayerPanel = !showLayerPanel },
                        onLayerButtonPositioned = { bounds ->
                            layerButtonBounds = bounds.translate(-rootOriginInWindow.x, -rootOriginInWindow.y)
                        }
                    )
                    FrameStrip(state = state, actions = actions, s = 0.85f, stripHeight = 56.dp)
                }
                Column(
                    modifier = Modifier
                        .width(responsiveSideRailWidthDp(rootMaxWidth.value).dp)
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
                        project = project,
                        s = 0.8f,
                        primaryButtonColors = primaryButtonColors,
                        compact = true,
                        onChangeProject = actions.onChangeProject,
                        onClearProject = actions.onClearProject,
                        onOpenTempoPopup = actions.onOpenTempoPopup,
                        onOpenExportPopup = actions.onOpenExportPopup
                    )
                    EditorToolbarRow(
                        project = project,
                        s = 0.8f,
                        primaryButtonColors = primaryButtonColors,
                        compact = true,
                        loopPlayback = state.loopPlayback,
                        onChangeProject = actions.onChangeProject,
                        onToggleLoop = actions.onToggleLoop,
                        onOpenPicker = { actions.onOpenPicker(it) }
                    )
                    BottomRailRow(
                        canUndo = state.session.canUndo,
                        canRedo = state.session.canRedo,
                        s = 0.8f,
                        primaryButtonColors = primaryButtonColors,
                        compact = true,
                        onUndo = actions.onUndo,
                        onRedo = actions.onRedo,
                        onSaveProject = actions.onSaveProject,
                        onOpenLibrary = actions.onOpenLibrary,
                        onOpenSettings = actions.onOpenSettings
                    )
                }
            }
        } else {
            val sectionGap = responsiveSectionGapDp(maxWidth.value, maxHeight.value).dp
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
                    project = project,
                    s = s,
                    primaryButtonColors = primaryButtonColors,
                    compact = false,
                    onChangeProject = actions.onChangeProject,
                    onClearProject = actions.onClearProject,
                    onOpenTempoPopup = actions.onOpenTempoPopup,
                    onOpenExportPopup = actions.onOpenExportPopup
                )
                Spacer(Modifier.height(sectionGap))
                EditorToolbarRow(
                    project = project,
                    s = s,
                    primaryButtonColors = primaryButtonColors,
                    compact = false,
                    loopPlayback = state.loopPlayback,
                    onChangeProject = actions.onChangeProject,
                    onToggleLoop = actions.onToggleLoop,
                    onOpenPicker = { actions.onOpenPicker(it) }
                )
                Spacer(Modifier.height(sectionGap))
                EditorGridSection(
                    state = state,
                    actions = actions,
                    displayedPitch = displayedPitch,
                    fadeInCells = fadeInCells,
                    fadeInAlpha = fadeInAlpha,
                    onClearFadeIn = onClearFadeIn,
                    onAdvanceFrame = onAdvanceFrame,
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    readoutHeight = 28.dp,
                    showLayerPanel = showLayerPanel,
                    onToggleLayerPanel = { showLayerPanel = !showLayerPanel },
                    onLayerButtonPositioned = { bounds ->
                        layerButtonBounds = bounds.translate(-rootOriginInWindow.x, -rootOriginInWindow.y)
                    }
                )
                Spacer(Modifier.height(sectionGap))
                FrameStrip(state = state, actions = actions, s = s)
                Spacer(Modifier.height(sectionGap))
                BottomRailRow(
                    canUndo = state.session.canUndo,
                    canRedo = state.session.canRedo,
                    s = s,
                    primaryButtonColors = primaryButtonColors,
                    compact = false,
                    onUndo = actions.onUndo,
                    onRedo = actions.onRedo,
                    onSaveProject = actions.onSaveProject,
                    onOpenLibrary = actions.onOpenLibrary,
                    onOpenSettings = actions.onOpenSettings
                )
            }
        }

        if (showLayerPanel) {
            val density = LocalDensity.current
            val rootWidthPx = with(density) { maxWidth.toPx() }
            val rootHeightPx = with(density) { maxHeight.toPx() }
            val cardWidthPx = with(density) { 304.dp.toPx() }
            val marginPx = with(density) { 8.dp.toPx() }
            val gapPx = with(density) { 4.dp.toPx() }
            val minCardHeightPx = with(density) { 220.dp.toPx() }
            val desiredX = if (layerButtonBounds != Rect.Zero) layerButtonBounds.right - cardWidthPx else rootWidthPx - cardWidthPx - marginPx
            val offsetX = desiredX.coerceIn(marginPx, (rootWidthPx - cardWidthPx - marginPx).coerceAtLeast(marginPx)).roundToInt()
            val desiredY = if (layerButtonBounds != Rect.Zero) layerButtonBounds.bottom + gapPx else with(density) { 140.dp.toPx() }
            val offsetY = desiredY.coerceIn(marginPx, (rootHeightPx - minCardHeightPx - marginPx).coerceAtLeast(marginPx)).roundToInt()
            val frameObj = project.selectedFrameObj
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(layerButtonBounds) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val inToggle = layerButtonBounds.contains(down.position)
                            if (inToggle) {
                                val up = waitForUpOrCancellation()
                                down.consume()
                                if (up != null && layerButtonBounds.contains(up.position)) {
                                    showLayerPanel = false
                                }
                            } else {
                                down.consume()
                                waitForUpOrCancellation()?.consume()
                                showLayerPanel = false
                            }
                        }
                    }
            ) {
                LayerPanelPopup(
                    layers = frameObj.layers,
                    activeLayerIndex = frameObj.safeActiveLayerIndex,
                    steps = project.steps,
                    rows = project.rows,
                    brushType = state.brushType,
                    instrumentNameFor = actions.onResolveInstrumentName,
                    strokeColorFor = actions.onStrokeColorFor,
                    onSelectLayer = actions.onSelectLayer,
                    onToggleVisible = actions.onToggleLayerVisibility,
                    onCopyLayer = actions.onCopyLayer,
                    onRequestDelete = { confirmDeleteLayerIndex = it },
                    onReorderLayer = actions.onReorderLayer,
                    onAddLayer = actions.onAddLayer,
                    onPasteLayer = actions.onPasteLayerIntoActiveFrame,
                    hasCopiedLayer = state.session.hasCopiedLayer,
                    onImportMidiAsLayer = {
                        showLayerPanel = false
                        actions.onImportMidiAsLayer()
                    },
                    onDismiss = { showLayerPanel = false },
                    modifier = Modifier.offset { IntOffset(offsetX, offsetY) }
                )
            }
        }

        state.picker?.let { kind ->
            when (kind) {
                "instrument" -> InstrumentPickerDialog(
                    coreOptions = state.catalog.coreOptions,
                    additionalOptions = state.catalog.additionalOptions,
                    selected = project.selectedInstrument,
                    onDismiss = { actions.onOpenPicker(null) },
                    onSelect = { id ->
                        actions.onSetActiveLayerInstrument(id)
                        actions.onOpenPicker(null)
                    }
                )
                "key" -> PickerDialog(
                    "Key",
                    musicalKeys.map { it.first to it.second.toString() },
                    project.rootMidi.toString(),
                    { actions.onOpenPicker(null) }
                ) { root ->
                    actions.onChangeProject(project.copy(rootMidi = root.toInt()))
                    actions.onOpenPicker(null)
                }
                "scale" -> PickerDialog(
                    "Musical Scale",
                    musicalScales.map { it.label to it.id },
                    project.scale,
                    { actions.onOpenPicker(null) }
                ) { scale ->
                    actions.onChangeProject(project.copy(scale = scale))
                    actions.onOpenPicker(null)
                }
            }
        }

        if (state.showSettings) {
            SettingsPopup(
                brushType = state.brushType,
                brushSize = state.brushSize,
                volume = state.volume,
                darkMode = state.darkMode,
                onBrushTypeChange = actions.onBrushTypeChange,
                onBrushSizeChange = actions.onBrushSizeChange,
                onVolumeChange = actions.onVolumeChange,
                onDarkModeChange = actions.onDarkModeChange,
                onImportSoundFont = {
                    actions.onDismissSettings()
                    actions.onImportSoundFont()
                },
                onOpenSoundFontConfig = {
                    actions.onDismissSettings()
                    actions.onOpenSoundFonts()
                },
                onOpenInfo = {
                    actions.onDismissSettings()
                    actions.onOpenHelp()
                },
                onDismiss = actions.onDismissSettings
            )
        }

        if (state.showTempoPopup) {
            TempoPopup(
                bpm = project.bpm,
                onBpmChange = { nextBpm -> actions.onChangeProject(project.copy(bpm = nextBpm)) },
                onDismiss = actions.onDismissTempoPopup
            )
        }

        if (state.exportPopup) {
            ExportPopup(
                onWav = { actions.onDismissExportPopup(); actions.onExportWav() },
                onMidi = { actions.onDismissExportPopup(); actions.onExportMidi() },
                onDismiss = actions.onDismissExportPopup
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
                        actions.onDeleteLayer(targetIdx)
                    }) { Text("Delete") }
                },
                dismissButton = {
                    TextButton(onClick = { confirmDeleteLayerIndex = -1 }) { Text("Cancel") }
                }
            )
        }

        if (state.showLibrary) {
            LibraryDialog(
                savedProjects = state.libraryProjects,
                onDismiss = actions.onDismissLibrary,
                onImportMidi = {
                    actions.onDismissLibrary()
                    actions.onImportMidi()
                },
                onLoad = { selected ->
                    actions.onLoadProject(selected)
                    actions.onDismissLibrary()
                    actions.onStatusMessage("Loaded ${selected.title}")
                }
            )
        }

        if (state.showSoundFonts) {
            SoundFontDialog(
                items = state.catalog.configItems,
                onDismiss = actions.onDismissSoundFonts,
                onDelete = actions.onDeleteSoundFontConfigItem
            )
        }

        if (state.showHelp) {
            AlertDialog(
                onDismissRequest = actions.onDismissHelp,
                title = { Text("Editor notes") },
                text = {
                    Text(
                        "Grid: 32 steps by 48 pitch lines. The legacy 36-line range remains centered inside the 48-line grid. Single bundled SoundFont: GeneralUser GS v2.0.3 (merged bundle, personal use) loaded as core.sf2 with all its presets available; the 17 core instrument IDs are mapped to the same bank/program slots in GS. Extra user SoundFonts can still be added via the SoundFonts menu (stored privately in app storage)."
                    )
                },
                confirmButton = { TextButton(onClick = actions.onDismissHelp) { Text("Close") } }
            )
        }
    }
}

@Composable
private fun DropdownToolbarButton(
    label: String,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 16.sp,
    onClick: () -> Unit
) {
    val palette = LocalAppPalette.current
    val fontScale = LocalDensity.current.fontScale
    val scaledFontSize = fontScaleClampedSp(fontSize.value, fontScale, minSp = 10.5f).sp
    Button(
        onClick = onClick,
        modifier = modifier.height(40.dp),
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
            style = MaterialTheme.typography.labelMedium.copy(fontSize = scaledFontSize),
            fontWeight = FontWeight.Medium
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TopControlsRow(
    project: MusicProject,
    s: Float,
    primaryButtonColors: ButtonColors,
    compact: Boolean,
    onChangeProject: (MusicProject) -> Unit,
    onClearProject: () -> Unit,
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
                onClick = { onChangeProject(project.copy(bpm = (project.bpm - 5).coerceAtLeast(40))) },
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
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = bpmTextSize),
                    fontWeight = FontWeight.Medium,
                    color = palette.textPrimary
                )
            }
            Button(
                onClick = { onChangeProject(project.copy(bpm = (project.bpm + 5).coerceAtMost(240))) },
                modifier = Modifier.padding(end = if (compact) 6.dp else (12f * s).dp).size(stepBtnSize, stepBtnHeight),
                shape = RoundedCornerShape(14.dp),
                colors = primaryButtonColors,
                contentPadding = PaddingValues(0.dp)
            ) { Text("+", fontSize = if (compact) 15.sp else (20f * s).coerceAtLeast(16f).sp, fontWeight = FontWeight.Medium, color = Color.White) }
        }
        Button(
            onClick = onClearProject,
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
    project: MusicProject,
    s: Float,
    primaryButtonColors: ButtonColors,
    compact: Boolean,
    loopPlayback: Boolean,
    onChangeProject: (MusicProject) -> Unit,
    onToggleLoop: () -> Unit,
    onOpenPicker: (String) -> Unit
) {
    val palette = LocalAppPalette.current
    val toolButton: @Composable (Dp, Dp) -> Unit = { w, h ->
        Button(
            onClick = {
                val nextTool = if (project.selectedTool == "BRUSH") "ERASER" else "BRUSH"
                onChangeProject(project.copy(selectedTool = nextTool))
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
    state: EditorUiState,
    actions: EditorUiActions,
    displayedPitch: Int?,
    fadeInCells: Set<Int>,
    fadeInAlpha: Float,
    onClearFadeIn: () -> Unit,
    onAdvanceFrame: () -> Unit,
    modifier: Modifier = Modifier,
    readoutHeight: Dp = 28.dp,
    showLayerPanel: Boolean = false,
    onToggleLayerPanel: () -> Unit = {},
    onLayerButtonPositioned: (Rect) -> Unit = {}
) {
    val palette = LocalAppPalette.current
    val project = state.session.project
    val selectedRow = state.session.selectedRow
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
                modifier = Modifier.weight(1f, fill = false).padding(end = 8.dp),
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 0.25.sp,
                    color = palette.textPrimary
                ),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
            Box {
                Box(
                    modifier = Modifier
                        .height(26.dp)
                        .widthIn(min = 96.dp, max = 148.dp)
                        .onGloballyPositioned { onLayerButtonPositioned(it.boundsInRoot()) }
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (showLayerPanel) palette.selectedItemBg
                            else if (palette.isDark) palette.surface
                            else Color(0xFFF3EDF7)
                        )
                        .border(
                            width = if (showLayerPanel) 1.5.dp else 1.dp,
                            color = if (showLayerPanel) palette.primary else palette.border,
                            shape = RoundedCornerShape(10.dp)
                        )
                        .clickable(onClick = onToggleLayerPanel)
                        .padding(horizontal = 10.dp)
                        .semantics { contentDescription = "Layer ${activeLayerIdx + 1} of ${currentLayers.size}" },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        layerToggleLabel(activeLayerIdx, currentLayers.size, showLayerPanel),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.primaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        val displayedFrame = displayedFrameIndex(
            selectedFrame = project.selectedFrame,
            frameCount = project.frames.size,
            isPlaying = state.audio.isPlaying,
            playbackFrame = state.audio.playbackFrame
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
            state = GridCanvasState(
                project = project,
                displayedFrame = displayedFrameObj,
                isPlaying = state.audio.isPlaying || state.audio.isPlaybackAudioActive || state.audio.isOfflineSynthRenderActive,
                outgoingStrokes = outgoingStrokes,
                outgoingAlpha = crossfadeOutgoingAlpha,
                incomingAlpha = crossfadeIncomingAlpha,
                fadeInCells = fadeInCells,
                fadeInAlpha = fadeInAlpha,
                playheadStep = if (state.playheadStepPosition >= 0f) state.playheadStepPosition else state.audio.playColumn.toFloat(),
                instrumentOptions = state.catalog.allOptions,
                brushType = state.brushType,
                brushSize = state.brushSize
            ),
            callbacks = GridCanvasCallbacks(
                onStrokeStart = onClearFadeIn,
                onCellsPainted = actions.onPaintCells,
                onAdvanceFrame = onAdvanceFrame,
                onSelectedRowChange = actions.onSelectedRowChange,
                onDrawRowPreview = { hit ->
                    actions.onDrawRowPreview(hit, displayedFrameObj.activeLayer.instrument)
                },
                onCancelDrawPreview = actions.onCancelDrawPreview
            ),
            strokeColorFor = actions.onStrokeColorFor,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(14.dp))
        )
    }
}

@Composable
private fun BottomRailRow(
    canUndo: Boolean,
    canRedo: Boolean,
    s: Float,
    primaryButtonColors: ButtonColors,
    compact: Boolean,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onSaveProject: () -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val palette = LocalAppPalette.current
    val undoButton: @Composable (Modifier, Dp) -> Unit = { mod, h ->
        Button(
            onClick = onUndo,
            enabled = canUndo,
            colors = primaryButtonColors,
            modifier = mod.height(h),
            shape = RoundedCornerShape(14.dp),
            contentPadding = PaddingValues(0.dp)
        ) { Image(painterResource(R.drawable.ic_undo), null, Modifier.size(if (compact) 18.dp else 20.dp), colorFilter = ColorFilter.tint(Color.White)) }
    }
    val redoButton: @Composable (Modifier, Dp) -> Unit = { mod, h ->
        Button(
            onClick = onRedo,
            enabled = canRedo,
            colors = primaryButtonColors,
            modifier = mod.height(h),
            shape = RoundedCornerShape(14.dp),
            contentPadding = PaddingValues(0.dp)
        ) { Image(painterResource(R.drawable.ic_redo), null, Modifier.size(if (compact) 18.dp else 20.dp), colorFilter = ColorFilter.tint(Color.White)) }
    }
    val saveButton: @Composable (Modifier, Dp, TextStyle) -> Unit = { mod, h, style ->
        Button(
            onClick = onSaveProject,
            colors = primaryButtonColors,
            modifier = mod.height(h),
            shape = RoundedCornerShape(14.dp),
            contentPadding = PaddingValues(horizontal = if (compact) 6.dp else (8f * s).dp)
        ) {
            Text(
                "Save to library",
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                style = style,
                color = Color.White
            )
        }
    }
    val libraryButton: @Composable (Modifier, Dp, TextStyle) -> Unit = { mod, h, style ->
        Button(
            onClick = onOpenLibrary,
            colors = primaryButtonColors,
            modifier = mod.height(h),
            shape = RoundedCornerShape(14.dp),
            contentPadding = PaddingValues(horizontal = if (compact) 6.dp else (8f * s).dp)
        ) {
            Text(
                "Library",
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                style = style,
                color = Color.White
            )
        }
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
        val fontScale = LocalDensity.current.fontScale
        val labelStyle = MaterialTheme.typography.labelLarge.copy(
            fontSize = fontScaleClampedSp((18f * s).coerceAtLeast(13f), fontScale, minSp = 11f).sp,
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
private fun FrameStrip(
    state: EditorUiState,
    actions: EditorUiActions,
    s: Float = 1f,
    stripHeight: Dp = 70.dp
) {
    val palette = LocalAppPalette.current
    val project = state.session.project
    val isPlaying = state.audio.isPlaying
    val highlight = displayedFrameIndex(
        selectedFrame = project.selectedFrame,
        frameCount = project.frames.size,
        isPlaying = isPlaying,
        playbackFrame = state.audio.playbackFrame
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
                    steps = project.steps,
                    rows = project.rows,
                    brushType = state.brushType,
                    strokes = project.frames[index].strokes,
                    highlighted = index == highlight,
                    canDelete = canDelete,
                    hasCopiedFrame = state.session.hasCopiedContent,
                    menuExpanded = state.stripMenuFrame == index,
                    strokeColorFor = actions.onStrokeColorFor,
                    onMenuExpand = { actions.onSetStripMenuFrame(index) },
                    onMenuDismiss = { actions.onSetStripMenuFrame(-1) },
                    onClick = { actions.onSelectFrame(index) },
                    onAddBefore = {
                        actions.onSetStripMenuFrame(-1)
                        actions.onAddFrameAt(index)
                    },
                    onAddAfter = {
                        actions.onSetStripMenuFrame(-1)
                        actions.onAddFrameAt(index + 1)
                    },
                    onCopyClick = {
                        actions.onSetStripMenuFrame(-1)
                        actions.onCopyFrame(index)
                    },
                    onPasteBefore = {
                        actions.onSetStripMenuFrame(-1)
                        actions.onHandleFrameBarPaste(index, index)
                    },
                    onPasteAfter = {
                        actions.onSetStripMenuFrame(-1)
                        actions.onHandleFrameBarPaste(index, index + 1)
                    },
                    onDeleteClick = {
                        actions.onSetStripMenuFrame(-1)
                        actions.onSetConfirmDeleteFrame(index)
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
                .clickable { actions.onAddFrame() },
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
                .clickable { if (isPlaying) actions.onStopPlayback() else actions.onStartPlayback() },
            contentAlignment = Alignment.Center
        ) {
            Image(painterResource(R.drawable.ic_play), null, Modifier.size(iconSize))
        }
    }
    state.pendingLayerPasteTarget?.let { (targetFrameIdx, insertIdx) ->
        val copiedName = state.session.copiedLayerName
        if (state.session.hasCopiedLayer && copiedName != null) {
            AlertDialog(
                onDismissRequest = actions.onClearPendingLayerPasteTarget,
                title = { Text("Paste copied layer") },
                text = { Text("Choose how to paste \"$copiedName\":") },
                confirmButton = {
                    TextButton(onClick = {
                        actions.onClearPendingLayerPasteTarget()
                        actions.onPasteLayerAsNewFrame(insertIdx)
                    }) { Text("Paste as New Frame") }
                },
                dismissButton = {
                    TextButton(onClick = {
                        actions.onClearPendingLayerPasteTarget()
                        actions.onPasteLayerIntoFrame(targetFrameIdx)
                    }) { Text("Paste as Layer") }
                }
            )
        } else {
            actions.onClearPendingLayerPasteTarget()
        }
    }
    if (state.confirmDeleteFrame in project.frames.indices) {
        val target = state.confirmDeleteFrame
        AlertDialog(
            onDismissRequest = { actions.onSetConfirmDeleteFrame(-1) },
            title = { Text("Delete frame ${target + 1}?") },
            text = { Text("Removes this frame and its notes. Deleting cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    actions.onSetConfirmDeleteFrame(-1)
                    actions.onDeleteFrame(target)
                }) { Text("Delete frame") }
            },
            dismissButton = { TextButton(onClick = { actions.onSetConfirmDeleteFrame(-1) }) { Text("Cancel") } }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FrameThumbnail(
    number: Int,
    steps: Int,
    rows: Int,
    brushType: BrushType,
    strokes: List<ProjectStroke>,
    highlighted: Boolean,
    canDelete: Boolean,
    hasCopiedFrame: Boolean,
    menuExpanded: Boolean,
    strokeColorFor: (ProjectStroke) -> Color,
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
                val cellW = size.width / steps
                val cellH = size.height / rows
                strokes.forEach { stroke ->
                    if (brushType == BrushType.FREE_DRAW) {
                        drawFreeDrawStroke(
                            stroke,
                            strokeWidth = 2f,
                            strokeColorFor = strokeColorFor,
                            steps = steps,
                            rows = rows
                        )
                    } else {
                        val color = strokeColorFor(stroke)
                        stroke.cells.forEach { cell ->
                            val line = cell / steps
                            val step = cell % steps
                            if (line in 0 until rows && step in 0 until steps) {
                                drawRect(
                                    color,
                                    topLeft = Offset(step * cellW, line * cellH),
                                    size = Size(cellW.coerceAtLeast(1f), cellH.coerceAtLeast(1f))
                                )
                            }
                        }
                    }
                }
                drawGridLines(palette, accentBeats = false, steps = steps, rows = rows)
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
                    modifier = Modifier.widthIn(
                        max = (LocalConfiguration.current.screenWidthDp - 16).coerceAtLeast(220).dp
                    ),
                    shape = RoundedCornerShape(14.dp),
                    color = if (palette.isDark) palette.surface else palette.background,
                    border = BorderStroke(1.dp, palette.border),
                    shadowElevation = 6.dp
                ) {
                    Row(
                        modifier = Modifier
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 6.dp, vertical = 4.dp),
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
