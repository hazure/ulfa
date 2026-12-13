package io.ulfa.launcher.controls

import java.util.UUID

object ControlLayoutConstants {
    const val CURRENT_SCHEMA_VERSION = 1
    const val MAX_LAYOUT_BYTES = 256 * 1024
    const val MAX_CONTROLS = 48
    const val FILE_EXTENSION = ".ulfa-layout.json"
}

enum class ControlType(val wire: String) {
    BUTTON("button"),
    DPAD("dpad"),
    JOYSTICK("joystick");

    companion object {
        fun fromWire(raw: String?): ControlType =
            entries.firstOrNull { it.wire.equals(raw?.trim(), ignoreCase = true) } ?: BUTTON
    }
}

enum class ControlShape(val wire: String, val displayName: String) {
    CIRCLE("circle", "圆形"),
    ROUNDED_RECT("rounded_rect", "圆角矩形"),
    PILL("pill", "胶囊"),
    CROSS("cross", "十字");

    companion object {
        fun fromWire(raw: String?): ControlShape =
            entries.firstOrNull { it.wire.equals(raw?.trim(), ignoreCase = true) } ?: CIRCLE
    }
}

enum class ButtonTriggerMode(val wire: String, val displayName: String) {
    HOLD("hold", "按住生效"),
    TOGGLE("toggle", "点击锁定");

    companion object {
        fun fromWire(raw: String?): ButtonTriggerMode =
            entries.firstOrNull { it.wire.equals(raw?.trim(), ignoreCase = true) } ?: HOLD
    }
}

data class ControlLayoutSettings(
    val globalOpacity: Float = 0.72f,
    val hapticFeedback: Boolean = true,
    val snapGrid: Float = 0.02f,
    val showSafeAreaGuide: Boolean = true
)

data class ControlStyle(
    val shape: ControlShape = ControlShape.CIRCLE,
    val opacity: Float = 0.78f,
    val backgroundColorHex: String = "#1D2230",
    val accentColorHex: String = "#F2B6C1",
    val textColorHex: String = "#FFFFFF",
    val fontSizeSp: Float = 13f
)

data class ButtonBinding(
    val keys: List<Int>,
    val triggerMode: ButtonTriggerMode = ButtonTriggerMode.HOLD
)

data class DirectionalBinding(
    val up: Int = 103,
    val down: Int = 108,
    val left: Int = 105,
    val right: Int = 106,
    val eightWay: Boolean = true,
    val deadzone: Float = 0.22f
)

data class ControlItem(
    val id: String = "ctrl_${UUID.randomUUID().toString().take(8)}",
    val type: ControlType,
    val label: String,
    /** Normalized center X in [0, 1] across the full landscape screen. */
    val x: Float,
    /** Normalized center Y in [0, 1] across the full landscape screen. */
    val y: Float,
    /** Normalized width relative to screen width in [0.04, 0.45]. */
    val width: Float,
    /** Normalized height relative to screen height in [0.06, 0.60]. */
    val height: Float,
    val style: ControlStyle = ControlStyle(),
    val button: ButtonBinding? = null,
    val directional: DirectionalBinding? = null
)

data class ControlLayout(
    val schemaVersion: Int = ControlLayoutConstants.CURRENT_SCHEMA_VERSION,
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val author: String = "local",
    val description: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
    val settings: ControlLayoutSettings = ControlLayoutSettings(),
    val controls: List<ControlItem> = emptyList()
)
