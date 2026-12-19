package io.ulfa.launcher.controls

import androidx.compose.animation.*
import io.ulfa.launcher.feature.shared.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.*
import io.ulfa.launcher.feature.shared.PanelText as Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.Switch
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

private val AccentPalette = listOf(
    "#3482FF",
    "#90CAF9",
    "#A5D6A7",
    "#FFE082",
    "#CE93D8",
    "#FFAB91"
)

@Composable
internal fun Inspector(selected: String?, layout: ControlLayout, updateControl: ControlUpdate, dismiss: () -> Unit,
    pick: (KeyPickerTarget) -> Unit, duplicate: (ControlItem) -> Unit, delete: (ControlItem) -> Unit) {
    // 4. Smart-Docked Inspector Panel (docks opposite to selected control so it never covers it)
    AnimatedContent(selected, modifier = Modifier.fillMaxSize(),
        transitionSpec = { (Motion.enter togetherWith Motion.exit).using(null) }, label = "属性面板") { id ->
        if (id == null) return@AnimatedContent
        val selectedControl = layout.controls.firstOrNull { it.id == id } ?: return@AnimatedContent
        Box(Modifier.fillMaxSize()) {
            val dockEnd = selectedControl.x < 0.5f
            PanelSurface(
                color = Color(0xFF181C24).copy(alpha = 0.94f),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .align(if (dockEnd) Alignment.CenterEnd else Alignment.CenterStart)
                    .padding(top = 56.dp, bottom = 12.dp, start = 10.dp, end = 10.dp)
                    .width(270.dp)
                    .fillMaxHeight()
            ) {
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    InspectorTitle(selectedControl, dismiss)
                    if (selectedControl.type == ControlType.BUTTON) ButtonProperties(selectedControl, updateControl, pick)
                    else DirectionProperties(selectedControl, updateControl, pick)
                    StyleProperties(selectedControl, updateControl)
                    ControlActions({ duplicate(selectedControl) }, { delete(selectedControl) })
                }
            }
        }
    }
}

@Composable
private fun InspectorTitle(selectedControl: ControlItem, dismiss: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = when (selectedControl.type) {
                ControlType.BUTTON -> "按钮属性"
                ControlType.DPAD -> "十字键属性"
                ControlType.JOYSTICK -> "摇杆属性"
            },
            color = Color.White,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp
        )
        PanelIconAction(onClick = { dismiss() }, modifier = Modifier.size(28.dp)) {
            Icon(MiuixIcons.Close, contentDescription = "关闭", tint = Color.White)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ButtonProperties(selectedControl: ControlItem, updateControl: ControlUpdate, pick: (KeyPickerTarget) -> Unit) {
    PanelField(
        value = selectedControl.label,
        onValueChange = { txt ->
            updateControl(selectedControl.id) { it.copy(label = txt.take(16)) }
        },
        label = { Text("显示文字", fontSize = 11.sp) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )

    // Key bindings
    val keys = selectedControl.button?.keys.orEmpty()
    Text("绑定按键 (${keys.size}/4)", color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        keys.forEach { k ->
            PanelSurface(
                color = Color(0xFF3482FF).copy(alpha = 0.2f),
                shape = RoundedCornerShape(6.dp)
            ) {
                Text(
                    text = EvdevKeyCatalog.labelFor(k),
                    color = Color(0xFF90BFFF),
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
    }
    PanelAction(outlined = true,
        onClick = { pick(KeyPickerTarget.BUTTON_KEYS) },
        modifier = Modifier.fillMaxWidth()
    ) {
        Text("选择绑定键码", fontSize = 12.sp)
    }

    // Trigger mode
    Text("触发模式", color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ButtonTriggerMode.entries.forEach { mode ->
            ChoiceChip(
                selected = selectedControl.button?.triggerMode == mode,
                onClick = {
                    updateControl(selectedControl.id, recordUndo = true) {
                        it.copy(button = (it.button ?: ButtonBinding(listOf(44))).copy(triggerMode = mode))
                    }
                },
                label = { Text(mode.displayName, fontSize = 11.sp) }
            )
        }
    }

    // Shape
    Text("外观形状", color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(ControlShape.CIRCLE, ControlShape.ROUNDED_RECT, ControlShape.PILL).forEach { sh ->
            ChoiceChip(
                selected = selectedControl.style.shape == sh,
                onClick = {
                    updateControl(selectedControl.id, recordUndo = true) {
                        it.copy(style = it.style.copy(shape = sh))
                    }
                },
                label = { Text(sh.displayName, fontSize = 11.sp) }
            )
        }
    }
}

@Composable
private fun DirectionProperties(selectedControl: ControlItem, updateControl: ControlUpdate, pick: (KeyPickerTarget) -> Unit) {
    val dir = selectedControl.directional ?: DirectionalBinding()
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("八向斜角输出", color = Color.White, fontSize = 12.sp)
        Switch(
            checked = dir.eightWay,
            onCheckedChange = { checked ->
                updateControl(selectedControl.id, recordUndo = true) {
                    it.copy(directional = dir.copy(eightWay = checked))
                }
            }
        )
    }
    Text("方向键映射", color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        listOf(
            Triple("上", dir.up, KeyPickerTarget.DIR_UP),
            Triple("下", dir.down, KeyPickerTarget.DIR_DOWN),
            Triple("左", dir.left, KeyPickerTarget.DIR_LEFT),
            Triple("右", dir.right, KeyPickerTarget.DIR_RIGHT)
        ).forEach { (dirName, code, target) ->
            PanelAction(outlined = true,
                onClick = { pick(target) },
                compact = true,
                modifier = Modifier.weight(1f)
            ) {
                Text("$dirName:${EvdevKeyCatalog.labelFor(code)}", fontSize = 10.sp, maxLines = 1)
            }
        }
    }
    Text("死区 ${(dir.deadzone * 100).roundToInt()}%", color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
    Slider(
        value = dir.deadzone,
        onValueChange = { v ->
            updateControl(selectedControl.id) {
                it.copy(directional = dir.copy(deadzone = v))
            }
        },
        valueRange = 0.08f..0.55f
    )
}

@Composable
private fun StyleProperties(selectedControl: ControlItem, updateControl: ControlUpdate) {
    // Common sliders: opacity, width, height, accent color
    Text("透明度 ${(selectedControl.style.opacity * 100).roundToInt()}%", color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
    Slider(
        value = selectedControl.style.opacity,
        onValueChange = { v ->
            updateControl(selectedControl.id) { it.copy(style = it.style.copy(opacity = v)) }
        },
        valueRange = 0.2f..1.0f
    )

    Text("宽度 ${(selectedControl.width * 100).roundToInt()}%  高度 ${(selectedControl.height * 100).roundToInt()}%", color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
    Slider(
        value = selectedControl.width,
        onValueChange = { v -> updateControl(selectedControl.id) { it.copy(width = v) } },
        valueRange = 0.04f..0.40f
    )
    Slider(
        value = selectedControl.height,
        onValueChange = { v -> updateControl(selectedControl.id) { it.copy(height = v) } },
        valueRange = 0.06f..0.55f
    )

    Text("强调色", color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AccentPalette.forEach { hex ->
            val c = parseHexColorSafe(hex, Color.White)
            val active = selectedControl.style.accentColorHex.equals(hex, ignoreCase = true)
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(c)
                    .border(if (active) 2.5.dp else 1.dp, if (active) Color.White else Color.Transparent, CircleShape)
                    .clickable {
                        updateControl(selectedControl.id, recordUndo = true) {
                            it.copy(style = it.style.copy(accentColorHex = hex))
                        }
                    }
            )
        }
    }

    PanelDivider(color = Color.White.copy(alpha = 0.12f))
}

@Composable
private fun ControlActions(duplicate: () -> Unit, delete: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        PanelAction(outlined = true, onClick = duplicate, modifier = Modifier.weight(1f)) {
            Icon(MiuixIcons.Copy, contentDescription = null, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
            Text("复制", fontSize = 12.sp)
        }
        PanelAction(outlined = true, onClick = delete, color = Color(0xFFFF8A80), modifier = Modifier.weight(1f)) {
            Icon(MiuixIcons.Delete, contentDescription = null, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
            Text("删除", fontSize = 12.sp)
        }
    }
}
