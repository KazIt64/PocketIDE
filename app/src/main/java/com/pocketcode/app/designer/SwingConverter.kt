package com.pocketcode.app.designer

data class SwingConversionReport(
    val componentsFound: Int,
    val componentsImported: Int,
    val actionsImported: Int,
    val actionsSkipped: Int,
    val frameTitle: Boolean,
    val frameSize: Boolean,
)

data class SwingConversionResult(
    val form: SwingForm,
    val report: SwingConversionReport,
)

/**
 * Pure Kotlin port of `src/converter.mjs`: imports a Java Swing `.java` source file
 * into a [SwingForm] plus a conversion [SwingConversionReport].
 */
object SwingConverter {

    private data class FoundComponent(
        val type: SwingComponentType,
        val varName: String?,
        val constructorText: String?,
    )

    private data class Bounds(val x: Int, val y: Int, val w: Int, val h: Int)

    private data class RawAction(
        val type: SwingActionType,
        val targetVar: String? = null,
        val text: String = "",
        val message: String = "",
        val boolValue: Boolean = true,
        val intValue: Int = 0,
    )

    private val componentTypeNames = SwingComponentType.entries.joinToString("|") { it.typeName }
    private val compRegex = Regex(
        """(?:(?:\w+\s+)?(\w+)\s*=\s*)?new\s+($componentTypeNames)(?:<>)?\s*\(\s*(?:"((?:[^"\\]|\\.)*)"\s*)?(?:[^)]*)\)""",
    )
    private val frameVarRegex = Regex("""(?:(?:\w+\s+)?(\w+)\s*=\s*)?new\s+JFrame\s*\(""")
    private val boundsRegex = Regex("""(\w+)\.setBounds\(\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+)\s*\)""")
    private val textRegex = Regex("""(\w+)\.setText\(\s*"((?:[^"\\]|\\.)*)"\s*\)""")
    private val listenerRegex = Regex("""(\w+)\.add(?:Action|Change|ListSelection)Listener\s*\(\s*\w+\s*->\s*\{""")
    private val classNameRegex = Regex("""public\s+class\s+([A-Za-z_\$][A-Za-z0-9_\$]*)""")
    private val packageRegex = Regex("""^\s*package\s+([A-Za-z0-9_.\$]+)\s*;""", RegexOption.MULTILINE)

    fun convertJavaToForm(javaText: String, fallbackClass: String = "Main"): SwingConversionResult {
        val detectedClass = classNameRegex.find(javaText)?.groupValues?.getOrNull(1) ?: fallbackClass
        val detectedPkg = packageRegex.find(javaText)?.groupValues?.getOrNull(1).orEmpty()

        val found = findComponents(javaText)
        val bounds = extractBounds(javaText)
        val texts = extractText(javaText)
        val rawListeners = extractActionListeners(javaText)
        val frameVar = findFrameVar(javaText)
        val frameTitle = extractFrameTitle(javaText, frameVar)
        val frameSize = extractFrameSize(javaText, frameVar, bounds)

        val constructorTexts = HashMap<String, String>()
        for (c in found) {
            if (c.varName != null && c.constructorText != null) {
                constructorTexts[c.varName] = c.constructorText
            }
        }

        val varToId = HashMap<String, String>()
        val javaVarOfId = HashMap<String, String>()
        val components = ArrayList<SwingComponent>()
        for (c in found) {
            // Skip contentPane JPanel created by our own generator.
            if (c.type == SwingComponentType.JPanel && c.varName == "contentPane") continue
            val created = SwingFormModel.newComponent(c.type, components, 0, 0)
            val comp = if (c.varName != null && SwingFormModel.isValidJavaIdent(c.varName) && components.none { it.name == c.varName }) {
                created.copy(name = c.varName)
            } else {
                created
            }
            if (c.varName != null) {
                varToId[c.varName] = comp.id
                javaVarOfId[comp.id] = c.varName
            }
            components.add(comp)
        }

        var actionsImported = 0
        var actionsSkipped = 0
        val resolvedComps = components.map { comp ->
            val vname = javaVarOfId[comp.id] ?: comp.name
            var updated = comp
            bounds[vname]?.let { b ->
                updated = updated.copy(x = b.x.coerceAtLeast(0), y = b.y.coerceAtLeast(0), w = b.w, h = b.h)
            }
            if (comp.type.hasText) {
                constructorTexts[vname]?.let { updated = updated.copy(text = it) }
                texts[vname]?.let { updated = updated.copy(text = it) }
            }
            if (comp.type.hasEvents && rawListeners[vname] != null) {
                val parsed = normalizeActions(rawListeners[vname]!!)
                val acts = ArrayList<SwingAction>()
                for (a in parsed) {
                    if (a.targetVar != null) {
                        val targetId = if (a.targetVar == vname) comp.id else varToId[a.targetVar]
                        if (targetId == null) {
                            actionsSkipped++
                            continue
                        }
                        acts.add(
                            SwingAction(
                                type = a.type,
                                target = targetId,
                                text = a.text,
                                message = a.message,
                                boolValue = a.boolValue,
                                intValue = a.intValue,
                            ),
                        )
                    } else {
                        acts.add(SwingAction(type = a.type, message = a.message))
                    }
                    actionsImported++
                }
                updated = updated.copy(actions = acts)
            }
            updated
        }

        val form = SwingFormModel.normalizeForm(
            SwingFormModel.newForm(detectedClass, frameTitle).copy(
                width = frameSize?.first ?: 480,
                height = frameSize?.second ?: 320,
                packageName = detectedPkg,
                components = resolvedComps,
            ),
            fallbackClass = fallbackClass,
        )
        return SwingConversionResult(
            form = form,
            report = SwingConversionReport(
                componentsFound = resolvedComps.size,
                componentsImported = form.components.size,
                actionsImported = actionsImported,
                actionsSkipped = actionsSkipped,
                frameTitle = frameTitle != null,
                frameSize = frameSize != null,
            ),
        )
    }

    private fun findComponents(text: String): List<FoundComponent> {
        val out = ArrayList<FoundComponent>()
        for (m in compRegex.findAll(text)) {
            val type = SwingComponentType.fromTypeName(m.groupValues[2]) ?: continue
            val varName = m.groupValues[1].takeIf { it.isNotEmpty() }
            val ctorText = m.groups[3]?.value?.let(::unescapeJava)
            out.add(FoundComponent(type = type, varName = varName, constructorText = ctorText))
        }
        return out
    }

    private fun findFrameVar(text: String): String? =
        frameVarRegex.find(text)?.groupValues?.getOrNull(1)?.takeIf { it.isNotEmpty() }

    private fun extractBounds(text: String): Map<String, Bounds> {
        val out = HashMap<String, Bounds>()
        for (m in boundsRegex.findAll(text)) {
            out[m.groupValues[1]] = Bounds(
                x = m.groupValues[2].toIntOrNull() ?: 0,
                y = m.groupValues[3].toIntOrNull() ?: 0,
                w = m.groupValues[4].toIntOrNull() ?: 100,
                h = m.groupValues[5].toIntOrNull() ?: 30,
            )
        }
        return out
    }

    private fun extractFrameSize(text: String, frameVar: String?, bounds: Map<String, Bounds>): Pair<Int, Int>? {
        if (frameVar == null) return null
        val sizeRe = Regex("""\b${Regex.escape(frameVar)}\.setSize\(\s*(\d+)\s*,\s*(\d+)\s*\)""")
        sizeRe.find(text)?.let { m ->
            val w = m.groupValues[1].toIntOrNull()
            val h = m.groupValues[2].toIntOrNull()
            if (w != null && h != null) return w to h
        }
        bounds[frameVar]?.let { b ->
            // Generator adds (+16, +39) for window chrome; subtract if it looks generated.
            val w = (b.w - 16).coerceAtLeast(200)
            val h = (b.h - 39).coerceAtLeast(160)
            return w to h
        }
        return null
    }

    private fun extractFrameTitle(text: String, frameVar: String?): String? {
        if (frameVar == null) return null
        val setTitleRe = Regex("""\b${Regex.escape(frameVar)}\.setTitle\(\s*"((?:[^"\\]|\\.)*)"\s*\)""")
        setTitleRe.find(text)?.let { return unescapeJava(it.groupValues[1]) }
        val ctorTitleRe = Regex("""\b${Regex.escape(frameVar)}\s*=\s*new\s+JFrame\(\s*"((?:[^"\\]|\\.)*)"\s*\)""")
        ctorTitleRe.find(text)?.let { return unescapeJava(it.groupValues[1]) }
        return null
    }

    private fun extractText(text: String): Map<String, String> {
        // Only apply top-level/init setText calls outside listener lambdas.
        val stripped = stripListenerBodies(text)
        val out = HashMap<String, String>()
        for (m in textRegex.findAll(stripped)) {
            out[m.groupValues[1]] = unescapeJava(m.groupValues[2])
        }
        return out
    }

    private fun stripListenerBodies(text: String): String {
        val sb = StringBuilder(text)
        val matches = listenerRegex.findAll(text).toList().reversed()
        for (m in matches) {
            val openIdx = m.range.last
            val closeIdx = findMatchingClose(text, openIdx)
            if (closeIdx > openIdx) {
                for (i in openIdx..closeIdx) sb[i] = ' '
            }
        }
        return sb.toString()
    }

    private fun findMatchingClose(text: String, openIndex: Int): Int {
        var depth = 0
        for (i in openIndex until text.length) {
            when (text[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return i
                }
            }
        }
        return -1
    }

    private fun extractActionListeners(text: String): Map<String, List<String>> {
        val out = LinkedHashMap<String, MutableList<String>>()
        for (m in listenerRegex.findAll(text)) {
            val varName = m.groupValues[1]
            val bodyStart = m.range.last
            val closeIdx = findMatchingClose(text, bodyStart)
            if (closeIdx <= bodyStart) continue
            val body = text.substring(bodyStart + 1, closeIdx)
            val statements = body.split(';').map { it.trim() }.filter { it.isNotEmpty() }
            out.getOrPut(varName) { ArrayList() }.addAll(statements)
        }
        return out
    }

    private fun normalizeActions(statements: List<String>): List<RawAction> {
        val out = ArrayList<RawAction>()
        val setTextRe = Regex("""(\w+)\.setText\(\s*"((?:[^"\\]|\\.)*)"\s*\)""")
        val appendRe = Regex("""(\w+)\.append\(\s*"((?:[^"\\]|\\.)*)"\s*\)""")
        val msgRe = Regex("""JOptionPane\.showMessageDialog\s*\(\s*\w+\s*,\s*"((?:[^"\\]|\\.)*)"\s*\)""")
        val visRe = Regex("""(\w+)\.setVisible\(\s*(true|false)\s*\)""")
        val enRe = Regex("""(\w+)\.setEnabled\(\s*(true|false)\s*\)""")
        val selRe = Regex("""(\w+)\.setSelected\(\s*(true|false)\s*\)""")
        val idxRe = Regex("""(\w+)\.setSelectedIndex\(\s*(\d+)\s*\)""")
        val exitRe = Regex("""System\.exit\(\s*\d+\s*\)""")

        for (stmt in statements) {
            val mSet = setTextRe.find(stmt)
            if (mSet != null) {
                out.add(RawAction(SwingActionType.SET_TEXT, targetVar = mSet.groupValues[1], text = unescapeJava(mSet.groupValues[2])))
                continue
            }
            val mApp = appendRe.find(stmt)
            if (mApp != null) {
                out.add(RawAction(SwingActionType.APPEND, targetVar = mApp.groupValues[1], text = unescapeJava(mApp.groupValues[2]).trimEnd('\n')))
                continue
            }
            val mMsg = msgRe.find(stmt)
            if (mMsg != null) {
                out.add(RawAction(SwingActionType.MESSAGE, message = unescapeJava(mMsg.groupValues[1])))
                continue
            }
            val mVis = visRe.find(stmt)
            if (mVis != null) {
                out.add(RawAction(SwingActionType.VISIBLE, targetVar = mVis.groupValues[1], boolValue = mVis.groupValues[2] == "true"))
                continue
            }
            val mEn = enRe.find(stmt)
            if (mEn != null) {
                out.add(RawAction(SwingActionType.ENABLED, targetVar = mEn.groupValues[1], boolValue = mEn.groupValues[2] == "true"))
                continue
            }
            val mSel = selRe.find(stmt)
            if (mSel != null) {
                out.add(RawAction(SwingActionType.SELECTED, targetVar = mSel.groupValues[1], boolValue = mSel.groupValues[2] == "true"))
                continue
            }
            val mIdx = idxRe.find(stmt)
            if (mIdx != null) {
                out.add(RawAction(SwingActionType.SELECTED_INDEX, targetVar = mIdx.groupValues[1], intValue = mIdx.groupValues[2].toIntOrNull() ?: 0))
                continue
            }
            if (exitRe.containsMatchIn(stmt)) {
                out.add(RawAction(SwingActionType.EXIT))
            }
        }
        return out
    }

    private fun unescapeJava(s: String): String =
        s.replace("\\n", "\n").replace("\\r", "\r").replace("\\t", "\t")
            .replace("\\\"", "\"").replace("\\\\", "\\")
}
