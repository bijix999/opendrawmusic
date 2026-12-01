package com.opendrawmusic

import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

private const val DRAW_PREVIEW_NOTE_DURATION_MS = 300L
private const val DRAW_PREVIEW_RELEASE_TAIL_MS = 140L
private const val DRAW_PREVIEW_CHANNEL_BASE = 16
private const val DRAW_PREVIEW_CHANNEL_COUNT = 8
private const val DRAW_PREVIEW_CHUNK_FRAMES = 256

internal data class DrawPreviewNote(
    val midi: Int,
    val soundFontId: Int,
    val bank: Int,
    val program: Int,
    val velocity: Int
)

internal interface DrawPreviewSynth {
    fun noteOn(channel: Int, midi: Int, soundFontId: Int, bank: Int, program: Int, velocity: Int): Boolean
    fun noteOff(channel: Int, midi: Int): Boolean
    fun clearChannels()
    fun renderAudio(frames: Int, output: ShortArray): Int
}

internal class DrawPreviewAudioController(
    private val synth: DrawPreviewSynth,
    private val createAudioTrack: (Int) -> AudioTrack,
    private val onFailure: (String) -> Unit
) {
    private val lock = Any()
    private val channelPool = DrawPreviewChannelPool(
        firstChannel = DRAW_PREVIEW_CHANNEL_BASE,
        channelCount = DRAW_PREVIEW_CHANNEL_COUNT
    )
    private val noteOffScheduler = Executors.newSingleThreadScheduledExecutor()
    @Volatile private var playbackBlocked = false
    @Volatile private var generation = 0
    private var audioTrack: AudioTrack? = null
    private var audioThread: Thread? = null
    private var drainDeadlineNs = 0L

    val isPlaybackBlocked: Boolean
        get() = playbackBlocked

    fun setPlaybackBlocked(blocked: Boolean) {
        synchronized(lock) {
            playbackBlocked = blocked
        }
    }

    fun preview(note: DrawPreviewNote) {
        if (playbackBlocked) return
        val velocity = note.velocity.coerceIn(0, 127)
        if (note.midi !in 0..127 || velocity == 0) return

        synchronized(lock) {
            if (playbackBlocked) return
            val lease = channelPool.acquire(note.midi)
            lease.replacedMidi?.let { replacedMidi ->
                if (!synth.noteOff(lease.channel, replacedMidi)) {
                    channelPool.cancelActive()
                    synth.clearChannels()
                    drainDeadlineNs = 0L
                    onFailure("Draw preview note-off failed")
                    return
                }
            }
            if (!synth.noteOn(
                    lease.channel,
                    note.midi,
                    note.soundFontId,
                    note.bank,
                    note.program,
                    velocity
                )
            ) {
                releaseLease(lease)
                onFailure("Draw preview note-on failed")
                return
            }
            drainDeadlineNs = 0L
            try {
                noteOffScheduler.schedule(
                    { finishNote(lease) },
                    DRAW_PREVIEW_NOTE_DURATION_MS,
                    TimeUnit.MILLISECONDS
                )
                ensureAudioPumpLocked()
            } catch (error: RejectedExecutionException) {
                val noteOffFailed = !releaseLease(lease)
                onFailure(
                    if (noteOffFailed) {
                        "Draw preview unavailable: scheduler stopped; note-off failed"
                    } else {
                        "Draw preview unavailable: note scheduler stopped"
                    }
                )
            } catch (error: IllegalArgumentException) {
                val noteOffFailed = !releaseLease(lease)
                val message = error.message ?: "invalid audio configuration"
                onFailure(
                    if (noteOffFailed) {
                        "Draw preview audio failed: $message; note-off failed"
                    } else {
                        "Draw preview audio failed: $message"
                    }
                )
            } catch (error: IllegalStateException) {
                val noteOffFailed = !releaseLease(lease)
                val message = error.message ?: "audio track error"
                onFailure(
                    if (noteOffFailed) {
                        "Draw preview audio failed: $message; note-off failed"
                    } else {
                        "Draw preview audio failed: $message"
                    }
                )
            }
        }
    }

    fun cancel() {
        var trackToStop: AudioTrack? = null
        var workerToJoin: Thread? = null
        var noteOffFailed = false
        synchronized(lock) {
            generation++
            channelPool.cancelActive().forEach { lease ->
                if (!synth.noteOff(lease.channel, lease.midi)) noteOffFailed = true
            }
            synth.clearChannels()
            drainDeadlineNs = 0L
            trackToStop = audioTrack
            workerToJoin = audioThread
        }
        trackToStop?.let { track ->
            if (track.state == AudioTrack.STATE_INITIALIZED &&
                track.playState != AudioTrack.PLAYSTATE_STOPPED
            ) {
                try {
                    track.stop()
                } catch (error: IllegalStateException) {
                    onFailure("Draw preview audio stop failed: ${error.message ?: "audio track error"}")
                }
            }
        }
        workerToJoin?.let { worker ->
            if (worker !== Thread.currentThread() && worker.isAlive) {
                try {
                    worker.join(1000)
                    if (worker.isAlive) onFailure("Draw preview audio is still stopping")
                } catch (error: InterruptedException) {
                    Thread.currentThread().interrupt()
                    onFailure("Draw preview audio stop interrupted")
                }
            }
        }
        if (noteOffFailed) onFailure("Draw preview note-off failed")
    }

    fun close() {
        cancel()
        noteOffScheduler.shutdownNow()
    }

    private fun releaseLease(lease: DrawPreviewChannelLease): Boolean {
        if (!channelPool.complete(lease)) return true
        val noteOffSucceeded = synth.noteOff(lease.channel, lease.midi)
        if (!noteOffSucceeded) {
            channelPool.cancelActive()
            synth.clearChannels()
            drainDeadlineNs = 0L
        }
        return noteOffSucceeded
    }

    private fun finishNote(lease: DrawPreviewChannelLease) {
        var noteOffFailed = false
        var audioGeneration = 0
        synchronized(lock) {
            if (!channelPool.complete(lease)) return
            audioGeneration = generation
            noteOffFailed = !synth.noteOff(lease.channel, lease.midi)
            if (noteOffFailed) {
                channelPool.cancelActive()
                synth.clearChannels()
                drainDeadlineNs = 0L
            } else if (channelPool.activeCount == 0) {
                drainDeadlineNs =
                    System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(DRAW_PREVIEW_RELEASE_TAIL_MS)
            }
        }
        if (noteOffFailed) reportFailure(audioGeneration, "Draw preview note-off failed")
    }

    private fun ensureAudioPumpLocked() {
        if (audioThread?.isAlive == true) return
        val minBuffer = AudioTrack.getMinBufferSize(
            44100,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuffer < 0) throw IllegalStateException("Unsupported preview audio format ($minBuffer)")
        val track = createAudioTrack(maxOf(minBuffer, DRAW_PREVIEW_CHUNK_FRAMES * 2 * 2 * 4))
        if (track.state != AudioTrack.STATE_INITIALIZED) {
            track.release()
            throw IllegalStateException("Draw preview audio track failed to initialize")
        }
        track.setVolume(1f)
        val audioGeneration = ++generation
        audioTrack = track
        audioThread = thread(name = "opendrawmusic-draw-preview", start = false) {
            runAudioPump(track, audioGeneration)
        }.also { it.start() }
    }

    private fun runAudioPump(track: AudioTrack, audioGeneration: Int) {
        var failure: String? = null
        val samples = ShortArray(DRAW_PREVIEW_CHUNK_FRAMES * 2)
        try {
            synchronized(lock) {
                if (audioGeneration != generation || playbackBlocked) return
                track.play()
            }
            while (true) {
                val shouldRender = synchronized(lock) {
                    audioGeneration == generation &&
                        !playbackBlocked &&
                        (channelPool.activeCount > 0 || System.nanoTime() < drainDeadlineNs)
                }
                if (!shouldRender) break

                val rendered = synth.renderAudio(DRAW_PREVIEW_CHUNK_FRAMES, samples)
                if (rendered != samples.size) {
                    failure = "Draw preview render failed ($rendered)"
                    break
                }
                var written = 0
                while (written < rendered && audioGeneration == generation && !playbackBlocked) {
                    val result = track.write(samples, written, rendered - written)
                    if (result <= 0) {
                        if (audioGeneration == generation && !playbackBlocked) {
                            failure = "Draw preview audio output failed ($result)"
                        }
                        break
                    }
                    written += result
                }
                if (failure != null) break
            }
        } catch (error: IllegalArgumentException) {
            failure = "Draw preview audio failed: ${error.message ?: "invalid audio configuration"}"
        } catch (error: IllegalStateException) {
            if (audioGeneration == generation && !playbackBlocked) {
                failure = "Draw preview audio failed: ${error.message ?: "audio track error"}"
            }
        } finally {
            synchronized(lock) {
                if (audioTrack === track &&
                    failure != null &&
                    audioGeneration == generation
                ) {
                    channelPool.cancelActive().forEach { lease ->
                        if (!synth.noteOff(lease.channel, lease.midi)) {
                            failure = "Draw preview note-off failed"
                        }
                    }
                    synth.clearChannels()
                    drainDeadlineNs = 0L
                }
            }
            if (track.state == AudioTrack.STATE_INITIALIZED) {
                try {
                    if (track.playState != AudioTrack.PLAYSTATE_STOPPED) track.stop()
                } catch (error: IllegalStateException) {
                    if (failure == null) {
                        failure = "Draw preview audio stop failed: ${error.message ?: "audio track error"}"
                    }
                }
                track.release()
            }
            var restartFailure: String? = null
            synchronized(lock) {
                if (audioTrack === track) {
                    audioTrack = null
                    if (audioThread === Thread.currentThread()) audioThread = null
                    if (channelPool.activeCount > 0 && !playbackBlocked) {
                        try {
                            ensureAudioPumpLocked()
                        } catch (error: IllegalArgumentException) {
                            restartFailure = "Draw preview audio failed: ${error.message ?: "invalid audio configuration"}"
                        } catch (error: IllegalStateException) {
                            restartFailure = "Draw preview audio failed: ${error.message ?: "audio track error"}"
                        }
                    }
                }
            }
            if (failure != null) reportFailure(audioGeneration, failure!!)
            if (restartFailure != null) reportFailure(generation, restartFailure!!)
        }
    }

    private fun reportFailure(audioGeneration: Int, message: String) {
        if (synchronized(lock) { audioGeneration == generation && !playbackBlocked }) {
            onFailure(message)
        }
    }
}

internal data class DrawPreviewChannelLease(
    val channel: Int,
    val midi: Int,
    val generation: Long,
    val replacedMidi: Int?
)

internal class DrawPreviewChannelPool(
    private val firstChannel: Int,
    channelCount: Int
) {
    private val generations = LongArray(channelCount)
    private val activeMidis = arrayOfNulls<Int>(channelCount)
    private var nextIndex = 0

    init {
        require(firstChannel >= 0)
        require(channelCount > 0)
    }

    val activeCount: Int
        get() = activeMidis.count { it != null }

    fun acquire(midi: Int): DrawPreviewChannelLease {
        require(midi in 0..127)
        val index = nextIndex
        nextIndex = (nextIndex + 1) % activeMidis.size
        generations[index]++
        val replacedMidi = activeMidis[index]
        activeMidis[index] = midi
        return DrawPreviewChannelLease(
            channel = firstChannel + index,
            midi = midi,
            generation = generations[index],
            replacedMidi = replacedMidi
        )
    }

    fun complete(lease: DrawPreviewChannelLease): Boolean {
        val index = lease.channel - firstChannel
        if (index !in activeMidis.indices ||
            generations[index] != lease.generation ||
            activeMidis[index] != lease.midi
        ) return false
        activeMidis[index] = null
        return true
    }

    fun cancelActive(): List<DrawPreviewChannelLease> = buildList {
        activeMidis.forEachIndexed { index, midi ->
            if (midi != null) {
                add(
                    DrawPreviewChannelLease(
                        channel = firstChannel + index,
                        midi = midi,
                        generation = generations[index],
                        replacedMidi = null
                    )
                )
                generations[index]++
                activeMidis[index] = null
            }
        }
    }
}
