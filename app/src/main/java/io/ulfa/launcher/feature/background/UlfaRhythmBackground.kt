package io.ulfa.launcher.feature.background

import android.content.Context
import android.graphics.Canvas
import android.view.Choreographer
import android.view.View
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.coroutineScope
import kotlinx.coroutines.*

@Composable
internal fun UlfaRhythmBackground(owner: LifecycleOwner, mark: Mark, dark: Boolean,
    options: BackgroundOptions, isGameSessionForeground: Boolean, feed: BackgroundAudioFeed = IdleAudioFeed) {
    if (!options.enabled) return
    val palette = remember(dark) { VisualizerPalette(dark) }
    key(owner, feed) {
        AndroidView(factory = { Stage(it, owner.lifecycle, feed, mark) }, modifier = Modifier.fillMaxSize(),
            update = { it.configure(mark, palette, options, isGameSessionForeground) })
    }
}

// One reusable frame callback avoids allocating a suspended continuation for every frame.
private class Stage(context: Context, private val lifecycle: Lifecycle, private val feed: BackgroundAudioFeed,
    initial: Mark) : View(context), Choreographer.FrameCallback, LifecycleEventObserver {
    private val clock = Choreographer.getInstance()
    private val motion = DiagonalConveyorController(initial)
    private val icons = DiagonalMarqueeIconLayer(motion)
    private val wave = BackgroundWaveformLayer()
    private val density = resources.displayMetrics.density
    private var listener: Job? = null
    private var options = BackgroundOptions()
    private var palette = VisualizerPalette(false)
    private var gameForeground = false
    fun configure(mark: Mark, colors: VisualizerPalette, settings: BackgroundOptions, game: Boolean) {
        motion.select(mark)
        options = settings
        palette = colors
        gameForeground = game
        if (isAttachedToWindow) sync()
    }
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        lifecycle.addObserver(this)
        sync()
    }
    override fun onDetachedFromWindow() {
        lifecycle.removeObserver(this)
        stop()
        super.onDetachedFromWindow()
    }
    override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) = sync()
    private fun sync() {
        val resumed = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        val running = motion.active
        motion.gate(options.enabled, resumed && isAttachedToWindow, gameForeground)
        if (!motion.active) return stop()
        if (running) return
        clock.postFrameCallback(this)
        if (feed !== IdleAudioFeed) listener = lifecycle.coroutineScope.launch {
            feed.beatEvents.collect {
                if (motion.active && feed.isPlayingAudio) motion.trigger(feed.bpm, it.strength * options.gearKickbackAmplitude)
            }
        }
    }
    private fun stop() {
        motion.gate(false, false, false)
        clock.removeFrameCallback(this)
        listener?.cancel()
        listener = null
    }
    override fun doFrame(frameTimeNanos: Long) {
        if (!motion.active) return
        motion.frame(frameTimeNanos)
        invalidate()
        clock.postFrameCallback(this)
    }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        motion.resize(w, h, density)
        if (w > 0 && h > 0) icons.resize(w, h)
    }
    override fun onDraw(canvas: Canvas) {
        if (!motion.active) return
        if (options.wave) wave.draw(canvas, feed, options, palette, width.toFloat(), height.toFloat(), density)
        icons.draw(canvas, palette, width, height)
    }
}
