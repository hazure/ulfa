package io.ulfa.launcher.feature.sessions

import android.os.SystemClock
import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.extended.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import io.ulfa.launcher.feature.shared.*

@Composable
internal fun elapsedSeconds(model: LauncherState, id: String?) = produceState(0L, id) {
    while (id != null) {
        value = (SystemClock.elapsedRealtime() - model.started) / 1000
        delay(1000)
    }
}

@Composable
internal fun LaunchPanel(model: LauncherState, stop: (String) -> Unit) {
    val id = model.sessionId
    val phase = model.phase
    val elapsed by elapsedSeconds(model, id)
    Card(modifier = Modifier.fillMaxWidth(), insideMargin = PaddingValues(18.dp)) {
        Swap(model.busy.orEmpty()) { Text(it, maxLines = 1, fontWeight = FontWeight.Medium) }
        Spacer(Modifier.height(8.dp))
        val fraction = animateFloatAsState(phase?.let { it.step.toFloat() / it.totalSteps } ?: 0f, Motion.springSpec())
        Swap(phase) { phase -> if (phase == null) LinearProgressIndicator(Modifier.fillMaxWidth()) else Column {
            val kind = if (phase.coldStart) "冷启动" else "热启动"
            Text("$kind  ${phase.step}/${phase.totalSteps}  ·  ${phase.detail}", fontSize = 14.sp)
            LinearProgressIndicator({ fraction.value }, Modifier.fillMaxWidth())
        } }
        if (id != null) Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (model.stopping) "正在结束会话…" else "已耗时 $elapsed 秒", Modifier.weight(1f))
            TextButton({ stop(id) }, enabled = !model.stopping) { Text("取消启动", color = MiuixTheme.colorScheme.primary) }
        }
    }
}
