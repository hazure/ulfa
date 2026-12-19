package io.ulfa.launcher.feature.background

import kotlin.math.abs

class BackgroundWaveformController {
    val lineBuffer = FloatArray((DISPLAY_POINTS - 1) * 4)
    val smoothY = FloatArray(DISPLAY_POINTS / 4)
    private var lastSeq = Long.MIN_VALUE
    private var lastAmp = Double.NaN
    private var lastWidth = -1f
    private var lastHeight = -1f
    private var lastSmooth = false
    private var start = 0
    private var playing = false
    private var flat = true
    internal var searches = 0L
        private set

    // Only the draw pass owns the buffers. BackgroundAudioFeed is the UI-side snapshot.
    fun prepare(audio: BackgroundAudioFeed, width: Float, height: Float, base: Float,
                gain: Float, smoothing: Boolean): Boolean {
        val amp = amplitudePx(base, gain)
        val changed = audio.waveformSeq != lastSeq || playing != audio.isPlayingAudio
        if (!changed && lastAmp == amp && lastWidth == width && lastHeight == height &&
            lastSmooth == smoothing) return false
        val samples = audio.rawWaveform
        if (changed) {
            flat = true
            if (audio.isPlayingAudio && samples.size == BackgroundAudioFeed.PCM_POINTS) {
                for (i in samples.indices) {
                    if (samples[i].isFinite() && abs(samples[i]) >= .005f) {
                        flat = false
                        break
                    }
                }
                if (!flat) {
                    searches++
                    start = OscilloscopeTrigger.findRisingEdgeStart(samples)
                }
            }
            playing = audio.isPlayingAudio
            lastSeq = audio.waveformSeq
        }
        if (width != lastWidth) {
            val dx = width / (DISPLAY_POINTS - 1)
            for (i in 0 until DISPLAY_POINTS - 1) {
                lineBuffer[4 * i] = i * dx
                lineBuffer[4 * i + 2] = (i + 1) * dx
            }
        }
        lastWidth = width
        lastHeight = height
        lastAmp = amp
        lastSmooth = smoothing
        val baseline = height * .44f
        if (smoothing) {
            for (i in smoothY.indices) {
                val j = start + i * 4
                val sample = if (flat) 0f else if (i == 0 || i == smoothY.lastIndex) samples[j]
                    else (samples[j - 4] + 6f * samples[j] + samples[j + 4]) * .125f
                smoothY[i] = sampleY(sample, baseline, amp, height)
            }
        } else {
            var prev = if (flat) baseline else sampleY(samples[start], baseline, amp, height)
            for (i in 0 until DISPLAY_POINTS - 1) {
                val next = if (flat) baseline else sampleY(samples[start + i + 1], baseline, amp, height)
                lineBuffer[4 * i + 1] = prev
                lineBuffer[4 * i + 3] = next
                prev = next
            }
        }
        return true
    }

    fun amplitudePx(base: Float, gain: Float): Double =
        base.toDouble() * (if (gain.isFinite()) gain else 1f).coerceAtLeast(0f)

    fun sampleY(sample: Float, baseline: Float, amplitude: Double, height: Float): Float {
        val displacement = sample * amplitude
        if (!displacement.isFinite()) return baseline
        return (baseline - displacement).coerceIn(0.0, height.toDouble()).toFloat()
    }
}
