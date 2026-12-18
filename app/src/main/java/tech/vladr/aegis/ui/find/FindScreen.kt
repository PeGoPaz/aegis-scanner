package tech.vladr.aegis.ui.find

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.abs
import kotlin.math.roundToInt
import tech.vladr.aegis.ble.Bearing
import tech.vladr.aegis.ble.Trend
import tech.vladr.aegis.sensors.Heading
import tech.vladr.aegis.sensors.turn
import tech.vladr.aegis.ui.theme.Home
import tech.vladr.aegis.ui.theme.Warning

/** Strongest a phone hears a device lying on it, and weakest it hears one at all, in dBm. */
private const val NEAREST = -40
private const val FURTHEST = -100

/** How full the meter is for a signal: empty at -100 dBm, full at -40 dBm. */
fun closeness(rssi: Int): Float = ((rssi - FURTHEST).toFloat() / (NEAREST - FURTHEST)).coerceIn(0f, 1f)

/** Roughly how far, in words. */
fun distanceLabel(rssi: Int?): String = when {
    rssi == null -> "Not heard"
    rssi >= -55 -> "Right next to you"
    rssi >= -67 -> "Close"
    rssi >= -75 -> "A few metres away"
    rssi >= -85 -> "Further away"
    else -> "Barely heard"
}

/** The nearest of the eight points of the compass: N, NE, E and so on. */
fun compassPoint(degrees: Float): String = POINTS[((degrees + 22.5f) / 45f).toInt() % POINTS.size]

private val POINTS = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")

/** A turn as the user would say it. */
fun directionWords(degrees: Float): String {
    val size = abs(degrees).roundToInt()
    return when {
        size <= 15 -> "Straight ahead"
        size >= 165 -> "Behind you"
        degrees > 0 -> "$size° to your right"
        else -> "$size° to your left"
    }
}

/** Reads the state from the ViewModel; the FindScreen below draws it (tests call that one directly). */
@Composable
fun FindScreen(viewModel: FindViewModel, name: String, onBack: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    FindScreen(state, name, onBack)
}

/** Finding a device by walking. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FindScreen(state: FindUiState, name: String, onBack: () -> Unit) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Find $name", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            // No permission or Bluetooth off: show only the reason.
            if (state.problem != null) {
                Text(state.problem, color = Warning, textAlign = TextAlign.Center)
                return@Column
            }
            // The round meter with the dBm number.
            Meter(state.level)
            // "Warmer" or "Colder" under it.
            TrendLine(state)
            // The arrow and the "Facing" line only show when the phone has a compass.
            state.heading?.let { heading ->
                Direction(heading, state.bearing)
                HeadingLine(heading)
            }
            // Tips for the user at the bottom.
            Text(
                "Hold the phone in front of you. Your body blocks the signal from behind, so it is strongest " +
                    "when you face the device. Walk the way of the arrow, and turn round again every few steps.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** The round meter: a 270° arc that fills up as the signal gets stronger. */
@Composable
private fun Meter(level: Int?) {
    val track = MaterialTheme.colorScheme.outline
    val fill = MaterialTheme.colorScheme.primary
    val label = distanceLabel(level)
    Box(
        Modifier.size(240.dp).semantics { contentDescription = level?.let { "$label, $it dBm" } ?: label },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize().padding(12.dp)) {
            val stroke = Stroke(width = 18.dp.toPx(), cap = StrokeCap.Round)
            // Grey arc first, then the teal part on top of it.
            drawArc(track, startAngle = 135f, sweepAngle = 270f, useCenter = false, style = stroke)
            if (level != null) drawArc(fill, startAngle = 135f, sweepAngle = 270f * closeness(level), useCenter = false, style = stroke)
        }
        // In the middle: the number, "dBm" and the distance in words.
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(level?.toString() ?: "—", style = MaterialTheme.typography.displayMedium)
            Text("dBm", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

/** "Warmer", "Colder" or "About the same": now compared with 4 seconds ago. */
@Composable
private fun TrendLine(state: FindUiState) {
    val (text, colour) = when {
        state.silentFor == null -> "Listening..." to MaterialTheme.colorScheme.onSurfaceVariant
        state.level == null -> "Not heard for ${state.silentFor} s. Go back to where it was warmer." to Warning
        state.trend == Trend.WARMER -> "Warmer" to MaterialTheme.colorScheme.primary
        state.trend == Trend.COLDER -> "Colder" to Home
        state.trend == Trend.SAME -> "About the same" to MaterialTheme.colorScheme.onSurface
        else -> "Keep walking" to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Text(text, style = MaterialTheme.typography.headlineSmall, color = colour, textAlign = TextAlign.Center)
}

/** An arrow to where the signal was strongest, turned as the phone turns. */
@Composable
private fun Direction(heading: Heading, bearing: Bearing?) {
    // No direction yet: ask the user to turn round slowly.
    if (bearing == null) {
        Text(
            "Turn slowly on the spot, all the way round, to see which way it is.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        return
    }
    // How far to turn from where the phone faces to where the signal was strongest.
    val angle = turn(heading.degrees, bearing.degrees)
    val colour = MaterialTheme.colorScheme.primary
    val words = directionWords(angle)
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(
            Modifier
                .size(88.dp)
                // Rotating the canvas turns the arrow.
                .rotate(angle)
                .semantics { contentDescription = "Strongest signal: $words" },
        ) {
            // An arrowhead pointing up, the top of the screen; rotated, it points to the bearing.
            val arrow = Path().apply {
                moveTo(size.width * 0.5f, size.height * 0.1f)
                lineTo(size.width * 0.8f, size.height * 0.85f)
                lineTo(size.width * 0.5f, size.height * 0.68f)
                lineTo(size.width * 0.2f, size.height * 0.85f)
                close()
            }
            drawPath(arrow, colour)
        }
        Text("Strongest signal: $words", style = MaterialTheme.typography.titleMedium)
        Text(
            "Towards ${compassPoint(bearing.degrees)}, ${bearing.contrastDb} dB stronger than other ways",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Which way the phone faces, and a hint when the compass is unsure. */
@Composable
private fun HeadingLine(heading: Heading) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Facing ${compassPoint(heading.degrees)}, ${heading.degrees.roundToInt() % 360}°")
        if (heading.accuracy.needsCalibration) {
            Text(
                "The compass is unsure: move the phone in a figure of eight a few times.",
                style = MaterialTheme.typography.bodySmall,
                color = Warning,
                textAlign = TextAlign.Center,
            )
        }
    }
}
