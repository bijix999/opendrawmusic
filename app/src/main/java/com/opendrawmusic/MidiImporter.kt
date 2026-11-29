package com.opendrawmusic

import kotlin.math.roundToInt

data class MidiImportResult(
    val project: MusicProject,
    val importedNotes: Int,
    val skippedNotes: Int
)

data class MidiLayerImportResult(
    val layersByFrame: Map<Int, ProjectLayer>,
    val instrument: String,
    val importedNotes: Int,
    val skippedNotes: Int,
    val requiredFrameCount: Int
)

/**
 * Standard MIDI File (SMF) parser and mapper into [MusicProject].
 *
 * Maps the first melodic track (non-drum channel `!= 9`) onto a 36-line `CHROMATIC` grid
 * rooted at `C3` (`rootMidi = 48`), splitting every [STEPS] (24) 16th-note steps into frames.
 */
object MidiImporter {

    private data class ParsedNote(val tick: Long, val channel: Int, val note: Int)
    private data class ParsedProgram(val tick: Long, val channel: Int, val program: Int)
    private data class ParsedTrack(
        val notes: List<ParsedNote>,
        val programs: List<ParsedProgram>
    )

    private class ByteCursor(private val data: ByteArray, private val endExclusive: Int = data.size) {
        var pos: Int = 0
            private set

        fun hasRemaining(): Boolean = pos < endExclusive

        fun seek(newPos: Int) {
            pos = newPos
        }

        fun readU8(): Int {
            if (pos >= endExclusive) throw IllegalArgumentException("Unexpected end of MIDI file")
            return data[pos++].toInt() and 0xFF
        }

        fun readU16(): Int = (readU8() shl 8) or readU8()

        fun readU32(): Long =
            (readU8().toLong() shl 24) or
                (readU8().toLong() shl 16) or
                (readU8().toLong() shl 8) or
                readU8().toLong()

        fun readAscii(length: Int): String {
            if (pos + length > endExclusive) throw IllegalArgumentException("Unexpected end of MIDI header")
            val s = String(data, pos, length, Charsets.US_ASCII)
            pos += length
            return s
        }

        fun readVarLen(): Int {
            var value = 0
            for (i in 0 until 4) {
                val b = readU8()
                value = (value shl 7) or (b and 0x7F)
                if ((b and 0x80) == 0) return value
            }
            throw IllegalArgumentException("Invalid MIDI variable-length quantity")
        }

        fun skip(count: Int) {
            if (count < 0 || pos + count > endExclusive) {
                throw IllegalArgumentException("Truncated MIDI chunk")
            }
            pos += count
        }

        fun sliceCursor(length: Int): ByteCursor {
            if (length < 0 || pos + length > endExclusive) {
                throw IllegalArgumentException("Truncated MIDI track chunk")
            }
            val slice = ByteCursor(data, pos + length)
            slice.seek(pos)
            pos += length
            return slice
        }
    }

    private data class ParsedSmf(
        val division: Int,
        val bpm: Int,
        val melodicTrack: ParsedTrack,
        val selectedInstrument: String
    )

    private fun parseSmf(
        bytes: ByteArray,
        instrumentOptions: List<InstrumentOption>
    ): ParsedSmf {
        if (bytes.size < 14) throw IllegalArgumentException("File is too small to be a MIDI file")
        val cursor = ByteCursor(bytes)
        if (cursor.readAscii(4) != "MThd") {
            throw IllegalArgumentException("Not a valid MIDI file (missing MThd header)")
        }
        val headerLength = cursor.readU32().toInt()
        if (headerLength < 6) throw IllegalArgumentException("Invalid MIDI header length")
        val format = cursor.readU16()
        if (format !in 0..2) throw IllegalArgumentException("Unsupported MIDI format $format")
        val trackCount = cursor.readU16()
        if (trackCount <= 0) throw IllegalArgumentException("MIDI file contains no tracks")
        val division = cursor.readU16()
        if ((division and 0x8000) != 0) {
            throw IllegalArgumentException("SMPTE timecode MIDI files are not supported")
        }
        if (division <= 0) throw IllegalArgumentException("Invalid MIDI ticks-per-quarter division")
        if (headerLength > 6) cursor.skip(headerLength - 6)

        var firstBpm: Int? = null
        val tracks = mutableListOf<ParsedTrack>()
        while (cursor.hasRemaining() && tracks.size < trackCount) {
            val chunkId = cursor.readAscii(4)
            val chunkLength = cursor.readU32().toInt()
            if (chunkId == "MTrk") {
                val trackCursor = cursor.sliceCursor(chunkLength)
                val (parsed, trackBpm) = parseTrack(trackCursor)
                if (firstBpm == null && trackBpm != null) firstBpm = trackBpm
                tracks += parsed
            } else {
                cursor.skip(chunkLength)
            }
        }

        val melodicTrack = tracks.firstOrNull { it.notes.isNotEmpty() }
            ?: throw IllegalArgumentException("No melodic MIDI notes found")

        val primaryChannel = melodicTrack.notes.first().channel
        val program = melodicTrack.programs.firstOrNull { it.channel == primaryChannel }?.program
            ?: melodicTrack.programs.firstOrNull()?.program
        val selectedInstrument = if (program != null) {
            instrumentOptions.firstOrNull { it.bank == 0 && it.program == program }?.id ?: "SF_SOFT_KEY"
        } else {
            "SF_SOFT_KEY"
        }
        val bpm = (firstBpm ?: 120).coerceIn(TEMPO_SLIDER_MIN_BPM, TEMPO_SLIDER_MAX_BPM)
        return ParsedSmf(division = division, bpm = bpm, melodicTrack = melodicTrack, selectedInstrument = selectedInstrument)
    }

    private fun mapNotesByFrameOffset(
        notes: List<ParsedNote>,
        division: Int,
        rootMidi: Int,
        scaleId: String,
        steps: Int = DEFAULT_STEPS,
        rows: Int = PITCH_LINES
    ): Triple<Map<Int, List<Int>>, Int, Int> {
        val pitchToLine = buildMap<Int, Int> {
            for (line in 1..rows) {
                val midi = midiForLine(line, rootMidi, scaleId, rows) ?: continue
                putIfAbsent(midi, line)
            }
        }
        val ticksPerStep = division.toDouble() / 4.0
        val cellsByOffset = sortedMapOf<Int, LinkedHashSet<Int>>()
        var importedNotes = 0
        var skippedNotes = 0

        for (noteEvent in notes) {
            val line = pitchToLine[noteEvent.note]
            if (line == null) {
                skippedNotes++
                continue
            }
            val globalStep = (noteEvent.tick.toDouble() / ticksPerStep).roundToInt().coerceAtLeast(0)
            val frameOffset = globalStep / steps
            val localStep = globalStep % steps
            val cell = (line - 1) * steps + localStep
            cellsByOffset.getOrPut(frameOffset) { linkedSetOf() }.add(cell)
            importedNotes++
        }
        if (importedNotes == 0) {
            throw IllegalArgumentException("No notes fit within the ${rows}-line pitch range")
        }
        return Triple(cellsByOffset.mapValues { it.value.toList() }, importedNotes, skippedNotes)
    }

    fun import(
        bytes: ByteArray,
        title: String = "Imported MIDI",
        instrumentOptions: List<InstrumentOption> = InstrumentCatalog.coreOptions()
    ): MidiImportResult {
        val parsed = parseSmf(bytes, instrumentOptions)
        val rootMidi = 48
        val scaleId = "CHROMATIC"
        val (cellsByOffset, importedNotes, skippedNotes) =
            mapNotesByFrameOffset(parsed.melodicTrack.notes, parsed.division, rootMidi, scaleId, DEFAULT_STEPS, PITCH_LINES)

        val maxFrameIndex = cellsByOffset.keys.maxOrNull() ?: 0
        val frameCount = (maxFrameIndex + 1).coerceAtLeast(1)
        val frames = List(frameCount) { frameIdx ->
            val cells = cellsByOffset[frameIdx].orEmpty()
            val strokes = if (cells.isEmpty()) {
                emptyList()
            } else {
                listOf(
                    ProjectStroke(
                        instrument = parsed.selectedInstrument,
                        tool = "BRUSH",
                        points = emptyList(),
                        cells = cells
                    )
                )
            }
            ProjectFrame(strokes = strokes)
        }

        val project = MusicProject(
            id = "midi-${System.currentTimeMillis()}",
            title = title.ifBlank { "Imported MIDI" },
            bpm = parsed.bpm,
            rootMidi = rootMidi,
            scale = scaleId,
            selectedInstrument = parsed.selectedInstrument,
            frames = frames
        )
        return MidiImportResult(project = project, importedNotes = importedNotes, skippedNotes = skippedNotes)
    }

    fun importAsLayers(
        bytes: ByteArray,
        project: MusicProject,
        instrumentOptions: List<InstrumentOption> = InstrumentCatalog.coreOptions()
    ): MidiLayerImportResult {
        val parsed = parseSmf(bytes, instrumentOptions)
        val (cellsByOffset, importedNotes, skippedNotes) =
            mapNotesByFrameOffset(
                parsed.melodicTrack.notes,
                parsed.division,
                project.rootMidi,
                project.scale,
                project.steps,
                project.rows
            )

        val startFrame = project.selectedFrame.coerceAtLeast(0)
        val layersByFrame = sortedMapOf<Int, ProjectLayer>()
        for ((offset, cells) in cellsByOffset) {
            val targetFrame = startFrame + offset
            val existingLayerCount = project.frames.getOrNull(targetFrame)?.layers?.size ?: 0
            val stroke = ProjectStroke(
                instrument = parsed.selectedInstrument,
                tool = "BRUSH",
                points = emptyList(),
                cells = cells
            )
            layersByFrame[targetFrame] = ProjectLayer(
                name = "Layer ${existingLayerCount + 1}",
                instrument = parsed.selectedInstrument,
                strokes = listOf(stroke),
                visible = true
            )
        }
        val maxTargetFrame = layersByFrame.keys.maxOrNull() ?: startFrame
        val requiredFrameCount = maxOf(project.frames.size, maxTargetFrame + 1)
        return MidiLayerImportResult(
            layersByFrame = layersByFrame,
            instrument = parsed.selectedInstrument,
            importedNotes = importedNotes,
            skippedNotes = skippedNotes,
            requiredFrameCount = requiredFrameCount
        )
    }

    private fun parseTrack(cursor: ByteCursor): Pair<ParsedTrack, Int?> {
        val notes = mutableListOf<ParsedNote>()
        val programs = mutableListOf<ParsedProgram>()
        var tick = 0L
        var runningStatus = 0
        var firstBpm: Int? = null

        while (cursor.hasRemaining()) {
            tick += cursor.readVarLen().toLong()
            val peek = cursor.readU8()
            when {
                peek == 0xFF -> {
                    runningStatus = 0
                    val metaType = cursor.readU8()
                    val length = cursor.readVarLen()
                    if (metaType == 0x51 && length == 3) {
                        val usPerQuarter = (cursor.readU8() shl 16) or (cursor.readU8() shl 8) or cursor.readU8()
                        if (firstBpm == null && usPerQuarter > 0) {
                            firstBpm = (60_000_000.0 / usPerQuarter.toDouble())
                                .roundToInt()
                                .coerceIn(TEMPO_SLIDER_MIN_BPM, TEMPO_SLIDER_MAX_BPM)
                        }
                    } else {
                        cursor.skip(length)
                        if (metaType == 0x2F) break
                    }
                }
                peek == 0xF0 || peek == 0xF7 -> {
                    runningStatus = 0
                    val length = cursor.readVarLen()
                    cursor.skip(length)
                }
                else -> {
                    val status: Int
                    val data1: Int
                    if ((peek and 0x80) != 0) {
                        status = peek
                        runningStatus = status
                        data1 = cursor.readU8()
                    } else {
                        if (runningStatus < 0x80) {
                            throw IllegalArgumentException("Invalid MIDI running status")
                        }
                        status = runningStatus
                        data1 = peek
                    }
                    val messageType = status and 0xF0
                    val channel = status and 0x0F
                    val data2 = if (messageType == 0xC0 || messageType == 0xD0) 0 else cursor.readU8()
                    if (channel != 9) {
                        if (messageType == 0x90 && data2 > 0) {
                            notes += ParsedNote(tick = tick, channel = channel, note = data1 and 0x7F)
                        } else if (messageType == 0xC0) {
                            programs += ParsedProgram(tick = tick, channel = channel, program = data1 and 0x7F)
                        }
                    }
                }
            }
        }
        return ParsedTrack(notes = notes, programs = programs) to firstBpm
    }
}
