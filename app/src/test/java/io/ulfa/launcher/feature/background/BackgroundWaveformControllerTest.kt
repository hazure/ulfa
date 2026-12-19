package io.ulfa.launcher.feature.background

import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

private class Samples : BackgroundAudioFeed by IdleAudioFeed {
    override val rawWaveform = FloatArray(1024)
    override var waveformSeq = 0L
    override var isPlayingAudio = false
    fun setPlaybackActive(active: Boolean) { isPlayingAudio = active }
    fun publishFrame(src: Samples) {
        src.rawWaveform.copyInto(rawWaveform)
        waveformSeq++
    }
}

class BackgroundWaveformControllerTest {
    @Test fun idleSnapshotAndBeatDefaults() {
        val feed: BackgroundAudioFeed = IdleAudioFeed
        val snapshot = feed.rawWaveform
        assertEquals(1024, snapshot.size)
        assertFalse(feed.isPlayingAudio)
        assertEquals(120f, feed.bpm, 0f)
        assertTrue(feed.beatEvents.replayCache.isEmpty())
        val controller = BackgroundWaveformController()
        assertTrue(controller.prepare(feed, 511f, 100f, 10f, 1f, false))
        assertFalse(controller.prepare(feed, 511f, 100f, 10f, 1f, false))
        assertSame(snapshot, feed.rawWaveform)
        assertArrayEquals(FloatArray(1024), snapshot, 0f)
        assertEquals(0L, feed.waveformSeq)
        assertEquals(0L, controller.searches)
        assertEquals(BeatEvent(3_000_000_000L, 1f), BeatEvent(3_000_000_000L))
    }

    @Test fun incompleteSnapshotsStayFlat() {
        val broken = object : BackgroundAudioFeed by IdleAudioFeed {
            override val rawWaveform = floatArrayOf(1f, -1f)
            override val isPlayingAudio = true
        }
        val scope = BackgroundWaveformController()
        scope.prepare(broken, 511f, 100f, 10f, 1f, false)
        assertTrue(scope.lineBuffer.indices.all { it % 2 == 0 || scope.lineBuffer[it] == 44f })
        scope.prepare(broken, 511f, 100f, 10f, 1f, true)
        assertTrue(scope.smoothY.all { it == 44f })
    }

    @Test fun independentGainsAndSafeCoordinates() {
        val u = BackgroundOptions()
        val c = BackgroundWaveformController()
        assertEquals(1f, u.waveformAmplitude, 0f)
        assertEquals(2f, u.gearKickbackAmplitude, 0f)
        val changed = u.copy(gearKickbackAmplitude = 15f)
        for (gain in listOf(0f, 5f, 25f)) {
            val updated = changed.copy(waveformAmplitude = gain)
            assertEquals(72.0 * gain, c.amplitudePx(72f, updated.waveformAmplitude), 0.0)
        }
        assertEquals(15f, changed.gearKickbackAmplitude, 0f)
        assertEquals(72.0, c.amplitudePx(72f, Float.NaN), 0.0)
        val huge = c.amplitudePx(72f, Float.MAX_VALUE)
        assertEquals(0f, c.sampleY(.4f, 440f, huge, 1000f), 0f)
        assertEquals(1000f, c.sampleY(-.4f, 440f, huge, 1000f), 0f)
        assertEquals(440f, c.sampleY(Float.NaN, 440f, huge, 1000f), 0f)
    }

    @Test fun percentInput() {
        for ((text, gain) in mapOf("200" to 2f, "1250" to 12.5f, "0" to 0f, "12.5" to .125f, "1000000" to 10000f)) {
            assertEquals(gain, parsePercent(text))
            assertEquals(text, percentLabel(gain))
        }
        for (invalid in listOf("", "-1", "NaN", "Infinity", "2.3.4", "9".repeat(50))) assertNull(parsePercent(invalid))
    }

    @Test fun rawSmoothingAndPause() {
        val wave = BackgroundWaveformController()
        val state = BackgroundOptions()
        val audio = Samples()
        for (i in audio.rawWaveform.indices) audio.rawWaveform[i] = if (i % 100 < 50) -.4f else .4f
        val original = audio.rawWaveform.copyOf()
        assertFalse(state.waveformSmoothingEnabled)
        audio.setPlaybackActive(true)
        wave.prepare(audio, 511f, 100f, 10f, 1f, false)
        for (i in 0 until 512) {
            val y = wave.lineBuffer[if (i == 0) 1 else 4 * i - 1]
            assertEquals(44f - original[50 + i] * 10, y, .00001f)
        }
        wave.prepare(audio, 511f, 100f, 10f, 1f, true)
        assertTrue(wave.smoothY[12] in 40.1f..43.9f)
        assertArrayEquals(original, audio.rawWaveform, 0f)
        audio.setPlaybackActive(false)
        wave.prepare(audio, 511f, 100f, 10f, 1f, false)
        assertTrue(wave.lineBuffer.indices.all { it % 2 == 0 || wave.lineBuffer[it] == 44f })
        audio.rawWaveform.fill(.001f)
        audio.setPlaybackActive(true)
        wave.prepare(audio, 511f, 100f, 10f, 1f, false)
        assertTrue(wave.lineBuffer.indices.all { it % 2 == 0 || wave.lineBuffer[it] == 44f })
    }
}

class WaveformPerformanceAndFidelityTest {
    private val c = BackgroundWaveformController()
    private val audio = Samples().apply { setPlaybackActive(true) }
    private fun draw(gain: Float = 1f) = c.prepare(audio, 1080f, 1600f, 160f, gain, false)

    @Test fun fidelityAndContinuity() {
        for (kind in 0..2) {
            val src = Samples()
            for (i in src.rawWaveform.indices) {
                val phase = i * 440.0 / 44100 % 1
                src.rawWaveform[i] = when (kind) {
                    0 -> sin(2 * PI * phase).toFloat()
                    1 -> if (phase < .5) 1f else -1f
                    else -> (1 - 4 * abs(phase - .5)).toFloat()
                }
            }
            audio.publishFrame(src)
            assertTrue(draw())
            val lines = c.lineBuffer
            assertEquals(2044, lines.size)
            val start = OscilloscopeTrigger.findRisingEdgeStart(src.rawWaveform)
            for (i in 0..510) {
                val k = i * 4
                assertEquals(i * 1080f / 511, lines[k], .00013f)
                for (j in 0..1) assertTrue(abs(704.0 - src.rawWaveform[start + i + j] * 160.0 - lines[k + 1 + 2 * j]) < 1e-4)
                if (i < 510) {
                    assertEquals(lines[k + 2], lines[k + 4], 0f)
                    assertEquals(lines[k + 3], lines[k + 5], 0f)
                }
            }
        }
    }

    @Test fun skipRepeatedFrames() {
        audio.rawWaveform.fill(.5f)
        assertTrue(draw())
        repeat(100) { assertFalse(draw()) }
        assertEquals(1L, c.searches)
        assertTrue(draw(2f))
        assertEquals(544f, c.lineBuffer[1], 0f)
        assertEquals(1L, c.searches)
        audio.publishFrame(Samples().apply { rawWaveform.fill(-.5f) })
        assertTrue(draw(2f))
        assertEquals(2L, c.searches)
        assertEquals(864f, c.lineBuffer[1], 0f)
        audio.setPlaybackActive(false)
        assertTrue(draw())
        repeat(20) { assertFalse(draw()) }
        assertEquals(704f, c.lineBuffer[1], 0f)
        assertTrue(c.prepare(audio, 511f, 100f, 10f, 1f, false))
        assertEquals(511f, c.lineBuffer[2042], 0f)
    }

    @Test fun noiseBudget() {
        val random = java.util.Random(124)
        val frames = Array(64) { Samples().apply {
            for (i in rawWaveform.indices) rawWaveform[i] = random.nextFloat() * 2 - 1
        } }
        repeat(500) { audio.publishFrame(frames[it % 64]); draw(25f) }
        val before = c.searches
        val start = System.nanoTime()
        repeat(5000) {
            audio.publishFrame(frames[it % 64])
            check(draw(25f))
            for (i in 1 until c.lineBuffer.size step 2) check(c.lineBuffer[i] in 0f..1600f)
        }
        val mean = (System.nanoTime() - start) / 5000000000.0
        println("WAVE_MEAN_MS=$mean")
        assertEquals(5000L, c.searches - before)
        assertTrue(mean < .5)
    }

}
