package com.opendrawmusic

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.concurrent.thread

data class ResolvedAudioInstrument(
    val sfid: Int,
    val bank: Int,
    val program: Int
)

interface SynthPort {
    fun resetPlaybackSynth()
    fun renderSequencerStep(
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

    fun renderChord(
        midiNotes: IntArray,
        seconds: Float,
        sfid: Int,
        bank: Int,
        program: Int,
        gain: Float,
        output: ShortArray
    ): Int

    fun previewNoteOn(
        channel: Int,
        midi: Int,
        soundFontId: Int,
        bank: Int,
        program: Int,
        velocity: Int
    ): Boolean

    fun previewNoteOff(channel: Int, midi: Int): Boolean
    fun clearPreviewChannels()
    fun renderDrawPreviewAudio(frames: Int, output: ShortArray): Int
}

interface AudioTrackSession {
    fun setVolume(volume: Float)
    fun play()
    fun write(samples: ShortArray, offset: Int, count: Int): Int
    fun stop()
    fun release()
}

interface AudioOutputPort {
    fun createTrack(sampleRate: Int, minBufferFrames: Int): AudioTrackSession
}

class AndroidAudioOutputPort(
    private val createRawTrack: (Int) -> AudioTrack
) : AudioOutputPort {
    override fun createTrack(sampleRate: Int, minBufferFrames: Int): AudioTrackSession {
        val minBuffer = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build()
            )
            .setBufferSizeInBytes(maxOf(minBuffer, minBufferFrames * 4))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        return object : AudioTrackSession {
            override fun setVolume(volume: Float) {
                track.setVolume(volume)
            }
            override fun play() = track.play()
            override fun write(samples: ShortArray, offset: Int, count: Int): Int =
                track.write(samples, offset, count)
            override fun stop() = track.stop()
            override fun release() = track.release()
        }
    }
}

data class AudioEngineState(
    val isPlaying: Boolean = false,
    val isPlaybackAudioActive: Boolean = false,
    val isOfflineSynthRenderActive: Boolean = false,
    val playbackFrame: Int = -1,
    val playColumn: Int = -1,
    val playStepIndex: Int = -1,
    val playStepStartNs: Long = 0L,
    val playStepDurationNs: Long = 125_000_000L
)

/**
 * Deep audio module consolidating live sequencer playback, offline WAV export,
 * test-note rendering, and draw-row audio preview behind [SynthPort] and [AudioOutputPort] seams.
 */
class AudioEngine(
    private val synth: SynthPort,
    private val audioOutput: AudioOutputPort,
    private val resolveInstrument: (String) -> ResolvedAudioInstrument?,
    private val dispatchUi: (() -> Unit) -> Unit,
    private val onWavReady: (ByteArray, String) -> Unit,
    private val onStatusChanged: (String) -> Unit,
    private val onStateChanged: (AudioEngineState) -> Unit = {},
    private val createPreviewAudioTrack: ((Int) -> AudioTrack)? = null
) {
    var state: AudioEngineState = AudioEngineState()
        private set

    @Volatile private var volume: Float = 0.8f
    @Volatile private var livePlaybackBpm: Int = 120
    @Volatile private var loopPlaybackEnabled: Boolean = false
    @Volatile private var playbackJumpFrame: Int = -1
    @Volatile private var playbackGeneration: Int = 0
    @Volatile private var activeTrack: AudioTrackSession? = null
    @Volatile private var testTrack: AudioTrackSession? = null
    private var playbackThread: Thread? = null

    private val drawPreviewAudio: DrawPreviewAudioController? by lazy(LazyThreadSafetyMode.NONE) {
        val factory = createPreviewAudioTrack ?: return@lazy null
        DrawPreviewAudioController(
            synth = object : DrawPreviewSynth {
                override fun noteOn(
                    channel: Int,
                    midi: Int,
                    soundFontId: Int,
                    bank: Int,
                    program: Int,
                    velocity: Int
                ): Boolean = synth.previewNoteOn(channel, midi, soundFontId, bank, program, velocity)

                override fun noteOff(channel: Int, midi: Int): Boolean = synth.previewNoteOff(channel, midi)
                override fun clearChannels() = synth.clearPreviewChannels()
                override fun renderAudio(frames: Int, output: ShortArray): Int =
                    synth.renderDrawPreviewAudio(frames, output)
            },
            createAudioTrack = factory,
            onFailure = { msg ->
                dispatchUi {
                    if (drawPreviewAudio?.isPlaybackBlocked != true) onStatusChanged(msg)
                }
            }
        )
    }

    private fun updateState(transform: (AudioEngineState) -> AudioEngineState) {
        state = transform(state)
        onStateChanged(state)
    }

    fun setVolume(nextVolume: Float) {
        volume = nextVolume.coerceIn(0f, 1f)
        testTrack?.setVolume(volume)
        activeTrack?.setVolume(volume)
    }

    fun setBpm(bpm: Int) {
        livePlaybackBpm = bpm
    }

    fun setLoop(enabled: Boolean) {
        loopPlaybackEnabled = enabled
    }

    fun jumpToFrame(frameIndex: Int) {
        playbackJumpFrame = frameIndex
    }

    fun cancelDrawRowPreview() {
        drawPreviewAudio?.cancel()
    }

    fun previewDrawRowNote(hit: GridNoteHit, instrumentId: String) {
        val previewController = drawPreviewAudio ?: return
        if (state.isPlaying || previewController.isPlaybackBlocked) return
        val midiNote = hit.midiNote ?: return
        val resolved = resolveInstrument(instrumentId) ?: run {
            onStatusChanged("Draw preview unavailable: instrument not found")
            return
        }
        val velocity = (volume * 127f).toInt().coerceIn(0, 127)
        if (velocity == 0) return

        previewController.preview(
            DrawPreviewNote(
                midi = midiNote,
                soundFontId = resolved.sfid,
                bank = resolved.bank,
                program = resolved.program,
                velocity = velocity
            )
        )
    }

    fun startPlayback(snapshot: MusicProject, fromFrame: Int, loop: Boolean) {
        if (state.isOfflineSynthRenderActive) {
            onStatusChanged("WAV export is still rendering")
            return
        }
        cancelDrawRowPreview()
        stopPlayback()
        if (playbackThread?.isAlive == true) {
            onStatusChanged("Playback is still stopping")
            return
        }
        livePlaybackBpm = snapshot.bpm
        loopPlaybackEnabled = loop
        val generation = ++playbackGeneration
        val sampleRate = 44100
        val initialFramesPerStep = framesPerStepForBpm(sampleRate, snapshot.bpm)
        val track = audioOutput.createTrack(sampleRate, initialFramesPerStep * 2)
        track.setVolume(volume)
        activeTrack = track
        drawPreviewAudio?.setPlaybackBlocked(true)
        playbackJumpFrame = -1
        var frameIndex = fromFrame.coerceIn(0, snapshot.frames.lastIndex)
        updateState {
            it.copy(
                isPlaying = true,
                isPlaybackAudioActive = true,
                playbackFrame = frameIndex
            )
        }
        onStatusChanged("Playing frame ${frameIndex + 1}/${snapshot.frames.size} at ${snapshot.bpm} BPM")
        track.play()
        playbackThread = thread(name = "opendrawmusic-sequencer") {
            var failure: String? = null
            synth.resetPlaybackSynth()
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
                        dispatchUi {
                            if (playbackGeneration == generation) {
                                updateState { it.copy(playbackFrame = frameIndex) }
                                onStatusChanged("Playing frame ${frameIndex + 1}/${snapshot.frames.size} at $activeBpm BPM")
                            }
                        }
                    }
                    if (step >= snapshot.steps) {
                        step = 0
                        frameIndex++
                        if (frameIndex >= snapshot.frames.size) {
                            if (loopPlaybackEnabled) frameIndex = 0 else break
                        }
                        val shownFrame = frameIndex
                        val activeBpm = livePlaybackBpm
                        dispatchUi {
                            if (playbackGeneration == generation) {
                                updateState { it.copy(playbackFrame = shownFrame) }
                                onStatusChanged("Playing frame ${shownFrame + 1}/${snapshot.frames.size} at $activeBpm BPM")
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
                        if (count <= 0) {
                            failure = "Audio output failed ($count)"
                            break
                        }
                        written += count
                    }
                    if (failure != null) break
                    val shownStep = step
                    val stepStart = System.nanoTime()
                    val stepDur = stepFrames.toLong() * 1_000_000_000L / sampleRate.toLong()
                    dispatchUi {
                        if (playbackGeneration == generation) {
                            updateState {
                                it.copy(
                                    playColumn = shownStep,
                                    playStepIndex = shownStep,
                                    playStepStartNs = stepStart,
                                    playStepDurationNs = stepDur
                                )
                            }
                        }
                    }
                    step++
                }
            } catch (error: IllegalStateException) {
                failure = "Playback failed: ${error.message ?: "synthesizer error"}"
            } finally {
                synth.resetPlaybackSynth()
                track.stop()
                track.release()
                dispatchUi {
                    if (activeTrack === track) {
                        activeTrack = null
                        drawPreviewAudio?.setPlaybackBlocked(state.isOfflineSynthRenderActive)
                        updateState {
                            it.copy(
                                isPlaying = false,
                                isPlaybackAudioActive = false,
                                playColumn = -1,
                                playStepIndex = -1,
                                playbackFrame = -1
                            )
                        }
                        onStatusChanged(failure ?: "Playback stopped")
                    }
                }
            }
        }
    }

    fun stopPlayback() {
        if (state.isPlaying) {
            playbackGeneration++
            updateState { it.copy(isPlaying = false) }
            onStatusChanged("Stopping playback")
        }
        val activeThread = playbackThread
        if (activeThread != null && activeThread !== Thread.currentThread() && activeThread.isAlive) {
            activeThread.join(1000)
        }
        if (activeThread?.isAlive != true) {
            playbackThread = null
            updateState {
                it.copy(
                    playColumn = -1,
                    playStepIndex = -1,
                    playbackFrame = -1
                )
            }
        }
    }

    fun playTestNote(instrumentId: String) {
        stopPlayback()
        if (playbackThread?.isAlive == true) {
            onStatusChanged("Playback is still stopping")
            return
        }
        val resolved = resolveInstrument(instrumentId) ?: resolveInstrument("SF_SOFT_KEY")
        onStatusChanged("Rendering test note")
        thread(name = "opendrawmusic-test-note") {
            val samples = ShortArray(44100 * 2)
            val sfid = resolved?.sfid ?: -1
            val bank = resolved?.bank ?: 0
            val program = resolved?.program ?: 4
            val count = synth.renderChord(intArrayOf(60), 1.0f, sfid, bank, program, 1.0f, samples)
            if (count <= 0) {
                dispatchUi { onStatusChanged("Error: test note render failed") }
                return@thread
            }
            val track = audioOutput.createTrack(44100, count / 2)
            track.setVolume(volume)
            testTrack = track
            track.play()
            val written = track.write(samples, 0, count)
            track.stop()
            track.release()
            testTrack = null
            dispatchUi {
                onStatusChanged(if (written == count) "Test note complete" else "Test note audio write failed ($written)")
            }
        }
    }

    fun exportWav(snapshot: MusicProject) {
        stopPlayback()
        if (playbackThread?.isAlive == true) {
            onStatusChanged("Playback is still stopping")
            return
        }
        cancelDrawRowPreview()
        updateState { it.copy(isOfflineSynthRenderActive = true) }
        drawPreviewAudio?.setPlaybackBlocked(true)
        val exportVolume = volume
        onStatusChanged("Rendering WAV")
        thread(name = "opendrawmusic-wav-export") {
            val sampleRate = 44100
            val framesPerStep = framesPerStepForBpm(sampleRate, snapshot.bpm)
            val totalSteps = snapshot.steps * snapshot.frames.size
            val pcm = ShortArray(framesPerStep * totalSteps * 2)
            try {
                synth.resetPlaybackSynth()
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
                dispatchUi { onStatusChanged("WAV export failed: ${error.message ?: "synthesizer error"}") }
                return@thread
            } finally {
                synth.resetPlaybackSynth()
                dispatchUi {
                    updateState { it.copy(isOfflineSynthRenderActive = false) }
                    drawPreviewAudio?.setPlaybackBlocked(state.isPlaying || state.isPlaybackAudioActive)
                }
            }
            val wav = WavExporter.export(pcm, sampleRate)
            dispatchUi {
                val safeTitle = snapshot.title.trim().replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "opendrawmusic" }
                val suggestedName = "$safeTitle.wav"
                onStatusChanged("Choose a location for the WAV file ($totalSteps steps, ${snapshot.frames.size} frames)")
                onWavReady(wav, suggestedName)
            }
        }
    }

    fun close() {
        stopPlayback()
        testTrack?.release()
        testTrack = null
        drawPreviewAudio?.cancel()
    }

    private fun channelForInstrument(instrumentId: String, channelMap: MutableMap<String, Int>): Int =
        channelMap.getOrPut(instrumentId) { channelMap.size % 16 }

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
            val resolved = resolveInstrument(key.instrumentId) ?: return@forEach
            onChList.add(channelForInstrument(key.instrumentId, channelMap))
            onMidiList.add(key.midi)
            onSfidList.add(resolved.sfid)
            onBankList.add(resolved.bank)
            onProgList.add(resolved.program)
        }

        val output = ShortArray(frames * 2)
        val count = synth.renderSequencerStep(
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
}
