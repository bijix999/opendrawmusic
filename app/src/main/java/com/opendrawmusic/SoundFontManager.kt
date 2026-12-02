package com.opendrawmusic

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

const val CORE_SOUNDFONT_ID = "core"

/** Lowest bank used for drum kits. Both 120 ("... Kit") and 128 entries are drum patches. */
const val DRUM_BANK = 120

/**
 * Core-bundle preset categories, in the original app's instrument-group order.
 * The first 16 are the General MIDI families (program / 8); the last is the drum bank.
 */
val presetCategories = listOf(
    "Piano",
    "Chromatic percussion",
    "Organ",
    "Guitar",
    "Bass",
    "Strings",
    "Ensemble",
    "Brass",
    "Reed",
    "Pipe",
    "Synth lead",
    "Synth pad",
    "Synth effects",
    "Ethnic",
    "Percussive",
    "Sound effects",
    "Drum kits"
)

/**
 * Instrument-family category for a preset taken straight from the core SoundFont.
 *
 * Derived from the preset's General MIDI family (its program / 8) plus the drum bank, so a
 * preset lands in the category it belongs to by what instrument it is. This reproduces the
 * original app's own grouping exactly: every one of the 274 entries in its
 * instrument_color_map.json falls in the group this returns for its bank/program.
 */
fun categoryForPreset(bank: Int, program: Int): String {
    if (bank >= DRUM_BANK) return "Drum kits"
    val family = program / 8
    return presetCategories[family.coerceIn(0, 15)]
}

data class SoundFontEntry(
    val id: String,
    val displayName: String,
    val fileName: String,
    val bundledAsset: String? = null
)

data class InstrumentOption(
    val id: String,
    val name: String,
    val group: String,
    val soundFontId: String,
    val bank: Int,
    val program: Int
)

data class Sf2Metadata(
    val inam: String = "",
    val iprd: String = "",
    val icmt: String = "",
    val isft: String = ""
)

data class Sf2ParseResult(
    val metadata: Sf2Metadata,
    val presets: List<SoundFontPreset>
)

data class LoadedSoundFont(
    val entry: SoundFontEntry,
    val sfid: Int,
    val presets: List<SoundFontPreset>,
    val metadata: Sf2Metadata = Sf2Metadata()
)

data class SoundFontPreset(val bank: Int, val program: Int, val name: String)

data class SoundFontConfigItem(
    val id: String,
    val displayName: String,
    val isCore: Boolean,
    val entry: SoundFontEntry? = null
)

object SoundFontRegistry {
    const val SAMPLE_LIST_PREFS = "soundfont_config"
    const val KEY_HIDDEN_SAMPLES = "hidden_sample_names"
    val defaultSampleNames = listOf("FluidR3 GM", "Arachno SoundFont")

    fun soundFontsDir(context: Context): File = File(context.filesDir, "soundfonts").apply { mkdirs() }

    fun registryFile(context: Context): File = File(context.filesDir, "soundfonts.json")

    fun hiddenSampleNames(context: Context): Set<String> {
        val prefs = context.getSharedPreferences(SAMPLE_LIST_PREFS, Context.MODE_PRIVATE)
        return prefs.getStringSet(KEY_HIDDEN_SAMPLES, emptySet())?.toSet() ?: emptySet()
    }

    fun hideSampleName(context: Context, name: String) {
        if (name == "GeneralUser GS") return
        val prefs = context.getSharedPreferences(SAMPLE_LIST_PREFS, Context.MODE_PRIVATE)
        val next = (prefs.getStringSet(KEY_HIDDEN_SAMPLES, emptySet()) ?: emptySet()).toMutableSet()
        next.add(name)
        prefs.edit().putStringSet(KEY_HIDDEN_SAMPLES, next).apply()
    }

    fun unhideSampleName(context: Context, name: String) {
        val prefs = context.getSharedPreferences(SAMPLE_LIST_PREFS, Context.MODE_PRIVATE)
        val current = prefs.getStringSet(KEY_HIDDEN_SAMPLES, emptySet()) ?: return
        if (name in current) {
            val next = current.toMutableSet().apply { remove(name) }
            prefs.edit().putStringSet(KEY_HIDDEN_SAMPLES, next).apply()
        }
    }

    fun removeEntry(context: Context, entryId: String): SoundFontEntry? {
        val entries = loadEntries(context)
        val target = entries.firstOrNull { it.id == entryId } ?: return null
        val remaining = entries.filterNot { it.id == entryId }
        saveEntries(context, remaining)
        try {
            fileFor(context, target).delete()
        } catch (_: Exception) {}
        return target
    }

    fun buildConfigItems(
        hiddenSamples: Set<String>,
        loadedEntries: List<SoundFontEntry>
    ): List<SoundFontConfigItem> {
        val items = mutableListOf<SoundFontConfigItem>()
        items += SoundFontConfigItem(
            id = CORE_SOUNDFONT_ID,
            displayName = "GeneralUser GS",
            isCore = true,
            entry = null
        )
        defaultSampleNames.filterNot { it in hiddenSamples }.forEach { sampleName ->
            items += SoundFontConfigItem(
                id = "sample:$sampleName",
                displayName = sampleName,
                isCore = false,
                entry = null
            )
        }
        loadedEntries.forEach { entry ->
            if (entry.displayName != "GeneralUser GS") {
                items += SoundFontConfigItem(
                    id = entry.id,
                    displayName = entry.displayName,
                    isCore = false,
                    entry = entry
                )
            }
        }
        return items
    }

    fun loadEntries(context: Context): MutableList<SoundFontEntry> {
        val file = registryFile(context)
        if (!file.exists()) return mutableListOf()
        return try {
            val arr = JSONArray(file.readText())
            MutableList(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                SoundFontEntry(
                    id = o.optString("id"),
                    displayName = o.optString("displayName"),
                    fileName = o.optString("fileName"),
                    bundledAsset = o.optString("bundledAsset").ifBlank { null }
                )
            }.filter { it.id.isNotBlank() && it.fileName.isNotBlank() }.toMutableList()
        } catch (_: Exception) {
            mutableListOf()
        }
    }

    fun saveEntries(context: Context, entries: List<SoundFontEntry>) {
        val arr = JSONArray()
        entries.forEach { e ->
            arr.put(
                JSONObject()
                    .put("id", e.id)
                    .put("displayName", e.displayName)
                    .put("fileName", e.fileName)
                    .put("bundledAsset", e.bundledAsset)
            )
        }
        registryFile(context).writeText(arr.toString(2))
    }

    fun ensureBundled(context: Context, assetPath: String, displayName: String): SoundFontEntry {
        val entries = loadEntries(context)
        val existing = entries.firstOrNull { it.bundledAsset == assetPath }
        if (existing != null) {
            val file = File(soundFontsDir(context), existing.fileName)
            if (!file.exists()) {
                context.assets.open(assetPath).use { input -> file.outputStream().use { input.copyTo(it) } }
            }
            return existing
        }
        val fileName = assetPath.substringAfterLast('/')
        val target = File(soundFontsDir(context), fileName)
        context.assets.open(assetPath).use { input -> target.outputStream().use { input.copyTo(it) } }
        val entry = SoundFontEntry(
            id = "bundled-" + UUID.randomUUID().toString().take(8),
            displayName = displayName,
            fileName = fileName,
            bundledAsset = assetPath
        )
        entries.add(entry)
        saveEntries(context, entries)
        return entry
    }

    fun addUserSoundFont(context: Context, sourceName: String, bytes: ByteArray): SoundFontEntry {
        val safeBase = sourceName.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[^A-Za-z0-9._() -]"), "_").ifBlank { "soundfont.sf2" }
        val finalName = if (safeBase.lowercase().endsWith(".sf2")) safeBase else "$safeBase.sf2"
        val dir = soundFontsDir(context)
        var target = File(dir, finalName)
        var n = 1
        while (target.exists()) {
            val stem = finalName.removeSuffix(".sf2")
            target = File(dir, "$stem-$n.sf2")
            n++
        }
        target.writeBytes(bytes)
        val display = target.nameWithoutExtension
        unhideSampleName(context, display)
        val entry = SoundFontEntry(id = "user-" + UUID.randomUUID().toString().take(8), displayName = display, fileName = target.name)
        val entries = loadEntries(context)
        entries.add(entry)
        saveEntries(context, entries)
        return entry
    }

    fun fileFor(context: Context, entry: SoundFontEntry): File = File(soundFontsDir(context), entry.fileName)
}

object Sf2Parser {
    fun parsePresets(file: File): List<SoundFontPreset> = parseSoundFont(file).presets

    fun parsePresets(data: ByteArray): List<SoundFontPreset> = parseSoundFont(data).presets

    fun parseSoundFont(file: File): Sf2ParseResult {
        RandomAccessFile(file, "r").use { raf ->
            val size = raf.length().toInt().coerceAtLeast(0)
            val data = ByteArray(size)
            raf.readFully(data)
            return parseSoundFont(data)
        }
    }

    fun parseSoundFont(data: ByteArray): Sf2ParseResult {
        if (data.size < 12) return Sf2ParseResult(Sf2Metadata(), emptyList())
        if (String(data, 0, 4, Charsets.US_ASCII) != "RIFF") return Sf2ParseResult(Sf2Metadata(), emptyList())
        if (String(data, 8, 4, Charsets.US_ASCII) != "sfbk") return Sf2ParseResult(Sf2Metadata(), emptyList())
        var metadata = Sf2Metadata()
        var presets: List<SoundFontPreset> = emptyList()
        var i = 12
        while (i + 8 <= data.size) {
            val cid = String(data, i, 4, Charsets.US_ASCII)
            val csize = leInt(data, i + 4)
            val ds = i + 8
            val de = (ds + csize).coerceAtMost(data.size)
            if (cid == "LIST" && ds + 4 <= de) {
                when (String(data, ds, 4, Charsets.US_ASCII)) {
                    "INFO" -> metadata = parseInfo(data, ds + 4, de)
                    "pdta" -> presets = parsePdta(data, ds + 4, de)
                }
            }
            i = ds + csize + (csize and 1)
        }
        return Sf2ParseResult(metadata, presets)
    }

    private fun parseInfo(data: ByteArray, start: Int, end: Int): Sf2Metadata {
        var inam = ""
        var iprd = ""
        var icmt = ""
        var isft = ""
        var i = start
        while (i + 8 <= end) {
            val cid = String(data, i, 4, Charsets.US_ASCII)
            val csize = leInt(data, i + 4)
            val ds = i + 8
            val de = (ds + csize).coerceAtMost(end)
            if (de > ds) {
                val raw = data.copyOfRange(ds, de)
                val nul = raw.indexOf(0)
                val text = String(raw, 0, if (nul >= 0) nul else raw.size, Charsets.ISO_8859_1).trim()
                when (cid) {
                    "INAM" -> inam = text
                    "IPRD" -> iprd = text
                    "ICMT" -> icmt = text
                    "ISFT" -> isft = text
                }
            }
            i = ds + csize + (csize and 1)
        }
        return Sf2Metadata(inam = inam, iprd = iprd, icmt = icmt, isft = isft)
    }

    private fun parsePdta(data: ByteArray, start: Int, end: Int): List<SoundFontPreset> {
        var i = start
        while (i + 8 <= end) {
            val cid = String(data, i, 4, Charsets.US_ASCII)
            val csize = leInt(data, i + 4)
            val ds = i + 8
            val de = (ds + csize).coerceAtMost(end)
            if (cid == "phdr") {
                val recSize = 38
                val count = (de - ds) / recSize
                val out = mutableListOf<SoundFontPreset>()
                for (j in 0 until count) {
                    val off = ds + j * recSize
                    val nameBytes = data.copyOfRange(off, off + 20)
                    val nul = nameBytes.indexOf(0)
                    val name = String(nameBytes, 0, if (nul >= 0) nul else 20, Charsets.ISO_8859_1).trim()
                    val preset = leUShort(data, off + 20)
                    val bank = leUShort(data, off + 22)
                    // The final phdr record is the "EOP" terminator, not a preset. Its bank
                    // and program fields are not always 255 (this bundle writes 0/0), so
                    // test the name only - otherwise it duplicates the 0/0 preset.
                    if (name == "EOP") continue
                    out.add(SoundFontPreset(bank, preset, name.ifBlank { "Preset $bank/$preset" }))
                }
                return out
            }
            i = ds + csize + (csize and 1)
        }
        return emptyList()
    }

    private fun leInt(data: ByteArray, off: Int): Int =
        ByteBuffer.wrap(data, off, 4).order(ByteOrder.LITTLE_ENDIAN).int

    private fun leUShort(data: ByteArray, off: Int): Int =
        ByteBuffer.wrap(data, off, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xFFFF
}

object InstrumentCatalog {
    fun coreOptions(): List<InstrumentOption> = instruments.map {
        InstrumentOption(
            id = it.id,
            name = it.name,
            group = it.group,
            soundFontId = CORE_SOUNDFONT_ID,
            bank = 0,
            program = it.program
        )
    }

    /**
     * Builds the complete 1-to-1 GeneralUser GS option list from [corePresets],
     * preserving the 17 curated core IDs and adding every remaining unique (bank, program)
     * strictly within the 17 [presetCategories].
     */
    fun coreAllOptions(corePresets: List<SoundFontPreset>): List<InstrumentOption> {
        val curated = coreOptions()
        val seenPairs = curated.map { it.bank to it.program }.toMutableSet()
        val extras = mutableListOf<InstrumentOption>()
        for (p in corePresets) {
            val pair = p.bank to p.program
            if (!seenPairs.add(pair)) continue
            extras += InstrumentOption(
                id = customId(CORE_SOUNDFONT_ID, p.bank, p.program),
                name = p.name,
                group = categoryForPreset(p.bank, p.program),
                soundFontId = CORE_SOUNDFONT_ID,
                bank = p.bank,
                program = p.program
            )
        }
        return curated + extras
    }

    fun customOptions(
        entry: SoundFontEntry,
        presets: List<SoundFontPreset>,
        metadata: Sf2Metadata = Sf2Metadata()
    ): List<InstrumentOption> =
        presets.map { p ->
            InstrumentOption(
                id = customId(entry.id, p.bank, p.program),
                name = p.name,
                group = classifyAdditionalPreset(p.name, p.bank, p.program, metadata),
                soundFontId = entry.id,
                bank = p.bank,
                program = p.program
            )
        }

    fun customId(soundFontId: String, bank: Int, program: Int): String = "sf:$soundFontId:$bank:$program"

    fun isCustomId(id: String): Boolean = id.startsWith("sf:")

    data class ParsedCustomId(val soundFontId: String, val bank: Int, val program: Int)

    fun parseCustomId(id: String): ParsedCustomId? {
        if (!isCustomId(id)) return null
        val parts = id.split(":")
        if (parts.size < 4) return null
        val bank = parts[parts.size - 2].toIntOrNull() ?: return null
        val program = parts.last().toIntOrNull() ?: return null
        val sfId = parts.drop(1).dropLast(2).joinToString(":")
        return ParsedCustomId(sfId, bank, program)
    }

    fun resolveBankProgram(id: String, extraOptions: List<InstrumentOption> = emptyList()): Pair<Int, Int>? {
        instruments.firstOrNull { it.id == id }?.let { return 0 to it.program }
        extraOptions.firstOrNull { it.id == id }?.let { return it.bank to it.program }
        parseCustomId(id)?.let { return it.bank to it.program }
        return null
    }
}

private val presetKeywordRules: List<Pair<String, List<String>>> = listOf(
    "Drum kits" to listOf("drum kit", "drums", "drumset", "808 kit", "909 kit", "trap kit", "kit"),
    "Synth pad" to listOf("synth pad", "warm pad", "pad", "sweep", "fantasia", "halo", "bowed", "polysynth"),
    "Synth lead" to listOf("synth lead", "lead", "saw", "square", "8 bit", "8-bit", "chiptune", "calliope", "chiff", "charang"),
    "Synth effects" to listOf("synth fx", "crystal", "atmosphere", "brightness", "rain", "soundtrack", "goblins", "echoes", "sci-fi"),
    "Chromatic percussion" to listOf("marimba", "vibraphone", "xylophone", "glockenspiel", "celesta", "celeste", "chime", "tubular", "music box", "dulcimer", "kalimba"),
    "Piano" to listOf("piano", "grand", "epiano", "e.piano", "rhodes", "wurli", "harpsichord", "clavinet", "clav", "honky"),
    "Organ" to listOf("organ", "accordion", "harmonica", "bandoneon", "reed organ"),
    "Guitar" to listOf("guitar", "nylon", "steel", "ukulele", "pluck", "strat", "les paul", "tele"),
    "Bass" to listOf("bass", "sub", "808 bass", "slap"),
    "Strings" to listOf("violin", "viola", "cello", "contrabass", "fiddle", "harp", "pizzicato", "tremolo strings"),
    "Ensemble" to listOf("strings", "ensemble", "choir", "voice", "aahs", "oohs", "orchestra"),
    "Brass" to listOf("trumpet", "trombone", "tuba", "french horn", "horn", "brass", "flugel"),
    "Reed" to listOf("sax", "oboe", "english horn", "bassoon", "clarinet"),
    "Pipe" to listOf("flute", "piccolo", "recorder", "pan flute", "ocarina", "shakuhachi", "whistle", "pipe"),
    "Ethnic" to listOf("sitar", "banjo", "shamisen", "koto", "bagpipe", "shanai", "oud", "erhu", "ethnic"),
    "Percussive" to listOf("timpani", "taiko", "tom", "agogo", "steel drum", "woodblock", "wood block", "cymbal", "bell", "percussion", "perc"),
    "Sound effects" to listOf("sfx", "fx", "seashore", "bird", "telephone", "helicopter", "applause", "gunshot", "wind", "thunder", "effect")
)

/**
 * Classifies an Additional SoundFont preset into one of the 17 [presetCategories]
 * using its bank, preset name keywords, SF2 INFO metadata, and GM program fallback.
 */
fun classifyAdditionalPreset(
    presetName: String,
    bank: Int,
    program: Int,
    metadata: Sf2Metadata = Sf2Metadata()
): String {
    if (bank >= DRUM_BANK) return "Drum kits"
    val lowerName = presetName.lowercase()
    for ((category, keywords) in presetKeywordRules) {
        if (keywords.any { kw -> lowerName.contains(kw) }) return category
    }
    val metaHint = "${metadata.inam} ${metadata.iprd}".lowercase().trim()
    if (metaHint.isNotEmpty()) {
        for ((category, keywords) in presetKeywordRules) {
            if (keywords.any { kw -> metaHint.contains(kw) }) return category
        }
    }
    return categoryForPreset(bank, program)
}

fun resolveInstrument(id: String, extraOptions: List<InstrumentOption>): InstrumentOption? {
    InstrumentCatalog.coreOptions().firstOrNull { it.id == id }?.let { return it }
    extraOptions.firstOrNull { it.id == id }?.let { return it }
    InstrumentCatalog.parseCustomId(id)?.let { parsed ->
        return InstrumentOption(id, "Preset ${parsed.bank}/${parsed.program}", "Custom", parsed.soundFontId, parsed.bank, parsed.program)
    }
    return null
}

interface SoundFontStoragePort {
    fun coreSoundFontFile(): File
    fun loadEntries(): MutableList<SoundFontEntry>
    fun saveEntries(entries: List<SoundFontEntry>)
    fun fileFor(entry: SoundFontEntry): File
    fun hiddenSampleNames(): Set<String>
    fun hideSampleName(name: String)
    fun addUserSoundFont(sourceName: String, bytes: ByteArray): SoundFontEntry
    fun removeEntry(entryId: String): SoundFontEntry?
}

class AndroidSoundFontStoragePort(private val context: Context) : SoundFontStoragePort {
    override fun coreSoundFontFile(): File = File(context.filesDir, "core.sf2")
    override fun loadEntries(): MutableList<SoundFontEntry> = SoundFontRegistry.loadEntries(context)
    override fun saveEntries(entries: List<SoundFontEntry>) = SoundFontRegistry.saveEntries(context, entries)
    override fun fileFor(entry: SoundFontEntry): File = SoundFontRegistry.fileFor(context, entry)
    override fun hiddenSampleNames(): Set<String> = SoundFontRegistry.hiddenSampleNames(context)
    override fun hideSampleName(name: String) = SoundFontRegistry.hideSampleName(context, name)
    override fun addUserSoundFont(sourceName: String, bytes: ByteArray): SoundFontEntry =
        SoundFontRegistry.addUserSoundFont(context, sourceName, bytes)
    override fun removeEntry(entryId: String): SoundFontEntry? = SoundFontRegistry.removeEntry(context, entryId)
}

fun interface SoundFontSynthPort {
    fun loadExtraSoundFont(path: String): Int
}

data class SoundFontCatalogSnapshot(
    val coreOptions: List<InstrumentOption> = InstrumentCatalog.coreOptions(),
    val additionalOptions: List<InstrumentOption> = emptyList(),
    val loadedSoundFonts: Map<String, LoadedSoundFont> = emptyMap(),
    val hiddenSampleNames: Set<String> = emptySet(),
    val configItems: List<SoundFontConfigItem> = SoundFontRegistry.buildConfigItems(emptySet(), emptyList()),
    val statusMessage: String = ""
) {
    val allOptions: List<InstrumentOption> get() = coreOptions + additionalOptions
}

sealed class AddSoundFontResult {
    data class Loaded(val snapshot: SoundFontCatalogSnapshot, val entry: SoundFontEntry, val presetCount: Int) : AddSoundFontResult()
    data class Failed(val message: String) : AddSoundFontResult()
}

data class DeleteSoundFontResult(
    val snapshot: SoundFontCatalogSnapshot,
    val fallbackInstrument: String? = null
)

/**
 * Deep module owning SoundFont lifecycle, bundled-entry migration, preset classification,
 * instrument option/bank/color resolution, and config list state behind [SoundFontStoragePort]
 * and [SoundFontSynthPort] seams.
 */
class SoundFontCatalog(
    private val storage: SoundFontStoragePort,
    private val synth: SoundFontSynthPort,
    private val parseSf2: (File) -> Sf2ParseResult = Sf2Parser::parseSoundFont
) {
    private val loaded = linkedMapOf<String, LoadedSoundFont>()

    var snapshot: SoundFontCatalogSnapshot = SoundFontCatalogSnapshot()
        private set

    fun initialize(): SoundFontCatalogSnapshot {
        migrateLegacyBundledEntries()
        val corePresets = try {
            parseSf2(storage.coreSoundFontFile()).presets
        } catch (_: Exception) {
            emptyList()
        }
        val coreAll = InstrumentCatalog.coreAllOptions(corePresets)
        val hiddenSamples = storage.hiddenSampleNames()
        loaded.clear()
        return publishSnapshot(
            coreOptions = coreAll,
            hiddenSamples = hiddenSamples,
            statusMessage = "GeneralUser GS loaded: ${coreAll.size} preset(s)"
        )
    }

    fun addUserSoundFont(sourceName: String, bytes: ByteArray): AddSoundFontResult {
        return try {
            val entry = storage.addUserSoundFont(sourceName, bytes)
            val file = storage.fileFor(entry)
            val parsed = parseSf2(file)
            val sfid = synth.loadExtraSoundFont(file.absolutePath)
            if (sfid < 0) {
                return AddSoundFontResult.Failed("Added ${entry.displayName} but failed to load in synth")
            }
            loaded[entry.id] = LoadedSoundFont(entry, sfid, parsed.presets, parsed.metadata)
            val next = publishSnapshot(
                coreOptions = snapshot.coreOptions,
                hiddenSamples = storage.hiddenSampleNames(),
                statusMessage = "Loaded ${entry.displayName} (${parsed.presets.size} presets) into Additional"
            )
            AddSoundFontResult.Loaded(next, entry, parsed.presets.size)
        } catch (error: Exception) {
            AddSoundFontResult.Failed("Add SoundFont failed: ${error.message ?: "error"}")
        }
    }

    fun deleteConfigItem(item: SoundFontConfigItem, currentSelectedInstrument: String): DeleteSoundFontResult {
        if (item.isCore || item.displayName == "GeneralUser GS") {
            return DeleteSoundFontResult(snapshot)
        }
        val entry = item.entry
        return if (entry != null) {
            storage.removeEntry(entry.id)
            loaded.remove(entry.id)
            val next = publishSnapshot(
                coreOptions = snapshot.coreOptions,
                hiddenSamples = snapshot.hiddenSampleNames,
                statusMessage = "Removed ${item.displayName}; active SoundFont: GeneralUser GS"
            )
            val currentOption = resolveOption(currentSelectedInstrument)
            val fallback = if (currentOption == null || currentOption.soundFontId == entry.id) {
                "SF_SOFT_KEY"
            } else {
                null
            }
            DeleteSoundFontResult(next, fallback)
        } else {
            storage.hideSampleName(item.displayName)
            val next = publishSnapshot(
                coreOptions = snapshot.coreOptions,
                hiddenSamples = storage.hiddenSampleNames(),
                statusMessage = "Removed ${item.displayName}"
            )
            DeleteSoundFontResult(next)
        }
    }

    fun loadedFont(entryId: String): LoadedSoundFont? = loaded[entryId]

    fun resolveOption(id: String): InstrumentOption? {
        val options = snapshot.allOptions
        options.firstOrNull { it.id == id }?.let { return it }
        return resolveInstrument(id, options)
    }

    fun resolveBankProgram(id: String): Pair<Int, Int>? =
        InstrumentCatalog.resolveBankProgram(id, snapshot.allOptions)

    fun resolveAudioInstrument(id: String): ResolvedAudioInstrument? =
        resolveOption(id)?.let { option ->
            ResolvedAudioInstrument(
                sfid = sfidFor(option),
                bank = option.bank,
                program = option.program
            )
        }

    fun sfidFor(option: InstrumentOption): Int {
        if (option.soundFontId == CORE_SOUNDFONT_ID) return -1
        return loaded[option.soundFontId]?.sfid ?: -1
    }

    fun strokeColorHex(instrumentId: String): String {
        val option = resolveOption(instrumentId) ?: return "#5146A5"
        if (option.soundFontId != CORE_SOUNDFONT_ID) {
            val font = loaded[option.soundFontId]
            val sfKey = font?.metadata?.inam?.ifBlank { font.entry.displayName }
                ?: font?.entry?.displayName
                ?: option.soundFontId
            return InstrumentPalette.additionalBrushColorHex(
                soundFontKey = sfKey,
                bank = option.bank,
                program = option.program,
                presetName = option.name,
                category = option.group
            )
        }
        return InstrumentPalette.colorHex(option.bank, option.program)
            ?: InstrumentPalette.categoryColorHex(option.group)
            ?: "#5146A5"
    }

    private fun migrateLegacyBundledEntries() {
        try {
            val current = storage.loadEntries()
            val cleaned = current.filterNot {
                it.bundledAsset?.contains("merlin_orchestra", ignoreCase = true) == true ||
                    it.fileName.contains("merlin_orchestra", ignoreCase = true) ||
                    it.bundledAsset?.contains("GeneralUser-GS", ignoreCase = true) == true ||
                    it.fileName.equals("GeneralUser-GS.sf2", ignoreCase = true)
            }
            if (cleaned.size != current.size) {
                current.filter { it !in cleaned }.forEach { e ->
                    try { storage.fileFor(e).delete() } catch (_: Exception) {}
                }
                storage.saveEntries(cleaned)
            }
        } catch (_: Exception) {
        }
    }

    private fun publishSnapshot(
        coreOptions: List<InstrumentOption>,
        hiddenSamples: Set<String>,
        statusMessage: String
    ): SoundFontCatalogSnapshot {
        val loadedSnapshot = loaded.toMap()
        val additionalOptions = loadedSnapshot.values.flatMap { l ->
            InstrumentCatalog.customOptions(l.entry, l.presets, l.metadata)
        }
        val configItems = SoundFontRegistry.buildConfigItems(
            hiddenSamples = hiddenSamples,
            loadedEntries = loadedSnapshot.values.map { it.entry }
        )
        return SoundFontCatalogSnapshot(
            coreOptions = coreOptions,
            additionalOptions = additionalOptions,
            loadedSoundFonts = loadedSnapshot,
            hiddenSampleNames = hiddenSamples,
            configItems = configItems,
            statusMessage = statusMessage
        ).also { snapshot = it }
    }
}
