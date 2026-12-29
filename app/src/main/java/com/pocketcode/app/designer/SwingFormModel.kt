package com.pocketcode.app.designer

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

enum class SwingComponentType(
    val typeName: String,
    val shortLabel: String,
    val defaultW: Int,
    val defaultH: Int,
    val defaultText: String = "",
    val hasText: Boolean = false,
    val editable: Boolean = false,
    val hasEvents: Boolean = false,
    val eventLabel: String = "",
) {
    JLabel("JLabel", "Label", 120, 24, "Label", hasText = true),
    JButton("JButton", "Button", 100, 32, "Button", hasText = true, hasEvents = true, eventLabel = "On click"),
    JTextField("JTextField", "Text field", 140, 30, "", hasText = true, editable = true, hasEvents = true, eventLabel = "On Enter"),
    JPasswordField("JPasswordField", "Password", 140, 30, "", hasText = true, editable = true, hasEvents = true, eventLabel = "On Enter"),
    JTextArea("JTextArea", "Text area", 180, 90, "", hasText = true, editable = true),
    JCheckBox("JCheckBox", "Check box", 120, 26, "Check Box", hasText = true, hasEvents = true, eventLabel = "On click"),
    JRadioButton("JRadioButton", "Radio", 120, 26, "Radio Button", hasText = true, hasEvents = true, eventLabel = "On click"),
    JComboBox("JComboBox", "Combo box", 140, 30, hasEvents = true, eventLabel = "On change"),
    JList("JList", "List", 150, 110, hasEvents = true, eventLabel = "On selection change"),
    JSlider("JSlider", "Slider", 180, 32, hasEvents = true, eventLabel = "On change"),
    JProgressBar("JProgressBar", "Progress", 180, 22),
    JPanel("JPanel", "Panel", 160, 110);

    companion object {
        fun fromTypeName(name: String?): SwingComponentType? =
            entries.firstOrNull { it.typeName == name }
    }
}

enum class SwingActionType(val id: String, val label: String) {
    MESSAGE("message", "Show message"),
    SET_TEXT("setText", "Set text"),
    APPEND("append", "Append to text area"),
    VISIBLE("visible", "Show / hide"),
    ENABLED("enabled", "Enable / disable"),
    SELECTED("selected", "Set selected"),
    SELECTED_INDEX("selectedIndex", "Set selected index"),
    EXIT("exit", "Exit app");

    companion object {
        fun fromId(id: String?): SwingActionType? = entries.firstOrNull { it.id == id }
    }
}

data class SwingAction(
    val type: SwingActionType,
    val target: String = "",
    val text: String = "",
    val message: String = "",
    val boolValue: Boolean = true,
    val intValue: Int = 0,
)

data class SwingComponent(
    val id: String,
    val type: SwingComponentType,
    val name: String,
    val x: Int,
    val y: Int,
    val w: Int,
    val h: Int,
    val text: String = "",
    val fontSize: Int = 13,
    val bold: Boolean = false,
    val foreground: String = "",
    val background: String = "",
    val enabled: Boolean = true,
    val visible: Boolean = true,
    val tooltip: String = "",
    val selected: Boolean = false,
    val editable: Boolean = true,
    val lineWrap: Boolean = false,
    val items: List<String> = emptyList(),
    val min: Int = 0,
    val max: Int = 100,
    val value: Int = 50,
    val actions: List<SwingAction> = emptyList(),
)

data class SwingForm(
    val version: Int = 1,
    val className: String = "Main",
    val title: String = "Main",
    val width: Int = 480,
    val height: Int = 320,
    val background: String = "#EEEEEE",
    val packageName: String = "",
    val components: List<SwingComponent> = emptyList(),
)

sealed interface FormParseResult {
    data class Ok(val form: SwingForm) : FormParseResult
    data class Err(val message: String) : FormParseResult
}

/**
 * Pure Kotlin port of `src/swing.js`: validation, normalization, `.form.json` codec,
 * starter form, and action target rules.
 */
object SwingFormModel {
    @OptIn(ExperimentalSerializationApi::class)
    private val prettyJson = Json { prettyPrint = true; prettyPrintIndent = "  " }
    private val parseJson = Json { ignoreUnknownKeys = true; isLenient = true }
    private val hex6 = Regex("^#[0-9a-fA-F]{6}$")
    private val validIdent = Regex("^[A-Za-z_\$][A-Za-z0-9_\$]*$")
    private val validId = Regex("^[A-Za-z0-9_-]{1,40}$")
    private val idNumRegex = Regex("^c(\\d+)$")

    private val javaKeywords: Set<String> = setOf(
        "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class",
        "const", "continue", "default", "do", "double", "else", "enum", "extends", "final",
        "finally", "float", "for", "goto", "if", "implements", "import", "instanceof", "int",
        "interface", "long", "native", "new", "package", "private", "protected", "public",
        "return", "short", "static", "strictfp", "super", "switch", "synchronized", "this",
        "throw", "throws", "transient", "try", "void", "volatile", "while", "true", "false",
        "null", "var", "record", "sealed", "permits", "yield",
    )

    fun isFormFile(path: String?): Boolean =
        path != null && path.lowercase().endsWith(".form.json")

    fun isJavaKeyword(s: String): Boolean = s in javaKeywords

    fun isValidJavaIdent(s: String): Boolean =
        validIdent.matches(s) && !isJavaKeyword(s)

    fun isValidPackageName(s: String): Boolean =
        s.isNotEmpty() && s.split('.').all { isValidJavaIdent(it) }

    fun sanitizeClassName(raw: String?): String {
        var s = raw.orEmpty().replace(Regex("\\.java$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("[^A-Za-z0-9_\$]"), "_")
        if (s.isEmpty()) s = "Main"
        if (s[0].isDigit()) s = "_$s"
        if (isJavaKeyword(s)) s += "_Form"
        return s
    }

    fun classNameFromFormPath(path: String?): String {
        val base = path.orEmpty().substringAfterLast('/')
            .replace(Regex("\\.form\\.json$", RegexOption.IGNORE_CASE), "")
        return sanitizeClassName(base)
    }

    fun javaPathFor(formPath: String, model: SwingForm): String {
        val dir = if ('/' in formPath) formPath.substringBeforeLast('/') else ""
        val cls = sanitizeClassName(model.className)
        return if (dir.isNotEmpty()) "$dir/$cls.java" else "$cls.java"
    }

    fun newForm(className: String = "Main", title: String? = null): SwingForm {
        val cls = sanitizeClassName(className)
        return SwingForm(
            version = 1,
            className = cls,
            title = title ?: cls,
            width = 480,
            height = 320,
            background = "#EEEEEE",
            components = emptyList(),
        )
    }

    fun nextId(comps: List<SwingComponent>): String {
        var max = 0
        for (c in comps) {
            val m = idNumRegex.matchEntire(c.id)
            if (m != null) max = maxOf(max, m.groupValues[1].toIntOrNull() ?: 0)
        }
        return "c${max + 1}"
    }

    fun uniqueName(type: SwingComponentType, comps: List<SwingComponent>): String {
        val used = comps.mapTo(HashSet()) { it.name }
        val base = "j" + type.typeName.drop(1)
        var i = 1
        while (true) {
            val candidate = "$base$i"
            if (candidate !in used) return candidate
            i++
        }
    }

    fun newComponent(
        type: SwingComponentType,
        existing: List<SwingComponent>,
        x: Int = 0,
        y: Int = 0,
    ): SwingComponent {
        val items = when (type) {
            SwingComponentType.JComboBox -> listOf("Option 1", "Option 2", "Option 3")
            SwingComponentType.JList -> listOf("Item 1", "Item 2", "Item 3")
            else -> emptyList()
        }
        return SwingComponent(
            id = nextId(existing),
            type = type,
            name = uniqueName(type, existing),
            x = x.coerceAtLeast(0),
            y = y.coerceAtLeast(0),
            w = type.defaultW,
            h = type.defaultH,
            text = if (type.hasText) type.defaultText else "",
            editable = type.editable,
            items = items,
            min = 0,
            max = 100,
            value = 50,
        )
    }

    fun actionTargets(form: SwingForm, actionType: SwingActionType): List<SwingComponent> = when (actionType) {
        SwingActionType.SET_TEXT -> form.components.filter { it.type.hasText }
        SwingActionType.APPEND -> form.components.filter { it.type == SwingComponentType.JTextArea }
        SwingActionType.VISIBLE, SwingActionType.ENABLED -> form.components
        SwingActionType.SELECTED -> form.components.filter {
            it.type == SwingComponentType.JCheckBox || it.type == SwingComponentType.JRadioButton
        }
        SwingActionType.SELECTED_INDEX -> form.components.filter {
            it.type == SwingComponentType.JComboBox || it.type == SwingComponentType.JList
        }
        SwingActionType.MESSAGE, SwingActionType.EXIT -> emptyList()
    }

    fun validTargetFor(form: SwingForm, actionType: SwingActionType, targetId: String): SwingComponent? {
        val t = form.components.firstOrNull { it.id == targetId } ?: return null
        return when (actionType) {
            SwingActionType.SET_TEXT -> t.takeIf { it.type.hasText }
            SwingActionType.APPEND -> t.takeIf { it.type == SwingComponentType.JTextArea }
            SwingActionType.VISIBLE, SwingActionType.ENABLED -> t
            SwingActionType.SELECTED -> t.takeIf {
                it.type == SwingComponentType.JCheckBox || it.type == SwingComponentType.JRadioButton
            }
            SwingActionType.SELECTED_INDEX -> t.takeIf {
                it.type == SwingComponentType.JComboBox || it.type == SwingComponentType.JList
            }
            SwingActionType.MESSAGE, SwingActionType.EXIT -> null
        }
    }

    fun defaultAction(type: SwingActionType, form: SwingForm): SwingAction {
        val firstTarget = actionTargets(form, type).firstOrNull()?.id.orEmpty()
        return when (type) {
            SwingActionType.MESSAGE -> SwingAction(type = type, message = "Message")
            SwingActionType.SET_TEXT -> SwingAction(type = type, target = firstTarget, text = "Text")
            SwingActionType.APPEND -> SwingAction(type = type, target = firstTarget, text = "Line")
            SwingActionType.VISIBLE, SwingActionType.ENABLED, SwingActionType.SELECTED ->
                SwingAction(type = type, target = firstTarget, boolValue = true)
            SwingActionType.SELECTED_INDEX -> SwingAction(type = type, target = firstTarget, intValue = 0)
            SwingActionType.EXIT -> SwingAction(type = type)
        }
    }

    fun normalizeForm(form: SwingForm, fallbackClass: String = "Main"): SwingForm {
        val cls = sanitizeClassName(form.className.ifBlank { fallbackClass })
        val width = form.width.coerceIn(200, 1600)
        val height = form.height.coerceIn(160, 1200)
        val bg = if (hex6.matches(form.background)) form.background.uppercase() else "#EEEEEE"
        val pkg = if (isValidPackageName(form.packageName)) form.packageName else ""

        val out = ArrayList<SwingComponent>(form.components.size)
        for (raw in form.components) {
            val type = raw.type
            val id = if (validId.matches(raw.id) && out.none { it.id == raw.id }) raw.id else nextId(out)
            val name = if (isValidJavaIdent(raw.name) && out.none { it.name == raw.name }) raw.name else uniqueName(type, out)
            val w = raw.w.coerceIn(12, width)
            val h = raw.h.coerceIn(10, height)
            val x = raw.x.coerceIn(0, (width - w).coerceAtLeast(0))
            val y = raw.y.coerceIn(0, (height - h).coerceAtLeast(0))
            val fg = if (hex6.matches(raw.foreground)) raw.foreground.uppercase() else ""
            val cbg = if (hex6.matches(raw.background)) raw.background.uppercase() else ""
            val items = when (type) {
                SwingComponentType.JComboBox -> raw.items.ifEmpty { listOf("Option 1", "Option 2", "Option 3") }
                SwingComponentType.JList -> raw.items.ifEmpty { listOf("Item 1", "Item 2", "Item 3") }
                else -> emptyList()
            }
            var min = raw.min
            var max = raw.max
            var value = raw.value
            if (type == SwingComponentType.JSlider || type == SwingComponentType.JProgressBar) {
                if (max <= min) max = min + 1
                if (type == SwingComponentType.JSlider) {
                    min = min.coerceIn(-100_000, 100_000)
                    max = max.coerceIn(min + 1, 100_000)
                }
                value = value.coerceIn(min, max)
            }
            out.add(
                SwingComponent(
                    id = id,
                    type = type,
                    name = name,
                    x = x,
                    y = y,
                    w = w,
                    h = h,
                    text = if (type.hasText) raw.text else "",
                    fontSize = raw.fontSize.coerceIn(8, 72),
                    bold = raw.bold,
                    foreground = fg,
                    background = cbg,
                    enabled = raw.enabled,
                    visible = raw.visible,
                    tooltip = raw.tooltip,
                    selected = if (type == SwingComponentType.JCheckBox || type == SwingComponentType.JRadioButton) raw.selected else false,
                    editable = if (type.editable) raw.editable else true,
                    lineWrap = if (type == SwingComponentType.JTextArea) raw.lineWrap else false,
                    items = items,
                    min = min,
                    max = max,
                    value = value,
                    actions = if (type.hasEvents) raw.actions else emptyList(),
                ),
            )
        }
        return SwingForm(
            version = 1,
            className = cls,
            title = form.title.ifEmpty { cls },
            width = width,
            height = height,
            background = bg,
            packageName = pkg,
            components = out,
        )
    }

    fun parseForm(text: String?, fallbackClass: String = "Main"): FormParseResult {
        val src = text.orEmpty()
        if (src.isBlank()) return FormParseResult.Ok(newForm(fallbackClass))
        val rootElem = try {
            parseJson.parseToJsonElement(src)
        } catch (e: Exception) {
            return FormParseResult.Err(e.message ?: "Invalid JSON")
        }
        val obj = rootElem as? JsonObject
            ?: return FormParseResult.Err("A form file must contain a JSON object.")

        // Support legacy Phase 2 placeholder `{"form":{"name":"Main","components":[]}}`.
        val sourceObj = if (obj["className"] == null && obj["form"] is JsonObject) {
            obj["form"]!!.jsonObject
        } else {
            obj
        }

        val className = sourceObj.str("className") ?: sourceObj.str("name") ?: fallbackClass
        val title = sourceObj.str("title") ?: sanitizeClassName(className)
        val width = sourceObj.int("width") ?: 480
        val height = sourceObj.int("height") ?: 320
        val background = sourceObj.str("background") ?: "#EEEEEE"
        val packageName = sourceObj.str("packageName") ?: ""
        val compsJson = sourceObj["components"] as? JsonArray
        val comps = ArrayList<SwingComponent>()
        if (compsJson != null) {
            for (elem in compsJson) {
                val cObj = elem as? JsonObject ?: continue
                val type = SwingComponentType.fromTypeName(cObj.str("type")) ?: continue
                val actionsJson = cObj["actions"] as? JsonArray
                val actions = actionsJson?.mapNotNull { parseAction(it as? JsonObject) }.orEmpty()
                val items = (cObj["items"] as? JsonArray)
                    ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                    .orEmpty()
                comps.add(
                    SwingComponent(
                        id = cObj.str("id").orEmpty(),
                        type = type,
                        name = cObj.str("name").orEmpty(),
                        x = cObj.int("x") ?: 0,
                        y = cObj.int("y") ?: 0,
                        w = cObj.int("w") ?: type.defaultW,
                        h = cObj.int("h") ?: type.defaultH,
                        text = cObj.str("text").orEmpty(),
                        fontSize = cObj.int("fontSize") ?: 13,
                        bold = cObj.bool("bold") ?: false,
                        foreground = cObj.str("foreground").orEmpty(),
                        background = cObj.str("background").orEmpty(),
                        enabled = cObj.bool("enabled") ?: true,
                        visible = cObj.bool("visible") ?: true,
                        tooltip = cObj.str("tooltip").orEmpty(),
                        selected = cObj.bool("selected") ?: false,
                        editable = cObj.bool("editable") ?: true,
                        lineWrap = cObj.bool("lineWrap") ?: false,
                        items = items,
                        min = cObj.int("min") ?: 0,
                        max = cObj.int("max") ?: 100,
                        value = cObj.int("value") ?: (cObj.int("min") ?: 0),
                        actions = actions,
                    ),
                )
            }
        }
        return FormParseResult.Ok(
            normalizeForm(
                SwingForm(
                    version = 1,
                    className = className,
                    title = title,
                    width = width,
                    height = height,
                    background = background,
                    packageName = packageName,
                    components = comps,
                ),
                fallbackClass = fallbackClass,
            ),
        )
    }

    fun serializeForm(form: SwingForm): String {
        val f = normalizeForm(form, form.className)
        val obj = buildJsonObject {
            put("version", f.version)
            put("className", f.className)
            put("title", f.title)
            put("width", f.width)
            put("height", f.height)
            put("background", f.background)
            if (f.packageName.isNotEmpty()) put("packageName", f.packageName)
            put(
                "components",
                buildJsonArray {
                    for (c in f.components) {
                        add(
                            buildJsonObject {
                                put("id", c.id)
                                put("type", c.type.typeName)
                                put("name", c.name)
                                put("x", c.x)
                                put("y", c.y)
                                put("w", c.w)
                                put("h", c.h)
                                if (c.type.hasText) put("text", c.text)
                                put("fontSize", c.fontSize)
                                put("bold", c.bold)
                                put("foreground", c.foreground)
                                put("background", c.background)
                                put("enabled", c.enabled)
                                put("visible", c.visible)
                                put("tooltip", c.tooltip)
                                if (c.type == SwingComponentType.JCheckBox || c.type == SwingComponentType.JRadioButton) {
                                    put("selected", c.selected)
                                }
                                if (c.type.editable) put("editable", c.editable)
                                if (c.type == SwingComponentType.JTextArea) put("lineWrap", c.lineWrap)
                                if (c.type == SwingComponentType.JComboBox || c.type == SwingComponentType.JList) {
                                    put("items", buildJsonArray { for (it in c.items) add(JsonPrimitive(it)) })
                                }
                                if (c.type == SwingComponentType.JSlider || c.type == SwingComponentType.JProgressBar) {
                                    put("min", c.min)
                                    put("max", c.max)
                                    put("value", c.value)
                                }
                                if (c.type.hasEvents) {
                                    put(
                                        "actions",
                                        buildJsonArray {
                                            for (a in c.actions) {
                                                add(encodeAction(a))
                                            }
                                        },
                                    )
                                }
                            },
                        )
                    }
                },
            )
        }
        return prettyJson.encodeToString(JsonObject.serializer(), obj) + "\n"
    }

    fun starterSwingForm(): SwingForm {
        val comps = mutableListOf<SwingComponent>()
        val label = newComponent(SwingComponentType.JLabel, comps, 24, 24)
            .copy(name = "nameLabel", text = "Enter your name:", w = 220)
        comps.add(label)
        val field = newComponent(SwingComponentType.JTextField, comps, 24, 56)
            .copy(name = "nameField", w = 260)
        comps.add(field)
        val status = newComponent(SwingComponentType.JLabel, comps, 24, 112)
            .copy(id = "c4", name = "statusLabel", text = "Ready", w = 300)
        val btn = newComponent(SwingComponentType.JButton, comps, 296, 56)
            .copy(
                name = "helloButton",
                text = "Say Hello",
                w = 120,
                actions = listOf(
                    SwingAction(SwingActionType.SET_TEXT, target = status.id, text = "Hello from Pocket Code!"),
                    SwingAction(SwingActionType.MESSAGE, message = "Hello from Pocket Code!"),
                ),
            )
        comps.add(btn)
        comps.add(status)
        return newForm("Main", "My Swing App").copy(height = 240, components = comps)
    }

    private fun parseAction(obj: JsonObject?): SwingAction? {
        if (obj == null) return null
        val type = SwingActionType.fromId(obj.str("type")) ?: return null
        return when (type) {
            SwingActionType.MESSAGE -> SwingAction(type = type, message = obj.str("message").orEmpty())
            SwingActionType.SET_TEXT, SwingActionType.APPEND ->
                SwingAction(type = type, target = obj.str("target").orEmpty(), text = obj.str("text").orEmpty())
            SwingActionType.VISIBLE, SwingActionType.ENABLED, SwingActionType.SELECTED ->
                SwingAction(type = type, target = obj.str("target").orEmpty(), boolValue = obj.bool("value") ?: true)
            SwingActionType.SELECTED_INDEX ->
                SwingAction(type = type, target = obj.str("target").orEmpty(), intValue = obj.int("value") ?: 0)
            SwingActionType.EXIT -> SwingAction(type = type)
        }
    }

    private fun encodeAction(a: SwingAction): JsonObject = buildJsonObject {
        put("type", a.type.id)
        when (a.type) {
            SwingActionType.MESSAGE -> put("message", a.message)
            SwingActionType.SET_TEXT, SwingActionType.APPEND -> {
                put("target", a.target)
                put("text", a.text)
            }
            SwingActionType.VISIBLE, SwingActionType.ENABLED, SwingActionType.SELECTED -> {
                put("target", a.target)
                put("value", a.boolValue)
            }
            SwingActionType.SELECTED_INDEX -> {
                put("target", a.target)
                put("value", a.intValue)
            }
            SwingActionType.EXIT -> Unit
        }
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.let { p -> p.intOrNull ?: p.doubleOrNull?.let { kotlin.math.round(it).toInt() } }

    private fun JsonObject.bool(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.booleanOrNull
}
