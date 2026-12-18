package tech.vladr.aegis.ui.detail

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date
import tech.vladr.aegis.data.Sighting

/** One sighting on the chart, both ways from 0 to 1. */
data class ChartPoint(val x: Float, val y: Float)

/** The weakest and strongest signals the chart shows, in dBm. */
private const val WEAKEST = -100
private const val STRONGEST = -30

/** Where each sighting goes on the chart, oldest first. */
fun chartPoints(sightings: List<Sighting>): List<ChartPoint> {
    val sorted = sightings.sortedBy { it.timestamp }
    val first = sorted.firstOrNull()?.timestamp ?: return emptyList()
    val span = (sorted.last().timestamp - first).coerceAtLeast(1)
    return sorted.map { sighting ->
        ChartPoint(
            x = if (sorted.size == 1) 0.5f else (sighting.timestamp - first).toFloat() / span,
            y = strength(sighting.rssi),
        )
    }
}

/** -100 dBm is 0, -30 dBm is 1. */
private fun strength(rssi: Int): Float = ((rssi - WEAKEST).toFloat() / (STRONGEST - WEAKEST)).coerceIn(0f, 1f)

/** A device's signal over time, drawn on a Canvas. */
@Composable
fun SignalChart(sightings: List<Sighting>, modifier: Modifier = Modifier) {
    val points = chartPoints(sightings)
    val line = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outline
    // Small grey text for the dBm numbers and the dates.
    val labels = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val measurer = rememberTextMeasurer()
    val format = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
    val oldest = sightings.minOf { it.timestamp }
    val newest = sightings.maxOf { it.timestamp }
    val described = "Signal over time, from ${sightings.minOf { it.rssi }} to ${sightings.maxOf { it.rssi }} dBm"

    Column(modifier) {
        // Canvas lets us draw the lines and dots ourselves.
        Canvas(Modifier.fillMaxWidth().height(150.dp).semantics { contentDescription = described }) {
            val axis = 40.dp.toPx() // room for the dBm labels on the left
            val end = size.width - 6.dp.toPx() // room for the newest point's dot
            val top = 8.dp.toPx()
            val bottom = size.height - 8.dp.toPx()
            // Turns a strength from 0 to 1 into a height on the chart (strong is high).
            fun yOf(strength: Float) = bottom - strength * (bottom - top)

            // Grey grid lines with the dBm number on the left.
            for (level in listOf(-40, -60, -80, -100)) {
                val y = yOf(strength(level))
                drawLine(grid, Offset(axis, y), Offset(end, y), strokeWidth = 1.dp.toPx())
                val text = measurer.measure("$level", labels)
                drawText(text, topLeft = Offset(0f, y - text.size.height / 2))
            }

            // Each sighting as a point on the screen.
            val offsets = points.map { Offset(axis + it.x * (end - axis), yOf(it.y)) }
            // Join the points with a line, then draw a dot on each.
            val path = Path()
            offsets.forEachIndexed { i, point -> if (i == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y) }
            drawPath(path, line, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            offsets.forEach { drawCircle(line, radius = 4.dp.toPx(), center = it) }
        }
        // Dates under the chart: oldest on the left, newest on the right.
        Row(Modifier.fillMaxWidth().padding(start = 40.dp, top = 4.dp)) {
            Text(format.format(Date(oldest)), style = labels)
            Spacer(Modifier.weight(1f))
            if (newest != oldest) Text(format.format(Date(newest)), style = labels)
        }
    }
}
