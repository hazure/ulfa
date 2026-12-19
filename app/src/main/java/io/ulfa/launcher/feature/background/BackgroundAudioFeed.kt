package io.ulfa.launcher.feature.background

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

class BeatEvent(val strength: Float)

// Publish on the UI thread: copy 1024 consecutive samples, then increment waveformSeq.
// The producer owns the array. Use a non-replaying flow so resume never replays stale beats.
interface BackgroundAudioFeed {
    val rawWaveform: FloatArray
    val waveformSeq: Long
    val bpm: Float
    val isPlayingAudio: Boolean
    val beatEvents: SharedFlow<BeatEvent>
}

object IdleAudioFeed : BackgroundAudioFeed {
    override val rawWaveform = FloatArray(1024)
    override val waveformSeq = 0L
    override val bpm = 0f
    override val isPlayingAudio = false
    override val beatEvents: SharedFlow<BeatEvent> = MutableSharedFlow()
}
