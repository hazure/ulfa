package io.ulfa.launcher.feature.shared

import io.ulfa.launcher.core.model.LauncherOptions
import android.os.Build
import android.os.SystemClock
import androidx.activity.BackEventCompat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal object Motion {
    fun <T> springSpec() = spring<T>(dampingRatio = .9f, stiffness = 440f)
    val enter = fadeIn(springSpec()) + scaleIn(springSpec(), initialScale = .91f)
    val exit = fadeOut(springSpec()) + scaleOut(springSpec(), targetScale = .93f)
    val expand = fadeIn(springSpec()) + expandVertically(animationSpec = springSpec())
    val shrink = fadeOut(springSpec()) + shrinkVertically(animationSpec = springSpec())
    fun accepts(distance: Float, velocity: Float) = distance > .35f || velocity > 1.1f
    fun parallax(push: Boolean) = if (push) .30f else .035f
}

internal enum class Source { System, Edge, Button }

// A release retains ownership until the spring arrives. A stale callback cannot pop a new route.
internal class BackSession {
    var owner: Source? = null
        private set
    var progress = 0f
        private set
    var direction = 1f
        private set
    var touchY = -1f
        private set
    var settling = false
        private set
    private var committed = false
    fun begin(source: Source): Boolean {
        if (owner != null || committed) return false
        owner = source
        return true
    }
    fun move(source: Source, value: Float, right: Boolean, y: Float) {
        if (owner != source || settling) return
        progress = value.coerceIn(0f, 1f)
        direction = if (right) -1f else 1f
        touchY = y
    }
    fun release(source: Source): Boolean {
        if (owner != source || settling) return false
        settling = true
        return true
    }
    fun complete(commit: Boolean, pop: () -> Unit) {
        if (!settling) return
        settling = false
        owner = null
        committed = commit
        progress = if (commit) 1f else 0f
        if (commit) pop()
    }
}

internal val DeviceDensity = staticCompositionLocalOf { Density(1f) }
internal val LocalOptions = staticCompositionLocalOf { LauncherOptions() }
internal val LocalParentMotion = compositionLocalOf<BackMotion?> { null }

@Stable
internal class BackMotion(private val scope: CoroutineScope, initialPush: Boolean, enter: Boolean) {
    var push by mutableStateOf(initialPush)
    private val session = BackSession()
    private var arrival: Job? = null
    private var amount by mutableFloatStateOf(if (enter) 1f else 0f)
    private var interactive by mutableStateOf(false)
    private var direction by mutableFloatStateOf(1f)
    private var y by mutableFloatStateOf(-1f)
    private var start = 0f
    private var velocity = 0f
    private var lastTime = 0L
    private var lastValue = 0f
    private var finish by mutableFloatStateOf(0f)
    var returning by mutableStateOf(false)
        private set
    var child by mutableStateOf<BackMotion?>(null)
    val reveal get() = amount.coerceIn(0f, 1f)

    fun arrive() {
        arrival = scope.launch { animate(amount, 0f, animationSpec = Motion.springSpec()) { value, _ -> amount = value } }
    }
    fun begin(source: Source): Boolean {
        if (child != null || !session.begin(source)) return false
        arrival?.cancel()
        returning = true
        start = reveal
        velocity = 0f
        lastTime = 0L
        lastValue = start
        interactive = source != Source.Button && start == 0f
        direction = 1f
        y = -1f
        return true
    }
    fun move(source: Source, value: Float, right: Boolean, touchY: Float, time: Long) {
        if (session.owner != source || session.settling) return
        session.move(source, value, right, touchY)
        direction = session.direction
        y = session.touchY
        amount = start + (1f - start) * session.progress
        val dt = time - lastTime
        if (lastTime > 0 && dt in 1..140) velocity = ((amount - lastValue) * 1000f / dt).coerceIn(-4f, 4f)
        lastTime = time
        lastValue = amount
    }
    fun settle(source: Source, commit: Boolean, speed: Float = velocity, pop: () -> Unit) {
        if (!session.release(source)) return
        if (lastTime == 0L) interactive = false
        val from = reveal
        scope.launch {
            val travel = if (commit) 1f - from else -from
            val launch = if (travel == 0f) 0f else (speed / travel).coerceIn(-4f, 4f)
            animate(0f, 1f, initialVelocity = launch, animationSpec = Motion.springSpec()) { value, _ ->
                amount = from + travel * value
                if (commit && interactive) finish = value.coerceIn(0f, 1f)
            }
            amount = if (commit) 1f else 0f
            if (!commit) returning = false
            session.complete(commit, pop)
        }
    }
    fun close(action: () -> Unit) {
        if (begin(Source.Button)) settle(Source.Button, true, pop = action)
    }
    fun front(modifier: Modifier, dialog: Boolean = false) = modifier.graphicsLayer {
        val p = reveal
        val tracking = interactive
        val dx = when {
            tracking -> p * .32f + finish * .68f
            push -> p
            else -> p * .065f
        }
        translationX = size.width * direction * dx
        translationY = if (tracking && y >= 0f) (y - size.height / 2f).coerceIn(-size.height * .5f, size.height * .5f) * .09f * p
            else if (!push) 24.dp.toPx() * p else 0f
        scaleX = 1f - p * when { tracking -> .12f; push -> 0f; dialog -> .11f; else -> .055f }
        scaleY = scaleX
        alpha = when { tracking -> 1f - finish; push -> 1f; else -> 1f - p }
        if (p > 0f) {
            shape = RoundedCornerShape((28f * p).dp)
            clip = true
            shadowElevation = 14.dp.toPx() * p
        } else {
            clip = false
            shadowElevation = 0f
        }
    }
    fun behind(modifier: Modifier) = modifier.graphicsLayer {
        val remaining = 1f - reveal
        scaleX = 1f - .06f * remaining
        scaleY = scaleX
        translationX = -direction * size.width * Motion.parallax(push) * remaining
    }
    fun shade(modifier: Modifier, opacity: Float = .22f) = modifier.drawBehind {
        drawRect(Color.Black.copy(alpha = opacity * (1f - reveal)))
    }
    @Composable
    fun edge(modifier: Modifier, enabled: Boolean, canPop: () -> Boolean = { true }, pop: () -> Unit): Modifier {
        if (!enabled || child != null) return modifier
        val allow by rememberUpdatedState(canPop)
        val latest by rememberUpdatedState(pop)
        val density = androidx.compose.ui.platform.LocalDensity.current
        val reserved = if (LocalOptions.current.predictive && Build.VERSION.SDK_INT >= 34)
            WindowInsets.systemGestures.getLeft(density, androidx.compose.ui.unit.LayoutDirection.Ltr) else 0
        return modifier.pointerInput(this, reserved) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                if (down.position.x < reserved || down.position.x > reserved + 28.dp.toPx()) return@awaitEachGesture
                val first = awaitHorizontalTouchSlopOrCancellation(down.id) { change, dx -> if (dx > 0) change.consume() }
                    ?: return@awaitEachGesture
                if (!begin(Source.Edge)) return@awaitEachGesture
                val tracker = VelocityTracker()
                tracker.addPosition(down.uptimeMillis, down.position)
                val width = size.width.coerceAtLeast(1).toFloat()
                fun track(event: PointerInputChange) {
                    tracker.addPosition(event.uptimeMillis, event.position)
                    move(Source.Edge, (event.position.x - down.position.x) / width, false, event.position.y, event.uptimeMillis)
                    event.consume()
                }
                var commit = false
                var speed = 0f
                try {
                    track(first)
                    val ended = horizontalDrag(first.id) { track(it) }
                    speed = tracker.calculateVelocity().x / width
                    commit = ended && Motion.accepts(session.progress, speed) && allow()
                } finally { settle(Source.Edge, commit, speed, latest) }
            }
        }
    }
}

@Composable
internal fun rememberMotion(enter: Boolean = true): BackMotion {
    val scope = rememberCoroutineScope()
    val options = LocalOptions.current
    val motion = remember { BackMotion(scope, options.push, enter) }
    SideEffect { motion.push = options.push }
    if (enter) LaunchedEffect(motion) { motion.arrive() }
    return motion
}

@Composable
internal fun BackMotion.BindBack(enabled: Boolean = true, canPop: () -> Boolean = { true }, pop: () -> Unit) {
    val predictive = Build.VERSION.SDK_INT >= 33 && LocalOptions.current.predictive
    val latest by rememberUpdatedState(pop)
    val allow by rememberUpdatedState(canPop)
    val active = enabled && child == null
    BackHandler(active && !predictive) { if (allow()) close(latest) }
    PredictiveBackHandler(enabled = active && predictive) { events ->
        val acquired = begin(Source.System)
        var commit = false
        try {
            events.collect { event ->
                if (acquired) move(Source.System, event.progress, event.swipeEdge == BackEventCompat.EDGE_RIGHT,
                    event.touchY, event.frameTimeMillis.takeIf { it > 0 } ?: SystemClock.uptimeMillis())
            }
            commit = acquired && allow()
        } finally {
            // The predictive flow is cancelled by Android. Settle on the composition's scope instead.
            if (acquired) settle(Source.System, commit, pop = latest)
        }
    }
}

@Composable
internal fun MotionDialog(onDismissRequest: () -> Unit, title: @Composable () -> Unit,
    text: @Composable () -> Unit, confirmButton: @Composable BackMotion.() -> Unit,
    dismissButton: (@Composable BackMotion.() -> Unit)? = null) {
    val motion = rememberMotion()
    val parent = LocalParentMotion.current
    val focus = LocalFocusManager.current
    val dismiss by rememberUpdatedState(onDismissRequest)
    DisposableEffect(motion, parent) {
        focus.clearFocus(true)
        parent?.child = motion
        onDispose { if (parent?.child === motion) parent.child = null }
    }
    motion.BindBack { dismiss() }
    Box(motion.edge(Modifier.fillMaxSize(), LocalOptions.current.edge) { dismiss() }
        .semantics { paneTitle = "对话框" }, contentAlignment = Alignment.Center) {
        Box(motion.shade(Modifier.matchParentSize(), .43f).clickable(remember { MutableInteractionSource() },
            indication = null) { motion.close(dismiss) })
        PanelSurface(motion.front(Modifier.padding(18.dp).widthIn(max = 520.dp).fillMaxWidth(), dialog = true),
            shape = RoundedCornerShape(28.dp), color = MiuixTheme.colorScheme.surface) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                CompositionLocalProvider(PanelStyle provides MiuixTheme.textStyles.title2, content = title)
                Box(Modifier.weight(1f, fill = false)) { CompositionLocalProvider(PanelStyle provides MiuixTheme.textStyles.body2, content = text) }
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    dismissButton?.invoke(motion)
                    confirmButton(motion)
                }
            }
        }
    }
}

@Composable
internal fun MotionLayer(motion: BackMotion, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val child = motion.child
    Box(child?.behind(modifier) ?: modifier) {
        content()
    }
}

@Composable
internal fun SlideMarker(index: Int, color: Color, modifier: Modifier = Modifier) {
    val offset = animateFloatAsState(index.toFloat(), Motion.springSpec(), label = "选择器")
    Box(modifier.fillMaxWidth(1f / 3f).fillMaxHeight().graphicsLayer { translationX = size.width * offset.value }
        .background(color, RoundedCornerShape(50)))
}

@Composable
internal fun Modifier.pressMotion(enabled: Boolean = true): Modifier {
    if (!enabled) return this
    var held by remember { mutableStateOf(false) }
    val scale = animateFloatAsState(if (held) .97f else 1f, Motion.springSpec(), label = "按压")
    return graphicsLayer { scaleX = scale.value; scaleY = scale.value }.pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            held = true
            try { waitForUpOrCancellation(PointerEventPass.Initial) } finally { held = false }
        }
    }
}

@Composable
internal fun <T> Swap(value: T, modifier: Modifier = Modifier, content: @Composable (T) -> Unit) {
    AnimatedContent(value, modifier, transitionSpec = { (Motion.enter togetherWith Motion.exit).using(null) },
        label = "内容替换") { content(it) }
}
