package io.ulfa.launcher.controls

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

object ControlLayoutCodec {

    private val hexColorRegex = Regex("^#([0-9A-Fa-f]{6}|[0-9A-Fa-f]{8})$")

    fun encode(layout: ControlLayout, pretty: Boolean = true): String {
        val root = JSONObject().apply {
            put("schemaVersion", layout.schemaVersion)
            put("id", layout.id)
            put("name", layout.name)
            put("author", layout.author)
            put("description", layout.description)
            put("updatedAt", layout.updatedAt)
            put("settings", JSONObject().apply {
                put("globalOpacity", layout.settings.globalOpacity.toDouble())
                put("hapticFeedback", layout.settings.hapticFeedback)
                put("snapGrid", layout.settings.snapGrid.toDouble())
                put("showSafeAreaGuide", layout.settings.showSafeAreaGuide)
            })
            put("controls", JSONArray().apply {
                layout.controls.forEach { put(encodeControl(it)) }
            })
        }
        return if (pretty) root.toString(2) else root.toString()
    }

    private fun encodeControl(item: ControlItem): JSONObject = JSONObject().apply {
        put("id", item.id)
        put("type", item.type.wire)
        put("label", item.label)
        put("x", item.x.toDouble())
        put("y", item.y.toDouble())
        put("width", item.width.toDouble())
        put("height", item.height.toDouble())
        put("style", JSONObject().apply {
            put("shape", item.style.shape.wire)
            put("opacity", item.style.opacity.toDouble())
            put("backgroundColorHex", item.style.backgroundColorHex)
            put("accentColorHex", item.style.accentColorHex)
            put("textColorHex", item.style.textColorHex)
            put("fontSizeSp", item.style.fontSizeSp.toDouble())
        })
        if (item.type == ControlType.BUTTON && item.button != null) {
            put("button", JSONObject().apply {
                put("keys", JSONArray().apply { item.button.keys.forEach { put(it) } })
                put("keyNames", JSONArray().apply {
                    item.button.keys.forEach { put(EvdevKeyCatalog.byEvdev[it]?.codeName ?: "") }
                })
                put("triggerMode", item.button.triggerMode.wire)
            })
        }
        if ((item.type == ControlType.DPAD || item.type == ControlType.JOYSTICK) && item.directional != null) {
            put("directional", JSONObject().apply {
                put("up", item.directional.up)
                put("down", item.directional.down)
                put("left", item.directional.left)
                put("right", item.directional.right)
                put("eightWay", item.directional.eightWay)
                put("deadzone", item.directional.deadzone.toDouble())
            })
        }
    }

    fun decodeAndValidate(
        rawJson: String,
    ): Result<ControlLayout> = runCatching {
        val bytes = rawJson.toByteArray(Charsets.UTF_8)
        require(bytes.isNotEmpty()) { "布局内容为空" }
        require(bytes.size <= ControlLayoutConstants.MAX_LAYOUT_BYTES) {
            "布局文件过大（超过 ${ControlLayoutConstants.MAX_LAYOUT_BYTES / 1024}KB）"
        }

        val root = JSONObject(rawJson)
        val schemaVersion = root.optInt("schemaVersion", 1)
        require(schemaVersion in 1..ControlLayoutConstants.CURRENT_SCHEMA_VERSION) {
            "不支持的布局版本: schemaVersion=$schemaVersion"
        }

        val rawId = optNullableString(root, "id")?.trim().orEmpty()
        val id = if (rawId.isEmpty() || rawId.length > 64) {
            UUID.randomUUID().toString()
        } else {
            rawId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        }

        val name = optNullableString(root, "name")?.trim().orEmpty()
            .ifEmpty { "未命名布局" }
            .take(48)
        val author = optNullableString(root, "author")?.trim().orEmpty()
            .ifEmpty { "local" }
            .take(32)
        val description = optNullableString(root, "description")?.trim().orEmpty().take(180)
        val updatedAt = root.optLong("updatedAt", System.currentTimeMillis())
            .takeIf { it > 0L } ?: System.currentTimeMillis()

        val settingsObj = root.optJSONObject("settings")
        val settings = ControlLayoutSettings(
            globalOpacity = clampFloat(settingsObj?.optDouble("globalOpacity", 0.72) ?: 0.72, 0.15f, 1.0f),
            hapticFeedback = settingsObj?.optBoolean("hapticFeedback", true) ?: true,
            snapGrid = clampFloat(settingsObj?.optDouble("snapGrid", 0.02) ?: 0.02, 0.0f, 0.10f),
            showSafeAreaGuide = settingsObj?.optBoolean("showSafeAreaGuide", true) ?: true
        )

        val controlsArr = root.optJSONArray("controls") ?: JSONArray()
        val seenIds = mutableSetOf<String>()
        val controls = buildList {
            val count = minOf(controlsArr.length(), ControlLayoutConstants.MAX_CONTROLS)
            for (i in 0 until count) {
                val obj = controlsArr.optJSONObject(i) ?: continue
                decodeControl(obj, seenIds)?.let { add(it) }
            }
        }

        ControlLayout(
            schemaVersion = ControlLayoutConstants.CURRENT_SCHEMA_VERSION,
            id = id,
            name = name,
            author = author,
            description = description,
            updatedAt = updatedAt,
            settings = settings,
            controls = controls
        )
    }

    private fun decodeControl(obj: JSONObject, seenIds: MutableSet<String>): ControlItem? {
        val type = ControlType.fromWire(optNullableString(obj, "type"))
        var id = optNullableString(obj, "id")?.trim().orEmpty()
            .replace(Regex("[^a-zA-Z0-9_-]"), "_")
            .take(40)
        if (id.isEmpty() || !seenIds.add(id)) {
            id = "ctrl_${UUID.randomUUID().toString().take(8)}"
            seenIds.add(id)
        }

        val x = clampFloat(obj.optDouble("x", 0.5), 0.03f, 0.97f)
        val y = clampFloat(obj.optDouble("y", 0.5), 0.05f, 0.95f)
        val defaultW = if (type == ControlType.BUTTON) 0.085f else 0.19f
        val defaultH = if (type == ControlType.BUTTON) 0.15f else 0.34f
        val width = clampFloat(obj.optDouble("width", defaultW.toDouble()), 0.04f, 0.45f)
        val height = clampFloat(obj.optDouble("height", defaultH.toDouble()), 0.06f, 0.60f)

        val styleObj = obj.optJSONObject("style")
        val defaultShape = when (type) {
            ControlType.BUTTON -> ControlShape.CIRCLE
            ControlType.DPAD -> ControlShape.CROSS
            ControlType.JOYSTICK -> ControlShape.CIRCLE
        }
        val style = ControlStyle(
            shape = ControlShape.fromWire(optNullableString(styleObj, "shape") ?: defaultShape.wire),
            opacity = clampFloat(styleObj?.optDouble("opacity", 0.78) ?: 0.78, 0.15f, 1.0f),
            backgroundColorHex = sanitizeHexColor(optNullableString(styleObj, "backgroundColorHex"), "#1D2230"),
            accentColorHex = sanitizeHexColor(optNullableString(styleObj, "accentColorHex"), "#F2B6C1"),
            textColorHex = sanitizeHexColor(optNullableString(styleObj, "textColorHex"), "#FFFFFF"),
            fontSizeSp = clampFloat(styleObj?.optDouble("fontSizeSp", 13.0) ?: 13.0, 9f, 24f)
        )

        val label = optNullableString(obj, "label")?.trim().orEmpty().take(16)

        return when (type) {
            ControlType.BUTTON -> {
                val btnObj = obj.optJSONObject("button")
                val keys = parseKeyList(btnObj)
                val resolvedKeys = if (keys.isEmpty()) listOf(44) else keys.take(4)
                val effectiveLabel = label.ifEmpty {
                    resolvedKeys.joinToString("+") { EvdevKeyCatalog.labelFor(it) }.take(16)
                }
                ControlItem(
                    id = id,
                    type = ControlType.BUTTON,
                    label = effectiveLabel,
                    x = x,
                    y = y,
                    width = width,
                    height = height,
                    style = style,
                    button = ButtonBinding(
                        keys = resolvedKeys,
                        triggerMode = ButtonTriggerMode.fromWire(optNullableString(btnObj, "triggerMode"))
                    )
                )
            }
            ControlType.DPAD, ControlType.JOYSTICK -> {
                val dirObj = obj.optJSONObject("directional") ?: obj.optJSONObject("dpad")
                val up = EvdevKeyCatalog.resolveEvdev(dirObj?.optInt("up", 103), null) ?: 103
                val down = EvdevKeyCatalog.resolveEvdev(dirObj?.optInt("down", 108), null) ?: 108
                val left = EvdevKeyCatalog.resolveEvdev(dirObj?.optInt("left", 105), null) ?: 105
                val right = EvdevKeyCatalog.resolveEvdev(dirObj?.optInt("right", 106), null) ?: 106
                ControlItem(
                    id = id,
                    type = type,
                    label = label,
                    x = x,
                    y = y,
                    width = width,
                    height = height,
                    style = style,
                    directional = DirectionalBinding(
                        up = up,
                        down = down,
                        left = left,
                        right = right,
                        eightWay = dirObj?.optBoolean("eightWay", true) ?: true,
                        deadzone = clampFloat(dirObj?.optDouble("deadzone", 0.22) ?: 0.22, 0.08f, 0.55f)
                    )
                )
            }
        }
    }

    private fun parseKeyList(btnObj: JSONObject?): List<Int> {
        if (btnObj == null) return emptyList()
        val result = linkedSetOf<Int>()
        val keysArr = btnObj.optJSONArray("keys")
        if (keysArr != null) {
            for (i in 0 until keysArr.length()) {
                val code = keysArr.optInt(i, -1)
                if (EvdevKeyCatalog.isValidEvdev(code)) result.add(code)
            }
        }
        if (result.isEmpty()) {
            val namesArr = btnObj.optJSONArray("keyNames")
            if (namesArr != null) {
                for (i in 0 until namesArr.length()) {
                    EvdevKeyCatalog.resolveEvdev(null, namesArr.optString(i, ""))?.let { result.add(it) }
                }
            }
        }
        return result.toList()
    }

    private fun optNullableString(obj: JSONObject?, key: String): String? {
        if (obj == null || !obj.has(key) || obj.isNull(key)) return null
        return obj.optString(key)
    }

    private fun clampFloat(raw: Double, minVal: Float, maxVal: Float): Float {
        if (!raw.isFinite()) return minVal
        return raw.toFloat().coerceIn(minVal, maxVal)
    }

    private fun sanitizeHexColor(raw: String?, fallback: String): String {
        val trimmed = raw?.trim().orEmpty()
        return if (hexColorRegex.matches(trimmed)) trimmed else fallback
    }
}
