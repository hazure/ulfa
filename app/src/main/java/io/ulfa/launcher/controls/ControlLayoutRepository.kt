package io.ulfa.launcher.controls

import io.ulfa.launcher.core.util.atomicText
import io.ulfa.launcher.core.util.gameId
import java.io.File

class ControlLayoutRepository(root: File, id: String) {
    private val file = File(root, "vkey_layouts/${gameId(id)}.json")

    fun load(): ControlLayout = if (file.isFile) {
        ControlLayoutCodec.decodeAndValidate(file.readText()).getOrThrow()
    } else {
        fun button(label: String, key: Int, x: Float, y: Float) = ControlItem(
            type = ControlType.BUTTON, label = label, x = x, y = y,
            width = .09f, height = .16f, button = ButtonBinding(listOf(key))
        )
        ControlLayout(name = "通用键盘", controls = listOf(
            ControlItem(type = ControlType.JOYSTICK, label = "移动", x = .16f, y = .71f,
                width = .2f, height = .36f, directional = DirectionalBinding(17, 31, 30, 32)),
            button("空格", 57, .9f, .78f), button("E", 18, .79f, .65f),
            button("回车", 28, .91f, .48f), button("Esc", 1, .09f, .14f)
        ))
    }

    fun save(layout: ControlLayout) {
        val text = ControlLayoutCodec.encode(layout.copy(updatedAt = System.currentTimeMillis()))
        ControlLayoutCodec.decodeAndValidate(text).getOrThrow()
        atomicText(file, text)
    }
}
