package com.opendrawmusic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class AudioEngineTest {

    private class FakeAudioTrackSession : AudioTrackSession {
        val writtenSamples = mutableListOf<Short>()
        var stopped = false
        var released = false
        var lastVolume = 1f

        override fun setVolume(volume: Float) {
            lastVolume = volume
        }

        override fun play() {}

        override fun write(samples: ShortArray, offset: Int, count: Int): Int {
            for (i in offset until (offset + count)) {
                writtenSamples.add(samples[i])
            }
            return count
        }

        override fun stop() {
            stopped = true
        }

        override fun release() {
            released = true
        }
    }

    private class FakeAudioOutputPort : AudioOutputPort {
        val tracks = mutableListOf<FakeAudioTrackSession>()
        override fun createTrack(sampleRate: Int, minBufferFrames: Int): AudioTrackSession {
            return FakeAudioTrackSession().also { tracks.add(it) }
        }
    }

    private class FakeSynthPort : SynthPort {
        var resetCount = 0
        val renderedStepCount = mutableListOf<Int>()
        val previewNotesOn = mutableListOf<Int>()

        override fun resetPlaybackSynth() {
            resetCount++
        }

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
        ): Int {
            renderedStepCount.add(frames)
            return frames * 2
        }

        override fun renderChord(
            midiNotes: IntArray,
            seconds: Float,
            sfid: Int,
            bank: Int,
            program: Int,
            gain: Float,
            output: ShortArray
        ): Int = output.size

        override fun previewNoteOn(
            channel: Int,
            midi: Int,
            soundFontId: Int,
            bank: Int,
            program: Int,
            velocity: Int
        ): Boolean {
            previewNotesOn.add(midi)
            return true
        }

        override fun previewNoteOff(channel: Int, midi: Int): Boolean = true
        override fun clearPreviewChannels() {}
        override fun renderDrawPreviewAudio(frames: Int, output: ShortArray): Int = frames * 2
    }

    @Test
    fun `exportWav renders all frames single-pass via SynthPort and emits RIFF WAVE bytes`() {
        val synth = FakeSynthPort()
        val output = FakeAudioOutputPort()
        val latch = CountDownLatch(1)
        var exportedBytes = ByteArray(0)
        val engine = AudioEngine(
            synth = synth,
            audioOutput = output,
            resolveInstrument = { ResolvedAudioInstrument(sfid = -1, bank = 0, program = 4) },
            dispatchUi = { it() },
            onWavReady = { bytes, _ ->
                exportedBytes = bytes
                latch.countDown()
            },
            onStatusChanged = {}
        )

        val project = MusicProject(
            steps = 4,
            rows = 48,
            bpm = 120,
            frames = listOf(ProjectFrame(), ProjectFrame())
        )
        engine.exportWav(project)
        assertTrue("WAV export must complete", latch.await(3, TimeUnit.SECONDS))
        assertEquals(8, synth.renderedStepCount.size) // 2 frames * 4 steps
        assertTrue("WAV header starts with RIFF", exportedBytes.size > 44 && String(exportedBytes, 0, 4) == "RIFF")
        assertFalse("Draw preview block released after export", engine.state.isOfflineSynthRenderActive)
        engine.close()
    }

    @Test
    fun `startPlayback and stopPlayback manage synth reset, track lifecycle, and state`() {
        val synth = FakeSynthPort()
        val output = FakeAudioOutputPort()
        val engine = AudioEngine(
            synth = synth,
            audioOutput = output,
            resolveInstrument = { ResolvedAudioInstrument(sfid = -1, bank = 0, program = 4) },
            dispatchUi = { it() },
            onWavReady = { _, _ -> },
            onStatusChanged = {}
        )

        val project = MusicProject(steps = 2, rows = 48, bpm = 120, frames = listOf(ProjectFrame()))
        engine.startPlayback(project, fromFrame = 0, loop = false)
        Thread.sleep(150)
        engine.stopPlayback()

        assertFalse(engine.state.isPlaying)
        assertTrue(synth.resetCount >= 1)
        assertTrue(output.tracks.isNotEmpty())
        assertTrue(output.tracks.first().stopped)
        assertTrue(output.tracks.first().released)
        engine.close()
    }
}
