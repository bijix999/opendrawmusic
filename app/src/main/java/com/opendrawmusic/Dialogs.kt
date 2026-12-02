package com.opendrawmusic

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties

/** Shared horizontal purple slider used by TempoPopup and SettingsPopup. */
@Composable
internal fun PurpleSlider(
    fraction: Float,
    trackWidth: Dp,
    contentDesc: String?,
    showEndpointDot: Boolean = false,
    onFractionChange: (Float) -> Unit
) {
    val palette = LocalAppPalette.current
    val activeFraction = fraction.coerceIn(0f, 1f)
    Box(
        modifier = Modifier
            .size(trackWidth, 24.dp)
            .let { mod -> if (contentDesc != null) mod.semantics { contentDescription = contentDesc } else mod }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    onFractionChange((down.position.x / size.width.toFloat()).coerceIn(0f, 1f))
                    down.consume()
                    do {
                        val ev = awaitPointerEvent()
                        ev.changes.forEach { ch ->
                            if (ch.pressed) onFractionChange((ch.position.x / size.width.toFloat()).coerceIn(0f, 1f))
                            ch.consume()
                        }
                    } while (ev.changes.any { it.pressed })
                }
            }
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(if (palette.isDark) palette.secondaryContainer else Color(0xFFE8DEF8))
        )
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .width(trackWidth * activeFraction)
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(palette.primary)
        )
        if (showEndpointDot) {
            Image(
                painterResource(R.drawable.ic_volume_endpoint),
                contentDescription = null,
                modifier = Modifier.align(Alignment.CenterEnd).size(5.dp),
                colorFilter = if (palette.isDark) ColorFilter.tint(palette.primaryText) else null
            )
        }
        Box(
            modifier = Modifier
                .offset(x = (trackWidth * activeFraction - 4.dp).coerceIn(0.dp, trackWidth - 8.dp))
                .size(8.dp, 24.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(palette.primary)
        )
    }
}

internal fun stepBackInstrumentPicker(activeCategory: String?): Pair<String?, Boolean> =
    if (activeCategory != null) null to false else null to true

@Composable
internal fun InstrumentPickerDialog(
    coreOptions: List<InstrumentOption>,
    additionalOptions: List<InstrumentOption>,
    selected: String,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit
) {
    val palette = LocalAppPalette.current
    var activeCategory by remember { mutableStateOf<String?>(null) }
    var showAdditional by remember { mutableStateOf(false) }
    val activeOptions = if (showAdditional) additionalOptions else coreOptions
    val grouped = remember(activeOptions) { activeOptions.groupBy { it.group } }
    val handleBack: () -> Unit = {
        val (nextCategory, shouldDismiss) = stepBackInstrumentPicker(activeCategory)
        activeCategory = nextCategory
        if (shouldDismiss) onDismiss()
    }
    Dialog(
        onDismissRequest = handleBack,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true
        )
    ) {
        Surface(
            modifier = Modifier
                .padding(horizontal = 12.dp, vertical = 24.dp)
                .widthIn(max = 312.dp)
                .fillMaxWidth()
                .heightIn(max = 672.dp),
            shape = RoundedCornerShape(12.dp),
            color = if (palette.isDark) palette.surface else palette.background,
            border = BorderStroke(1.dp, palette.border),
            shadowElevation = 4.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 7.dp, vertical = 11.dp)
            ) {
                val currentCategory = activeCategory
                if (currentCategory == null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .padding(end = 5.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .semantics { contentDescription = "Back" }
                                .clickable(onClick = handleBack),
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                painter = painterResource(R.drawable.ic_chevron_back),
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                                colorFilter = ColorFilter.tint(palette.textPrimary, BlendMode.SrcIn)
                            )
                        }
                        Text(
                            text = if (showAdditional) "Additional Loaded Instrument" else "Instrument",
                            style = TextStyle(
                                fontWeight = FontWeight.Bold,
                                fontSize = if (showAdditional) 16.sp else 20.sp,
                                color = palette.textPrimary
                            ),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(end = 6.dp)
                        )
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    if (showAdditional) palette.primary.copy(alpha = 0.16f) else Color.Transparent
                                )
                                .semantics {
                                    contentDescription = if (showAdditional) {
                                        "Switch ke Instrument"
                                    } else {
                                        "Switch ke Additional Loaded Instrument"
                                    }
                                }
                                .clickable {
                                    showAdditional = !showAdditional
                                    activeCategory = null
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                painter = painterResource(R.drawable.ic_switch_soundfont),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                colorFilter = ColorFilter.tint(
                                    if (showAdditional) palette.primaryText else palette.textPrimary,
                                    BlendMode.SrcIn
                                )
                            )
                        }
                    }
                    if (showAdditional && additionalOptions.isEmpty()) {
                        Text(
                            text = "Belum ada soundfont tambahan dimuat",
                            fontSize = 12.sp,
                            color = palette.textSecondary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    presetCategories.forEach { group ->
                        val hex = InstrumentPalette.categoryColorHex(group) ?: "#6750A4"
                        InstrumentPickerRow(
                            label = group,
                            tileColor = Color(InstrumentPalette.parseColor(hex)),
                            iconRes = InstrumentPalette.categoryIconRes(group),
                            iconTint = InstrumentPalette.glyphColorHex(hex),
                            isSelected = false,
                            onClick = { activeCategory = group }
                        )
                    }
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = handleBack)
                            .padding(end = 5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .semantics { contentDescription = "Back" }
                                .clickable(onClick = handleBack),
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                painter = painterResource(R.drawable.ic_chevron_back),
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                                colorFilter = ColorFilter.tint(palette.textPrimary, BlendMode.SrcIn)
                            )
                        }
                        Text(
                            currentCategory,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(fontWeight = FontWeight.Bold, fontSize = 20.sp, color = palette.textPrimary),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    grouped[currentCategory].orEmpty().forEach { option ->
                        val hex = InstrumentPalette.colorHex(option.bank, option.program)
                            ?: InstrumentPalette.categoryColorHex(currentCategory)
                            ?: "#6750A4"
                        InstrumentPickerRow(
                            label = option.name,
                            tileColor = Color(InstrumentPalette.parseColor(hex)),
                            iconRes = InstrumentPalette.iconRes(option.bank, option.program),
                            iconTint = InstrumentPalette.glyphColorHex(hex),
                            isSelected = option.id == selected,
                            onClick = { onSelect(option.id) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InstrumentPickerRow(
    label: String,
    tileColor: Color,
    iconRes: Int?,
    iconTint: Color,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val palette = LocalAppPalette.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .height(36.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (isSelected) palette.selectedItemBg else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(tileColor),
            contentAlignment = Alignment.Center
        ) {
            if (iconRes != null) {
                Image(
                    painter = painterResource(iconRes),
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    colorFilter = ColorFilter.tint(iconTint, BlendMode.SrcIn)
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(
            label,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            color = if (palette.isDark) palette.textPrimary else Color(0xFF332B42)
        )
        Text("›", fontSize = 18.sp, color = palette.textSecondary)
    }
}

@Composable
internal fun PickerDialog(
    title: String,
    options: List<Pair<String, String>>,
    selected: String,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit
) {
    val palette = LocalAppPalette.current
    val modalBg = if (palette.isDark) palette.surface else palette.background
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) { detectTapGestures { onDismiss() } },
            contentAlignment = Alignment.Center
        ) {
            val config = LocalConfiguration.current
            val maxDialogH = (config.screenHeightDp - 48).coerceAtLeast(240).dp
            if (title == "Key") {
                Surface(
                    modifier = Modifier
                        .widthIn(max = (config.screenWidthDp - 24).coerceAtLeast(180).dp)
                        .width(180.dp)
                        .heightIn(max = minOf(412.dp, maxDialogH))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {},
                    shape = RoundedCornerShape(16.dp),
                    color = modalBg,
                    shadowElevation = 2.dp
                ) {
                    val keyPairs = listOf("C" to "C#", "D" to "D#", "E" to "F#", "F" to "G#", "G" to "A#", "A" to "B")
                    val pairValues = musicalKeys
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(10.dp)
                ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().height(40.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Key",
                                style = TextStyle(fontWeight = FontWeight.Bold, fontSize = 22.sp, color = palette.textPrimary),
                                modifier = Modifier.weight(1f)
                            )
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .semantics { contentDescription = "Close" }
                                    .clickable(onClick = onDismiss),
                                contentAlignment = Alignment.Center
                            ) {
                                Image(
                                    painter = painterResource(R.drawable.ic_dropdown_close),
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                    colorFilter = ColorFilter.tint(palette.textPrimary, BlendMode.SrcIn)
                                )
                            }
                        }
                        keyPairs.forEach { (left, right) ->
                            Row(modifier = Modifier.height(58.dp)) {
                                listOf(left, right).forEach { label ->
                                    val midi = pairValues.firstOrNull { it.first == label }?.second
                                    val selectedKey = midi != null && midi.toString() == selected
                                    Box(
                                        modifier = Modifier
                                            .size(80.dp, 58.dp)
                                            .clip(RoundedCornerShape(16.dp))
                                            .background(if (selectedKey) palette.selectedItemBg else Color.Transparent)
                                            .clickable { if (midi != null) onSelect(midi.toString()) },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            label,
                                            fontSize = 22.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = if (palette.isDark) palette.textPrimary else Color(0xFF29403B)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                Surface(
                    modifier = Modifier
                        .widthIn(max = (config.screenWidthDp - 24).coerceAtLeast(200).dp)
                        .width(232.dp)
                        .heightIn(max = minOf(396.dp, maxDialogH))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {},
                    shape = RoundedCornerShape(12.dp),
                    color = modalBg,
                    border = BorderStroke(1.dp, palette.border),
                    shadowElevation = 4.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 8.dp, vertical = 12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().height(40.dp).padding(start = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                title,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = TextStyle(fontWeight = FontWeight.Bold, fontSize = 20.sp, color = palette.textPrimary),
                                modifier = Modifier.weight(1f)
                            )
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .semantics { contentDescription = "Close" }
                                    .clickable(onClick = onDismiss),
                                contentAlignment = Alignment.Center
                            ) {
                                Image(
                                    painter = painterResource(R.drawable.ic_dropdown_close),
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                    colorFilter = ColorFilter.tint(palette.textPrimary, BlendMode.SrcIn)
                                )
                            }
                        }
                        options.forEach { (label, value) ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(36.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (value == selected) palette.selectedItemBg else Color.Transparent)
                                    .clickable { onSelect(value) }
                                    .padding(horizontal = 12.dp),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                Text(
                                    label,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = if (palette.isDark) palette.textPrimary else Color(0xFF332B42)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Soundfont Configuration screen (Figma frame, 400 x 408). */
@Composable
internal fun SoundFontDialog(
    items: List<SoundFontConfigItem>,
    onDismiss: () -> Unit,
    onDelete: (SoundFontConfigItem) -> Unit
) {
    val palette = LocalAppPalette.current
    val modalBg = if (palette.isDark) palette.surface else palette.background
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier
                .padding(horizontal = 12.dp)
                .widthIn(max = 400.dp)
                .fillMaxWidth()
                .heightIn(min = 408.dp, max = 650.dp),
            shape = RoundedCornerShape(20.dp),
            color = modalBg,
            shadowElevation = 6.dp
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 24.dp, top = 24.dp, end = 24.dp, bottom = 16.dp)
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(36.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painterResource(R.drawable.ic_close),
                        contentDescription = "Close",
                        modifier = Modifier.size(20.dp),
                        colorFilter = if (palette.isDark) ColorFilter.tint(palette.textPrimary) else null
                    )
                }
                Column(modifier = Modifier.fillMaxSize()) {
                    Text("Soundfont Configuration", style = TextStyle(fontWeight = FontWeight.Medium, fontSize = 20.sp, color = palette.textPrimary), modifier = Modifier.padding(end = 40.dp))
                    Spacer(Modifier.height(4.dp))
                    Text("Temporary sample library", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = palette.textSecondary)
                    Spacer(Modifier.height(16.dp))
                    Column(
                        modifier = Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items.forEach { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(64.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (palette.isDark) palette.surfaceContainer else Color(0xFFF3EDF7))
                                    .padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Image(
                                    painterResource(R.drawable.ic_soundfont),
                                    null,
                                    Modifier.size(22.dp),
                                    colorFilter = if (palette.isDark) ColorFilter.tint(palette.primaryText) else null
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.displayName, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(".sf2", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = palette.textSecondary)
                                }
                                if (!item.isCore) {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(palette.dangerContainer)
                                            .semantics { contentDescription = "Delete ${item.displayName}" }
                                            .clickable { onDelete(item) },
                                        contentAlignment = Alignment.Center
                                    ) { Image(painterResource(R.drawable.ic_trash_red), null, Modifier.size(20.dp)) }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                        Button(
                            onClick = onDismiss,
                            modifier = Modifier.width(168.dp).height(40.dp),
                            shape = RoundedCornerShape(20.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (palette.isDark) palette.secondaryContainer else Color(0xFFEADDFF),
                                contentColor = if (palette.isDark) palette.onSecondaryContainer else Color(0xFF4F378B)
                            ),
                            contentPadding = PaddingValues(0.dp)
                        ) { Text("Back to Settings", fontSize = 16.sp, fontWeight = FontWeight.Medium) }
                    }
                }
            }
        }
    }
}

/** Tempo slider popup (opened by long-pressing the BPM number in the tempo pill). */
@Composable
internal fun TempoPopup(bpm: Int, onBpmChange: (Int) -> Unit, onDismiss: () -> Unit) {
    val palette = LocalAppPalette.current
    val modalBg = if (palette.isDark) palette.surface else palette.background
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.width(320.dp).height(216.dp),
            shape = RoundedCornerShape(20.dp),
            color = modalBg,
            shadowElevation = 6.dp
        ) {
            Box(modifier = Modifier.fillMaxSize().padding(24.dp)) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(36.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painterResource(R.drawable.ic_close),
                        contentDescription = "Close",
                        modifier = Modifier.size(20.dp),
                        colorFilter = if (palette.isDark) ColorFilter.tint(palette.textPrimary) else null
                    )
                }
                Column(modifier = Modifier.fillMaxSize()) {
                    Text("Tempo", style = TextStyle(fontWeight = FontWeight.Bold, fontSize = 22.sp, color = palette.textPrimary))
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = "$bpm",
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 26.sp),
                        fontWeight = FontWeight.Medium,
                        color = palette.textPrimary
                    )
                    Spacer(Modifier.height(16.dp))
                    PurpleSlider(
                        fraction = tempoSliderFractionForBpm(bpm),
                        trackWidth = 272.dp,
                        contentDesc = "Tempo slider",
                        onFractionChange = { f -> onBpmChange(bpmFromTempoSliderFraction(f)) }
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("60", fontSize = 14.sp, fontWeight = FontWeight.Normal, color = palette.textSecondary)
                        Text("200", fontSize = 14.sp, fontWeight = FontWeight.Normal, color = palette.textSecondary)
                    }
                }
            }
        }
    }
}

/** Export popup (Figma "Export" frame, 352 x 224). */
@Composable
internal fun ExportPopup(onWav: () -> Unit, onMidi: () -> Unit, onDismiss: () -> Unit) {
    val palette = LocalAppPalette.current
    val modalBg = if (palette.isDark) palette.surface else palette.background
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.padding(horizontal = 12.dp).widthIn(max = 352.dp).fillMaxWidth().height(224.dp),
            shape = RoundedCornerShape(20.dp),
            color = modalBg,
            shadowElevation = 6.dp
        ) {
            val primaryButtonColors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = Color.White)
            Box(modifier = Modifier.fillMaxSize().padding(24.dp)) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(36.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painterResource(R.drawable.ic_close),
                        contentDescription = "Close",
                        modifier = Modifier.size(20.dp),
                        colorFilter = if (palette.isDark) ColorFilter.tint(palette.textPrimary) else null
                    )
                }
                Column(modifier = Modifier.fillMaxSize()) {
                    Text("Export", style = TextStyle(fontWeight = FontWeight.Medium, fontSize = 20.sp, color = palette.textPrimary))
                    Spacer(Modifier.height(4.dp))
                    Text("Choose a format", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = palette.textSecondary)
                    Spacer(Modifier.height(16.dp))
                    Button(
                        onClick = onWav,
                        colors = primaryButtonColors,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(24.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp)
                    ) { Text("Export to WAV", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = Color.White) }
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = onMidi,
                        colors = primaryButtonColors,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(24.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp)
                    ) { Text("Export to MIDI", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = Color.White) }
                }
            }
        }
    }
}

/** Settings popup (Figma "Settings" frame, scrollable 320 dp wide). */
@Composable
internal fun SettingsPopup(
    brushType: BrushType,
    brushSize: BrushSize,
    volume: Float,
    darkMode: Boolean,
    onBrushTypeChange: (BrushType) -> Unit,
    onBrushSizeChange: (BrushSize) -> Unit,
    onVolumeChange: (Float) -> Unit,
    onDarkModeChange: (Boolean) -> Unit,
    onImportSoundFont: () -> Unit,
    onOpenSoundFontConfig: () -> Unit,
    onOpenInfo: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalAppPalette.current
    val modalBg = if (palette.isDark) palette.surface else palette.background
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.width(320.dp).heightIn(max = 600.dp),
            shape = RoundedCornerShape(20.dp),
            color = modalBg,
            shadowElevation = 6.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Settings",
                        style = TextStyle(fontWeight = FontWeight.Medium, fontSize = 20.sp, color = palette.textPrimary)
                    )
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onDismiss),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            painterResource(R.drawable.ic_close),
                            contentDescription = "Close",
                            modifier = Modifier.size(20.dp),
                            colorFilter = if (palette.isDark) ColorFilter.tint(palette.textPrimary) else null
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onImportSoundFont)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Image(
                        painterResource(R.drawable.ic_import),
                        null,
                        Modifier.size(22.dp),
                        colorFilter = if (palette.isDark) ColorFilter.tint(palette.primaryText) else null
                    )
                    Spacer(Modifier.width(12.dp))
                    Text("Import SoundFont", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = palette.primaryText)
                }

                Spacer(Modifier.height(4.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onOpenSoundFontConfig)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Image(
                        painterResource(R.drawable.ic_configuration),
                        null,
                        Modifier.size(22.dp),
                        colorFilter = if (palette.isDark) ColorFilter.tint(palette.primaryText) else null
                    )
                    Spacer(Modifier.width(12.dp))
                    Text("Soundfont Configuration", modifier = Modifier.weight(1f), fontSize = 16.sp, fontWeight = FontWeight.Medium, color = palette.primaryText)
                    Image(
                        painterResource(R.drawable.ic_chevron),
                        null,
                        Modifier.size(16.dp),
                        colorFilter = if (palette.isDark) ColorFilter.tint(palette.primaryText) else null
                    )
                }

                Spacer(Modifier.height(12.dp))

                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                    Text("Brush type", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = palette.textPrimary)
                    Spacer(Modifier.height(12.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        BrushType.entries.forEach { option ->
                            val selected = brushType == option
                            Button(
                                onClick = { onBrushTypeChange(option) },
                                modifier = Modifier.weight(1f).height(40.dp),
                                shape = RoundedCornerShape(20.dp),
                                border = BorderStroke(1.dp, palette.primary),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (selected) palette.primary else modalBg,
                                    contentColor = if (selected) Color.White else palette.primaryText
                                )
                            ) {
                                Text(
                                    option.label,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(16.dp))

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Brush size", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = palette.textPrimary)
                        Text(brushSize.label, fontSize = 14.sp, fontWeight = FontWeight.Normal, color = palette.textPrimary)
                    }
                    Spacer(Modifier.height(8.dp))
                    PurpleSlider(
                        fraction = sliderFractionForBrushSize(brushSize),
                        trackWidth = 272.dp,
                        contentDesc = "Brush size slider",
                        showEndpointDot = true,
                        onFractionChange = { f -> onBrushSizeChange(brushSizeFromSliderFraction(f)) }
                    )

                    Spacer(Modifier.height(16.dp))

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Volume", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = palette.textPrimary)
                        Text("${(volume * 100).toInt()}%", fontSize = 14.sp, fontWeight = FontWeight.Normal, color = palette.textPrimary)
                    }
                    Spacer(Modifier.height(8.dp))
                    PurpleSlider(
                        fraction = volume,
                        trackWidth = 272.dp,
                        contentDesc = "Volume slider",
                        showEndpointDot = true,
                        onFractionChange = onVolumeChange
                    )

                    Spacer(Modifier.height(14.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onDarkModeChange(!darkMode) },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Dark mode", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = palette.textPrimary)
                        Switch(
                            checked = darkMode,
                            onCheckedChange = onDarkModeChange,
                            modifier = Modifier.semantics { contentDescription = "Dark mode switch" }
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(palette.border))
                }

                Spacer(Modifier.height(8.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onOpenInfo)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Image(
                        painterResource(R.drawable.ic_info),
                        null,
                        Modifier.size(22.dp),
                        colorFilter = if (palette.isDark) ColorFilter.tint(palette.primaryText) else null
                    )
                    Spacer(Modifier.width(12.dp))
                    Text("Info", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = palette.primaryText)
                }
            }
        }
    }
}

/** Project library screen (Figma frame, 398 x 750). */
@Composable
internal fun LibraryDialog(
    savedProjects: List<MusicProject>,
    onDismiss: () -> Unit,
    onImportMidi: (() -> Unit)? = null,
    onLoad: (MusicProject) -> Unit
) {
    val palette = LocalAppPalette.current
    val starters = remember { starterProjects() }
    var tab by remember { mutableIntStateOf(0) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 24.dp).widthIn(max = 398.dp).fillMaxWidth().heightIn(max = 750.dp),
            shape = RoundedCornerShape(36.dp),
            color = palette.surfaceContainer,
            shadowElevation = 6.dp
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 24.dp)) {
                Text(
                    "Project library",
                    style = TextStyle(fontWeight = FontWeight.Normal, fontSize = 30.sp, color = palette.textPrimary),
                    modifier = Modifier.height(36.dp)
                )
                Spacer(Modifier.height(20.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .border(1.dp, palette.textSecondary, RoundedCornerShape(22.dp))
                        .background(if (palette.isDark) palette.surface else palette.background, RoundedCornerShape(22.dp)),
                    horizontalArrangement = Arrangement.Start
                ) {
                    listOf("Starter project", "Saved project").forEachIndexed { index, label ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .clip(RoundedCornerShape(22.dp))
                                .background(if (tab == index) (if (palette.isDark) palette.secondaryContainer else Color(0xFFD0BCFF)) else Color.Transparent)
                                .clickable { tab = index }
                                .padding(horizontal = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                label,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (tab == index && palette.isDark) palette.onSecondaryContainer else palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    if (tab == 0) "Generated starter projects (${starters.size})" else "Saved projects (${savedProjects.size})",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.textSecondary
                )
                Spacer(Modifier.height(12.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                ) {
                    if (tab == 0) {
                        starters.forEach { item ->
                            Box(
                                modifier = Modifier.fillMaxWidth().height(45.dp).clickable { onLoad(item) },
                                contentAlignment = Alignment.CenterStart
                            ) {
                                Text("${item.title} · ${item.bpm} BPM", fontSize = 18.sp, fontWeight = FontWeight.Normal, color = palette.textSecondary)
                            }
                        }
                    } else {
                        savedProjects.forEach { item ->
                            Box(
                                modifier = Modifier.fillMaxWidth().height(45.dp).clickable { onLoad(item) },
                                contentAlignment = Alignment.CenterStart
                            ) {
                                Text(item.title, fontSize = 18.sp, fontWeight = FontWeight.Normal, color = palette.textSecondary)
                            }
                        }
                        if (savedProjects.isEmpty()) {
                            Text("No saved projects yet.", fontSize = 18.sp, fontWeight = FontWeight.Normal, color = palette.textSecondary)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    horizontalArrangement = if (onImportMidi != null) Arrangement.SpaceBetween else Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (onImportMidi != null) {
                        TextButton(
                            onClick = onImportMidi,
                            modifier = Modifier.height(48.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
                        ) { Text("Import MIDI", fontSize = 18.sp, fontWeight = FontWeight.Medium, color = palette.primaryText) }
                    }
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(88.dp, 48.dp),
                        contentPadding = PaddingValues(0.dp)
                    ) { Text("Close", fontSize = 18.sp, fontWeight = FontWeight.Medium, color = palette.primaryText) }
                }
            }
        }
    }
}

internal fun layerToggleLabel(activeIndex: Int, totalLayers: Int, isOpen: Boolean): String =
    "Layer ${activeIndex + 1}/$totalLayers ${if (isOpen) "\u25B4" else "\u25BE"}"

@Composable
internal fun LayerPanelPopup(
    layers: List<ProjectLayer>,
    activeLayerIndex: Int,
    steps: Int,
    rows: Int,
    brushType: BrushType,
    instrumentNameFor: (String) -> String,
    strokeColorFor: (ProjectStroke) -> Color,
    onSelectLayer: (Int) -> Unit,
    onToggleVisible: (Int) -> Unit,
    onCopyLayer: (Int) -> Unit = {},
    onRequestDelete: (Int) -> Unit,
    onReorderLayer: (Int, Int) -> Unit,
    onAddLayer: () -> Unit,
    onPasteLayer: () -> Unit = {},
    hasCopiedLayer: Boolean = false,
    onImportMidiAsLayer: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalAppPalette.current
    var copiedHighlightIndex by remember { mutableIntStateOf(-1) }
    val safeActive = activeLayerIndex.coerceIn(0, (layers.size - 1).coerceAtLeast(0))
    val activeLayer = layers.getOrNull(safeActive)
    val anyVisible = layers.any { it.visible }
    val statusText = if (!anyVisible || activeLayer == null) {
        "No Selection"
    } else {
        "Active: ${activeLayer.name} · ${instrumentNameFor(activeLayer.instrument)}"
    }
    val config = LocalConfiguration.current
    Surface(
        modifier = modifier
            .widthIn(max = (config.screenWidthDp - 16).coerceAtLeast(240).dp)
            .width(304.dp)
            .heightIn(max = minOf(360.dp, (config.screenHeightDp * 0.58f).coerceAtLeast(200f).dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {},
        shape = RoundedCornerShape(16.dp),
        color = palette.surfaceContainer,
        border = BorderStroke(1.dp, palette.border),
        shadowElevation = 6.dp
    ) {
            Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                Text(
                    statusText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.textSecondary,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    layers.forEachIndexed { index, layer ->
                        val isActive = index == safeActive
                        val currentIndex by rememberUpdatedState(index)
                        val totalLayers by rememberUpdatedState(layers.size)
                        var dragAccumulator by remember { mutableFloatStateOf(0f) }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isActive) palette.secondaryContainer else palette.surface)
                                .border(
                                    width = 1.dp,
                                    color = if (isActive) palette.primary else palette.border,
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .clickable { onSelectLayer(index) }
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Canvas(
                                modifier = Modifier
                                    .size(32.dp, 22.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(palette.gridBackground)
                                    .border(0.5.dp, palette.border, RoundedCornerShape(4.dp))
                            ) {
                                val cellW = size.width / steps.coerceAtLeast(1)
                                val cellH = size.height / rows.coerceAtLeast(1)
                                layer.strokes.forEach { stroke ->
                                    val color = strokeColorFor(stroke)
                                    if (brushType == BrushType.FREE_DRAW) {
                                        val points = strokeRenderPoints(stroke, steps, rows)
                                        if (points.size == 1) {
                                            drawCircle(
                                                color = color,
                                                radius = 1.5f,
                                                center = Offset(points[0].first * size.width, points[0].second * size.height)
                                            )
                                        } else {
                                            points.zipWithNext().forEach { (start, end) ->
                                                drawLine(
                                                    color = color,
                                                    start = Offset(start.first * size.width, start.second * size.height),
                                                    end = Offset(end.first * size.width, end.second * size.height),
                                                    strokeWidth = 1.5f,
                                                    cap = StrokeCap.Round
                                                )
                                            }
                                        }
                                    } else {
                                        stroke.cells.forEach { cell ->
                                            val line = cell / steps.coerceAtLeast(1)
                                            val step = cell % steps.coerceAtLeast(1)
                                            if (line in 0 until rows && step in 0 until steps) {
                                                drawRect(
                                                    color = color,
                                                    topLeft = Offset(step * cellW, line * cellH),
                                                    size = Size(cellW.coerceAtLeast(1f), cellH.coerceAtLeast(1f))
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            Text(
                                "${index + 1} · ${instrumentNameFor(layer.instrument)}",
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontSize = 13.sp,
                                fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (isActive && palette.isDark) palette.onSecondaryContainer else palette.textPrimary
                            )
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .clickable { onToggleVisible(index) }
                                    .semantics { contentDescription = if (layer.visible) "Hide ${layer.name}" else "Show ${layer.name}" },
                                contentAlignment = Alignment.Center
                            ) {
                                Image(
                                    painter = painterResource(
                                        if (layer.visible) R.drawable.eyes_open_layer
                                        else R.drawable.eyes_close_layer
                                    ),
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                    colorFilter = ColorFilter.tint(
                                        if (layer.visible) palette.primaryText else palette.textSecondary
                                    )
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (copiedHighlightIndex == index) palette.primary.copy(alpha = 0.18f)
                                        else Color.Transparent
                                    )
                                    .clickable {
                                        copiedHighlightIndex = index
                                        onCopyLayer(index)
                                    }
                                    .semantics { contentDescription = "Copy ${layer.name}" },
                                contentAlignment = Alignment.Center
                            ) {
                                Image(
                                    painter = painterResource(R.drawable.ic_copy),
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    colorFilter = ColorFilter.tint(
                                        if (copiedHighlightIndex == index) palette.primary else palette.textPrimary
                                    )
                                )
                            }
                            val canDelete = layers.size > 1
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .clickable(enabled = canDelete) { onRequestDelete(index) }
                                    .semantics { contentDescription = "Delete ${layer.name}" },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    "\u2715",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (canDelete) Color(0xFFB3261E) else palette.textSecondary.copy(alpha = 0.35f)
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .pointerInput(layer.id) {
                                        val rowPx = 48.dp.toPx()
                                        detectVerticalDragGestures(
                                            onDragStart = { dragAccumulator = 0f },
                                            onVerticalDrag = { change, dragAmount ->
                                                change.consume()
                                                dragAccumulator += dragAmount
                                                if (dragAccumulator > rowPx && currentIndex < totalLayers - 1) {
                                                    onReorderLayer(currentIndex, currentIndex + 1)
                                                    dragAccumulator = 0f
                                                } else if (dragAccumulator < -rowPx && currentIndex > 0) {
                                                    onReorderLayer(currentIndex, currentIndex - 1)
                                                    dragAccumulator = 0f
                                                }
                                            }
                                        )
                                    }
                                    .semantics { contentDescription = "Reorder ${layer.name}" },
                                contentAlignment = Alignment.Center
                            ) {
                                Text("\u2261", fontSize = 16.sp, color = palette.textSecondary)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = onAddLayer,
                        modifier = Modifier.size(40.dp, 36.dp),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = Color.White),
                        contentPadding = PaddingValues(0.dp)
                    ) { Text("+", fontSize = 18.sp, fontWeight = FontWeight.Medium) }
                    Button(
                        onClick = { onRequestDelete(safeActive) },
                        enabled = layers.size > 1,
                        modifier = Modifier.size(40.dp, 36.dp),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = palette.secondaryContainer, contentColor = palette.onSecondaryContainer),
                        contentPadding = PaddingValues(0.dp)
                    ) { Text("\u2212", fontSize = 18.sp, fontWeight = FontWeight.Medium) }
                    if (hasCopiedLayer) {
                        Button(
                            onClick = onPasteLayer,
                            modifier = Modifier.height(36.dp),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = palette.secondaryContainer, contentColor = palette.onSecondaryContainer),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                        ) {
                            Text("Paste", maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                    Button(
                        onClick = onImportMidiAsLayer,
                        modifier = Modifier.weight(1f).height(36.dp),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = Color.White),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                    ) {
                        Text("Import MIDI", maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
}
