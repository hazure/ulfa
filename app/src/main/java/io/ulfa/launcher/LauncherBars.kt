package io.ulfa.launcher

import io.ulfa.launcher.core.model.LauncherOptions
import io.ulfa.launcher.feature.sessions.LauncherState
import io.ulfa.launcher.feature.shared.*
import android.os.Build
import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal class LauncherBackdrop(val layer: GraphicsLayer) {
    var origin by mutableStateOf(Offset.Zero)
}

internal fun Modifier.recordBackdrop(source: LauncherBackdrop, options: LauncherOptions): Modifier {
    if (Build.VERSION.SDK_INT < 31 || !(options.blur || options.floating && options.glass)) return this
    return onGloballyPositioned { source.origin = it.positionInRoot() }.drawWithContent {
        source.layer.record { this@drawWithContent.drawContent() }
        drawLayer(source.layer)
    }
}

// The shader receives only the clipped backdrop, never the navigation labels or icons.
@androidx.annotation.RequiresApi(33)
private fun lens(width: Float, height: Float): RenderEffect {
    val shader = android.graphics.RuntimeShader("""
        uniform shader image;
        uniform float2 halfSize;
        half4 main(float2 p) {
            float2 q = p - halfSize;
            float2 radial = q - float2(clamp(q.x, -halfSize.x + halfSize.y, halfSize.x - halfSize.y), 0.0);
            float t = smoothstep(0.52, 1.0, length(radial) / halfSize.y);
            half4 pixel = image.eval(p - radial * (0.19 * t));
            return mix(pixel, half4(1.0), half(t * t * (radial.y < 0.0 ? 0.36 : 0.12)));
        }
    """.trimIndent())
    shader.setFloatUniform("halfSize", width / 2f, height / 2f)
    return android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "image").asComposeRenderEffect()
}

@Composable
private fun BarMaterial(source: LauncherBackdrop, blur: Boolean, glass: Boolean, tint: Color, modifier: Modifier) {
    Crossfade(blur to glass, modifier, animationSpec = Motion.springSpec(), label = "栏材质") { (blurred, lens) ->
        MaterialLayer(source, blurred, lens, tint, Modifier.fillMaxSize())
    }
}

@Composable
private fun MaterialLayer(source: LauncherBackdrop, blur: Boolean, glass: Boolean, tint: Color, modifier: Modifier) {
    val supported = Build.VERSION.SDK_INT >= 31 && androidx.compose.ui.platform.LocalView.current.isHardwareAccelerated
    val refract = glass && Build.VERSION.SDK_INT >= 33 && supported
    var origin by remember { mutableStateOf(Offset.Zero) }
    var bounds by remember { mutableStateOf(IntSize.Zero) }
    val effect = remember(refract, bounds) {
        if (Build.VERSION.SDK_INT >= 33 && refract && bounds.height > 0 && bounds.width >= bounds.height)
            try {
                lens(bounds.width.toFloat(), bounds.height.toFloat())
            } catch (failure: IllegalArgumentException) {
                android.util.Log.w("ULFA", "Glass shader unsupported, using translucent navigation", failure)
                null
            } else null
    }
    Box(modifier.onGloballyPositioned { origin = it.positionInRoot(); bounds = it.size }) {
        if (supported && (blur || refract)) {
            Box(Modifier.matchParentSize().graphicsLayer { renderEffect = effect; clip = true }
                .then(if (blur) Modifier.blur(18.dp) else Modifier).drawBehind {
                    translate(source.origin.x - origin.x, source.origin.y - origin.y) { drawLayer(source.layer) }
                })
        }
        Box(Modifier.matchParentSize().background(tint.copy(alpha = when {
            !supported -> .92f
            blur && glass -> .68f
            blur -> .82f
            else -> .90f
        })))
    }
}

@Composable
internal fun Header(page: Page, model: LauncherState, backdrop: LauncherBackdrop, options: LauncherOptions,
    back: () -> Unit, quick: () -> Unit) {
    Box(Modifier.fillMaxWidth().height(76.dp)) {
        BarMaterial(backdrop, options.blur, false, MiuixTheme.colorScheme.background, Modifier.matchParentSize())
        Row(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            if (page == Page.Theme) {
                RoundAction(MiuixIcons.Back, "返回", true, back)
                Spacer(Modifier.width(12.dp))
            }
            Swap(page.title, Modifier.weight(1f)) { Text(it, fontSize = if (page == Page.Theme) 24.sp else 34.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1) }
            AnimatedVisibility(page == Page.Home, enter = Motion.enter, exit = Motion.exit) {
                val active = model.sessionId != null
                RoundAction(if (active) MiuixIcons.Close else MiuixIcons.Import,
                    if (active) "停止会话" else if (model.version == null) "导入运行库" else "导入游戏",
                    (active || model.busy == null) && !model.stopping, quick)
            }
        }
    }
}

@Composable
internal fun LauncherNavigation(page: Page, select: (Page) -> Unit, options: LauncherOptions,
    backdrop: LauncherBackdrop, count: Int, running: Boolean, modifier: Modifier) {
    Crossfade(options.floating, modifier, animationSpec = Motion.springSpec(), label = "底栏形态") { floating ->
        Box(Modifier.fillMaxWidth().height(92.dp), contentAlignment = Alignment.BottomCenter) {
            NavigationSurface(page, select, options, backdrop, count, running, Modifier, floating)
        }
    }
}

@Composable
private fun NavigationSurface(page: Page, select: (Page) -> Unit, options: LauncherOptions,
    backdrop: LauncherBackdrop, count: Int, running: Boolean, modifier: Modifier, floating: Boolean) {
    val glass = floating && options.glass
    val c = MiuixTheme.colorScheme
    val shape = if (floating) CircleShape else RectangleShape
    val base = if (floating) modifier.padding(horizontal = 20.dp, vertical = 12.dp).widthIn(max = 360.dp)
        .shadow(10.dp, shape) else modifier
    Box(base.fillMaxWidth().height(68.dp).clip(shape).then(if (glass) Modifier.border(1.dp,
        Brush.verticalGradient(listOf(Color.White.copy(.65f), Color.White.copy(.08f), Color.White.copy(.3f))), shape) else Modifier)) {
        BarMaterial(backdrop, options.blur, glass, c.surface, Modifier.matchParentSize())
        Box(Modifier.fillMaxSize().padding(6.dp)) { SlideMarker(page.ordinal, c.primary.copy(.12f)) }
        Row(Modifier.fillMaxSize().padding(6.dp)) {
            val tabs = listOf(Triple(Page.Home, "主页", MiuixIcons.GridView), Triple(Page.Games, "游戏", MiuixIcons.Play),
                Triple(Page.Preferences, "设置", MiuixIcons.Settings))
            for ((target, name, icon) in tabs) {
                val selected = page == target
                val color by animateColorAsState(if (selected) c.primary else c.onSurfaceSecondary, Motion.springSpec())
                val pop = animateFloatAsState(if (selected) 1.1f else 1f, Motion.springSpec())
                Column(Modifier.weight(1f).fillMaxHeight().pressMotion().clip(CircleShape)
                    .selectable(selected, role = Role.Tab, onClick = { select(target) }),
                    verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box {
                        Icon(icon, null, Modifier.size(25.dp).graphicsLayer { scaleX = pop.value; scaleY = pop.value }, tint = color)
                        androidx.compose.animation.AnimatedVisibility(options.badges && target == Page.Games,
                            Modifier.align(Alignment.TopEnd).offset(14.dp, (-2).dp), enter = Motion.enter, exit = Motion.exit) {
                            AnimatedContent(count, transitionSpec = { (Motion.enter togetherWith Motion.exit).using(null) }, label = "游戏数量") { number ->
                            val shift = transition.animateFloat(transitionSpec = { Motion.springSpec() }) {
                                when (it) { EnterExitState.PreEnter -> 1f; EnterExitState.Visible -> 0f; else -> -1f }
                            }
                            Text(if (number > 99) "99+" else "$number", Modifier.graphicsLayer { translationY = shift.value * size.height }
                                .background(c.primary, RoundedCornerShape(10.dp)).padding(horizontal = 4.dp),
                                color = c.onPrimary, fontSize = 10.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        androidx.compose.animation.AnimatedVisibility(options.badges && target == Page.Games && running,
                            Modifier.align(Alignment.BottomStart).offset((-11).dp), enter = Motion.enter, exit = Motion.exit) {
                            Icon(MiuixIcons.Play, "会话活跃", Modifier.size(11.dp).background(c.primary, CircleShape), tint = c.onPrimary)
                        }
                    }
                    Text(name, color = color, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}
