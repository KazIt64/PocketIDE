package com.pocketcode.app.designer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SwingDesignerTest {

    @Test
    fun identifierAndPathHelpersMatchSpec() {
        assertTrue(SwingFormModel.isFormFile("ui/Main.form.json"))
        assertFalse(SwingFormModel.isFormFile("Main.java"))
        assertTrue(SwingFormModel.isValidJavaIdent("myButton_1"))
        assertFalse(SwingFormModel.isValidJavaIdent("class"))
        assertFalse(SwingFormModel.isValidJavaIdent("1abc"))
        assertTrue(SwingFormModel.isValidPackageName("com.example.ui"))
        assertFalse(SwingFormModel.isValidPackageName("com.class.ui"))
        assertEquals("_123App", SwingFormModel.sanitizeClassName("123App.java"))
        assertEquals("class_Form", SwingFormModel.sanitizeClassName("class"))
        assertEquals("Main", SwingFormModel.classNameFromFormPath("src/Main.form.json"))
        val form = SwingFormModel.newForm("LoginForm")
        assertEquals("ui/LoginForm.java", SwingFormModel.javaPathFor("ui/LoginForm.form.json", form))
    }

    @Test
    fun serializeAndParseRoundTripStarterAndLegacyPlaceholder() {
        val starter = SwingFormModel.starterSwingForm()
        val json = SwingFormModel.serializeForm(starter)
        val parsed = SwingFormModel.parseForm(json, "Main")
        assertTrue(parsed is FormParseResult.Ok)
        val roundTripped = (parsed as FormParseResult.Ok).form
        assertEquals(starter.className, roundTripped.className)
        assertEquals(starter.title, roundTripped.title)
        assertEquals(starter.width, roundTripped.width)
        assertEquals(starter.height, roundTripped.height)
        assertEquals(4, roundTripped.components.size)
        assertEquals(2, roundTripped.components[2].actions.size)

        // Legacy Phase 2 placeholder parses cleanly instead of failing.
        val legacy = SwingFormModel.parseForm("""{"form":{"type":"javax.swing.JFrame","name":"Demo","components":[]}}""", "Main")
        assertTrue(legacy is FormParseResult.Ok)
        assertEquals("Demo", (legacy as FormParseResult.Ok).form.className)

        // Invalid JSON returns Err.
        assertTrue(SwingFormModel.parseForm("{not valid json", "Main") is FormParseResult.Err)
    }

    @Test
    fun actionTargetFilteringRespectsComponentTypes() {
        val starter = SwingFormModel.starterSwingForm()
        val textTargets = SwingFormModel.actionTargets(starter, SwingActionType.SET_TEXT)
        assertEquals(4, textTargets.size)
        val appendTargets = SwingFormModel.actionTargets(starter, SwingActionType.APPEND)
        assertTrue(appendTargets.isEmpty())
        assertNotNull(SwingFormModel.validTargetFor(starter, SwingActionType.SET_TEXT, "c4"))
        assertNull(SwingFormModel.validTargetFor(starter, SwingActionType.APPEND, "c4"))
    }

    @Test
    fun javaGeneratorProducesStandardDependencyFreeSwingCode() {
        val form = SwingFormModel.starterSwingForm().copy(packageName = "com.example.app")
        val java = SwingJavaGenerator.generateJava(form)
        assertTrue(java.contains("package com.example.app;"))
        assertTrue(java.contains("import javax.swing.JButton;"))
        assertTrue(java.contains("import javax.swing.JOptionPane;"))
        assertTrue(java.contains("public class Main {"))
        assertTrue(java.contains("public static void main(String[] args)"))
        assertTrue(java.contains("EventQueue.invokeLater"))
        assertTrue(java.contains("frame.setTitle(\"My Swing App\");"))
        assertTrue(java.contains("helloButton = new JButton(\"Say Hello\");"))
        assertTrue(java.contains("helloButton.addActionListener(e -> {"))
        assertTrue(java.contains("statusLabel.setText(\"Hello from Pocket Code!\");"))
        assertTrue(java.contains("JOptionPane.showMessageDialog(frame, \"Hello from Pocket Code!\");"))
    }

    @Test
    fun converterRoundTripsGeneratedSwingJavaAndReportsSkippedTargets() {
        val starter = SwingFormModel.starterSwingForm()
        val java = SwingJavaGenerator.generateJava(starter)
        val imported = SwingConverter.convertJavaToForm(java, "Main")
        assertEquals("My Swing App", imported.form.title)
        assertEquals(480, imported.form.width)
        assertEquals(240, imported.form.height)
        assertEquals(4, imported.report.componentsImported)
        assertEquals(2, imported.report.actionsImported)
        assertEquals(0, imported.report.actionsSkipped)

        val btn = imported.form.components.first { it.name == "helloButton" }
        assertEquals(SwingComponentType.JButton, btn.type)
        assertEquals("Say Hello", btn.text)
        assertEquals(296, btn.x)
        assertEquals(56, btn.y)
        assertEquals(2, btn.actions.size)

        // Hand-written Swing Java with setSize, setSelected, and an unknown target.
        val handWritten = """
            public class Counter {
                void init() {
                    JFrame f = new JFrame("Counter App");
                    f.setSize(400, 260);
                    JCheckBox cb = new JCheckBox("Agree");
                    cb.setBounds(10, 10, 120, 26);
                    JButton go = new JButton("Go");
                    go.setBounds(10, 50, 100, 32);
                    go.addActionListener(e -> {
                        cb.setSelected(true);
                        missingLabel.setText("nope");
                        System.exit(0);
                    });
                }
            }
        """.trimIndent()
        val res = SwingConverter.convertJavaToForm(handWritten, "Fallback")
        assertEquals("Counter", res.form.className)
        assertEquals("Counter App", res.form.title)
        assertEquals(400, res.form.width)
        assertEquals(260, res.form.height)
        assertEquals(2, res.report.componentsImported)
        assertEquals(2, res.report.actionsImported)
        assertEquals(1, res.report.actionsSkipped)
    }
}
