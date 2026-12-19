package io.ulfa.launcher.feature.background

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

data class BeatEvent(val onsetTimeUs: Long, val strength: Float = 1f)

interface BackgroundAudioFeed {
    /** Producer-owned snapshot: 1024 consecutive mono PCM samples (stride 1), read-only to consumers. */
    val rawWaveform: FloatArray
    /** Increment on the UI thread after the entire snapshot has been copied. */
    val waveformSeq: Long
    val bpm: Float get() = 120f
    val isPlayingAudio: Boolean
    /** No replay: resuming must not trigger stale beats. */
    val beatEvents: SharedFlow<BeatEvent>

    companion object {
        const val PCM_POINTS = 1024
    }
}

object IdleAudioFeed : BackgroundAudioFeed {
    override val rawWaveform = FloatArray(BackgroundAudioFeed.PCM_POINTS)
    override val waveformSeq = 0L
    override val isPlayingAudio = false
    override val beatEvents: SharedFlow<BeatEvent> = MutableSharedFlow()
}
