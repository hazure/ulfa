package io.ulfa.launcher.controls

enum class KeyCategory(val title: String) {
    DPAD("方向"),
    ACTION("常用"),
    LETTERS("字母"),
    NUMBERS("数字"),
    MODIFIERS("控制/修饰"),
    FUNCTION("功能键"),
    SYMBOLS("符号")
}

data class EvdevKeySpec(
    val evdev: Int,
    val codeName: String,
    val displayLabel: String,
    val category: KeyCategory
)

/** Keyboard-only VKey bindings. ULFAlib applies the evdev + 8 offset in its XKB map. */
object EvdevKeyCatalog {
    val allKeys: List<EvdevKeySpec> = listOf(
        // D-Pad / Arrows
        EvdevKeySpec(103, "UP", "↑", KeyCategory.DPAD),
        EvdevKeySpec(108, "DOWN", "↓", KeyCategory.DPAD),
        EvdevKeySpec(105, "LEFT", "←", KeyCategory.DPAD),
        EvdevKeySpec(106, "RIGHT", "→", KeyCategory.DPAD),

        // Common action & navigation
        EvdevKeySpec(44, "Z", "Z", KeyCategory.ACTION),
        EvdevKeySpec(45, "X", "X", KeyCategory.ACTION),
        EvdevKeySpec(46, "C", "C", KeyCategory.ACTION),
        EvdevKeySpec(30, "A", "A", KeyCategory.ACTION),
        EvdevKeySpec(31, "S", "S", KeyCategory.ACTION),
        EvdevKeySpec(32, "D", "D", KeyCategory.ACTION),
        EvdevKeySpec(17, "W", "W", KeyCategory.ACTION),
        EvdevKeySpec(16, "Q", "Q", KeyCategory.ACTION),
        EvdevKeySpec(18, "E", "E", KeyCategory.ACTION),
        EvdevKeySpec(57, "SPACE", "Space", KeyCategory.ACTION),
        EvdevKeySpec(28, "ENTER", "Enter", KeyCategory.ACTION),
        EvdevKeySpec(1, "ESC", "Esc", KeyCategory.ACTION),
        EvdevKeySpec(15, "TAB", "Tab", KeyCategory.ACTION),
        EvdevKeySpec(42, "LSHIFT", "LShift", KeyCategory.ACTION),

        // Remaining letters
        EvdevKeySpec(48, "B", "B", KeyCategory.LETTERS),
        EvdevKeySpec(33, "F", "F", KeyCategory.LETTERS),
        EvdevKeySpec(34, "G", "G", KeyCategory.LETTERS),
        EvdevKeySpec(35, "H", "H", KeyCategory.LETTERS),
        EvdevKeySpec(23, "I", "I", KeyCategory.LETTERS),
        EvdevKeySpec(36, "J", "J", KeyCategory.LETTERS),
        EvdevKeySpec(37, "K", "K", KeyCategory.LETTERS),
        EvdevKeySpec(38, "L", "L", KeyCategory.LETTERS),
        EvdevKeySpec(50, "M", "M", KeyCategory.LETTERS),
        EvdevKeySpec(49, "N", "N", KeyCategory.LETTERS),
        EvdevKeySpec(24, "O", "O", KeyCategory.LETTERS),
        EvdevKeySpec(25, "P", "P", KeyCategory.LETTERS),
        EvdevKeySpec(19, "R", "R", KeyCategory.LETTERS),
        EvdevKeySpec(20, "T", "T", KeyCategory.LETTERS),
        EvdevKeySpec(22, "U", "U", KeyCategory.LETTERS),
        EvdevKeySpec(47, "V", "V", KeyCategory.LETTERS),
        EvdevKeySpec(21, "Y", "Y", KeyCategory.LETTERS),

        // Numbers
        EvdevKeySpec(2, "1", "1", KeyCategory.NUMBERS),
        EvdevKeySpec(3, "2", "2", KeyCategory.NUMBERS),
        EvdevKeySpec(4, "3", "3", KeyCategory.NUMBERS),
        EvdevKeySpec(5, "4", "4", KeyCategory.NUMBERS),
        EvdevKeySpec(6, "5", "5", KeyCategory.NUMBERS),
        EvdevKeySpec(7, "6", "6", KeyCategory.NUMBERS),
        EvdevKeySpec(8, "7", "7", KeyCategory.NUMBERS),
        EvdevKeySpec(9, "8", "8", KeyCategory.NUMBERS),
        EvdevKeySpec(10, "9", "9", KeyCategory.NUMBERS),
        EvdevKeySpec(11, "0", "0", KeyCategory.NUMBERS),

        // Modifiers & Editing
        EvdevKeySpec(54, "RSHIFT", "RShift", KeyCategory.MODIFIERS),
        EvdevKeySpec(29, "LCTRL", "LCtrl", KeyCategory.MODIFIERS),
        EvdevKeySpec(97, "RCTRL", "RCtrl", KeyCategory.MODIFIERS),
        EvdevKeySpec(56, "LALT", "LAlt", KeyCategory.MODIFIERS),
        EvdevKeySpec(100, "RALT", "RAlt", KeyCategory.MODIFIERS),
        EvdevKeySpec(14, "BACKSPACE", "Bksp", KeyCategory.MODIFIERS),
        EvdevKeySpec(111, "DELETE", "Del", KeyCategory.MODIFIERS),

        // Function keys
        EvdevKeySpec(59, "F1", "F1", KeyCategory.FUNCTION),
        EvdevKeySpec(60, "F2", "F2", KeyCategory.FUNCTION),
        EvdevKeySpec(61, "F3", "F3", KeyCategory.FUNCTION),
        EvdevKeySpec(62, "F4", "F4", KeyCategory.FUNCTION),
        EvdevKeySpec(63, "F5", "F5", KeyCategory.FUNCTION),
        EvdevKeySpec(64, "F6", "F6", KeyCategory.FUNCTION),
        EvdevKeySpec(65, "F7", "F7", KeyCategory.FUNCTION),
        EvdevKeySpec(66, "F8", "F8", KeyCategory.FUNCTION),
        EvdevKeySpec(67, "F9", "F9", KeyCategory.FUNCTION),
        EvdevKeySpec(68, "F10", "F10", KeyCategory.FUNCTION),
        EvdevKeySpec(87, "F11", "F11", KeyCategory.FUNCTION),
        EvdevKeySpec(88, "F12", "F12", KeyCategory.FUNCTION),

        // Symbols
        EvdevKeySpec(12, "MINUS", "-", KeyCategory.SYMBOLS),
        EvdevKeySpec(13, "EQUALS", "=", KeyCategory.SYMBOLS),
        EvdevKeySpec(26, "LBRACKET", "[", KeyCategory.SYMBOLS),
        EvdevKeySpec(27, "RBRACKET", "]", KeyCategory.SYMBOLS),
        EvdevKeySpec(39, "SEMICOLON", ";", KeyCategory.SYMBOLS),
        EvdevKeySpec(40, "APOSTROPHE", "'", KeyCategory.SYMBOLS),
        EvdevKeySpec(41, "GRAVE", "`", KeyCategory.SYMBOLS),
        EvdevKeySpec(43, "BACKSLASH", "\\", KeyCategory.SYMBOLS),
        EvdevKeySpec(51, "COMMA", ",", KeyCategory.SYMBOLS),
        EvdevKeySpec(52, "PERIOD", ".", KeyCategory.SYMBOLS),
        EvdevKeySpec(53, "SLASH", "/", KeyCategory.SYMBOLS)
    )

    val byEvdev: Map<Int, EvdevKeySpec> = allKeys.associateBy { it.evdev }
    val byCodeName: Map<String, EvdevKeySpec> = allKeys.associateBy { it.codeName.uppercase() }

    fun isValidEvdev(evdev: Int): Boolean = byEvdev.containsKey(evdev)

    fun labelFor(evdev: Int): String = byEvdev[evdev]?.displayLabel ?: "K$evdev"

    fun resolveEvdev(rawCode: Int?, rawName: String?): Int? {
        if (rawCode != null && isValidEvdev(rawCode)) return rawCode
        val key = rawName?.trim()?.uppercase()
        if (!key.isNullOrEmpty()) return byCodeName[key]?.evdev
        return null
    }
}
