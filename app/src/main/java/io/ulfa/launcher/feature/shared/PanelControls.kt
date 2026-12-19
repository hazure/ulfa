package io.ulfa.launcher.feature.shared

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal val errorTone: Color
    @Composable get() = if (MiuixTheme.colorScheme.background.red < .5f) Color(0xFFE89A99) else Color(0xFFB34E51)

internal val PanelStyle = compositionLocalOf { TextStyle(fontSize = 16.sp) }

@Composable
internal fun PanelText(text: String, modifier: Modifier = Modifier, color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified, fontWeight: FontWeight? = null, fontFamily: FontFamily? = null,
    maxLines: Int = Int.MAX_VALUE, style: TextStyle = PanelStyle.current) {
    Text(text, modifier, color = when {
        color != Color.Unspecified -> color
        style.color != Color.Unspecified -> style.color
        else -> MiuixTheme.colorScheme.onSurface
    }, fontSize = fontSize, fontWeight = fontWeight, fontFamily = fontFamily, maxLines = maxLines, style = style)
}

@Composable
internal fun PanelSurface(modifier: Modifier = Modifier, shape: Shape, color: Color, content: @Composable () -> Unit) {
    Box(modifier.clip(shape).background(color).pointerInput(Unit) { awaitPointerEventScope {
        while (true) awaitPointerEvent()
    } }) { content() }
}

@Composable
internal fun PanelAction(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    filled: Boolean = false, outlined: Boolean = false, compact: Boolean = false,
    color: Color = Color.Unspecified, content: @Composable RowScope.() -> Unit) {
    val c = MiuixTheme.colorScheme
    val ink = when {
        !enabled -> c.onSurface.copy(.38f)
        color != Color.Unspecified -> color
        filled -> c.onPrimary
        else -> c.primary
    }
    val frame = when {
        filled -> Modifier.background(c.primary)
        outlined -> Modifier.border(1.dp, c.onSurface.copy(.45f), CircleShape)
        else -> Modifier
    }
    CompositionLocalProvider(PanelStyle provides TextStyle(color = ink, fontSize = 14.sp, fontWeight = FontWeight.Medium)) {
        Row(modifier.defaultMinSize(58.dp, 48.dp).clip(CircleShape).pressMotion(enabled)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).then(frame)
            .padding(horizontal = if (compact || !filled && !outlined) 12.dp else 24.dp),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically, content = content)
    }
}

@Composable
internal fun PanelIconAction(onClick: () -> Unit, modifier: Modifier, enabled: Boolean = true, content: @Composable () -> Unit) {
    Box(modifier.clip(CircleShape).clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center) { content() }
}

@Composable
internal fun ChoiceChip(selected: Boolean, onClick: () -> Unit, label: @Composable () -> Unit,
    leadingIcon: (@Composable () -> Unit)? = null) {
    val c = MiuixTheme.colorScheme
    val shape = RoundedCornerShape(8.dp)
    val ink = if (selected) c.primary else c.onSurface
    CompositionLocalProvider(PanelStyle provides TextStyle(color = ink, fontSize = 14.sp)) {
        Row(Modifier.heightIn(min = 48.dp).selectable(selected, role = Role.Checkbox, onClick = onClick)
            .padding(vertical = 8.dp).clip(shape).background(if (selected) c.primary.copy(.16f) else Color.Transparent)
            .border(1.dp, ink.copy(.45f), shape).heightIn(min = 32.dp).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            leadingIcon?.invoke()
            label()
        }
    }
}

@Composable
internal fun PanelField(value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier,
    label: @Composable () -> Unit, placeholder: (@Composable () -> Unit)? = null, singleLine: Boolean = false,
    minLines: Int = 1, maxLines: Int = Int.MAX_VALUE, isError: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default, keyboardActions: KeyboardActions = KeyboardActions.Default) {
    val c = MiuixTheme.colorScheme
    var focused by remember { mutableStateOf(false) }
    val ink = when { isError -> errorTone; focused -> c.primary; else -> c.onSurfaceSecondary }
    BasicTextField(value, onValueChange, modifier.onFocusChanged { focused = it.isFocused }
        .semantics { if (isError) error("输入无效") }.border(if (focused) 2.dp else 1.dp, ink, RoundedCornerShape(6.dp))
        .defaultMinSize(280.dp, 56.dp).padding(horizontal = 14.dp, vertical = 8.dp),
        singleLine = singleLine, minLines = minLines, maxLines = if (singleLine) 1 else maxLines,
        textStyle = TextStyle(color = c.onSurface, fontSize = 16.sp), cursorBrush = SolidColor(ink),
        keyboardOptions = keyboardOptions, keyboardActions = keyboardActions, decorationBox = { field ->
            Column(verticalArrangement = Arrangement.Center) {
                CompositionLocalProvider(PanelStyle provides TextStyle(color = ink, fontSize = 12.sp), content = label)
                Box {
                    if (value.isEmpty()) placeholder?.invoke()
                    field()
                }
            }
        })
}

@Composable
internal fun PanelDivider(color: Color = MiuixTheme.colorScheme.onSurface.copy(.12f)) {
    Spacer(Modifier.fillMaxWidth().height(1.dp).background(color))
}
