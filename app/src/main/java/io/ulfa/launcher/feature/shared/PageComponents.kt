package io.ulfa.launcher.feature.shared

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import top.yukonga.miuix.kmp.basic.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.*
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.icon.extended.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun RoundAction(icon: ImageVector, label: String, enabled: Boolean, action: () -> Unit,
    modifier: Modifier = Modifier, primary: Boolean = false, size: Dp = 42.dp) {
    val c = MiuixTheme.colorScheme
    val solid = primary && enabled
    val fill by animateColorAsState(if (solid) c.primary else c.onSurface.copy(alpha = .07f), Motion.springSpec())
    Box(modifier.size(size).pressMotion(enabled).shadow(if (solid && size > 48.dp) 8.dp else 0.dp, CircleShape)
        .clip(CircleShape).drawBehind { drawRect(fill) }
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

@Stable
internal class SystemAccess(val exempt: Boolean, val notified: Boolean, val battery: () -> Unit, val notifications: () -> Unit)
