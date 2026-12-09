package com.appsentinel.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.appsentinel.data.DnsTick
import com.appsentinel.data.TimeBucket
import com.appsentinel.ui.formatClock
import com.appsentinel.ui.theme.LocalViz
import java.util.Locale
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

data class StackPoint(val label: String, val fg: Float, val bg: Float, val detail: String)

/** Picks a readable unit for a byte series: returns (divisor, unit). */
fun bytesUnit(maxBytes: Long): Pair<Float, String> = when {
    maxBytes < 1024L * 1024 -> 1024f to "KB"
    maxBytes < 1024L * 1024 * 1024 -> 1024f * 1024 to "MB"
    else -> 1024f * 1024 * 1024 to "GB"
}

fun formatAxis(v: Float, unit: String = ""): String {
    val n = when {
        v == 0f -> "0"
        v < 1f -> String.format(Locale.getDefault(), "%.2f", v).trimEnd('0').trimEnd('.', ',')
        v < 10f && v % 1f != 0f -> String.format(Locale.getDefault(), "%.1f", v)
        v >= 10_000f -> String.format(Locale.getDefault(), "%.0fK", v / 1000f)
        else -> String.format(Locale.getDefault(), "%,.0f", v)
    }
    return if (unit.isEmpty() || v == 0f) n else "$n $unit"
}

private fun niceCeil(v: Float): Float {
    if (v <= 0f) return 1f
    val mag = 10.0.pow(floor(log10(v.toDouble()))).toFloat()
    for (m in floatArrayOf(1f, 2f, 2.5f, 5f, 10f)) if (m * mag >= v) return m * mag
    return 10f * mag
}

private fun DrawScope.roundedTop(color: Color, x: Float, y: Float, w: Float, h: Float, r: Float) {
    val rr = min(r, min(h, w / 2))
    drawPath(
        Path().apply {
            addRoundRect(
                RoundRect(
                    left = x, top = y, right = x + w, bottom = y + h,
                    topLeftCornerRadius = CornerRadius(rr), topRightCornerRadius = CornerRadius(rr),
                    bottomRightCornerRadius = CornerRadius.Zero, bottomLeftCornerRadius = CornerRadius.Zero,
                ),
            )
        },
        color,
    )
}

private fun DrawScope.roundedRight(color: Color, x: Float, y: Float, w: Float, h: Float, r: Float) {
    val rr = min(r, min(w, h / 2))
    drawPath(
        Path().apply {
            addRoundRect(
                RoundRect(
                    left = x, top = y, right = x + w, bottom = y + h,
                    topLeftCornerRadius = CornerRadius.Zero, topRightCornerRadius = CornerRadius(rr),
                    bottomRightCornerRadius = CornerRadius(rr), bottomLeftCornerRadius = CornerRadius.Zero,
                ),
            )
        },
        color,
    )
}

@Composable
fun Legend(items: List<Pair<String, Color>>, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        items.forEach { (name, color) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(10.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(color),
                )
                Spacer(Modifier.width(6.dp))
                Text(name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/**
 * Stacked columns: foreground (blue, at the baseline) and background (orange, on top).
 * Tap a column to read its exact values in the line above the chart.
 */
@Composable
fun StackedColumnChart(
    points: List<StackPoint>,
    fgName: String,
    bgName: String,
    unit: String,
    modifier: Modifier = Modifier,
    height: Dp = 150.dp,
    labelEvery: Int = 1,
    emptyText: String = "No activity recorded yet",
) {
    val viz = LocalViz.current
    val measurer = rememberTextMeasurer()
    val axisStyle = MaterialTheme.typography.labelSmall.copy(color = viz.axisText)
    var selected by remember(points) { mutableStateOf<Int?>(null) }
    val maxVal = points.maxOfOrNull { it.fg + it.bg } ?: 0f

    Column(modifier) {
        val sel = selected?.let { points.getOrNull(it) }
        Text(
            text = sel?.detail ?: "Tap a bar for details",
            style = MaterialTheme.typography.labelMedium,
            color = if (sel != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(6.dp))
        if (maxVal <= 0f) {
            Box(Modifier.fillMaxWidth().height(height), contentAlignment = Alignment.Center) {
                Text(emptyText, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            val top = niceCeil(maxVal)
            val summary = points.joinToString { "${it.label}: ${formatAxis(it.fg)} $fgName, ${formatAxis(it.bg)} $bgName" }
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .height(height)
                    .semantics { contentDescription = summary }
                    .pointerInput(points) {
                        detectTapGestures { off ->
                            val left = 48.dp.toPx()
                            val slot = (size.width - left) / points.size
                            val i = ((off.x - left) / slot).toInt()
                            selected = if (off.x >= left && i in points.indices && selected != i) i else null
                        }
                    },
            ) {
                val left = 48.dp.toPx()
                val bottomPad = 18.dp.toPx()
                val topPad = 6.dp.toPx()
                val plotH = size.height - bottomPad - topPad
                val plotW = size.width - left
                val baseY = topPad + plotH
                for (i in 0..2) {
                    val v = top * i / 2f
                    val y = baseY - plotH * (v / top)
                    drawLine(viz.grid, Offset(left, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
                    val tl = measurer.measure(formatAxis(v, unit), axisStyle)
                    drawText(tl, topLeft = Offset(left - tl.size.width - 6.dp.toPx(), y - tl.size.height / 2f))
                }
                val n = points.size
                val slot = plotW / n
                val barW = min(24.dp.toPx(), slot * 0.62f)
                val gap = 2.dp.toPx()
                val r = 4.dp.toPx()
                val minH = 2.dp.toPx()
                points.forEachIndexed { i, p ->
                    val cx = left + slot * i + slot / 2
                    val x = cx - barW / 2
                    val alpha = if (selected != null && selected != i) 0.35f else 1f
                    val fgC = viz.foreground.copy(alpha = alpha)
                    val bgC = viz.background.copy(alpha = alpha)
                    val fgH = if (p.fg > 0) max(plotH * p.fg / top, minH) else 0f
                    val bgH = if (p.bg > 0) max(plotH * p.bg / top, minH) else 0f
                    when {
                        fgH > 0 && bgH > 0 -> {
                            drawRect(fgC, Offset(x, baseY - fgH), Size(barW, fgH))
                            roundedTop(bgC, x, baseY - fgH - gap - bgH, barW, bgH, r)
                        }
                        fgH > 0 -> roundedTop(fgC, x, baseY - fgH, barW, fgH, r)
                        bgH > 0 -> roundedTop(bgC, x, baseY - bgH, barW, bgH, r)
                    }
                    if (i % labelEvery == 0) {
                        val tl = measurer.measure(p.label, axisStyle)
                        drawText(tl, topLeft = Offset(cx - tl.size.width / 2f, baseY + 3.dp.toPx()))
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Legend(listOf(fgName to viz.foreground, bgName to viz.background))
    }
}

data class BarRow(val key: String, val label: String, val value: Float, val valueText: String)

/** Ranked horizontal bars (single series: the card title names it, so no legend). */
@Composable
fun HorizontalBarList(
    rows: List<BarRow>,
    color: Color,
    onClick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val maxValue = rows.maxOfOrNull { it.value }?.takeIf { it > 0f } ?: 1f
    Column(modifier) {
        rows.forEach { row ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onClick(row.key) }
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppIcon(row.key, 28.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Row {
                        Text(
                            row.label, style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(row.valueText, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.height(4.dp))
                    Canvas(Modifier.fillMaxWidth().height(8.dp)) {
                        val w = max(size.width * (row.value / maxValue), 2.dp.toPx())
                        roundedRight(color, 0f, 0f, w, size.height, 4.dp.toPx())
                    }
                }
            }
        }
    }
}

/** One whole split into parts, with 2dp surface gaps between segments. */
@Composable
fun SegmentedBar(parts: List<Pair<Float, Color>>, modifier: Modifier = Modifier, height: Dp = 12.dp) {
    val viz = LocalViz.current
    Canvas(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(height / 2)),
    ) {
        val total = parts.sumOf { it.first.toDouble() }.toFloat()
        val visible = parts.filter { it.first > 0f }
        if (total <= 0f || visible.isEmpty()) {
            drawRect(viz.track)
            return@Canvas
        }
        val gap = 2.dp.toPx()
        val avail = size.width - gap * (visible.size - 1)
        var x = 0f
        visible.forEach { (v, c) ->
            val w = avail * v / total
            drawRect(c, Offset(x, 0f), Size(w, size.height))
            x += w + gap
        }
    }
}

@Composable
fun ScoreRing(score: Int, color: Color, modifier: Modifier = Modifier, size: Dp = 76.dp) {
    val viz = LocalViz.current
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 8.dp.toPx()
            val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
            val tl = Offset(stroke / 2, stroke / 2)
            drawArc(viz.track, -90f, 360f, false, topLeft = tl, size = arcSize, style = Stroke(stroke))
            drawArc(
                color, -90f, 360f * score.coerceIn(0, 100) / 100f, false, topLeft = tl, size = arcSize,
                style = Stroke(stroke, cap = StrokeCap.Round),
            )
        }
        Text("$score", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
    }
}

/**
 * Three lanes over the same time axis: when the user had the app open, when it looked up servers,
 * and how much data it moved. Orange marks are activity while the app was not in use.
 */
@Composable
fun ActivityTimeline(
    start: Long,
    end: Long,
    sessions: List<LongRange>,
    ticks: List<DnsTick>,
    net: List<TimeBucket>,
    showLookups: Boolean,
    modifier: Modifier = Modifier,
) {
    val viz = LocalViz.current
    val span = (end - start).coerceAtLeast(1L).toFloat()

    @Composable
    fun laneLabel(text: String) {
        Text(
            text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 10.dp, bottom = 4.dp),
        )
    }

    Column(modifier) {
        laneLabel("When you had it open")
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(14.dp)
                .clip(RoundedCornerShape(4.dp)),
        ) {
            drawRect(viz.track)
            sessions.forEach { s ->
                val x0 = size.width * ((max(s.first, start) - start) / span)
                val x1 = size.width * ((min(s.last, end) - start) / span)
                if (x1 >= 0 && x0 <= size.width) {
                    drawRect(viz.foreground, Offset(x0, 0f), Size(max(x1 - x0, 2.dp.toPx()), size.height))
                }
            }
        }
        if (showLookups) {
            laneLabel("Server lookups (${ticks.size})")
            Canvas(Modifier.fillMaxWidth().height(24.dp)) {
                drawLine(viz.grid, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1.dp.toPx())
                ticks.forEach { t ->
                    val x = size.width * ((t.ts - start) / span)
                    drawLine(
                        if (t.background) viz.background else viz.foreground,
                        Offset(x, 0f), Offset(x, size.height), strokeWidth = 2.dp.toPx(),
                    )
                }
            }
        }
        laneLabel("Data transferred")
        Canvas(Modifier.fillMaxWidth().height(44.dp)) {
            drawLine(viz.grid, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1.dp.toPx())
            val maxV = net.maxOfOrNull { it.fg + it.bg }?.takeIf { it > 0 } ?: return@Canvas
            val gap = 2.dp.toPx()
            net.forEach { b ->
                val x0 = size.width * ((b.start - start) / span)
                val x1 = size.width * ((b.end - start) / span)
                val w = min((x1 - x0) * 0.7f, 24.dp.toPx())
                val x = (x0 + x1) / 2 - w / 2
                val fgH = if (b.fg > 0) max(size.height * b.fg / maxV, 2.dp.toPx()) else 0f
                val bgH = if (b.bg > 0) max(size.height * b.bg / maxV, 2.dp.toPx()) else 0f
                if (fgH > 0) {
                    if (bgH > 0) {
                        drawRect(viz.foreground, Offset(x, size.height - fgH), Size(w, fgH))
                    } else {
                        roundedTop(viz.foreground, x, size.height - fgH, w, fgH, 4.dp.toPx())
                    }
                }
                if (bgH > 0) {
                    val bottom = size.height - fgH - if (fgH > 0) gap else 0f
                    roundedTop(viz.background, x, bottom - bgH, w, bgH, 4.dp.toPx())
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            for (i in 0..4) {
                Text(
                    if (i == 4) "now" else formatClock(start + (end - start) * i / 4),
                    style = MaterialTheme.typography.labelSmall,
                    color = viz.axisText,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Legend(listOf("In use / foreground" to viz.foreground, "Background" to viz.background))
    }
}
