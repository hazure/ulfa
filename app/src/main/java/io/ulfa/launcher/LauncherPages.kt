package io.ulfa.launcher

import android.opengl.EGL14
import android.opengl.GLES20
import android.os.Build
import android.os.SystemClock
import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.lerp
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import io.ulfa.launcher.data.Game
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun RoundAction(icon: ImageVector, label: String, enabled: Boolean, action: () -> Unit,
    modifier: Modifier = Modifier, primary: Boolean = false, size: Dp = 42.dp) {
    val c = MiuixTheme.colorScheme
    val solid = primary && enabled
    val fill by animateColorAsState(if (solid) c.primary else c.onSurface.copy(alpha = .07f), Motion.springSpec())
    Box(modifier.size(size).pressMotion(enabled).shadow(if (solid && size > 48.dp) 8.dp else 0.dp, CircleShape)
        .clip(CircleShape).background(fill)
        .clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = action),
        contentAlignment = Alignment.Center) {
        Swap(icon) { Icon(it, label, Modifier.size(size * .55f), tint = when {
            !enabled -> c.onSurface.copy(alpha = .32f)
            solid -> c.onPrimary
            else -> c.onSurface
        }) }
    }
}

@Composable
internal fun Leading(icon: ImageVector) {
    Icon(icon, null, Modifier.padding(end = 12.dp).size(24.dp), tint = MiuixTheme.colorScheme.primary)
}

@Composable
internal fun InfoLine(icon: ImageVector, title: String, summary: String, click: (() -> Unit)? = null) {
    Swap(summary) { BasicComponent(title = title, summary = it, startAction = { Leading(icon) }, onClick = click) }
}

// Probe on a worker thread with its own tiny surface; never attach to the game's EGL context.
private fun renderer(): String {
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
internal fun Dashboard(model: Launcher, access: SystemAccess, install: () -> Unit) {
    val c = MiuixTheme.colorScheme
    val screen = model.screen
    val version = model.version
    val active = screen != null && !model.stopping
    val context = LocalContext.current
    val appVersion = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
    val gpu by produceState("读取 GPU…") { value = withContext(Dispatchers.IO) { renderer() } }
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
        Box(Modifier.fillMaxWidth().pressMotion(active || missing).clip(RoundedCornerShape(26.dp)).background(hero)
            .clickable(enabled = active || missing) {
                if (active) model.pending = screen else if (missing) install()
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

@Composable
private fun elapsedSeconds(model: Launcher, id: String?) = produceState(0L, id) {
    while (id != null) {
        value = (SystemClock.elapsedRealtime() - model.started) / 1000
        delay(1000)
    }
}

@Composable
internal fun LaunchPanel(model: Launcher) {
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
            TextButton({ model.stop(id) }, enabled = !model.stopping) { Text("取消启动", color = MiuixTheme.colorScheme.primary) }
        }
    }
}

@Composable
internal fun GameSearch(query: String, update: (String) -> Unit, idle: Boolean, add: () -> Unit,
    descending: Boolean, sort: () -> Unit) {
    val c = MiuixTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        RoundAction(MiuixIcons.Import, "导入游戏包", idle, add)
        var focused by remember { mutableStateOf(false) }
        val outline by animateColorAsState(if (focused) c.primary else Color.Transparent, Motion.springSpec())
        BasicTextField(query, update, Modifier.weight(1f).onFocusChanged { focused = it.isFocused }.clip(CircleShape)
            .border(1.5.dp, outline, CircleShape).background(c.surface).padding(horizontal = 12.dp),
            singleLine = true, textStyle = TextStyle(color = c.onSurface, fontSize = 16.sp), cursorBrush = SolidColor(c.primary),
            decorationBox = { field ->
                Row(Modifier.heightIn(min = 46.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(MiuixIcons.Search, null, Modifier.size(20.dp), tint = c.onSurfaceSecondary)
                    Box(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                        androidx.compose.animation.AnimatedVisibility(query.isEmpty(), enter = Motion.enter, exit = Motion.exit) { Text("搜索游戏", fontSize = 15.sp, color = c.onSurfaceSecondary, maxLines = 1) }
                        field()
                    }
                    AnimatedVisibility(query.isNotEmpty(), enter = Motion.enter, exit = Motion.exit) { Icon(MiuixIcons.Clear, "清空搜索", Modifier.size(24.dp).clickable { update("") }, tint = c.onSurfaceSecondary) }
                }
            })
        RoundAction(MiuixIcons.Sort, if (descending) "按名称升序" else "按名称降序", true, sort, primary = descending)
    }
}

@Composable
internal fun EmptyGames(empty: Boolean) {
    Column(Modifier.fillMaxWidth().padding(vertical = 56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(if (empty) MiuixIcons.AddFolder else MiuixIcons.Search, null, Modifier.size(64.dp), tint = MiuixTheme.colorScheme.primary)
        Text(if (empty) "导入第一款 Unity 游戏" else "没有匹配的游戏", Modifier.padding(vertical = 12.dp), fontSize = 19.sp)
        if (empty) Text("ZIP  ·  TAR.GZ  ·  TGZ  ·  TAR", fontSize = 13.sp, color = MiuixTheme.colorScheme.onSurfaceSecondary)
    }
}

@Composable
internal fun GameCard(game: Game, model: Launcher, edit: () -> Unit, remove: () -> Unit, layout: () -> Unit) {
    val c = MiuixTheme.colorScheme
    val idle = model.busy == null
    val screen = model.screen?.takeIf { it.game.id == game.id && !model.stopping }
    Card(modifier = Modifier.fillMaxWidth().pressMotion().animateContentSize(Motion.springSpec()), colors = CardDefaults.defaultColors(c.surfaceContainer.copy(alpha = .88f)), cornerRadius = 22.dp, insideMargin = PaddingValues(16.dp)) {
        Text(game.entry.title, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        FlowRow(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val tags = listOfNotNull("DAC", "Unity", game.entry.arch, game.entry.backend,
                if (game.loader) "BepInEx 开启" else if (game.entry.hasWinhttpLoader) "winhttp.dll" else null)
            for (tag in tags) Text(tag, Modifier.background(c.primary.copy(.12f), RoundedCornerShape(7.dp))
                .padding(horizontal = 7.dp, vertical = 2.dp), color = c.primary, fontSize = 12.sp, lineHeight = 17.sp)
        }
        if (game.entry.arch == "x86") Text("32 位程序，部分插件或图形功能可能不兼容。", color = Color(0xFFD08A19), fontSize = 13.sp)
        Text("${game.inputMode.label} · ${game.scaling.label}\n${game.width} × ${game.height} · ${game.api.label} · ${if (game.isolated) "独立" else "共享"}前缀",
            fontSize = 14.sp, lineHeight = 21.sp, color = c.onSurfaceSecondary)
        FlowRow(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RoundAction(MiuixIcons.Play, if (screen != null) "返回游戏" else "启动游戏", screen != null || idle && model.version != null,
                    { if (screen == null) model.play(game) else model.pending = screen }, primary = true)
                RoundAction(MiuixIcons.Tune, "单游戏配置", idle, edit)
                RoundAction(MiuixIcons.GridView, "虚拟按键布局", idle, layout)
            }
            Text("删除", Modifier.clip(CircleShape).background(c.onSurface.copy(.07f)).clickable(enabled = idle, onClick = remove)
                .padding(horizontal = 18.dp, vertical = 10.dp), color = c.onSurfaceSecondary.copy(alpha = if (idle) 1f else .4f), fontSize = 14.sp)
        }
    }
}
