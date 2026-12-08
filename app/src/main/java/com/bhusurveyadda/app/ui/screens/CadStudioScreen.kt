package com.bhusurveyadda.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import com.bhusurveyadda.app.R
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ClearAll
import androidx.compose.material.icons.filled.CloseFullscreen
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.Gesture
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material.icons.filled.PanTool
import androidx.compose.material.icons.filled.Polyline
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.bhusurveyadda.app.domain.CadEngine
import com.bhusurveyadda.app.domain.CadFmbOffset
import com.bhusurveyadda.app.domain.CadPoint
import com.bhusurveyadda.app.domain.PlotPoint
import com.bhusurveyadda.app.domain.PlotSummaryCodec
import com.bhusurveyadda.app.domain.convertAreaFromSqm
import com.bhusurveyadda.app.domain.parseSurveyDouble
import com.bhusurveyadda.app.ui.components.AutoCadSurveyViewport
import com.bhusurveyadda.app.ui.components.SurveyCadTool
import java.util.Locale

private enum class CadDeck(val label: String) {
    COGO("COGO Forward"),
    POINTS("Points (E, N)"),
    SETBACK("Setback & Split"),
    FMB("FMB G-Line Ladder")
}

private data class FmbOffsetInput(
    val id: String,
    val chainText: String,
    val offsetText: String,
    val side: Char,
    val label: String
)

@Composable
fun CadStudioScreen(
    points: List<CadPoint>,
    onUpdatePoints: (List<CadPoint>) -> Unit,
    onSaveProject: (name: String, parcelType: String, areaSqm: Double, perimeterMeters: Double, notes: String) -> Unit,
    onOpenGisExport: () -> Unit,
    onSaveProjectWithSummary: ((name: String, parcelType: String, areaSqm: Double, perimeterMeters: Double, notes: String, summaryJson: String) -> Unit)? = null
) {
    var activeTool by remember { mutableStateOf(SurveyCadTool.POLYLINE) }
    var activeDeck by remember { mutableStateOf(CadDeck.COGO) }
    var isViewportExpanded by remember { mutableStateOf(false) }
    var isPolygonClosed by remember { mutableStateOf(true) }
    var gridSnapEnabled by remember { mutableStateOf(true) }
    var orthoEnabled by remember { mutableStateOf(false) }
    var osnapEnabled by remember { mutableStateOf(true) }
    var showBearingsAndLengths by remember { mutableStateOf(true) }
    var showInteriorAngles by remember { mutableStateOf(true) }
    var showFmbBaseline by remember { mutableStateOf(false) }
    var selectedVertexIndex by remember { mutableStateOf<Int?>(null) }
    var fitTrigger by remember { mutableIntStateOf(0) }

    val latestPoints by rememberUpdatedState(points)
    val undoStack = remember { mutableStateListOf<List<CadPoint>>() }
    val redoStack = remember { mutableStateListOf<List<CadPoint>>() }

    fun commitPoints(nextPoints: List<CadPoint>, autoFit: Boolean = false) {
        undoStack.add(latestPoints)
        if (undoStack.size > 40) undoStack.removeAt(0)
        redoStack.clear()
        onUpdatePoints(nextPoints)
        if (selectedVertexIndex != null && selectedVertexIndex !in nextPoints.indices) {
            selectedVertexIndex = null
        }
        if (autoFit) {
            fitTrigger++
        }
    }

    var commandLineInput by remember { mutableStateOf("") }
    var commandLineStatus by remember { mutableStateOf("Ready • Type @dist<bearing (e.g. @20<90) or E,N (e.g. 24,18)") }

    var bearingText by remember { mutableStateOf("90") }
    var distanceText by remember { mutableStateOf("15") }
    var eastingText by remember { mutableStateOf("0") }
    var northingText by remember { mutableStateOf("0") }

    var showSetback by remember { mutableStateOf(false) }
    var setbackMeters by remember { mutableFloatStateOf(2.0f) }

    var showSplit by remember { mutableStateOf(false) }
    var splitRatio by remember { mutableFloatStateOf(0.5f) }
    var splitVertical by remember { mutableStateOf(true) }

    var gLineLength by remember { mutableStateOf("40") }
    val fmbOffsetInputs = remember {
        mutableStateListOf(
            FmbOffsetInput("1", "0", "12", 'L', "F1"),
            FmbOffsetInput("2", "40", "15", 'L', "F2"),
            FmbOffsetInput("3", "40", "10", 'R', "F3"),
            FmbOffsetInput("4", "0", "10", 'R', "F4")
        )
    }

    var saveTitle by remember { mutableStateOf("CAD Boundary Sketch") }

    val areaSqm = if (isPolygonClosed && points.size >= 3) CadEngine.computePolygonArea(points) else 0.0
    val perimM = CadEngine.computePolygonPerimeter(points)
    val breakdown = convertAreaFromSqm(areaSqm)

    val setbackPts = if (showSetback && isPolygonClosed && points.size >= 3) {
        CadEngine.computeSetbackPolygon(points, setbackMeters.toDouble()).map { PlotPoint(it.x, it.y, it.label) }
    } else emptyList()

    val splitResult = if (showSplit && isPolygonClosed && points.size >= 3) {
        CadEngine.splitPolygonByRatio(points, splitRatio.toDouble(), splitVertical)
    } else null

    fun executeCadCommand(rawCmd: String) {
        val cmd = rawCmd.trim()
        if (cmd.isEmpty()) return
        val upper = cmd.uppercase(Locale.US)
        when {
            upper == "C" || upper == "CLOSE" -> {
                isPolygonClosed = true
                commandLineStatus = "CLOSED polygon boundary (${points.size} vertices)"
                commandLineInput = ""
            }
            upper == "O" || upper == "OPEN" -> {
                isPolygonClosed = false
                commandLineStatus = "OPEN polyline mode"
                commandLineInput = ""
            }
            upper == "U" || upper == "UNDO" -> {
                if (points.isNotEmpty()) {
                    val prev = if (undoStack.isNotEmpty()) undoStack.removeAt(undoStack.lastIndex) else points.dropLast(1)
                    redoStack.add(points)
                    onUpdatePoints(prev)
                    commandLineStatus = "UNDO (${prev.size} pts)"
                }
                commandLineInput = ""
            }
            cmd.startsWith("@") && cmd.contains("<") -> {
                // AutoCAD relative polar syntax: @distance<bearing
                val body = cmd.removePrefix("@")
                val parts = body.split("<")
                val dist = parseSurveyDouble(parts.getOrNull(0).orEmpty())
                val brg = parseSurveyDouble(parts.getOrNull(1).orEmpty())
                if (dist != null && dist > 0.0 && brg != null) {
                    val start = points.lastOrNull() ?: CadPoint(0.0, 0.0, "P1")
                    val base = if (points.isEmpty()) listOf(start) else points
                    val next = CadEngine.computeCogoForward(start, brg, dist, "P${base.size + 1}")
                    commitPoints(base + next)
                    commandLineStatus = String.format(Locale.US, "Plotted %s @ %.2fm ∠ %.1f° -> (%.2f, %.2f)", next.label, dist, brg, next.x, next.y)
                    commandLineInput = ""
                } else {
                    commandLineStatus = "Invalid polar format. Use @distance<bearing (e.g. @25<90)"
                }
            }
            cmd.contains(",") -> {
                // Absolute or relative (@dE,dN) Cartesian syntax
                val isRel = cmd.startsWith("@")
                val clean = cmd.removePrefix("@")
                val parts = clean.split(",")
                val xVal = parseSurveyDouble(parts.getOrNull(0).orEmpty())
                val yVal = parseSurveyDouble(parts.getOrNull(1).orEmpty())
                if (xVal != null && yVal != null) {
                    val ref = if (isRel) (points.lastOrNull() ?: CadPoint(0.0, 0.0, "P1")) else CadPoint(0.0, 0.0)
                    val next = CadPoint(ref.x + xVal, ref.y + yVal, "P${points.size + 1}")
                    commitPoints(points + next)
                    commandLineStatus = String.format(Locale.US, "Plotted %s at E=%.2fm, N=%.2fm", next.label, next.x, next.y)
                    commandLineInput = ""
                } else {
                    commandLineStatus = "Invalid coordinate format. Use Easting,Northing (e.g. 24,18)"
                }
            }
            else -> {
                commandLineStatus = "Unrecognized command. Use @dist<brg, E,N, CLOSE, or UNDO"
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 1. AutoCAD Land Survey Studio Header + Real-Time Telemetry Bar
        Surface(
            shape = MaterialTheme.shapes.medium,
            color = Color(0xFF0F172A),
            border = BorderStroke(1.dp, Color(0xFF334155)),
            modifier = Modifier.fillMaxWidth().testTag("cad_studio_header")
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_launcher_foreground_img),
                        contentDescription = "Bhu Survey Adda Logo",
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            "AutoCAD Land Survey Studio",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF38BDF8)
                        )
                        Text(
                            "Real-time Free Draw, COGO Polar, Ortho/OSNAP, Grip Edit & FMB G-Line",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF94A3B8)
                        )
                    }
                    FilledTonalIconButton(
                        onClick = { isViewportExpanded = !isViewportExpanded },
                        modifier = Modifier.size(48.dp).testTag("cad_expand_viewport_button")
                    ) {
                        Icon(
                            imageVector = if (isViewportExpanded) Icons.Default.CloseFullscreen else Icons.Default.OpenInFull,
                            contentDescription = if (isViewportExpanded) "Compact Viewport" else "Expand Viewport"
                        )
                    }
                }

                // Live Survey Telemetry Ribbon
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text("PARCEL AREA", style = MaterialTheme.typography.labelSmall, color = Color(0xFF64748B), fontFamily = FontFamily.Monospace)
                        Text(
                            String.format(Locale.US, "%.2f m² (%.2f Cts)", areaSqm, breakdown.cents),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF22D3EE),
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    Column {
                        Text("GUNTA / ACRE", style = MaterialTheme.typography.labelSmall, color = Color(0xFF64748B), fontFamily = FontFamily.Monospace)
                        Text(
                            String.format(Locale.US, "%.2f Gt | %.4f Ac", breakdown.guntas, breakdown.acres),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF34D399),
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("PERIMETER", style = MaterialTheme.typography.labelSmall, color = Color(0xFF64748B), fontFamily = FontFamily.Monospace)
                        Text(
                            String.format(Locale.US, "%.2f m (%d pts)", perimM, points.size),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFFBBF24),
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }
        }

        // 2. Interactive Land Survey Drawing Tool Ribbon (Boundary, Free Draw, Edit Grip, Tape/Tie, Pan/View)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SurveyCadTool.entries.forEach { tool ->
                val icon: ImageVector = when (tool) {
                    SurveyCadTool.POLYLINE -> Icons.Default.Polyline
                    SurveyCadTool.FREEHAND -> Icons.Default.Gesture
                    SurveyCadTool.EDIT_VERTEX -> Icons.Default.OpenWith
                    SurveyCadTool.MEASURE -> Icons.Default.Straighten
                    SurveyCadTool.PAN_ZOOM -> Icons.Default.PanTool
                }
                FilterChip(
                    selected = activeTool == tool,
                    onClick = { activeTool = tool },
                    leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    label = { Text(tool.label, fontWeight = if (activeTool == tool) FontWeight.Bold else FontWeight.Medium) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                    ),
                    modifier = Modifier.testTag("cad_tool_${tool.name.lowercase()}")
                )
            }
        }

        // 3. AutoCAD Drafting Aids & Snap Toggle Bar (SNAP 1m, ORTHO 90°, OSNAP, DIMS, ANGLES, G-LINE, CLOSED)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilterChip(
                selected = gridSnapEnabled,
                onClick = { gridSnapEnabled = !gridSnapEnabled },
                label = { Text("SNAP 1m") },
                modifier = Modifier.testTag("cad_toggle_snap")
            )
            FilterChip(
                selected = orthoEnabled,
                onClick = { orthoEnabled = !orthoEnabled },
                label = { Text("ORTHO 90°") },
                modifier = Modifier.testTag("cad_toggle_ortho")
            )
            FilterChip(
                selected = osnapEnabled,
                onClick = { osnapEnabled = !osnapEnabled },
                label = { Text("OSNAP") },
                modifier = Modifier.testTag("cad_toggle_osnap")
            )
            FilterChip(
                selected = isPolygonClosed,
                onClick = { isPolygonClosed = !isPolygonClosed },
                label = { Text(if (isPolygonClosed) "CLOSED PLOT" else "OPEN LINE") },
                modifier = Modifier.testTag("cad_toggle_closed")
            )
            FilterChip(
                selected = showBearingsAndLengths,
                onClick = { showBearingsAndLengths = !showBearingsAndLengths },
                label = { Text("DIMS & BRG") },
                modifier = Modifier.testTag("cad_toggle_dims")
            )
            FilterChip(
                selected = showInteriorAngles,
                onClick = { showInteriorAngles = !showInteriorAngles },
                label = { Text("ANGLES ∠") },
                modifier = Modifier.testTag("cad_toggle_angles")
            )
            FilterChip(
                selected = showFmbBaseline,
                onClick = { showFmbBaseline = !showFmbBaseline },
                label = { Text("G-LINE DIAG") },
                modifier = Modifier.testTag("cad_toggle_gline")
            )
        }

        // 4. Real-Time Interactive AutoCAD Survey Viewport
        AutoCadSurveyViewport(
            points = points,
            activeTool = activeTool,
            isPolygonClosed = isPolygonClosed,
            gridSnapEnabled = gridSnapEnabled,
            gridSnapStepMeters = 1.0,
            orthoEnabled = orthoEnabled,
            osnapEnabled = osnapEnabled,
            showBearingsAndLengths = showBearingsAndLengths,
            showInteriorAngles = showInteriorAngles,
            showFmbBaseline = showFmbBaseline,
            selectedVertexIndex = selectedVertexIndex,
            onSelectVertex = { selectedVertexIndex = it },
            onAddPoint = { newPt ->
                commitPoints(points + newPt)
                commandLineStatus = String.format(Locale.US, "Plotted %s at (%.2fm, %.2fm)", newPt.label, newPt.x, newPt.y)
            },
            onMovePoint = { idx, updated ->
                if (idx in points.indices) {
                    val copy = points.toMutableList()
                    copy[idx] = updated
                    onUpdatePoints(copy)
                }
            },
            onDeleteSelectedPoint = {
                val idx = selectedVertexIndex
                if (idx != null && idx in points.indices) {
                    val filtered = points.filterIndexed { i, _ -> i != idx }
                        .mapIndexed { i, pt -> pt.copy(label = "P${i + 1}") }
                    selectedVertexIndex = null
                    commitPoints(filtered)
                    commandLineStatus = "Deleted vertex P${idx + 1}"
                }
            },
            onReplacePoints = { sketchedPts ->
                commitPoints(sketchedPts, autoFit = true)
                commandLineStatus = "Free-drawn survey boundary captured (${sketchedPts.size} vertices)"
            },
            secondaryOverlay = setbackPts,
            splitSegment = splitResult?.let {
                Pair(PlotPoint(it.splitLine.first.x, it.splitLine.first.y), PlotPoint(it.splitLine.second.x, it.splitLine.second.y))
            },
            viewportHeight = if (isViewportExpanded) 500.dp else 340.dp,
            fitTrigger = fitTrigger
        )

        // 5. AutoCAD Command Line Input (@dist<bearing or Easting,Northing or CLOSE)
        Surface(
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "CMD > $commandLineStatus",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.primary
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = commandLineInput,
                        onValueChange = { commandLineInput = it },
                        label = { Text("AutoCAD Command (@dist<brg or E,N)") },
                        placeholder = { Text("@20<90 or 25,18 or CLOSE") },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("cad_command_input")
                    )
                    Button(
                        onClick = { executeCadCommand(commandLineInput) },
                        modifier = Modifier.height(52.dp).testTag("cad_command_run_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Execute CAD Command")
                    }
                }
            }
        }

        // 6. Action Toolbar: Undo, Redo, Clear, DXF/GIS Export + Quick Survey Templates
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedButton(
                onClick = {
                    if (points.isNotEmpty()) {
                        val prev = if (undoStack.isNotEmpty()) {
                            undoStack.removeAt(undoStack.lastIndex)
                        } else {
                            points.dropLast(1)
                        }
                        redoStack.add(points)
                        onUpdatePoints(prev)
                    }
                },
                modifier = Modifier.weight(1f).testTag("cad_undo_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Undo")
            }
            OutlinedButton(
                onClick = {
                    if (redoStack.isNotEmpty()) {
                        val next = redoStack.removeAt(redoStack.lastIndex)
                        undoStack.add(points)
                        onUpdatePoints(next)
                    }
                },
                enabled = redoStack.isNotEmpty(),
                modifier = Modifier.weight(1f).testTag("cad_redo_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Redo")
            }
            OutlinedButton(
                onClick = {
                    commitPoints(emptyList())
                    commandLineStatus = "Canvas cleared • Tap on viewport or enter coordinates to plot"
                },
                modifier = Modifier.weight(1f).testTag("cad_clear_button")
            ) {
                Icon(Icons.Default.ClearAll, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Clear")
            }
            OutlinedButton(
                onClick = onOpenGisExport,
                modifier = Modifier.weight(1f).testTag("cad_export_button")
            ) {
                Text("DXF / GIS")
            }
        }

        // Quick Land Survey Templates for 1-Tap Field Starting Plots
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AssistChip(
                onClick = {
                    commitPoints(
                        listOf(
                            CadPoint(0.0, 0.0, "P1"),
                            CadPoint(24.0, 0.0, "P2"),
                            CadPoint(24.0, 18.0, "P3"),
                            CadPoint(0.0, 18.0, "P4")
                        ),
                        autoFit = true
                    )
                },
                label = { Text("Rect 24×18", style = MaterialTheme.typography.labelSmall) },
                modifier = Modifier.weight(1f).testTag("cad_preset_rect")
            )
            AssistChip(
                onClick = {
                    // 1 Acre square (~63.615m side = 4046.86 m²)
                    val s = 63.6149
                    commitPoints(
                        listOf(
                            CadPoint(0.0, 0.0, "P1"),
                            CadPoint(s, 0.0, "P2"),
                            CadPoint(s, s, "P3"),
                            CadPoint(0.0, s, "P4")
                        ),
                        autoFit = true
                    )
                },
                label = { Text("1 Acre Plot", style = MaterialTheme.typography.labelSmall) },
                modifier = Modifier.weight(1f).testTag("cad_preset_acre")
            )
            AssistChip(
                onClick = {
                    commitPoints(
                        listOf(
                            CadPoint(0.0, 0.0, "P1"),
                            CadPoint(32.0, 2.0, "P2"),
                            CadPoint(38.0, 22.0, "P3"),
                            CadPoint(16.0, 31.0, "P4"),
                            CadPoint(-4.0, 18.0, "P5")
                        ),
                        autoFit = true
                    )
                },
                label = { Text("5-Pt Khasra", style = MaterialTheme.typography.labelSmall) },
                modifier = Modifier.weight(1f).testTag("cad_preset_pentagon")
            )
        }

        // 7. Precision Land Survey Engineering Decks
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CadDeck.entries.forEach { deck ->
                FilterChip(
                    selected = activeDeck == deck,
                    onClick = { activeDeck = deck },
                    label = { Text(deck.label) },
                    modifier = Modifier.testTag("cad_deck_${deck.name.lowercase()}")
                )
            }
        }

        when (activeDeck) {
            CadDeck.COGO -> {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("COGO Forward Plotter (Bearing & Distance)", style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = bearingText,
                                onValueChange = { bearingText = it },
                                label = { Text("WCB Bearing (°)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f).testTag("cogo_bearing_input")
                            )
                            OutlinedTextField(
                                value = distanceText,
                                onValueChange = { distanceText = it },
                                label = { Text("Distance (m)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f).testTag("cogo_distance_input")
                            )
                        }
                        // Quick cardinal bearing chips (N 0°, E 90°, S 180°, W 270°)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("0" to "N 0°", "90" to "E 90°", "180" to "S 180°", "270" to "W 270°").forEach { (deg, lbl) ->
                                AssistChip(
                                    onClick = { bearingText = deg },
                                    label = { Text(lbl) }
                                )
                            }
                        }
                        Button(
                            onClick = {
                                val brg = parseSurveyDouble(bearingText) ?: return@Button
                                val dist = parseSurveyDouble(distanceText)?.takeIf { it > 0 } ?: return@Button
                                val start = points.lastOrNull() ?: CadPoint(0.0, 0.0, "P1")
                                val baseList = if (points.isEmpty()) listOf(start) else points
                                val next = CadEngine.computeCogoForward(start, brg, dist, "P${baseList.size + 1}")
                                commitPoints(baseList + next, autoFit = true)
                                commandLineStatus = String.format(Locale.US, "COGO plotted %s: %.2fm @ %.1f°", next.label, dist, brg)
                            },
                            modifier = Modifier.fillMaxWidth().testTag("cogo_add_vertex_button")
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Plot Vertex by Bearing & Distance")
                        }
                        if (points.size >= 2) {
                            val inv = CadEngine.computeCogoInverse(points[points.size - 2], points.last())
                            val closeInv = CadEngine.computeCogoInverse(points.last(), points.first())
                            Text(
                                String.format(
                                    Locale.US,
                                    "Last Leg: %.2f m @ %s  •  Closing Leg to P1: %.2f m @ %.1f°",
                                    inv.distanceMeters,
                                    inv.quadrantalBearing,
                                    closeInv.distanceMeters,
                                    closeInv.bearingDeg
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            CadDeck.POINTS -> {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("CAD Drafting Studio • Coordinate & Station Table", style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = eastingText,
                                onValueChange = { eastingText = it },
                                label = { Text("Easting X (m)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f).testTag("cad_easting_input")
                            )
                            OutlinedTextField(
                                value = northingText,
                                onValueChange = { northingText = it },
                                label = { Text("Northing Y (m)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f).testTag("cad_northing_input")
                            )
                        }
                        Button(
                            onClick = {
                                val x = parseSurveyDouble(eastingText) ?: return@Button
                                val y = parseSurveyDouble(northingText) ?: return@Button
                                val next = CadPoint(x, y, "P${points.size + 1}")
                                commitPoints(points + next, autoFit = true)
                            },
                            modifier = Modifier.fillMaxWidth().testTag("cad_add_point_button")
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Add Vertex Coordinate")
                        }
                        if (points.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                points.take(12).forEachIndexed { idx, pt ->
                                    val nextPt = points[(idx + 1) % points.size]
                                    val leg = CadEngine.computeCogoInverse(pt, nextPt)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            String.format(Locale.US, "%s: E=%.2fm, N=%.2fm", pt.label.ifBlank { "P${idx + 1}" }, pt.x, pt.y),
                                            style = MaterialTheme.typography.bodySmall,
                                            fontFamily = FontFamily.Monospace
                                        )
                                        Text(
                                            String.format(Locale.US, "→ %.2fm @ %.0f°", leg.distanceMeters, leg.bearingDeg),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            fontFamily = FontFamily.Monospace
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            CadDeck.SETBACK -> {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(String.format(Locale.US, "Building Setback Inset (%.1f m)", setbackMeters), style = MaterialTheme.typography.titleMedium)
                            Switch(checked = showSetback, onCheckedChange = { showSetback = it })
                        }
                        Slider(value = setbackMeters, onValueChange = { setbackMeters = it }, valueRange = 0.5f..8.0f)
                        if (showSetback && setbackPts.size >= 3) {
                            val netArea = CadEngine.computePolygonArea(setbackPts.map { CadPoint(it.x, it.y) })
                            Text(
                                String.format(Locale.US, "Net Buildable Footprint: %.2f m²", netArea),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Subdivide Split (${(splitRatio * 100).toInt()}% / ${100 - (splitRatio * 100).toInt()}%)", style = MaterialTheme.typography.titleMedium)
                            Switch(checked = showSplit, onCheckedChange = { showSplit = it })
                        }
                        Slider(value = splitRatio, onValueChange = { splitRatio = it }, valueRange = 0.15f..0.85f)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = splitVertical, onClick = { splitVertical = true }, label = { Text("Vertical Split") })
                            FilterChip(selected = !splitVertical, onClick = { splitVertical = false }, label = { Text("Horizontal Split") })
                        }
                        if (splitResult != null) {
                            Text(
                                String.format(Locale.US, "Part 1: %.2f m² | Part 2: %.2f m²", splitResult.part1Area, splitResult.part2Area),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            CadDeck.FMB -> {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("FMB G-Line Offset Ladder", style = MaterialTheme.typography.titleMedium)
                        OutlinedTextField(
                            value = gLineLength,
                            onValueChange = { gLineLength = it },
                            label = { Text("G-Line Baseline Length (m)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        fmbOffsetInputs.forEachIndexed { idx, off ->
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(off.label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(26.dp))
                                OutlinedTextField(
                                    value = off.chainText,
                                    onValueChange = { v ->
                                        fmbOffsetInputs[idx] = off.copy(chainText = v)
                                    },
                                    label = { Text("Chain (m)") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = off.offsetText,
                                    onValueChange = { v ->
                                        fmbOffsetInputs[idx] = off.copy(offsetText = v)
                                    },
                                    label = { Text("Offset") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier.weight(1f)
                                )
                                FilterChip(
                                    selected = off.side == 'L',
                                    onClick = { fmbOffsetInputs[idx] = off.copy(side = if (off.side == 'L') 'R' else 'L') },
                                    label = { Text(off.side.toString()) }
                                )
                            }
                        }
                        Button(
                            onClick = {
                                val gLen = (parseSurveyDouble(gLineLength) ?: 40.0).coerceAtLeast(1.0)
                                val parsedOffsets = fmbOffsetInputs.map { item ->
                                    CadFmbOffset(
                                        id = item.id,
                                        distanceAlongGLine = parseSurveyDouble(item.chainText) ?: 0.0,
                                        offsetDistance = parseSurveyDouble(item.offsetText) ?: 0.0,
                                        side = item.side,
                                        label = item.label
                                    )
                                }
                                val pts = CadEngine.computeFmbLadderPoints(CadPoint(0.0, 0.0), CadPoint(0.0, gLen), parsedOffsets)
                                showFmbBaseline = true
                                commitPoints(pts, autoFit = true)
                            },
                            modifier = Modifier.fillMaxWidth().testTag("fmb_generate_button")
                        ) {
                            Icon(Icons.Default.Create, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Generate Boundary from FMB Ladder")
                        }
                    }
                }
            }
        }

        if (points.size >= 3) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = saveTitle,
                    onValueChange = { saveTitle = it },
                    label = { Text("CAD Project Title") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = {
                        val note = "${points.size} vertices drafted in Bhu Survey Adda CAD Drafting Studio"
                        val summary = PlotSummaryCodec.encode(
                            parcelType = "cad",
                            points = points.map { PlotPoint(it.x, it.y, it.label) },
                            noteHint = note
                        )
                        if (onSaveProjectWithSummary != null) {
                            onSaveProjectWithSummary(saveTitle, "cad", areaSqm, perimM, note, summary)
                        } else {
                            onSaveProject(saveTitle, "cad", areaSqm, perimM, note)
                        }
                    },
                    modifier = Modifier.height(52.dp).testTag("cad_save_project_button")
                ) {
                    Icon(Icons.Default.Save, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Save")
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}
