package io.ulfa.launcher.feature.games

import androidx.compose.animation.*
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import top.yukonga.miuix.kmp.basic.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import io.ulfa.launcher.core.model.Game
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import io.ulfa.launcher.feature.sessions.LauncherState
import io.ulfa.launcher.feature.sessions.GameScreen
import io.ulfa.launcher.feature.shared.*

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
internal fun GameCard(game: Game, model: LauncherState, start: () -> Unit, showGame: (GameScreen) -> Unit, edit: () -> Unit, remove: () -> Unit, layout: () -> Unit) {
    val c = MiuixTheme.colorScheme
    val idle = model.busy == null
    val screen = model.screen?.takeIf { it.game.id == game.id && !model.stopping }
    Card(modifier = Modifier.fillMaxWidth().pressMotion().animateContentSize(Motion.springSpec()), colors = CardDefaults.defaultColors(c.surfaceContainer.copy(alpha = .88f)), cornerRadius = 22.dp, insideMargin = PaddingValues(16.dp)) {
        Text(game.entry.title, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        FlowRow(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val tags = remember(game.entry, game.loader) {
                listOfNotNull("DAC", "Unity", game.entry.arch, game.entry.backend,
                    if (game.loader) "BepInEx 开启" else if (game.entry.hasWinhttpLoader) "winhttp.dll" else null)
            }
            for (i in tags.indices) Text(tags[i], Modifier.background(c.primary.copy(.12f), RoundedCornerShape(7.dp))
                .padding(horizontal = 7.dp, vertical = 2.dp), color = c.primary, fontSize = 12.sp, lineHeight = 17.sp)
        }
        if (game.entry.arch == "x86") Text("32 位程序，部分插件或图形功能可能不兼容。", color = Color(0xFFD08A19), fontSize = 13.sp)
        Text("${game.inputMode.label} · ${game.scaling.label}\n${game.width} × ${game.height} · ${game.api.label} · ${if (game.isolated) "独立" else "共享"}前缀",
            fontSize = 14.sp, lineHeight = 21.sp, color = c.onSurfaceSecondary)
        FlowRow(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RoundAction(MiuixIcons.Play, if (screen != null) "返回游戏" else "启动游戏", screen != null || idle && model.version != null,
                    { if (screen == null) start() else showGame(screen) }, primary = true)
                RoundAction(MiuixIcons.Tune, "单游戏配置", idle, edit)
                RoundAction(MiuixIcons.GridView, "虚拟按键布局", idle, layout)
            }
            Text("删除", Modifier.clip(CircleShape).background(c.onSurface.copy(.07f)).clickable(enabled = idle, onClick = remove)
                .padding(horizontal = 18.dp, vertical = 10.dp), color = c.onSurfaceSecondary.copy(alpha = if (idle) 1f else .4f), fontSize = 14.sp)
        }
    }
}
