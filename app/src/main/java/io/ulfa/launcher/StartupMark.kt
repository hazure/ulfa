package io.ulfa.launcher

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import top.yukonga.miuix.kmp.basic.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

internal class ColdEntry {
    private var first = true
    fun take(launcher: Boolean, restored: Boolean, active: Boolean): Boolean {
        val play = first && launcher && !restored && !active
        first = false
        return play
    }
}

@Composable
internal fun StartupMark(dark: Boolean, done: () -> Unit) {
    val clock = remember { Animatable(0f) }
    val blue = Color(0xFF3482FF)
    val shine = remember { listOf(Color.Transparent, Color.White.copy(.6f), Color.Transparent) }
    val base = if (isSystemInDarkTheme()) Color.Black else Color.White
    val target = if (dark) Color.Black else Color.White
    val end by rememberUpdatedState(done)
    LaunchedEffect(Unit) {
        clock.animateTo(820f, tween(820, easing = LinearEasing))
        end()
    }
    fun stage(from: Int, duration: Int) = LinearOutSlowInEasing.transform(((clock.value - from) / duration).coerceIn(0f, 1f))
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - stage(610, 210) }
        .drawBehind { drawRect(lerp(base, target, stage(0, 240))) }, contentAlignment = Alignment.Center) {
        Image(painterResource(R.drawable.start_mark), null, Modifier.size(288.dp).graphicsLayer {
            translationY = -24.dp.toPx() * stage(100, 370)
            scaleX = 1f + .065f * stage(0, 160) - .065f * stage(160, 240)
            scaleY = scaleX
        }.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .then(Modifier.drawWithContent {
                drawContent()
                val x = size.width * (.24f + .54f * stage(55, 435))
                drawRect(Brush.linearGradient(shine,
                    Offset(x - 22.dp.toPx(), size.height / 2), Offset(x + 22.dp.toPx(), size.height / 2 - 12.dp.toPx())),
                    blendMode = BlendMode.SrcAtop)
            }), colorFilter = ColorFilter.tint(blue))
        Text("ULFA", Modifier.graphicsLayer {
            alpha = stage(190, 250)
            translationY = (55f - 12f * stage(190, 300)).dp.toPx()
        }, fontSize = 23.sp, fontWeight = FontWeight.SemiBold, color = blue)
    }
}
