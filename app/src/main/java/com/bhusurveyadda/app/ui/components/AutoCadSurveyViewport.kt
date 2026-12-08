package com.bhusurveyadda.app.ui.components

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.bhusurveyadda.app.domain.CadEngine
import com.bhusurveyadda.app.domain.CadPoint
import com.bhusurveyadda.app.domain.PlotPoint
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

enum class SurveyCadTool(val label: String, val shortHint: String) {
    POLYLINE("Boundary", "Tap or drag on canvas to plot survey corners"),
    FREEHAND("Free Draw", "Drag continuously to sketch irregular bunds/streams"),
    EDIT_VERTEX("Edit Grip", "Tap or drag any vertex grip to relocate or delete"),
    MEASURE("Tape / Tie", "Drag between any two points to check diagonal & bearing"),
    PAN_ZOOM("Pan / View", "Drag to pan model space or use Fit / +/- zoom")
}

@Composable
fun AutoCadSurveyViewport(
    points: List<CadPoint>,
    activeTool: SurveyCadTool,
    isPolygonClosed: Boolean,
    gridSnapEnabled: Boolean,
    gridSnapStepMeters: Double,
    orthoEnabled: Boolean,
    osnapEnabled: Boolean,
    showBearingsAndLengths: Boolean,
    showInteriorAngles: Boolean,
    showFmbBaseline: Boolean,
    selectedVertexIndex: Int?,
    onSelectVertex: (Int?) -> Unit,
    onAddPoint: (CadPoint) -> Unit,
    onMovePoint: (index: Int, updated: CadPoint) -> Unit,
    onDeleteSelectedPoint: () -> Unit,
    onReplacePoints: (List<CadPoint>) -> Unit,
    secondaryOverlay: List<PlotPoint> = emptyList(),
    splitSegment: Pair<PlotPoint, PlotPoint>? = null,
    viewportHeight: Dp = 360.dp,
    fitTrigger: Int = 0
) {
    // Viewport camera in meters: world center (worldCenterX, worldCenterY) and scale (pixels per meter)
    var worldCenterX by remember { mutableFloatStateOf(12f) }
    var worldCenterY by remember { mutableFloatStateOf(9f) }
    var pixelsPerMeter by remember { mutableFloatStateOf(11f) }
    var canvasWidthPx by remember { mutableFloatStateOf(800f) }
    var canvasHeightPx by remember { mutableFloatStateOf(600f) }

    // Live cursor & interactive tool states
    var cursorWorld by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var measureStartWorld by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var measureEndWorld by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    val freehandPreview = remember { mutableStateListOf<Pair<Double, Double>>() }
    var draggingVertexIndex by remember { mutableStateOf<Int?>(null) }

    fun fitToExtents() {
        if (points.isEmpty()) {
            worldCenterX = 15f
            worldCenterY = 10f
            pixelsPerMeter = 10f
            return
        }
        val minX = points.minOf { it.x }
        val maxX = points.maxOf { it.x }
        val minY = points.minOf { it.y }
        val maxY = points.maxOf { it.y }
        worldCenterX = ((minX + maxX) / 2.0).toFloat()
        worldCenterY = ((minY + maxY) / 2.0).toFloat()
        val spanX = max(8.0, (maxX - minX) * 1.45)
        val spanY = max(8.0, (maxY - minY) * 1.45)
        val w = max(240f, canvasWidthPx)
        val h = max(200f, canvasHeightPx)
        pixelsPerMeter = min(w / spanX.toFloat(), h / spanY.toFloat()).coerceIn(0.25f, 120f)
    }

    LaunchedEffect(fitTrigger) {
        fitToExtents()
    }

    fun screenToWorldRaw(offset: Offset): Pair<Double, Double> {
        val wx = worldCenterX + (offset.x - canvasWidthPx / 2f) / pixelsPerMeter
        val wy = worldCenterY - (offset.y - canvasHeightPx / 2f) / pixelsPerMeter
        return wx.toDouble() to wy.toDouble()
    }

    fun worldToScreen(wx: Double, wy: Double): Offset {
        val sx = (canvasWidthPx / 2f) + ((wx - worldCenterX) * pixelsPerMeter).toFloat()
        val sy = (canvasHeightPx / 2f) - ((wy - worldCenterY) * pixelsPerMeter).toFloat()
        return Offset(sx, sy)
    }

    fun applySnaps(raw: Pair<Double, Double>, anchor: CadPoint?): Pair<Double, Double> {
        var x = raw.first
        var y = raw.second
        // 1. OSNAP to existing vertices within 18px
        if (osnapEnabled && points.isNotEmpty()) {
            val snapRadiusMeters = 18.0 / pixelsPerMeter.coerceAtLeast(1f)
            val nearest = points.minByOrNull { hypot(it.x - x, it.y - y) }
            if (nearest != null && hypot(nearest.x - x, nearest.y - y) <= snapRadiusMeters) {
                return nearest.x to nearest.y
            }
        }
        // 2. ORTHO lock (0/90/180/270 deg relative to anchor vertex)
        if (orthoEnabled && anchor != null) {
            val dx = x - anchor.x
            val dy = y - anchor.y
            if (abs(dx) >= abs(dy)) {
                y = anchor.y
            } else {
                x = anchor.x
            }
        }
        // 3. Metric Grid Snap
        if (gridSnapEnabled && gridSnapStepMeters > 0.0) {
            x = (x / gridSnapStepMeters).roundToInt() * gridSnapStepMeters
            y = (y / gridSnapStepMeters).roundToInt() * gridSnapStepMeters
        }
        return x to y
    }

    fun findNearestVertexIndex(screenPos: Offset, maxPixelRadius: Float = 32f): Int? {
        if (points.isEmpty()) return null
        var bestIdx: Int? = null
        var bestDist = maxPixelRadius
        points.forEachIndexed { idx, pt ->
            val sp = worldToScreen(pt.x, pt.y)
            val d = hypot(sp.x - screenPos.x, sp.y - screenPos.y)
            if (d <= bestDist) {
                bestDist = d
                bestIdx = idx
            }
        }
        return bestIdx
    }

    val cadBg = Color(0xFF0A111E)
    val majorGridColor = Color(0xFF1E2D4A)
    val minorGridColor = Color(0xFF131E33)
    val axisColor = Color(0xFF334E7B)
    val parcelStrokeColor = Color(0xFF22D3EE)
    val parcelFillColor = Color(0xFF06B6D4).copy(alpha = 0.16f)
    val gripColor = Color(0xFF10B981)
    val selectedGripColor = Color(0xFFF59E0B)
    val rubberBandColor = Color(0xFFFBBF24)
    val fmbBaselineColor = Color(0xFFA855F7)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(viewportHeight)
            .clip(RoundedCornerShape(14.dp))
            .background(cadBg)
            .border(1.5.dp, Color(0xFF253858), RoundedCornerShape(14.dp))
            .testTag("autocad_survey_viewport")
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .testTag("autocad_Interactive_canvas")
                .pointerInput(
                    activeTool,
                    points,
                    gridSnapEnabled,
                    gridSnapStepMeters,
                    orthoEnabled,
                    osnapEnabled,
                    pixelsPerMeter,
                    worldCenterX,
                    worldCenterY
                ) {
                    detectTapGestures(
                        onTap = { tapOffset ->
                            val raw = screenToWorldRaw(tapOffset)
                            when (activeTool) {
                                SurveyCadTool.POLYLINE -> {
                                    val snapped = applySnaps(raw, points.lastOrNull())
                                    cursorWorld = snapped
                                    val nextLabel = "P${points.size + 1}"
                                    onAddPoint(CadPoint(snapped.first, snapped.second, nextLabel))
                                }
                                SurveyCadTool.EDIT_VERTEX -> {
                                    val hitIdx = findNearestVertexIndex(tapOffset, 38f)
                                    onSelectVertex(hitIdx)
                                    if (hitIdx != null) {
                                        val pt = points[hitIdx]
                                        cursorWorld = pt.x to pt.y
                                    }
                                }
                                SurveyCadTool.MEASURE -> {
                                    val snapped = applySnaps(raw, null)
                                    cursorWorld = snapped
                                    if (measureStartWorld == null || (measureStartWorld != null && measureEndWorld != null)) {
                                        measureStartWorld = snapped
                                        measureEndWorld = null
                                    } else {
                                        measureEndWorld = snapped
                                    }
                                }
                                SurveyCadTool.FREEHAND, SurveyCadTool.PAN_ZOOM -> {
                                    cursorWorld = raw
                                }
                            }
                        }
                    )
                }
                .pointerInput(
                    activeTool,
                    points,
                    gridSnapEnabled,
                    gridSnapStepMeters,
                    orthoEnabled,
                    osnapEnabled,
                    pixelsPerMeter,
                    worldCenterX,
                    worldCenterY
                ) {
                    detectDragGestures(
                        onDragStart = { startOffset ->
                            val raw = screenToWorldRaw(startOffset)
                            when (activeTool) {
                                SurveyCadTool.POLYLINE -> {
                                    cursorWorld = applySnaps(raw, points.lastOrNull())
                                }
                                SurveyCadTool.FREEHAND -> {
                                    freehandPreview.clear()
                                    val snapped = applySnaps(raw, null)
                                    freehandPreview.add(snapped)
                                    cursorWorld = snapped
                                }
                                SurveyCadTool.EDIT_VERTEX -> {
                                    val hitIdx = findNearestVertexIndex(startOffset, 42f) ?: selectedVertexIndex
                                    draggingVertexIndex = hitIdx
                                    onSelectVertex(hitIdx)
                                }
                                SurveyCadTool.MEASURE -> {
                                    val snapped = applySnaps(raw, null)
                                    measureStartWorld = snapped
                                    measureEndWorld = snapped
                                    cursorWorld = snapped
                                }
                                SurveyCadTool.PAN_ZOOM -> {
                                    cursorWorld = raw
                                }
                            }
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            val raw = screenToWorldRaw(change.position)
                            when (activeTool) {
                                SurveyCadTool.POLYLINE -> {
                                    cursorWorld = applySnaps(raw, points.lastOrNull())
                                }
                                SurveyCadTool.FREEHAND -> {
                                    val minStepMeters = (14.0 / pixelsPerMeter.coerceAtLeast(1f)).coerceAtLeast(0.5)
                                    val lastPt = freehandPreview.lastOrNull()
                                    if (lastPt == null || hypot(raw.first - lastPt.first, raw.second - lastPt.second) >= minStepMeters) {
                                        val pt = if (gridSnapEnabled) applySnaps(raw, null) else raw
                                        freehandPreview.add(pt)
                                        cursorWorld = pt
                                    }
                                }
                                SurveyCadTool.EDIT_VERTEX -> {
                                    val idx = draggingVertexIndex
                                    if (idx != null && idx in points.indices) {
                                        val anchor = if (idx > 0) points[idx - 1] else null
                                        val snapped = applySnaps(raw, anchor)
                                        cursorWorld = snapped
                                        onMovePoint(idx, points[idx].copy(x = snapped.first, y = snapped.second))
                                    }
                                }
                                SurveyCadTool.MEASURE -> {
                                    val snapped = applySnaps(raw, null)
                                    measureEndWorld = snapped
                                    cursorWorld = snapped
                                }
                                SurveyCadTool.PAN_ZOOM -> {
                                    worldCenterX -= dragAmount.x / pixelsPerMeter
                                    worldCenterY += dragAmount.y / pixelsPerMeter
                                    cursorWorld = screenToWorldRaw(change.position)
                                }
                            }
                        },
                        onDragEnd = {
                            when (activeTool) {
                                SurveyCadTool.FREEHAND -> {
                                    if (freehandPreview.size >= 2) {
                                        val simplified = simplifyFreehandPoints(
                                            freehandPreview.toList(),
                                            toleranceMeters = (10.0 / pixelsPerMeter.coerceAtLeast(1f)).coerceAtLeast(0.4)
                                        )
                                        val cadPts = simplified.mapIndexed { i, (x, y) ->
                                            CadPoint(x, y, "P${i + 1}")
                                        }
                                        onReplacePoints(cadPts)
                                    }
                                    freehandPreview.clear()
                                }
                                SurveyCadTool.EDIT_VERTEX -> {
                                    draggingVertexIndex = null
                                }
                                else -> Unit
                            }
                        },
                        onDragCancel = {
                            freehandPreview.clear()
                            draggingVertexIndex = null
                        }
                    )
                }
        ) {
            canvasWidthPx = size.width
            canvasHeightPx = size.height

            // 1. Dynamic AutoCAD metric grid
            val rawStepM = 65.0 / pixelsPerMeter.coerceAtLeast(0.1f)
            val niceMajorStepM = when {
                rawStepM <= 1.0 -> 1.0
                rawStepM <= 2.0 -> 2.0
                rawStepM <= 5.0 -> 5.0
                rawStepM <= 10.0 -> 10.0
                rawStepM <= 25.0 -> 25.0
                rawStepM <= 50.0 -> 50.0
                else -> 100.0
            }
            val minorStepM = niceMajorStepM / 5.0
            val halfSpanX = (size.width / 2f) / pixelsPerMeter
            val halfSpanY = (size.height / 2f) / pixelsPerMeter
            val minVisX = worldCenterX - halfSpanX
            val maxVisX = worldCenterX + halfSpanX
            val minVisY = worldCenterY - halfSpanY
            val maxVisY = worldCenterY + halfSpanY

            // Minor grid lines
            if (minorStepM * pixelsPerMeter >= 10.0) {
                var gx = floor(minVisX / minorStepM) * minorStepM
                while (gx <= maxVisX) {
                    val sx = worldToScreen(gx, 0.0).x
                    drawLine(minorGridColor, Offset(sx, 0f), Offset(sx, size.height), strokeWidth = 1f)
                    gx += minorStepM
                }
                var gy = floor(minVisY / minorStepM) * minorStepM
                while (gy <= maxVisY) {
                    val sy = worldToScreen(0.0, gy).y
                    drawLine(minorGridColor, Offset(0f, sy), Offset(size.width, sy), strokeWidth = 1f)
                    gy += minorStepM
                }
            }

            // Major grid lines
            var mgx = floor(minVisX / niceMajorStepM) * niceMajorStepM
            while (mgx <= maxVisX) {
                val sx = worldToScreen(mgx, 0.0).x
                drawLine(majorGridColor, Offset(sx, 0f), Offset(sx, size.height), strokeWidth = 1.4f)
                mgx += niceMajorStepM
            }
            var mgy = floor(minVisY / niceMajorStepM) * niceMajorStepM
            while (mgy <= maxVisY) {
                val sy = worldToScreen(0.0, mgy).y
                drawLine(majorGridColor, Offset(0f, sy), Offset(size.width, sy), strokeWidth = 1.4f)
                mgy += niceMajorStepM
            }

            // Origin (0,0) UCS Axes (AutoCAD Red X-East / Green Y-North)
            val originScreen = worldToScreen(0.0, 0.0)
            if (originScreen.y in 0f..size.height) {
                drawLine(Color(0xFFEF4444).copy(alpha = 0.55f), Offset(0f, originScreen.y), Offset(size.width, originScreen.y), strokeWidth = 1.8f)
            }
            if (originScreen.x in 0f..size.width) {
                drawLine(Color(0xFF22C55E).copy(alpha = 0.55f), Offset(originScreen.x, 0f), Offset(originScreen.x, size.height), strokeWidth = 1.8f)
            }

            // 2. FMB G-Line / Triangulation Baseline overlay
            if (showFmbBaseline && points.size >= 3) {
                val pStart = worldToScreen(points.first().x, points.first().y)
                val pDiag = worldToScreen(points[points.size / 2].x, points[points.size / 2].y)
                drawLine(
                    color = fmbBaselineColor,
                    start = pStart,
                    end = pDiag,
                    strokeWidth = 2.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 8f), 0f)
                )
            }

            // 3. Primary Survey Boundary Polygon / Polyline
            if (points.size >= 2) {
                val screenPts = points.map { worldToScreen(it.x, it.y) }
                val path = Path().apply {
                    moveTo(screenPts[0].x, screenPts[0].y)
                    for (i in 1 until screenPts.size) {
                        lineTo(screenPts[i].x, screenPts[i].y)
                    }
                    if (isPolygonClosed && screenPts.size >= 3) {
                        close()
                    }
                }
                if (isPolygonClosed && screenPts.size >= 3) {
                    drawPath(path, parcelFillColor)
                }
                drawPath(path, parcelStrokeColor, style = Stroke(width = 2.6.dp.toPx()))
            }

            // 4. Setback Secondary Overlay
            if (secondaryOverlay.size >= 3) {
                val secScreen = secondaryOverlay.map { worldToScreen(it.x, it.y) }
                val secPath = Path().apply {
                    moveTo(secScreen[0].x, secScreen[0].y)
                    for (i in 1 until secScreen.size) lineTo(secScreen[i].x, secScreen[i].y)
                    close()
                }
                drawPath(
                    secPath,
                    color = Color(0xFFF59E0B),
                    style = Stroke(width = 1.8.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f), 0f))
                )
            }

            // 5. Subdivision Split Line Overlay
            if (splitSegment != null) {
                drawLine(
                    color = Color(0xFFF43F5E),
                    start = worldToScreen(splitSegment.first.x, splitSegment.first.y),
                    end = worldToScreen(splitSegment.second.x, splitSegment.second.y),
                    strokeWidth = 2.4.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 6f), 0f)
                )
            }

            // 6. Freehand Sketch Live Stroke
            if (freehandPreview.size >= 2) {
                val fhPath = Path().apply {
                    val first = worldToScreen(freehandPreview[0].first, freehandPreview[0].second)
                    moveTo(first.x, first.y)
                    for (i in 1 until freehandPreview.size) {
                        val sp = worldToScreen(freehandPreview[i].first, freehandPreview[i].second)
                        lineTo(sp.x, sp.y)
                    }
                }
                drawPath(
                    fhPath,
                    color = rubberBandColor,
                    style = Stroke(width = 2.4.dp.toPx())
                )
            }

            val labelPaint = Paint().apply {
                isAntiAlias = true
                textSize = 11.dp.toPx()
                color = android.graphics.Color.rgb(241, 245, 249)
                isFakeBoldText = true
            }
            val dimPaint = Paint().apply {
                isAntiAlias = true
                textSize = 10.dp.toPx()
                color = android.graphics.Color.rgb(56, 189, 248)
                isFakeBoldText = true
            }
            val anglePaint = Paint().apply {
                isAntiAlias = true
                textSize = 9.5.dp.toPx()
                color = android.graphics.Color.rgb(251, 191, 36)
            }

            // 7. Edge Length & Bearing Labels
            if (showBearingsAndLengths && points.size in 2..20) {
                val edgeCount = if (isPolygonClosed && points.size >= 3) points.size else points.size - 1
                for (i in 0 until edgeCount) {
                    val j = (i + 1) % points.size
                    val a = points[i]
                    val b = points[j]
                    val dist = hypot(b.x - a.x, b.y - a.y)
                    if (dist > 0.05) {
                        val sa = worldToScreen(a.x, a.y)
                        val sb = worldToScreen(b.x, b.y)
                        val midX = (sa.x + sb.x) / 2f
                        val midY = (sa.y + sb.y) / 2f
                        val brg = ((atan2(b.x - a.x, b.y - a.y) * 180.0 / PI) + 360.0) % 360.0
                        val dimText = String.format(Locale.US, "%.2fm ∠%.0f°", dist, brg)
                        drawContext.canvas.nativeCanvas.drawText(dimText, midX + 5f, midY - 5f, dimPaint)
                    }
                }
            }

            // 8. Interior Corner Angles (for closed survey polygons)
            if (showInteriorAngles && isPolygonClosed && points.size in 3..16) {
                for (i in points.indices) {
                    val prev = points[(i - 1 + points.size) % points.size]
                    val curr = points[i]
                    val next = points[(i + 1) % points.size]
                    val angDeg = computeInteriorAngleDeg(prev, curr, next)
                    if (angDeg.isFinite()) {
                        val sc = worldToScreen(curr.x, curr.y)
                        drawContext.canvas.nativeCanvas.drawText(
                            String.format(Locale.US, "%.1f°", angDeg),
                            sc.x - 14f,
                            sc.y + 18f,
                            anglePaint
                        )
                    }
                }
            }

            // 9. AutoCAD Square Vertex Grips & Station Labels
            points.forEachIndexed { idx, pt ->
                val sp = worldToScreen(pt.x, pt.y)
                val isSelected = idx == selectedVertexIndex
                val gripHalf = if (isSelected) 6.dp.toPx() else 4.5.dp.toPx()
                drawRect(
                    color = if (isSelected) selectedGripColor else gripColor,
                    topLeft = Offset(sp.x - gripHalf, sp.y - gripHalf),
                    size = Size(gripHalf * 2, gripHalf * 2)
                )
                drawRect(
                    color = Color.White,
                    topLeft = Offset(sp.x - gripHalf, sp.y - gripHalf),
                    size = Size(gripHalf * 2, gripHalf * 2),
                    style = Stroke(width = 1.2.dp.toPx())
                )
                if (points.size <= 32) {
                    val lbl = pt.label.ifBlank { "P${idx + 1}" }
                    drawContext.canvas.nativeCanvas.drawText(lbl, sp.x + 8f, sp.y - 7f, labelPaint)
                }
            }

            // 10. Rubber-band Dynamic Input Line (when in POLYLINE tool and cursor active)
            val cw = cursorWorld
            if (activeTool == SurveyCadTool.POLYLINE && cw != null && points.isNotEmpty()) {
                val lastPt = points.last()
                val sLast = worldToScreen(lastPt.x, lastPt.y)
                val sCur = worldToScreen(cw.first, cw.second)
                drawLine(
                    color = rubberBandColor,
                    start = sLast,
                    end = sCur,
                    strokeWidth = 1.8.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f), 0f)
                )
                // Crosshair cursor
                val ch = 10.dp.toPx()
                drawLine(rubberBandColor, Offset(sCur.x - ch, sCur.y), Offset(sCur.x + ch, sCur.y), strokeWidth = 1.5f)
                drawLine(rubberBandColor, Offset(sCur.x, sCur.y - ch), Offset(sCur.x, sCur.y + ch), strokeWidth = 1.5f)
            }

            // 11. Tape Measure / Tie-Line Overlay
            val ms = measureStartWorld
            val me = measureEndWorld
            if (activeTool == SurveyCadTool.MEASURE && ms != null) {
                val s1 = worldToScreen(ms.first, ms.second)
                drawCircle(rubberBandColor, radius = 5.dp.toPx(), center = s1)
                if (me != null) {
                    val s2 = worldToScreen(me.first, me.second)
                    drawLine(
                        color = rubberBandColor,
                        start = s1,
                        end = s2,
                        strokeWidth = 2.4.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 6f), 0f)
                    )
                    drawCircle(rubberBandColor, radius = 5.dp.toPx(), center = s2)
                    val dist = hypot(me.first - ms.first, me.second - ms.second)
                    val brg = ((atan2(me.first - ms.first, me.second - ms.second) * 180.0 / PI) + 360.0) % 360.0
                    val mid = Offset((s1.x + s2.x) / 2f, (s1.y + s2.y) / 2f)
                    drawContext.canvas.nativeCanvas.drawText(
                        String.format(Locale.US, "TIE: %.2f m (%.2f ft) @ %.1f°", dist, dist * 3.28084, brg),
                        mid.x + 8f,
                        mid.y - 8f,
                        anglePaint
                    )
                }
            }

            // 12. North Compass & Graphic Scale Bar in Top-Left / Bottom-Left
            val nX = 24.dp.toPx()
            val nY = 30.dp.toPx()
            drawLine(Color(0xFF38BDF8), Offset(nX, nY + 11.dp.toPx()), Offset(nX, nY - 11.dp.toPx()), strokeWidth = 2.4f)
            drawContext.canvas.nativeCanvas.drawText("N", nX - 4f, nY - 14.dp.toPx(), labelPaint)

            val scaleBarPx = (niceMajorStepM * pixelsPerMeter).toFloat().coerceIn(36f, 150f)
            val sbX = 16.dp.toPx()
            val sbY = size.height - 16.dp.toPx()
            drawLine(axisColor, Offset(sbX, sbY), Offset(sbX + scaleBarPx, sbY), strokeWidth = 3f)
            drawLine(axisColor, Offset(sbX, sbY - 5f), Offset(sbX, sbY + 5f), strokeWidth = 2f)
            drawLine(axisColor, Offset(sbX + scaleBarPx, sbY - 5f), Offset(sbX + scaleBarPx, sbY + 5f), strokeWidth = 2f)
            drawContext.canvas.nativeCanvas.drawText(
                String.format(Locale.US, "Grid: %.0f m", niceMajorStepM),
                sbX,
                sbY - 7f,
                dimPaint
            )
        }

        // Top-Left Tool & Dynamic Input HUD Pill
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = Color(0xFF0F172A).copy(alpha = 0.88f),
            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF334155)),
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 44.dp, top = 8.dp, end = 64.dp)
        ) {
            val hudText = buildHudStatusText(
                activeTool = activeTool,
                points = points,
                cursorWorld = cursorWorld,
                measureStart = measureStartWorld,
                measureEnd = measureEndWorld,
                selectedVertexIndex = selectedVertexIndex
            )
            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                Text(
                    text = "MODE: ${activeTool.label.uppercase()} • ${if (orthoEnabled) "ORTHO " else ""}${if (gridSnapEnabled) "SNAP(${gridSnapStepMeters}m) " else ""}${if (osnapEnabled) "OSNAP" else ""}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF38BDF8),
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = hudText,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFFE2E8F0),
                    fontFamily = FontFamily.Monospace
                )
            }
        }

        // Right-side Floating Viewport Controls (Zoom In, Zoom Out, Zoom Extents, Delete Selected Vertex)
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilledTonalIconButton(
                onClick = { pixelsPerMeter = (pixelsPerMeter * 1.3f).coerceAtMost(140f) },
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = Color(0xFF1E293B).copy(alpha = 0.92f),
                    contentColor = Color(0xFF38BDF8)
                ),
                modifier = Modifier.size(48.dp).testTag("cad_zoom_in_button")
            ) {
                Icon(Icons.Default.Add, contentDescription = "Zoom In")
            }
            FilledTonalIconButton(
                onClick = { pixelsPerMeter = (pixelsPerMeter / 1.3f).coerceAtLeast(0.25f) },
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = Color(0xFF1E293B).copy(alpha = 0.92f),
                    contentColor = Color(0xFF38BDF8)
                ),
                modifier = Modifier.size(48.dp).testTag("cad_zoom_out_button")
            ) {
                Icon(Icons.Default.Remove, contentDescription = "Zoom Out")
            }
            FilledTonalIconButton(
                onClick = { fitToExtents() },
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = Color(0xFF1E293B).copy(alpha = 0.92f),
                    contentColor = Color(0xFF10B981)
                ),
                modifier = Modifier.size(48.dp).testTag("cad_zoom_fit_button")
            ) {
                Icon(Icons.Default.CenterFocusStrong, contentDescription = "Zoom Extents")
            }
            if (selectedVertexIndex != null && selectedVertexIndex in points.indices) {
                FilledTonalIconButton(
                    onClick = onDeleteSelectedPoint,
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = Color(0xFF7F1D1D).copy(alpha = 0.94f),
                        contentColor = Color(0xFFFCA5A5)
                    ),
                    modifier = Modifier.size(48.dp).testTag("cad_delete_vertex_button")
                ) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = "Delete Selected Vertex")
                }
            }
        }

        // Bottom-Right Live Cursor E/N Readout
        Surface(
            shape = RoundedCornerShape(6.dp),
            color = Color(0xFF0F172A).copy(alpha = 0.88f),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(8.dp)
        ) {
            val c = cursorWorld ?: (points.lastOrNull()?.let { it.x to it.y } ?: (0.0 to 0.0))
            Row(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                Text(
                    text = String.format(Locale.US, "E: %.2fm  N: %.2fm", c.first, c.second),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF94A3B8),
                    fontFamily = FontFamily.Monospace
                )
            }
        }
    }
}

private fun buildHudStatusText(
    activeTool: SurveyCadTool,
    points: List<CadPoint>,
    cursorWorld: Pair<Double, Double>?,
    measureStart: Pair<Double, Double>?,
    measureEnd: Pair<Double, Double>?,
    selectedVertexIndex: Int?
): String {
    return when (activeTool) {
        SurveyCadTool.POLYLINE -> {
            val last = points.lastOrNull()
            val cur = cursorWorld
            if (last != null && cur != null) {
                val inv = CadEngine.computeCogoInverse(last, CadPoint(cur.first, cur.second))
                String.format(
                    Locale.US,
                    "dL: %.2fm (%.1fft) @ %.1f° (%s)",
                    inv.distanceMeters,
                    inv.distanceMeters * 3.28084,
                    inv.bearingDeg,
                    inv.quadrantalBearing
                )
            } else {
                activeTool.shortHint
            }
        }
        SurveyCadTool.EDIT_VERTEX -> {
            if (selectedVertexIndex != null && selectedVertexIndex in points.indices) {
                val p = points[selectedVertexIndex]
                String.format(Locale.US, "Selected %s (E=%.2fm, N=%.2fm) • Drag to move", p.label.ifBlank { "P${selectedVertexIndex + 1}" }, p.x, p.y)
            } else {
                activeTool.shortHint
            }
        }
        SurveyCadTool.MEASURE -> {
            if (measureStart != null && measureEnd != null) {
                val inv = CadEngine.computeCogoInverse(
                    CadPoint(measureStart.first, measureStart.second),
                    CadPoint(measureEnd.first, measureEnd.second)
                )
                String.format(
                    Locale.US,
                    "Tie: %.2fm (%.2fft) | WCB %.1f° (%s)",
                    inv.distanceMeters,
                    inv.distanceMeters * 3.28084,
                    inv.bearingDeg,
                    inv.quadrantalBearing
                )
            } else {
                activeTool.shortHint
            }
        }
        SurveyCadTool.FREEHAND, SurveyCadTool.PAN_ZOOM -> activeTool.shortHint
    }
}

internal fun computeInteriorAngleDeg(prev: CadPoint, curr: CadPoint, next: CadPoint): Double {
    val v1x = prev.x - curr.x
    val v1y = prev.y - curr.y
    val v2x = next.x - curr.x
    val v2y = next.y - curr.y
    val len1 = hypot(v1x, v1y)
    val len2 = hypot(v2x, v2y)
    if (len1 < 1e-6 || len2 < 1e-6) return Double.NaN
    val dot = (v1x * v2x + v1y * v2y) / (len1 * len2)
    val clamped = dot.coerceIn(-1.0, 1.0)
    return Math.toDegrees(kotlin.math.acos(clamped))
}

internal fun simplifyFreehandPoints(
    raw: List<Pair<Double, Double>>,
    toleranceMeters: Double
): List<Pair<Double, Double>> {
    if (raw.size <= 3) return raw
    val result = mutableListOf(raw.first())
    for (i in 1 until raw.lastIndex) {
        val prev = result.last()
        val curr = raw[i]
        if (hypot(curr.first - prev.first, curr.second - prev.second) >= toleranceMeters) {
            result.add(curr)
        }
    }
    val last = raw.last()
    if (hypot(last.first - result.last().first, last.second - result.last().second) >= toleranceMeters * 0.5) {
        result.add(last)
    }
    return if (result.size >= 3) result else raw.take(3)
}
