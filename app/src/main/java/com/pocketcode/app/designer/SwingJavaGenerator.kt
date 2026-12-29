package com.pocketcode.app.designer

/**
 * Generates clean, dependency-free standard Java Swing source code with `main(String[] args)`
 * matching `src/swing.js` `generateJava()`.
 */
object SwingJavaGenerator {

    fun generateJava(form: SwingForm): String {
        val f = SwingFormModel.normalizeForm(form, form.className)
        val comps = f.components
        val usesOptionPane = comps.any { c -> c.actions.any { it.type == SwingActionType.MESSAGE } }
        val swingImports = linkedSetOf("javax.swing.JFrame", "javax.swing.JPanel")
        for (c in comps) swingImports.add("javax.swing.${c.type.typeName}")
        if (usesOptionPane) swingImports.add("javax.swing.JOptionPane")

        val imports = listOf("java.awt.Color", "java.awt.EventQueue", "java.awt.Font") + swingImports.sorted()
        val lines = ArrayList<String>()
        if (f.packageName.isNotEmpty()) {
            lines.add("package ${f.packageName};")
            lines.add("")
        }
        for (imp in imports) lines.add("import $imp;")
        lines.add("")
        lines.add("public class ${f.className} {")
        lines.add("    private JFrame frame;")
        lines.add("    private JPanel contentPane;")
        for (c in comps) lines.add("    private ${c.type.typeName} ${c.name};")
        lines.add("")
        lines.add("    public static void main(String[] args) {")
        lines.add("        EventQueue.invokeLater(() -> {")
        lines.add("            try {")
        lines.add("                ${f.className} window = new ${f.className}();")
        lines.add("                window.frame.setVisible(true);")
        lines.add("            } catch (Exception e) {")
        lines.add("                e.printStackTrace();")
        lines.add("            }")
        lines.add("        });")
        lines.add("    }")
        lines.add("")
        lines.add("    public ${f.className}() {")
        lines.add("        initialize();")
        lines.add("    }")
        lines.add("")
        lines.add("    private void initialize() {")
        lines.add("        frame = new JFrame();")
        lines.add("        frame.setTitle(${javaString(f.title)});")
        lines.add("        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);")
        lines.add("        // The content pane is ${f.width} x ${f.height}; the window bounds add title bar and borders.")
        lines.add("        frame.setBounds(100, 100, ${f.width + 16}, ${f.height + 39});")
        lines.add("        frame.setLocationRelativeTo(null);")
        lines.add("")
        lines.add("        contentPane = new JPanel();")
        lines.add("        contentPane.setLayout(null);")
        lines.add("        contentPane.setBackground(${colorExpr(f.background)});")
        lines.add("        frame.setContentPane(contentPane);")
        lines.add("")
        for (c in comps) {
            lines.addAll(componentJava(c, f))
            lines.add("")
        }
        if (lines.lastOrNull() == "") lines.removeAt(lines.lastIndex)
        lines.add("    }")
        lines.add("}")
        lines.add("")
        return lines.joinToString("\n")
    }

    private fun componentJava(comp: SwingComponent, form: SwingForm): List<String> {
        val ind = "        "
        val out = ArrayList<String>()
        out.add("$ind${comp.name} = new ${ctorJava(comp)};")
        if (comp.type == SwingComponentType.JTextArea && comp.lineWrap) {
            out.add("$ind${comp.name}.setLineWrap(true);")
            out.add("$ind${comp.name}.setWrapStyleWord(true);")
        }
        if ((comp.type == SwingComponentType.JCheckBox || comp.type == SwingComponentType.JRadioButton) && comp.selected) {
            out.add("$ind${comp.name}.setSelected(true);")
        }
        if (comp.type == SwingComponentType.JProgressBar) {
            out.add("$ind${comp.name}.setValue(${comp.value});")
        }
        if (comp.type.editable && !comp.editable) {
            out.add("$ind${comp.name}.setEditable(false);")
        }
        out.add("$ind${comp.name}.setBounds(${comp.x}, ${comp.y}, ${comp.w}, ${comp.h});")
        out.add("$ind${comp.name}.setFont(new Font(\"Dialog\", Font.${if (comp.bold) "BOLD" else "PLAIN"}, ${comp.fontSize}));")
        if (comp.foreground.isNotEmpty()) {
            out.add("$ind${comp.name}.setForeground(${colorExpr(comp.foreground)});")
        }
        if (comp.background.isNotEmpty()) {
            if (comp.type == SwingComponentType.JLabel) out.add("$ind${comp.name}.setOpaque(true);")
            out.add("$ind${comp.name}.setBackground(${colorExpr(comp.background)});")
        }
        if (!comp.enabled) out.add("$ind${comp.name}.setEnabled(false);")
        if (!comp.visible) out.add("$ind${comp.name}.setVisible(false);")
        if (comp.tooltip.isNotEmpty()) out.add("$ind${comp.name}.setToolTipText(${javaString(comp.tooltip)});")
        out.add("${ind}contentPane.add(${comp.name});")

        if (comp.type.hasEvents && comp.actions.isNotEmpty()) {
            if (comp.type == SwingComponentType.JList) {
                val body = comp.actions.mapNotNull { actionJava(it, form, "$ind        ") }
                if (body.isNotEmpty()) {
                    out.add("$ind${comp.name}.addListSelectionListener(e -> {")
                    out.add("$ind    if (!e.getValueIsAdjusting()) {")
                    out.addAll(body)
                    out.add("$ind    }")
                    out.add("$ind});")
                }
            } else {
                val body = comp.actions.mapNotNull { actionJava(it, form, "$ind    ") }
                if (body.isNotEmpty()) {
                    val method = if (comp.type == SwingComponentType.JSlider) "addChangeListener" else "addActionListener"
                    out.add("$ind${comp.name}.$method(e -> {")
                    out.addAll(body)
                    out.add("$ind});")
                }
            }
        }
        return out
    }

    private fun ctorJava(comp: SwingComponent): String {
        val items = comp.items.joinToString(", ") { javaString(it) }
        return when (comp.type) {
            SwingComponentType.JLabel -> "JLabel(${javaString(comp.text)})"
            SwingComponentType.JButton -> "JButton(${javaString(comp.text)})"
            SwingComponentType.JCheckBox -> "JCheckBox(${javaString(comp.text)})"
            SwingComponentType.JRadioButton -> "JRadioButton(${javaString(comp.text)})"
            SwingComponentType.JTextField -> if (comp.text.isNotEmpty()) "JTextField(${javaString(comp.text)})" else "JTextField()"
            SwingComponentType.JPasswordField -> if (comp.text.isNotEmpty()) "JPasswordField(${javaString(comp.text)})" else "JPasswordField()"
            SwingComponentType.JTextArea -> if (comp.text.isNotEmpty()) "JTextArea(${javaString(comp.text)})" else "JTextArea()"
            SwingComponentType.JComboBox -> "JComboBox<>(new String[] {$items})"
            SwingComponentType.JList -> "JList<>(new String[] {$items})"
            SwingComponentType.JSlider -> "JSlider(${comp.min}, ${comp.max}, ${comp.value})"
            SwingComponentType.JProgressBar -> "JProgressBar(${comp.min}, ${comp.max})"
            SwingComponentType.JPanel -> "JPanel()"
        }
    }

    private fun actionJava(a: SwingAction, form: SwingForm, ind: String): String? {
        if (a.type == SwingActionType.MESSAGE) {
            return "${ind}JOptionPane.showMessageDialog(frame, ${javaString(a.message)});"
        }
        if (a.type == SwingActionType.EXIT) {
            return "${ind}System.exit(0);"
        }
        val target = SwingFormModel.validTargetFor(form, a.type, a.target) ?: return null
        return when (a.type) {
            SwingActionType.SET_TEXT -> "$ind${target.name}.setText(${javaString(a.text)});"
            SwingActionType.APPEND -> "$ind${target.name}.append(${javaString(a.text + "\n")});"
            SwingActionType.VISIBLE -> "$ind${target.name}.setVisible(${a.boolValue});"
            SwingActionType.ENABLED -> "$ind${target.name}.setEnabled(${a.boolValue});"
            SwingActionType.SELECTED -> "$ind${target.name}.setSelected(${a.boolValue});"
            SwingActionType.SELECTED_INDEX -> "$ind${target.name}.setSelectedIndex(${a.intValue});"
            SwingActionType.MESSAGE, SwingActionType.EXIT -> null
        }
    }

    private fun javaString(s: String): String {
        val esc = buildString(s.length + 4) {
            for (ch in s) {
                when (ch) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> append(ch)
                }
            }
        }
        return "\"$esc\""
    }

    private fun colorExpr(hex: String): String {
        val m = Regex("^#([0-9a-fA-F]{6})$").matchEntire(hex) ?: return "new Color(238, 238, 238)"
        val n = m.groupValues[1].toInt(16)
        return "new Color(${(n ushr 16) and 255}, ${(n ushr 8) and 255}, ${n and 255})"
    }
}
