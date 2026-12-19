package io.ulfa.launcher.feature.home

import android.opengl.EGL14
import android.opengl.GLES20
import android.os.Build
import androidx.compose.animation.*
import androidx.compose.ui.graphics.lerp
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import top.yukonga.miuix.kmp.basic.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import io.ulfa.launcher.feature.sessions.LauncherState
import io.ulfa.launcher.feature.sessions.GameScreen
import io.ulfa.launcher.feature.sessions.elapsedSeconds
import io.ulfa.launcher.feature.shared.*

// Probe on a worker thread with its own tiny surface; never attach to the game's EGL context.
internal fun renderer(): String {
    val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    if (display == EGL14.EGL_NO_DISPLAY || !EGL14.eglInitialize(display, null, 0, null, 0)) return "GPU 未知"
    var context = EGL14.EGL_NO_CONTEXT
    var surface = EGL14.EGL_NO_SURFACE
    try {
        val attrs = intArrayOf(EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_NONE)
        val configs = arrayOfNulls<android.opengl.EGLConfig>(1)
        val count = IntArray(1)
        if (!EGL14.eglChooseConfig(display, attrs, 0, configs, 0, 1, count, 0) || count[0] == 0) return "GPU 未知"
        context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        if (context == EGL14.EGL_NO_CONTEXT) return "GPU 未知"
        surface = EGL14.eglCreatePbufferSurface(display, configs[0],
            intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        if (surface == EGL14.EGL_NO_SURFACE || !EGL14.eglMakeCurrent(display, surface, surface, context)) return "GPU 未知"
        return GLES20.glGetString(GLES20.GL_RENDERER) ?: "GPU 未知"
    } finally {
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
        if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
        EGL14.eglTerminate(display)
    }
}

@Composable
internal fun Dashboard(model: LauncherState, gpu: String, showGame: (GameScreen) -> Unit, access: SystemAccess, install: () -> Unit) {
    val c = MiuixTheme.colorScheme
    val screen = model.screen
    val version = model.version
    val active = screen != null && !model.stopping
    val context = LocalContext.current
    val appVersion by produceState("", context) { value = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
    val id = model.sessionId
    val elapsed by elapsedSeconds(model, id)
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        val missing = version == null && model.busy == null
        AnimatedVisibility(missing || !access.exempt, enter = Motion.expand, exit = Motion.shrink) {
            val amber = if (c.background.red < .5f) Color(0xFFFFC966) else Color(0xFF8E5700)
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color(0xFFFFB221).copy(.17f))
                .clickable(onClick = if (missing) install else access.battery).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(MiuixIcons.Info, null, Modifier.size(21.dp), tint = amber)
                Swap(missing, Modifier.weight(1f)) { Text(if (it) "运行库未就绪，导入运行库" else "电池优化可能暂停后台游戏", Modifier
                    .padding(horizontal = 10.dp), color = amber, fontSize = 14.sp) }
                Icon(MiuixIcons.ChevronForward, null, Modifier.size(16.dp), tint = amber)
            }
        }
        val hero by animateColorAsState(if (active) lerp(c.primary, Color(0xFF6442EB), .48f) else c.primary, Motion.springSpec())
        Box(Modifier.fillMaxWidth().pressMotion(active || missing).clip(RoundedCornerShape(26.dp)).drawBehind { drawRect(hero) }
            .clickable(enabled = active || missing) {
                if (active) showGame(screen) else if (missing) install()
            }) {
            Swap(active, Modifier.align(Alignment.BottomEnd).offset(20.dp, 22.dp)) { Icon(if (it) MiuixIcons.Play else MiuixIcons.Layers, null,
                Modifier.size(148.dp), tint = c.onPrimary.copy(.17f)) }
            Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Swap(if (active) "正在运行  ·  ${elapsed / 60} 分 ${elapsed % 60} 秒" else "ULFAlib  /  ARM64") {
                    Text(it, color = c.onPrimary.copy(.88f), fontSize = 14.sp) }
                Swap(when {
                    active -> screen.game.entry.title
                    version != null -> "运行库就绪"
                    missing -> "等待导入"
                    else -> "检查运行库"
                }) { Text(it, color = c.onPrimary, fontSize = 26.sp, lineHeight = 34.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis) }
                Swap(when {
                    active -> "返回游戏  ›"
                    version != null -> "核心 $version  ·  已通过校验"
                    else -> "首次使用需要完整运行库包"
                }) { Text(it, color = c.onPrimary, fontSize = 15.sp) }
            }
        }
        Card(modifier = Modifier.fillMaxWidth().animateContentSize(Motion.springSpec()), colors = CardDefaults.defaultColors(c.surfaceContainer.copy(alpha = .88f)), cornerRadius = 22.dp) {
            InfoLine(MiuixIcons.Info, "应用版本", "ULFA $appVersion")
            InfoLine(MiuixIcons.Layers, "运行库摘要", version?.let { "ULFAlib $it · ARM64 · Wine / DXVK / DAC" } ?: "未通过校验")
            InfoLine(MiuixIcons.Phone, "设备与 GPU", "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}\n$gpu")
            InfoLine(MiuixIcons.Lock, "后台保活", (if (access.exempt) "已忽略电池优化" else "受电池优化限制") +
                if (access.notified) " · 已允许通知" else " · 通知已关闭", if (access.exempt) access.notifications else access.battery)
            InfoLine(MiuixIcons.Recent, "当前容器", when {
                model.stopping -> "正在停止"
                active -> "${screen.game.entry.title} · ${elapsed} 秒"
                id != null -> "启动中 · ${model.busy}"
                else -> "空闲"
            })
        }
    }
}
