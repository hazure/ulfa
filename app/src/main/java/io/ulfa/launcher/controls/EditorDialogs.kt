package io.ulfa.launcher.controls

import io.ulfa.launcher.feature.shared.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.*
import io.ulfa.launcher.feature.shared.PanelText as Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

@Composable
internal fun BindingPicker(activePickerTarget: KeyPickerTarget, selectedControl: ControlItem,
    updateControl: ControlUpdate, dismiss: () -> Unit) {
    val multi = activePickerTarget == KeyPickerTarget.BUTTON_KEYS
    val initialSelection = when (activePickerTarget) {
        KeyPickerTarget.BUTTON_KEYS -> selectedControl.button?.keys.orEmpty()
        KeyPickerTarget.DIR_UP -> listOf(selectedControl.directional?.up ?: 103)
        KeyPickerTarget.DIR_DOWN -> listOf(selectedControl.directional?.down ?: 108)
        KeyPickerTarget.DIR_LEFT -> listOf(selectedControl.directional?.left ?: 105)
        KeyPickerTarget.DIR_RIGHT -> listOf(selectedControl.directional?.right ?: 106)
    }
    EvdevKeyPickerDialog(
        initialKeys = initialSelection,
        multiSelect = multi,
        onDismiss = { dismiss() },
        onConfirm = { chosen ->
            if (chosen.isNotEmpty()) {
                when (activePickerTarget) {
                    KeyPickerTarget.BUTTON_KEYS -> {
                        updateControl(selectedControl.id, recordUndo = true) { ctrl ->
                            val prevAutoLabel = ctrl.button?.keys?.joinToString("+") { EvdevKeyCatalog.labelFor(it) }
                            val nextLabel = if (ctrl.label.isBlank() || ctrl.label == prevAutoLabel) {
                                chosen.joinToString("+") { EvdevKeyCatalog.labelFor(it) }.take(16)
                            } else ctrl.label
                            ctrl.copy(
                                label = nextLabel,
                                button = (ctrl.button ?: ButtonBinding(chosen)).copy(keys = chosen)
                            )
                        }
                    }
                    KeyPickerTarget.DIR_UP -> updateControl(selectedControl.id, true) {
                        it.copy(directional = (it.directional ?: DirectionalBinding()).copy(up = chosen.first()))
                    }
                    KeyPickerTarget.DIR_DOWN -> updateControl(selectedControl.id, true) {
                        it.copy(directional = (it.directional ?: DirectionalBinding()).copy(down = chosen.first()))
                    }
                    KeyPickerTarget.DIR_LEFT -> updateControl(selectedControl.id, true) {
                        it.copy(directional = (it.directional ?: DirectionalBinding()).copy(left = chosen.first()))
                    }
                    KeyPickerTarget.DIR_RIGHT -> updateControl(selectedControl.id, true) {
                        it.copy(directional = (it.directional ?: DirectionalBinding()).copy(right = chosen.first()))
                    }
                }
            }
            dismiss()
        }
    )
}

@Composable
internal fun GlobalSettings(layout: ControlLayout, mutateLayout: LayoutUpdate, dismiss: () -> Unit) {
    MotionDialog(
        onDismissRequest = { dismiss() },
        title = { Text("画布与全局设置") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("全局透明度 ${(layout.settings.globalOpacity * 100).roundToInt()}%")
                Slider(
                    value = layout.settings.globalOpacity,
                    onValueChange = { v ->
                        mutateLayout(recordUndo = false) { it.copy(settings = it.settings.copy(globalOpacity = v)) }
                    },
                    valueRange = 0.2f..1.0f
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("按键震动反馈")
                    Switch(
                        checked = layout.settings.hapticFeedback,
                        onCheckedChange = { c ->
                            mutateLayout(recordUndo = false) { it.copy(settings = it.settings.copy(hapticFeedback = c)) }
                        }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("显示 画面参考线")
                    Switch(
                        checked = layout.settings.showSafeAreaGuide,
                        onCheckedChange = { c ->
                            mutateLayout(recordUndo = false) { it.copy(settings = it.settings.copy(showSafeAreaGuide = c)) }
                        }
                    )
                }
            }
        },
        confirmButton = {
            PanelAction(onClick = { close { dismiss() } }) { Text("完成") }
        }
    )
}

@Composable
internal fun LayoutInfo(layout: ControlLayout, mutateLayout: LayoutUpdate, dismiss: () -> Unit) {
    var nameInput by remember { mutableStateOf(layout.name) }
    var descInput by remember { mutableStateOf(layout.description) }
    MotionDialog(
        onDismissRequest = { dismiss() },
        title = { Text("布局信息") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PanelField(
                    value = nameInput,
                    onValueChange = { nameInput = it.take(48) },
                    label = { Text("布局名称") },
                    singleLine = true
                )
                PanelField(
                    value = descInput,
                    onValueChange = { descInput = it.take(180) },
                    label = { Text("简介（分享时可见）") },
                    maxLines = 3
                )
            }
        },
        confirmButton = {
            PanelAction(onClick = {
                val cleaned = nameInput.trim().ifEmpty { "未命名布局" }
                mutateLayout(recordUndo = true) { it.copy(name = cleaned, description = descInput.trim()) }
                close { dismiss() }
            }) { Text("确定") }
        },
        dismissButton = {
            PanelAction(onClick = { close { dismiss() } }) { Text("取消") }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EvdevKeyPickerDialog(
    initialKeys: List<Int>,
    multiSelect: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (List<Int>) -> Unit
) {
    var selectedCategory by remember { mutableStateOf(KeyCategory.ACTION) }
    val chosen = remember { mutableStateListOf<Int>().apply { addAll(initialKeys) } }

    MotionDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (multiSelect) "选择按键（可多选组合，最多 4 键）" else "选择单个方向按键", fontSize = 15.sp)
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    KeyCategory.entries.forEach { cat ->
                        ChoiceChip(
                            selected = selectedCategory == cat,
                            onClick = { selectedCategory = cat },
                            label = { Text(cat.title, fontSize = 11.sp) }
                        )
                    }
                }
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                ) {
                    Swap(selectedCategory) { category ->
                        KeyChoices(category, chosen.toList()) { key, active ->
                            if (multiSelect) {
                                if (active) {
                                    if (chosen.size > 1) chosen.remove(key)
                                } else if (chosen.size < 4) {
                                    chosen.add(key)
                                }
                            } else {
                                chosen.clear()
                                chosen.add(key)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            PanelAction(filled = true, onClick = { close { onConfirm(chosen.toList()) } }) { Text("确定") }
        },
        dismissButton = {
            PanelAction(onClick = { close(onDismiss) }) { Text("取消") }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KeyChoices(category: KeyCategory, chosen: List<Int>, toggle: (Int, Boolean) -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        EvdevKeyCatalog.allKeys.filter { it.category == category }.forEach { spec ->
            val active = spec.evdev in chosen
            ChoiceChip(
                selected = active,
                onClick = { toggle(spec.evdev, active) },
                leadingIcon = if (active) {
                    { Icon(MiuixIcons.Ok, contentDescription = null, modifier = Modifier.size(14.dp)) }
                } else null,
                label = { Text("${spec.displayLabel} (${spec.evdev})", fontSize = 11.sp) }
            )
        }
    }
}
