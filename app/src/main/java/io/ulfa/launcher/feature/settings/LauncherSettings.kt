package io.ulfa.launcher.feature.settings

import io.ulfa.launcher.core.model.LauncherOptions
import io.ulfa.launcher.core.model.Appearance
import io.ulfa.launcher.feature.sessions.LauncherState
import io.ulfa.launcher.feature.shared.*
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import io.ulfa.launcher.feature.background.BackgroundOptions
import io.ulfa.launcher.feature.sessions.TouchDragConfig
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.ulfa.launcher.core.model.InputMode
import io.ulfa.launcher.core.model.Scaling
import io.ulfa.launcher.feature.background.BackgroundSettings
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.extra.SuperArrow
import top.yukonga.miuix.kmp.extra.SuperSwitch
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

@Composable
private fun Group(label: String? = null, body: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        if (label != null) Text(label, Modifier.padding(start = 16.dp, bottom = 8.dp), fontSize = 14.sp,
            color = MiuixTheme.colorScheme.onSurfaceSecondary)
        Card(modifier = Modifier.fillMaxWidth(), cornerRadius = 22.dp, colors = CardDefaults.defaultColors(MiuixTheme.colorScheme.surfaceContainer.copy(alpha = .88f)), content = body)
    }
}

@Composable
private fun LinkRow(icon: ImageVector, title: String, summary: String? = null, enabled: Boolean = true, action: () -> Unit) {
    SuperArrow(title = title, summary = summary, startAction = { Leading(icon) }, enabled = enabled, onClick = action)
}

@Composable
internal fun SettingsPage(state: LauncherState, background: BackgroundOptions, saveBackground: (BackgroundOptions) -> Unit,
    readLogs: () -> Unit, clearLogs: () -> Unit, save: (LauncherOptions) -> Unit, o: LauncherOptions, access: SystemAccess, install: () -> Unit,
    theme: () -> Unit, tuning: () -> Unit, environment: () -> Unit, verify: () -> Unit) {
    val idle = state.busy == null
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Group("外观") { LinkRow(MiuixIcons.Theme, "主题设置", action = theme) }
        Column {
            SmallTitle("背景动效")
            Group { BackgroundSettings(background, saveBackground) }
        }
        Group("运行库") {
            LinkRow(MiuixIcons.Import, "导入运行库", "完整包或四文件增量包", idle, install)
            LinkRow(MiuixIcons.Scan, "校验运行库完整性", state.version?.let { "ULFAlib $it" } ?: "尚未就绪", idle, verify)
            LinkRow(MiuixIcons.File, "查看运行日志", "ulfa.log", idle) { readLogs() }
            LinkRow(MiuixIcons.Delete, "清空日志", "本次和上次运行记录", idle) { clearLogs() }
            InfoLine(MiuixIcons.Folder, "本地存储", state.storage)
        }
        Group("默认容器参数") {
            ChoiceRow(InputMode.entries.map { it.label }, o.input.ordinal, "默认输入模式", summary = "用于新导入的游戏",
                startAction = { Leading(MiuixIcons.GridView) }, onSelectedIndexChange = { save(o.copy(input = InputMode.entries[it])) })
            ChoiceRow(Scaling.entries.map { it.label }, o.filter.ordinal, "画面缩放滤波", summary = "用于新导入的游戏",
                startAction = { Leading(MiuixIcons.Image) }, onSelectedIndexChange = { save(o.copy(filter = Scaling.entries[it])) })
            LinkRow(MiuixIcons.Lock, "后台保活", if (access.exempt) "已忽略电池优化" else "申请忽略电池优化", action = access.battery)
            LinkRow(MiuixIcons.Messages, "通知权限", if (access.notified) "已允许" else "未允许", action = access.notifications)
            LinkRow(MiuixIcons.Tune, "触控长按拖动灵敏度", action = tuning)
            LinkRow(MiuixIcons.Edit, "启动环境", "全局环境变量", idle, environment)
        }
    }
}

@Composable
private fun Setting(icon: ImageVector, title: String, note: String, checked: Boolean, enabled: Boolean = true, update: (Boolean) -> Unit) {
    SuperSwitch(checked, update, title, summary = note, startAction = { Leading(icon) }, enabled = enabled)
}

@Composable
internal fun ThemeSettings(save: (LauncherOptions) -> Unit, o: LauncherOptions) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        AppearanceChoice(o, save)
        Group {
            Setting(MiuixIcons.Theme, "启用 Monet 颜色", "利用壁纸颜色", o.monet) { save(o.copy(monet = it)) }
        }
        Group {
            Setting(MiuixIcons.Background, "模糊", "启用顶栏和底栏的模糊效果", o.blur) { save(o.copy(blur = it)) }
            Setting(MiuixIcons.HorizontalSplit, "悬浮底栏", "使用 Apple 风格的悬浮底栏", o.floating) { save(o.copy(floating = it)) }
            AnimatedVisibility(o.floating, enter = Motion.expand, exit = Motion.shrink) {
                Setting(MiuixIcons.Layers, "液态玻璃", "在悬浮底栏上启用液态玻璃效果", o.glass, o.floating) { save(o.copy(glass = it)) }
            }
            Setting(MiuixIcons.Messages, "导航栏角标", "在导航栏显示游戏数量与运行状态", o.badges) { save(o.copy(badges = it)) }
        }
        Group {
            val systemBack = Build.VERSION.SDK_INT >= 33
            Setting(MiuixIcons.Undo, "预测性返回手势", "Android 14 起支持系统手势跟手预览", o.predictive, systemBack) {
                save(o.copy(predictive = it))
            }
            Setting(MiuixIcons.Back, "横移返回手势", if (systemBack && o.predictive) "系统手势优先，其余左边缘可横移" else "从屏幕左边缘横移返回上一页",
                o.edge) { save(o.copy(edge = it)) }
            ChoiceRow(listOf("iOS 风格", "默认过渡"), if (o.push) 0 else 1, "页面切换手势",
                startAction = { Leading(MiuixIcons.Sidebar) }, onSelectedIndexChange = { save(o.copy(push = it == 0)) })
            LinkRow(MiuixIcons.ZoomOut, "界面缩放", "${o.scale}%") { expanded = !expanded }
            AnimatedVisibility(visible = expanded, enter = Motion.expand, exit = Motion.shrink) {
                ScaleSlider(o, save)
            }
        }
    }
}

@Composable
private fun ChoiceRow(items: List<String>, index: Int, title: String, summary: String? = null,
    startAction: @Composable () -> Unit, onSelectedIndexChange: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    SuperArrow(title = title, summary = listOfNotNull(items[index], summary).joinToString(" · "),
        startAction = startAction, onClick = { open = !open })
    AnimatedVisibility(open, enter = Motion.expand + Motion.enter, exit = Motion.shrink + Motion.exit) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
            items.forEachIndexed { i, item ->
                val c = MiuixTheme.colorScheme
                Text(item, Modifier.fillMaxWidth().pressMotion().clip(CircleShape)
                    .background(if (i == index) c.primary.copy(.12f) else Color.Transparent)
                    .selectable(i == index, role = Role.RadioButton) { onSelectedIndexChange(i); open = false }
                    .padding(14.dp), color = if (i == index) c.primary else c.onSurface)
            }
        }
    }
}

@Composable
internal fun SensitivityPanel(c: TouchDragConfig, save: (TouchDragConfig) -> Unit, dismiss: () -> Unit) {
    MotionDialog(dismiss, { Text("长按拖动灵敏度") }, {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("拖动行程倍率  ${c.dragSpeed}×")
            Slider(c.dragSpeed, { save(c.copy(dragSpeed = it)) }, valueRange = .5f..2.5f, steps = 19)
            Text("单指长按时间  ${c.leftHoldMs} ms")
            Slider(c.leftHoldMs.toFloat(), { save(c.copy(leftHoldMs = it.roundToInt())) }, valueRange = 40f..250f, steps = 41)
            Text("双指右键长按时间  ${c.rightHoldMs} ms")
            Slider(c.rightHoldMs.toFloat(), { save(c.copy(rightHoldMs = it.roundToInt())) }, valueRange = 120f..450f, steps = 32)
            Text("起手防抖阈值  ${c.dragSlopScale}×")
            Slider(c.dragSlopScale, { save(c.copy(dragSlopScale = it)) }, valueRange = .5f..2f, steps = 14)
        }
    }, { PanelAction({ close(dismiss) }) { Text("完成") } },
        { PanelAction({ save(TouchDragConfig()) }) { Text("恢复默认") } })
}

@Composable
private fun AppearanceChoice(o: LauncherOptions, save: (LauncherOptions) -> Unit) {
    val c = MiuixTheme.colorScheme
    Box(Modifier.fillMaxWidth().clip(CircleShape).background(c.onSurface.copy(.07f)).padding(4.dp).height(46.dp)) {
    SlideMarker(o.appearance.ordinal, c.surface)
    Row(Modifier.fillMaxSize(),
        verticalAlignment = Alignment.CenterVertically) {
        listOf("跟随系统", "浅色", "深色").forEachIndexed { index, name ->
            val selected = o.appearance.ordinal == index
            Box(Modifier.weight(1f).clip(CircleShape).pressMotion()
                .selectable(selected, role = Role.RadioButton) { save(o.copy(appearance = Appearance.entries[index])) }
                .heightIn(min = 44.dp), contentAlignment = Alignment.Center) {
                Text(name, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = animateColorAsState(if (selected) c.primary else c.onSurface, Motion.springSpec()).value)
            }
        }
    }
    }
}

@Composable
private fun ScaleSlider(o: LauncherOptions, save: (LauncherOptions) -> Unit) {
    val c = MiuixTheme.colorScheme
    CompositionLocalProvider(LocalDensity provides DeviceDensity.current) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 16.dp)) {
            Slider(o.scale.toFloat(), { save(o.copy(scale = it.roundToInt())) },
                modifier = Modifier.fillMaxWidth(), valueRange = 75f..125f, steps = 49)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("75%", fontSize = 13.sp)
                Text("100%", Modifier.clickable { save(o.copy(scale = 100)) }, color = c.primary, fontSize = 13.sp)
                Text("125%", fontSize = 13.sp)
            }
        }
    }
}
