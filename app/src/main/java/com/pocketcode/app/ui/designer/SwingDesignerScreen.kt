package com.pocketcode.app.ui.designer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketcode.app.designer.SwingAction
import com.pocketcode.app.designer.SwingActionType
import com.pocketcode.app.designer.SwingComponent
import com.pocketcode.app.designer.SwingComponentType
import com.pocketcode.app.designer.SwingForm
import com.pocketcode.app.designer.SwingFormModel
import com.pocketcode.app.ui.MainUiState
import com.pocketcode.app.ui.MainViewModel
import com.pocketcode.app.ui.theme.HorizontalDividerLine
import com.pocketcode.app.ui.theme.LocalMonoFontFamily
import com.pocketcode.app.ui.theme.LocalPocketColors
import com.pocketcode.app.ui.theme.PocketButton
import com.pocketcode.app.ui.theme.PocketDropdownMenu
import com.pocketcode.app.ui.theme.PocketIconButton
import com.pocketcode.app.ui.theme.PocketIcons
import com.pocketcode.app.ui.theme.PocketMenuItem
import com.pocketcode.app.ui.theme.PocketSwitchRow
import com.pocketcode.app.ui.theme.PocketTextField
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class CompactInspectorTab(val label: String) {
    PALETTE("Add"),
    PROPERTIES("Properties"),
    ACTIONS("Actions"),
}

private data class SnapGuides(val xLine: Int? = null, val yLine: Int? = null)

@Composable
fun SwingDesignerScreen(
    vm: MainViewModel,
    state: MainUiState,
    formPath: String,
    initialForm: SwingForm,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPocketColors.current
    var form by remember(formPath) { mutableStateOf(initialForm) }
    val undoStack = remember(formPath) { mutableStateListOf<SwingForm>() }
    val redoStack = remember(formPath) { mutableStateListOf<SwingForm>() }
    var selectedId by remember(formPath) { mutableStateOf<String?>(null) }
    var previewMode by remember(formPath) { mutableStateOf(false) }
    var zoom by remember(formPath) { mutableFloatStateOf(if (state.isWide) 1f else 0.75f) }
    var compactTab by remember(formPath) { mutableStateOf(CompactInspectorTab.PALETTE) }
    var dirty by remember(formPath) { mutableStateOf(false) }

    fun applyChange(next: SwingForm, recordUndo: Boolean = true) {
        val normalized = SwingFormModel.normalizeForm(next, next.className)
        if (recordUndo) {
            undoStack.add(form)
            if (undoStack.size > 60) undoStack.removeAt(0)
            redoStack.clear()
        }
        form = normalized
        dirty = true
    }

    fun undo() {
        if (undoStack.isEmpty()) return
        redoStack.add(form)
        form = undoStack.removeAt(undoStack.lastIndex)
        dirty = true
    }

    fun redo() {
        if (redoStack.isEmpty()) return
        undoStack.add(form)
        form = redoStack.removeAt(redoStack.lastIndex)
        dirty = true
    }

    val selectedComponent = form.components.firstOrNull { it.id == selectedId }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .statusBarsPadding()
            .imePadding()
            .navigationBarsPadding(),
    ) {
        // Designer top bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .background(colors.pn)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Column(Modifier.weight(1f).padding(start = 6.dp)) {
                Text(
                    text = "${form.className}.form.json" + if (dirty) " •" else "",
                    color = colors.fg,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (previewMode) "Interactive Preview (native)" else "${form.width}×${form.height} · ${form.components.size} components",
                    color = colors.dm,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                )
            }
            if (!previewMode) {
                PocketIconButton(
                    icon = PocketIcons.Back,
                    contentDescription = "Undo",
                    onClick = ::undo,
                    enabled = undoStack.isNotEmpty(),
                    size = 38.dp,
                    iconSize = 15.dp,
                )
                PocketIconButton(
                    icon = PocketIcons.Forward,
                    contentDescription = "Redo",
                    onClick = ::redo,
                    enabled = redoStack.isNotEmpty(),
                    size = 38.dp,
                    iconSize = 15.dp,
                )
            }
            PocketButton(
                text = if (previewMode) "Design" else "Preview",
                onClick = { previewMode = !previewMode },
                primary = previewMode,
                height = 34.dp,
                leadingIcon = if (previewMode) PocketIcons.Edit else PocketIcons.Play,
            )
            PocketButton(
                text = "Save",
                onClick = {
                    vm.saveSwingForm(formPath, form)
                    dirty = false
                },
                primary = !previewMode && dirty,
                height = 34.dp,
                leadingIcon = PocketIcons.Save,
            )
            PocketIconButton(
                icon = PocketIcons.Close,
                contentDescription = "Close Swing designer",
                onClick = {
                    if (dirty) vm.saveSwingForm(formPath, form)
                    vm.closeSwingDesigner()
                },
                size = 38.dp,
                iconSize = 16.dp,
            )
        }
        HorizontalDividerLine()

        if (previewMode) {
            SwingInteractivePreview(
                form = form,
                onExitPreview = { previewMode = false },
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
        } else if (state.isWide) {
            // 3-pane desktop/tablet layout: Palette | Canvas | Properties & Actions
            Row(Modifier.weight(1f).fillMaxWidth()) {
                PaletteSidebar(
                    onAdd = { type ->
                        val offset = (form.components.size % 6) * 16
                        val c = SwingFormModel.newComponent(type, form.components, 20 + offset, 20 + offset)
                        applyChange(form.copy(components = form.components + c))
                        selectedId = c.id
                    },
                    modifier = Modifier.width(172.dp).fillMaxHeight(),
                )
                Box(Modifier.width(1.dp).fillMaxHeight().background(colors.ln))
                DesignerCanvasPane(
                    form = form,
                    selectedId = selectedId,
                    zoom = zoom,
                    onZoomChange = { zoom = it },
                    onSelect = { selectedId = it },
                    onMoveResize = { updated ->
                        applyChange(
                            form.copy(components = form.components.map { if (it.id == updated.id) updated else it }),
                        )
                    },
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
                Box(Modifier.width(1.dp).fillMaxHeight().background(colors.ln))
                InspectorPane(
                    form = form,
                    selected = selectedComponent,
                    onUpdateForm = { applyChange(it) },
                    onUpdateComponent = { updated ->
                        applyChange(form.copy(components = form.components.map { if (it.id == updated.id) updated else it }))
                    },
                    onDeleteComponent = { id ->
                        applyChange(form.copy(components = form.components.filterNot { it.id == id }))
                        if (selectedId == id) selectedId = null
                    },
                    onDuplicateComponent = { comp ->
                        val copy = comp.copy(
                            id = SwingFormModel.nextId(form.components),
                            name = SwingFormModel.uniqueName(comp.type, form.components),
                            x = (comp.x + 16).coerceAtMost((form.width - comp.w).coerceAtLeast(0)),
                            y = (comp.y + 16).coerceAtMost((form.height - comp.h).coerceAtLeast(0)),
                        )
                        applyChange(form.copy(components = form.components + copy))
                        selectedId = copy.id
                    },
                    modifier = Modifier.width(268.dp).fillMaxHeight(),
                )
            }
        } else {
            // Compact phone layout: Canvas on top, tabbed Palette / Properties / Actions below
            DesignerCanvasPane(
                form = form,
                selectedId = selectedId,
                zoom = zoom,
                onZoomChange = { zoom = it },
                onSelect = {
                    selectedId = it
                    if (it != null && compactTab == CompactInspectorTab.PALETTE) {
                        compactTab = CompactInspectorTab.PROPERTIES
                    }
                },
                onMoveResize = { updated ->
                    applyChange(
                        form.copy(components = form.components.map { if (it.id == updated.id) updated else it }),
                    )
                },
                modifier = Modifier.weight(0.54f).fillMaxWidth(),
            )
            HorizontalDividerLine()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp)
                    .background(colors.pn)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (tab in CompactInspectorTab.entries) {
                    val active = compactTab == tab
                    val shape = RoundedCornerShape(6.dp)
                    Box(
                        modifier = Modifier
                            .clip(shape)
                            .background(if (active) colors.ac.copy(alpha = 0.18f) else Color.Transparent)
                            .clickable(role = Role.Tab) { compactTab = tab }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = tab.label,
                            color = if (active) colors.ac else colors.dm,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
            HorizontalDividerLine()
            Box(Modifier.weight(0.46f).fillMaxWidth().background(colors.pn)) {
                when (compactTab) {
                    CompactInspectorTab.PALETTE -> PaletteGrid(
                        onAdd = { type ->
                            val offset = (form.components.size % 6) * 16
                            val c = SwingFormModel.newComponent(type, form.components, 20 + offset, 20 + offset)
                            applyChange(form.copy(components = form.components + c))
                            selectedId = c.id
                            compactTab = CompactInspectorTab.PROPERTIES
                        },
                    )
                    CompactInspectorTab.PROPERTIES -> InspectorPane(
                        form = form,
                        selected = selectedComponent,
                        showActions = false,
                        onUpdateForm = { applyChange(it) },
                        onUpdateComponent = { updated ->
                            applyChange(form.copy(components = form.components.map { if (it.id == updated.id) updated else it }))
                        },
                        onDeleteComponent = { id ->
                            applyChange(form.copy(components = form.components.filterNot { it.id == id }))
                            if (selectedId == id) selectedId = null
                        },
                        onDuplicateComponent = { comp ->
                            val copy = comp.copy(
                                id = SwingFormModel.nextId(form.components),
                                name = SwingFormModel.uniqueName(comp.type, form.components),
                                x = (comp.x + 16).coerceAtMost((form.width - comp.w).coerceAtLeast(0)),
                                y = (comp.y + 16).coerceAtMost((form.height - comp.h).coerceAtLeast(0)),
                            )
                            applyChange(form.copy(components = form.components + copy))
                            selectedId = copy.id
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                    CompactInspectorTab.ACTIONS -> ActionsEditorPane(
                        form = form,
                        selected = selectedComponent,
                        onUpdateComponent = { updated ->
                            applyChange(form.copy(components = form.components.map { if (it.id == updated.id) updated else it }))
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}

@Composable
private fun PaletteSidebar(onAdd: (SwingComponentType) -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalPocketColors.current
    Column(
        modifier = modifier
            .background(colors.pn)
            .verticalScroll(rememberScrollState())
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = "COMPONENTS",
            color = colors.dm,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
        )
        for (type in SwingComponentType.entries) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 38.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.bg)
                    .border(1.dp, colors.ln, RoundedCornerShape(8.dp))
                    .clickable(role = Role.Button) { onAdd(type) }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = type.shortLabel,
                    color = colors.fg,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "+",
                    color = colors.ac,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PaletteGrid(onAdd: (SwingComponentType) -> Unit) {
    val colors = LocalPocketColors.current
    FlowRow(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (type in SwingComponentType.entries) {
            PocketButton(
                text = "+ ${type.shortLabel}",
                onClick = { onAdd(type) },
                height = 38.dp,
            )
        }
    }
}

@Composable
private fun DesignerCanvasPane(
    form: SwingForm,
    selectedId: String?,
    zoom: Float,
    onZoomChange: (Float) -> Unit,
    onSelect: (String?) -> Unit,
    onMoveResize: (SwingComponent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPocketColors.current
    val density = LocalDensity.current.density
    var guides by remember { mutableStateOf(SnapGuides()) }
    var dragDraft by remember { mutableStateOf<SwingComponent?>(null) }

    Column(modifier = modifier.background(colors.edbg)) {
        // Zoom bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .background(colors.pn2)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "Tap canvas to edit Form · Drag to move · Corner handle to resize",
                color = colors.dm,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            for (z in listOf(0.75f, 1f, 1.25f)) {
                val active = abs(zoom - z) < 0.05f
                Text(
                    text = "${(z * 100).roundToInt()}%",
                    color = if (active) colors.ac else colors.dm,
                    fontSize = 11.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .clickable(role = Role.Button) { onZoomChange(z) }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }

        // Scrollable canvas area
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .verticalScroll(rememberScrollState())
                .clickable(role = Role.Button) { onSelect(null) }
                .padding(20.dp),
            contentAlignment = Alignment.TopStart,
        ) {
            val frameW = (form.width * zoom).dp
            val frameH = (form.height * zoom).dp
            val paneBg = parseHexColor(form.background, Color(0xFFEEEEEE))

            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .border(1.dp, colors.ln2, RoundedCornerShape(8.dp)),
            ) {
                // Window title bar
                Row(
                    modifier = Modifier
                        .width(frameW)
                        .height(28.dp)
                        .background(Color(0xFF2B2E3B))
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(Modifier.size(9.dp).clip(CircleShape).background(Color(0xFFFF5F56)))
                    Box(Modifier.size(9.dp).clip(CircleShape).background(Color(0xFFFFBD2E)))
                    Box(Modifier.size(9.dp).clip(CircleShape).background(Color(0xFF27C93F)))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = form.title,
                        color = Color.White,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                // Content pane
                Box(
                    modifier = Modifier
                        .width(frameW)
                        .height(frameH)
                        .background(paneBg),
                ) {
                    // Subtle design grid + active alignment snap guides
                    Canvas(Modifier.fillMaxSize()) {
                        val step = 16f * zoom * density
                        var gx = step
                        while (gx < size.width) {
                            drawLine(Color.Black.copy(alpha = 0.05f), Offset(gx, 0f), Offset(gx, size.height), 1f)
                            gx += step
                        }
                        var gy = step
                        while (gy < size.height) {
                            drawLine(Color.Black.copy(alpha = 0.05f), Offset(0f, gy), Offset(size.width, gy), 1f)
                            gy += step
                        }
                        guides.xLine?.let { xPos ->
                            val px = xPos * zoom * density
                            drawLine(Color(0xFF3A6BFF), Offset(px, 0f), Offset(px, size.height), 2f)
                        }
                        guides.yLine?.let { yPos ->
                            val py = yPos * zoom * density
                            drawLine(Color(0xFF3A6BFF), Offset(0f, py), Offset(size.width, py), 2f)
                        }
                    }

                    for (rawComp in form.components) {
                        val comp = if (dragDraft?.id == rawComp.id) dragDraft!! else rawComp
                        val isSelected = comp.id == selectedId
                        val siblings = form.components.filter { it.id != comp.id }
                        val latestComp by rememberUpdatedState(rawComp)
                        val latestSiblings by rememberUpdatedState(siblings)

                        Box(
                            modifier = Modifier
                                .offset { IntOffset((comp.x * zoom * density).roundToInt(), (comp.y * zoom * density).roundToInt()) }
                                .size((comp.w * zoom).dp, (comp.h * zoom).dp)
                                .alpha(if (comp.visible) 1f else 0.35f)
                                .border(
                                    width = if (isSelected) 2.dp else 0.5.dp,
                                    color = if (isSelected) Color(0xFF3A6BFF) else Color.Black.copy(alpha = 0.15f),
                                )
                                .clickable(role = Role.Button) { onSelect(comp.id) }
                                .pointerInput(comp.id, form.width, form.height, zoom) {
                                    var accX = 0f
                                    var accY = 0f
                                    var startComp = latestComp
                                    detectDragGestures(
                                        onDragStart = {
                                            startComp = latestComp
                                            onSelect(startComp.id)
                                            accX = startComp.x.toFloat()
                                            accY = startComp.y.toFloat()
                                            dragDraft = startComp
                                        },
                                        onDrag = { change, amount ->
                                            change.consume()
                                            accX += amount.x / (zoom * density)
                                            accY += amount.y / (zoom * density)
                                            val snapped = snapPosition(
                                                rawX = accX.roundToInt(),
                                                rawY = accY.roundToInt(),
                                                w = startComp.w,
                                                h = startComp.h,
                                                formW = form.width,
                                                formH = form.height,
                                                siblings = latestSiblings,
                                            )
                                            guides = snapped.second
                                            dragDraft = startComp.copy(x = snapped.first.first, y = snapped.first.second)
                                        },
                                        onDragEnd = {
                                            dragDraft?.let(onMoveResize)
                                            dragDraft = null
                                            guides = SnapGuides()
                                        },
                                        onDragCancel = {
                                            dragDraft = null
                                            guides = SnapGuides()
                                        },
                                    )
                                },
                        ) {
                            SwingComponentVisual(comp = comp, zoom = zoom, interactive = false)

                            // Bottom-right resize handle for the selected component
                            if (isSelected) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .size(18.dp)
                                        .background(Color(0xFF3A6BFF), RoundedCornerShape(topStart = 4.dp))
                                        .pointerInput(comp.id, form.width, form.height, zoom) {
                                            var accW = 0f
                                            var accH = 0f
                                            var startComp = latestComp
                                            detectDragGestures(
                                                onDragStart = {
                                                    startComp = latestComp
                                                    accW = startComp.w.toFloat()
                                                    accH = startComp.h.toFloat()
                                                    dragDraft = startComp
                                                },
                                                onDrag = { change, amount ->
                                                    change.consume()
                                                    accW += amount.x / (zoom * density)
                                                    accH += amount.y / (zoom * density)
                                                    val nw = snapGrid(accW.roundToInt()).coerceIn(24, (form.width - startComp.x).coerceAtLeast(24))
                                                    val nh = snapGrid(accH.roundToInt()).coerceIn(18, (form.height - startComp.y).coerceAtLeast(18))
                                                    dragDraft = startComp.copy(w = nw, h = nh)
                                                },
                                                onDragEnd = {
                                                    dragDraft?.let(onMoveResize)
                                                    dragDraft = null
                                                },
                                                onDragCancel = { dragDraft = null },
                                            )
                                        },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SwingComponentVisual(
    comp: SwingComponent,
    zoom: Float,
    interactive: Boolean,
    textValue: String = comp.text,
    checkedValue: Boolean = comp.selected,
    selectedIdx: Int = 0,
    sliderValue: Int = comp.value,
    onTextChange: (String) -> Unit = {},
    onTriggerAction: () -> Unit = {},
    onCheckedChange: (Boolean) -> Unit = {},
    onSelectIndex: (Int) -> Unit = {},
    onSliderChange: (Int) -> Unit = {},
) {
    val fg = parseHexColor(comp.foreground, Color(0xFF1F2328))
    val customBg = parseHexColorOrNull(comp.background)
    val fontSp = (comp.fontSize * zoom).coerceIn(8f, 48f).sp
    val weight = if (comp.bold) FontWeight.Bold else FontWeight.Normal

    when (comp.type) {
        SwingComponentType.JLabel -> Box(
            modifier = Modifier
                .fillMaxSize()
                .then(if (customBg != null) Modifier.background(customBg) else Modifier)
                .padding(horizontal = 4.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(text = textValue, color = fg, fontSize = fontSp, fontWeight = weight, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }

        SwingComponentType.JButton -> Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(4.dp))
                .background(customBg ?: Color(0xFFDCDFE6))
                .border(1.dp, Color(0xFF9EA4B0), RoundedCornerShape(4.dp))
                .then(if (interactive && comp.enabled) Modifier.clickable(role = Role.Button, onClick = onTriggerAction) else Modifier)
                .padding(horizontal = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = textValue, color = if (comp.enabled) fg else Color.Gray, fontSize = fontSp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }

        SwingComponentType.JTextField, SwingComponentType.JPasswordField -> {
            val isPwd = comp.type == SwingComponentType.JPasswordField
            if (interactive && comp.editable && comp.enabled) {
                BasicTextField(
                    value = textValue,
                    onValueChange = onTextChange,
                    singleLine = true,
                    textStyle = TextStyle(color = fg, fontSize = fontSp, fontWeight = weight),
                    cursorBrush = SolidColor(fg),
                    visualTransformation = if (isPwd) PasswordVisualTransformation() else VisualTransformation.None,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { onTriggerAction() }),
                    modifier = Modifier
                        .fillMaxSize()
                        .background(customBg ?: Color.White)
                        .border(1.dp, Color(0xFF9EA4B0)),
                    decorationBox = { inner ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 6.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            inner()
                        }
                    },
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(customBg ?: Color.White)
                        .border(1.dp, Color(0xFFB5BBC6))
                        .padding(horizontal = 6.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    val display = if (isPwd) "•".repeat(textValue.length) else textValue
                    Text(text = display.ifEmpty { comp.name }, color = if (textValue.isEmpty()) Color(0xFF9AA0AB) else fg, fontSize = fontSp, maxLines = 1)
                }
            }
        }

        SwingComponentType.JTextArea -> {
            if (interactive && comp.editable && comp.enabled) {
                BasicTextField(
                    value = textValue,
                    onValueChange = onTextChange,
                    singleLine = false,
                    textStyle = TextStyle(color = fg, fontSize = fontSp, fontWeight = weight),
                    cursorBrush = SolidColor(fg),
                    modifier = Modifier
                        .fillMaxSize()
                        .background(customBg ?: Color.White)
                        .border(1.dp, Color(0xFF9EA4B0)),
                    decorationBox = { inner ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(6.dp),
                        ) {
                            inner()
                        }
                    },
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(customBg ?: Color.White)
                        .border(1.dp, Color(0xFFB5BBC6))
                        .padding(6.dp),
                ) {
                    Text(text = textValue.ifEmpty { comp.name }, color = if (textValue.isEmpty()) Color(0xFF9AA0AB) else fg, fontSize = fontSp)
                }
            }
        }

        SwingComponentType.JCheckBox -> Row(
            modifier = Modifier
                .fillMaxSize()
                .then(if (interactive && comp.enabled) Modifier.clickable { onCheckedChange(!checkedValue); onTriggerAction() } else Modifier)
                .padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(
                checked = checkedValue,
                onCheckedChange = if (interactive && comp.enabled) { v -> onCheckedChange(v); onTriggerAction() } else null,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(text = textValue, color = fg, fontSize = fontSp, fontWeight = weight, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }

        SwingComponentType.JRadioButton -> Row(
            modifier = Modifier
                .fillMaxSize()
                .then(if (interactive && comp.enabled) Modifier.clickable { onCheckedChange(!checkedValue); onTriggerAction() } else Modifier)
                .padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(
                selected = checkedValue,
                onClick = if (interactive && comp.enabled) { { onCheckedChange(!checkedValue); onTriggerAction() } } else null,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(text = textValue, color = fg, fontSize = fontSp, fontWeight = weight, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }

        SwingComponentType.JComboBox -> {
            var expanded by remember { mutableStateOf(false) }
            val currentItem = comp.items.getOrNull(selectedIdx) ?: comp.items.firstOrNull().orEmpty()
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(customBg ?: Color.White, RoundedCornerShape(4.dp))
                    .border(1.dp, Color(0xFF9EA4B0), RoundedCornerShape(4.dp))
                    .then(if (interactive && comp.enabled) Modifier.clickable { expanded = true } else Modifier)
                    .padding(horizontal = 6.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(currentItem, color = fg, fontSize = fontSp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text("▾", color = Color.DarkGray, fontSize = fontSp)
                }
                if (interactive) {
                    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        comp.items.forEachIndexed { idx, label ->
                            PocketMenuItem(label, onClick = {
                                expanded = false
                                onSelectIndex(idx)
                                onTriggerAction()
                            })
                        }
                    }
                }
            }
        }

        SwingComponentType.JList -> Column(
            modifier = Modifier
                .fillMaxSize()
                .background(customBg ?: Color.White)
                .border(1.dp, Color(0xFFB5BBC6))
                .verticalScroll(rememberScrollState()),
        ) {
            comp.items.forEachIndexed { idx, item ->
                val isSel = idx == selectedIdx
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(if (isSel) Color(0xFFD6E4FF) else Color.Transparent)
                        .then(if (interactive && comp.enabled) Modifier.clickable { onSelectIndex(idx); onTriggerAction() } else Modifier)
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                ) {
                    Text(item, color = fg, fontSize = fontSp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        SwingComponentType.JSlider -> Box(Modifier.fillMaxSize().padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
            Slider(
                value = sliderValue.toFloat(),
                onValueChange = { if (interactive && comp.enabled) { onSliderChange(it.roundToInt()); onTriggerAction() } },
                valueRange = comp.min.toFloat()..comp.max.coerceAtLeast(comp.min + 1).toFloat(),
                enabled = interactive && comp.enabled,
            )
        }

        SwingComponentType.JProgressBar -> Box(Modifier.fillMaxSize().padding(horizontal = 2.dp), contentAlignment = Alignment.Center) {
            val range = (comp.max - comp.min).coerceAtLeast(1).toFloat()
            val frac = ((sliderValue - comp.min) / range).coerceIn(0f, 1f)
            LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth().height(10.dp))
        }

        SwingComponentType.JPanel -> Box(
            modifier = Modifier
                .fillMaxSize()
                .background(customBg ?: Color(0xFFE3E5EC))
                .border(1.dp, Color(0xFFAAB0BC)),
        ) {
            if (!interactive) {
                Text(comp.name, color = Color(0xFF6E7380), fontSize = 10.sp, modifier = Modifier.padding(4.dp))
            }
        }
    }
}

@Composable
private fun SwingInteractivePreview(
    form: SwingForm,
    onExitPreview: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPocketColors.current
    var textById by remember(form) { mutableStateOf(form.components.associate { it.id to it.text }) }
    var visibleById by remember(form) { mutableStateOf(form.components.associate { it.id to it.visible }) }
    var enabledById by remember(form) { mutableStateOf(form.components.associate { it.id to it.enabled }) }
    var selectedById by remember(form) { mutableStateOf(form.components.associate { it.id to it.selected }) }
    var indexById by remember(form) { mutableStateOf(form.components.associate { it.id to 0 }) }
    var sliderById by remember(form) { mutableStateOf(form.components.associate { it.id to it.value }) }
    var dialogMessage by remember { mutableStateOf<String?>(null) }

    fun executeActions(actions: List<SwingAction>) {
        for (a in actions) {
            when (a.type) {
                SwingActionType.MESSAGE -> dialogMessage = a.message
                SwingActionType.SET_TEXT -> if (a.target.isNotEmpty()) textById = textById + (a.target to a.text)
                SwingActionType.APPEND -> if (a.target.isNotEmpty()) {
                    val cur = textById[a.target].orEmpty()
                    val next = if (cur.isEmpty()) a.text else "$cur\n${a.text}"
                    textById = textById + (a.target to next)
                }
                SwingActionType.VISIBLE -> if (a.target.isNotEmpty()) visibleById = visibleById + (a.target to a.boolValue)
                SwingActionType.ENABLED -> if (a.target.isNotEmpty()) enabledById = enabledById + (a.target to a.boolValue)
                SwingActionType.SELECTED -> if (a.target.isNotEmpty()) selectedById = selectedById + (a.target to a.boolValue)
                SwingActionType.SELECTED_INDEX -> if (a.target.isNotEmpty()) indexById = indexById + (a.target to a.intValue)
                SwingActionType.EXIT -> onExitPreview()
            }
        }
    }

    Box(
        modifier = modifier
            .background(colors.edbg)
            .horizontalScroll(rememberScrollState())
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        val density = LocalDensity.current.density
        Column(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .border(1.dp, colors.ln2, RoundedCornerShape(8.dp)),
        ) {
            Row(
                modifier = Modifier
                    .width(form.width.dp)
                    .height(28.dp)
                    .background(Color(0xFF2B2E3B))
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(Modifier.size(9.dp).clip(CircleShape).background(Color(0xFFFF5F56)).clickable { onExitPreview() })
                Box(Modifier.size(9.dp).clip(CircleShape).background(Color(0xFFFFBD2E)))
                Box(Modifier.size(9.dp).clip(CircleShape).background(Color(0xFF27C93F)))
                Spacer(Modifier.width(4.dp))
                Text(form.title, color = Color.White, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(
                modifier = Modifier
                    .width(form.width.dp)
                    .height(form.height.dp)
                    .background(parseHexColor(form.background, Color(0xFFEEEEEE))),
            ) {
                for (comp in form.components) {
                    if (visibleById[comp.id] == false) continue
                    val liveComp = comp.copy(enabled = enabledById[comp.id] ?: comp.enabled)
                    Box(
                        modifier = Modifier
                            .offset { IntOffset((comp.x * density).roundToInt(), (comp.y * density).roundToInt()) }
                            .size(comp.w.dp, comp.h.dp),
                    ) {
                        SwingComponentVisual(
                            comp = liveComp,
                            zoom = 1f,
                            interactive = true,
                            textValue = textById[comp.id] ?: comp.text,
                            checkedValue = selectedById[comp.id] ?: comp.selected,
                            selectedIdx = indexById[comp.id] ?: 0,
                            sliderValue = sliderById[comp.id] ?: comp.value,
                            onTextChange = { textById = textById + (comp.id to it) },
                            onTriggerAction = { executeActions(comp.actions) },
                            onCheckedChange = { selectedById = selectedById + (comp.id to it) },
                            onSelectIndex = { indexById = indexById + (comp.id to it) },
                            onSliderChange = { sliderById = sliderById + (comp.id to it) },
                        )
                    }
                }
            }
        }
    }

    dialogMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { dialogMessage = null },
            title = { Text(form.title) },
            text = { Text(msg) },
            confirmButton = {
                TextButton(onClick = { dialogMessage = null }) { Text("OK") }
            },
        )
    }
}

@Composable
private fun InspectorPane(
    form: SwingForm,
    selected: SwingComponent?,
    showActions: Boolean = true,
    onUpdateForm: (SwingForm) -> Unit,
    onUpdateComponent: (SwingComponent) -> Unit,
    onDeleteComponent: (String) -> Unit,
    onDuplicateComponent: (SwingComponent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPocketColors.current
    Column(
        modifier = modifier
            .background(colors.pn)
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (selected == null) {
            Text("Form properties", color = colors.fg, style = MaterialTheme.typography.titleSmall)
            LabeledField("Window title", form.title) { onUpdateForm(form.copy(title = it)) }
            LabeledField("Class name", form.className) { onUpdateForm(form.copy(className = it)) }
            LabeledField("Package (optional)", form.packageName) { onUpdateForm(form.copy(packageName = it)) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LabeledIntField("Width", form.width, Modifier.weight(1f)) { onUpdateForm(form.copy(width = it)) }
                LabeledIntField("Height", form.height, Modifier.weight(1f)) { onUpdateForm(form.copy(height = it)) }
            }
            LabeledField("Background hex", form.background) { onUpdateForm(form.copy(background = it)) }
            return@Column
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${selected.type.shortLabel} (${selected.type.typeName})", color = colors.fg, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            PocketIconButton(icon = PocketIcons.Duplicate, contentDescription = "Duplicate", onClick = { onDuplicateComponent(selected) }, size = 34.dp, iconSize = 14.dp)
            PocketIconButton(icon = PocketIcons.Trash, contentDescription = "Delete", onClick = { onDeleteComponent(selected.id) }, size = 34.dp, iconSize = 14.dp)
        }

        LabeledField("Variable name", selected.name) { onUpdateComponent(selected.copy(name = it)) }
        if (selected.type.hasText) {
            LabeledField("Text", selected.text) { onUpdateComponent(selected.copy(text = it)) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LabeledIntField("X", selected.x, Modifier.weight(1f), fieldKey = "${selected.id}:x") { onUpdateComponent(selected.copy(x = it)) }
            LabeledIntField("Y", selected.y, Modifier.weight(1f), fieldKey = "${selected.id}:y") { onUpdateComponent(selected.copy(y = it)) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LabeledIntField("W", selected.w, Modifier.weight(1f), fieldKey = "${selected.id}:w") { onUpdateComponent(selected.copy(w = it)) }
            LabeledIntField("H", selected.h, Modifier.weight(1f), fieldKey = "${selected.id}:h") { onUpdateComponent(selected.copy(h = it)) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LabeledIntField("Font size", selected.fontSize, Modifier.weight(1f), fieldKey = "${selected.id}:fs") { onUpdateComponent(selected.copy(fontSize = it)) }
            LabeledField("Text color", selected.foreground, Modifier.weight(1f), placeholder = "#1F2328") {
                onUpdateComponent(selected.copy(foreground = it))
            }
        }
        LabeledField("Background hex", selected.background, placeholder = "Default") {
            onUpdateComponent(selected.copy(background = it))
        }
        PocketSwitchRow("Bold text", selected.bold, { onUpdateComponent(selected.copy(bold = it)) })
        PocketSwitchRow("Enabled", selected.enabled, { onUpdateComponent(selected.copy(enabled = it)) })
        PocketSwitchRow("Visible", selected.visible, { onUpdateComponent(selected.copy(visible = it)) })

        if (selected.type == SwingComponentType.JCheckBox || selected.type == SwingComponentType.JRadioButton) {
            PocketSwitchRow("Checked", selected.selected, { onUpdateComponent(selected.copy(selected = it)) })
        }
        if (selected.type.editable) {
            PocketSwitchRow("Editable", selected.editable, { onUpdateComponent(selected.copy(editable = it)) })
        }
        if (selected.type == SwingComponentType.JTextArea) {
            PocketSwitchRow("Line wrap", selected.lineWrap, { onUpdateComponent(selected.copy(lineWrap = it)) })
        }
        if (selected.type == SwingComponentType.JComboBox || selected.type == SwingComponentType.JList) {
            LabeledField(
                label = "Items (comma-separated)",
                value = selected.items.joinToString(", "),
            ) { raw ->
                val list = raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                onUpdateComponent(selected.copy(items = list))
            }
        }
        if (selected.type == SwingComponentType.JSlider || selected.type == SwingComponentType.JProgressBar) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LabeledIntField("Min", selected.min, Modifier.weight(1f)) { onUpdateComponent(selected.copy(min = it)) }
                LabeledIntField("Max", selected.max, Modifier.weight(1f)) { onUpdateComponent(selected.copy(max = it)) }
                LabeledIntField("Val", selected.value, Modifier.weight(1f)) { onUpdateComponent(selected.copy(value = it)) }
            }
        }

        if (showActions && selected.type.hasEvents) {
            HorizontalDividerLine()
            ActionsEditorContent(form = form, selected = selected, onUpdateComponent = onUpdateComponent)
        }
    }
}

@Composable
private fun ActionsEditorPane(
    form: SwingForm,
    selected: SwingComponent?,
    onUpdateComponent: (SwingComponent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPocketColors.current
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (selected == null) {
            Text("Select a button or input on the canvas to configure its actions.", color = colors.dm, style = MaterialTheme.typography.bodySmall)
        } else if (!selected.type.hasEvents) {
            Text("${selected.type.shortLabel} doesn't trigger actions. Select a Button, CheckBox, TextField, ComboBox, List, or Slider.", color = colors.dm, style = MaterialTheme.typography.bodySmall)
        } else {
            ActionsEditorContent(form = form, selected = selected, onUpdateComponent = onUpdateComponent)
        }
    }
}

@Composable
private fun ActionsEditorContent(
    form: SwingForm,
    selected: SwingComponent,
    onUpdateComponent: (SwingComponent) -> Unit,
) {
    val colors = LocalPocketColors.current
    var addMenuOpen by remember { mutableStateOf(false) }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Actions (${selected.type.eventLabel})", color = colors.fg, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        Box {
            PocketButton(text = "+ Action", onClick = { addMenuOpen = true }, primary = true, height = 34.dp)
            PocketDropdownMenu(expanded = addMenuOpen, onDismissRequest = { addMenuOpen = false }) {
                for (type in SwingActionType.entries) {
                    PocketMenuItem(type.label, onClick = {
                        addMenuOpen = false
                        val a = SwingFormModel.defaultAction(type, form)
                        onUpdateComponent(selected.copy(actions = selected.actions + a))
                    })
                }
            }
        }
    }

    if (selected.actions.isEmpty()) {
        Text("No actions yet. Tap + Action to run behavior when triggered.", color = colors.dm, style = MaterialTheme.typography.bodySmall)
    }

    selected.actions.forEachIndexed { idx, action ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(colors.bg)
                .border(1.dp, colors.ln, RoundedCornerShape(8.dp))
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(action.type.label, color = colors.ac, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                PocketIconButton(
                    icon = PocketIcons.Trash,
                    contentDescription = "Remove action",
                    onClick = {
                        val next = selected.actions.toMutableList().apply { removeAt(idx) }
                        onUpdateComponent(selected.copy(actions = next))
                    },
                    size = 30.dp,
                    iconSize = 13.dp,
                )
            }
            val targets = SwingFormModel.actionTargets(form, action.type)
            if (targets.isNotEmpty()) {
                var targetMenu by remember { mutableStateOf(false) }
                val curTarget = targets.firstOrNull { it.id == action.target }
                Box {
                    PocketButton(
                        text = "Target: ${curTarget?.name ?: "Choose…"}",
                        onClick = { targetMenu = true },
                        height = 34.dp,
                    )
                    PocketDropdownMenu(expanded = targetMenu, onDismissRequest = { targetMenu = false }) {
                        for (t in targets) {
                            PocketMenuItem("${t.name} (${t.type.shortLabel})", onClick = {
                                targetMenu = false
                                val next = selected.actions.toMutableList().apply { set(idx, action.copy(target = t.id)) }
                                onUpdateComponent(selected.copy(actions = next))
                            })
                        }
                    }
                }
            }
            when (action.type) {
                SwingActionType.MESSAGE -> LabeledField("Message", action.message) { msg ->
                    val next = selected.actions.toMutableList().apply { set(idx, action.copy(message = msg)) }
                    onUpdateComponent(selected.copy(actions = next))
                }
                SwingActionType.SET_TEXT, SwingActionType.APPEND -> LabeledField("Text", action.text) { txt ->
                    val next = selected.actions.toMutableList().apply { set(idx, action.copy(text = txt)) }
                    onUpdateComponent(selected.copy(actions = next))
                }
                SwingActionType.VISIBLE, SwingActionType.ENABLED, SwingActionType.SELECTED -> PocketSwitchRow(
                    title = "Value (${if (action.boolValue) "true" else "false"})",
                    checked = action.boolValue,
                    onCheckedChange = { b ->
                        val next = selected.actions.toMutableList().apply { set(idx, action.copy(boolValue = b)) }
                        onUpdateComponent(selected.copy(actions = next))
                    },
                )
                SwingActionType.SELECTED_INDEX -> LabeledIntField("Index", action.intValue) { v ->
                    val next = selected.actions.toMutableList().apply { set(idx, action.copy(intValue = v.coerceAtLeast(0))) }
                    onUpdateComponent(selected.copy(actions = next))
                }
                SwingActionType.EXIT -> Unit
            }
        }
    }
}

@Composable
private fun LabeledField(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    onValueChange: (String) -> Unit,
) {
    val colors = LocalPocketColors.current
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, color = colors.dm, fontSize = 11.sp)
        PocketTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = placeholder,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun LabeledIntField(
    label: String,
    value: Int,
    modifier: Modifier = Modifier,
    fieldKey: Any = label,
    onValueChange: (Int) -> Unit,
) {
    val colors = LocalPocketColors.current
    var text by remember(fieldKey, value) { mutableStateOf(value.toString()) }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, color = colors.dm, fontSize = 11.sp)
        PocketTextField(
            value = text,
            onValueChange = { raw ->
                text = raw
                raw.toIntOrNull()?.let(onValueChange)
            },
            keyboardType = KeyboardType.Number,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private fun snapGrid(v: Int, grid: Int = 4): Int = ((v + grid / 2) / grid) * grid

private fun snapPosition(
    rawX: Int,
    rawY: Int,
    w: Int,
    h: Int,
    formW: Int,
    formH: Int,
    siblings: List<SwingComponent>,
): Pair<Pair<Int, Int>, SnapGuides> {
    var x = snapGrid(rawX).coerceIn(0, (formW - w).coerceAtLeast(0))
    var y = snapGrid(rawY).coerceIn(0, (formH - h).coerceAtLeast(0))
    var xGuide: Int? = null
    var yGuide: Int? = null
    val tol = 6
    for (s in siblings) {
        if (abs(x - s.x) <= tol) { x = s.x; xGuide = s.x }
        else if (abs((x + w) - (s.x + s.w)) <= tol) { x = (s.x + s.w - w).coerceAtLeast(0); xGuide = s.x + s.w }
        if (abs(y - s.y) <= tol) { y = s.y; yGuide = s.y }
        else if (abs((y + h) - (s.y + s.h)) <= tol) { y = (s.y + s.h - h).coerceAtLeast(0); yGuide = s.y + s.h }
    }
    return (x to y) to SnapGuides(xGuide, yGuide)
}

private fun parseHexColor(hex: String, fallback: Color): Color =
    parseHexColorOrNull(hex) ?: fallback

private fun parseHexColorOrNull(hex: String): Color? {
    val clean = hex.trim()
    if (!clean.startsWith("#") || clean.length != 7) return null
    val rgb = clean.substring(1).toLongOrNull(16) ?: return null
    return Color(0xFF000000L or rgb)
}
