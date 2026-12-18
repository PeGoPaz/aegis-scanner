package tech.vladr.aegis.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import tech.vladr.aegis.data.Device
import tech.vladr.aegis.data.DeviceKind
import tech.vladr.aegis.data.DeviceStatus
import tech.vladr.aegis.data.Security
import tech.vladr.aegis.data.Sighting
import tech.vladr.aegis.scan.isPrivateAddress
import tech.vladr.aegis.scan.isUnsafe
import tech.vladr.aegis.ui.components.SignalBars
import tech.vladr.aegis.ui.find.FindActivity
import tech.vladr.aegis.ui.shareText
import tech.vladr.aegis.ui.components.StatusTag
import tech.vladr.aegis.ui.components.Tag
import tech.vladr.aegis.ui.components.statusColor
import tech.vladr.aegis.ui.scan.securityLabel
import tech.vladr.aegis.ui.theme.Warning

/** A device's page: summary, status buttons, Find and Share, signal chart and history. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeviceDetailScreen(viewModel: DeviceDetailViewModel, onBack: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // Which menu or dialog is open right now.
    var menuOpen by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    val context = LocalContext.current

    // If the device was deleted (here or on another screen), close the page.
    LaunchedEffect(state) { if (state.loaded && state.device == null) onBack() }
    // Still loading: draw nothing.
    val device = state.device ?: return

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            // Top bar: back arrow, device name, three-dot menu.
            TopAppBar(
                title = { Text(device.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                actions = {
                    IconButton(onClick = { menuOpen = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "More") }
                    // The three-dot menu: Rename, Clear history, Delete.
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(text = { Text("Rename") }, onClick = { menuOpen = false; renaming = true })
                        DropdownMenuItem(text = { Text("Clear history") }, onClick = { menuOpen = false; confirmClear = true })
                        DropdownMenuItem(text = { Text("Delete") }, onClick = { menuOpen = false; confirmDelete = true })
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        // The page scrolls; each item is one block of it.
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            // Card with tags, address, first and last seen, strongest signal.
            item { Summary(device, state) }
            // "This is..." buttons: Trusted, Home, Unknown, Suspicious.
            item { StatusChooser(device.status, viewModel::setStatus) }
            item {
                // Find it and Share report, side by side.
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // Only a Bluetooth device can be followed by its signal.
                    if (device.kind == DeviceKind.BLE) {
                        Button(
                            // Explicit intent to FindActivity with the address and the name.
                            onClick = { context.startActivity(FindActivity.intent(context, device.address, device.displayName)) },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Filled.Search, contentDescription = null)
                            Text("  Find it")
                        }
                    }
                    OutlinedButton(
                        // Implicit intent: Android asks which app to share the report with.
                        onClick = { shareText(context, "Aegis report: ${device.displayName}", deviceReport(device, state.sightings)) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Filled.Share, contentDescription = null)
                        Text("  Share report")
                    }
                }
            }
            // A line needs two points: with one sighting the list below says it all.
            if (state.sightings.size >= 2) {
                item {
                    Text(
                        "Signal",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 8.dp),
                    )
                }
                // Line chart drawn on a Canvas (SignalChart.kt).
                item { SignalChart(state.sightings, Modifier.padding(horizontal = 16.dp)) }
            }
            item {
                Text(
                    "History",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 4.dp),
                )
            }
            if (state.sightings.isEmpty()) {
                item { Text("No sightings kept.", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp)) }
            }
            // One row per sighting, newest first.
            items(state.sightings, key = { it.id }) { sighting ->
                SightingRow(sighting)
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
            }
        }
    }

    // The dialogs, drawn on top of the page while their flag is true.
    if (renaming) {
        RenameDialog(current = device.customName ?: device.name, onDone = { renaming = false; it?.let(viewModel::rename) })
    }
    if (confirmClear) {
        // Clearing cannot be undone, so it asks first, like Delete.
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear the history of ${device.displayName}?") },
            text = { Text(clearWarning(state.sightings.size)) },
            confirmButton = { TextButton(onClick = { confirmClear = false; viewModel.clearHistory() }) { Text("Clear") } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete ${device.displayName}?") },
            text = { Text("Its whole history and its alerts go too. If it is seen again, it comes back as a new device.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; viewModel.delete(onBack) }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

/** The card at the top of the page. */
@Composable
private fun Summary(device: Device, state: DeviceDetailUiState) {
    val format = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
    val security = device.security ?: Security.UNKNOWN
    Column(
        Modifier
            .fillMaxWidth()
            .padding(16.dp)
            .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            // Tag at the top: tracker type for Bluetooth, protection for Wi-Fi.
            if (device.kind == DeviceKind.BLE) {
                Tag(device.tracker?.label?.uppercase() ?: "BLUETOOTH", MaterialTheme.colorScheme.primary)
            } else {
                Tag(securityLabel(security).uppercase(), if (security.isUnsafe) Warning else MaterialTheme.colorScheme.primary)
            }
            StatusTag(device.status)
        }
        if (device.customName != null && device.name.isNotEmpty()) Line(if (device.kind == DeviceKind.BLE) "Its name" else "Network name", device.name)
        // Grey label on the left, value on the right (Line, below).
        Line(if (device.kind == DeviceKind.BLE) "Address" else "BSSID", device.address.uppercase())
        // Bluetooth devices nearly all use made-up addresses.
        if (device.kind == DeviceKind.WIFI_AP && isPrivateAddress(device.address)) {
            Text(
                PRIVATE_ADDRESS,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Line("First seen", format.format(Date(device.firstSeen)))
        Line("Last seen", format.format(Date(device.lastSeen)))
        Line("Seen", times(state.sightings.size))
        // The highest dBm in its history.
        state.strongest?.let { Line("Strongest signal", "$it dBm") }
    }
}

/** What clearing the history takes away, and what it leaves. */
fun clearWarning(sightings: Int): String {
    val what = if (sightings == 1) "Its one sighting goes" else "All $sightings sightings go"
    return "$what, and with them its places on the map. The device and its status stay. This cannot be undone."
}

private const val PRIVATE_ADDRESS =
    "A private address: made up by the device, not given to it by its maker. Phone hotspots use one. " +
        "It can change, and the same device then comes back as a new one."

/** One row of the card: grey label on the left, value on the right. */
@Composable
private fun Line(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(value)
    }
}

/** Trusted, home, unknown or suspicious: one of four, chosen with a tap. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StatusChooser(current: DeviceStatus, onChoose: (DeviceStatus) -> Unit) {
    val options = listOf(DeviceStatus.TRUSTED to "Trusted", DeviceStatus.HOME to "Home", DeviceStatus.UNKNOWN to "Unknown", DeviceStatus.SUSPICIOUS to "Suspicious")
    Column(Modifier.padding(horizontal = 16.dp)) {
        Text("This is...", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 8.dp))
        // Four joined buttons; only one can be chosen.
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            options.forEachIndexed { index, (status, label) ->
                SegmentedButton(
                    selected = current == status,
                    // Saves the new status through the ViewModel.
                    onClick = { onChoose(status) },
                    shape = SegmentedButtonDefaults.itemShape(index, options.size),
                    colors = SegmentedButtonDefaults.colors(activeContainerColor = statusColor(status).copy(alpha = 0.25f)),
                    // No tick: the colour shows the choice, and four labels need the room.
                    icon = {},
                    contentPadding = PaddingValues(horizontal = 2.dp),
                    label = { Text(label, maxLines = 1, style = MaterialTheme.typography.labelMedium) },
                )
            }
        }
    }
}

/** One history row: when, where, and how strong. */
@Composable
private fun SightingRow(sighting: Sighting) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(sighting.timestamp)))
            Text(
                place(sighting),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        SignalBars(sighting.rssi)
        Text("${sighting.rssi} dBm", style = MaterialTheme.typography.bodySmall)
    }
}

/** Where a sighting was, as text: "53.34290, -6.26740 ±10 m". */
fun place(sighting: Sighting): String =
    if (sighting.latitude == null || sighting.longitude == null) {
        "no location"
    } else {
        // Locale.ROOT, so it is always 53.34 and never 53,34.
        "%.5f, %.5f".format(Locale.ROOT, sighting.latitude, sighting.longitude) + (sighting.accuracy?.let { " ±${it.roundToInt()} m" } ?: "")
    }

/** A dialog with a text field; Save sends the name, Cancel sends null. */
@Composable
private fun RenameDialog(current: String, onDone: (String?) -> Unit) {
    var text by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = { onDone(null) },
        title = { Text("Rename") },
        text = {
            OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true, label = { Text("Name (empty for the network's own)") })
        },
        confirmButton = { TextButton(onClick = { onDone(text) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = { onDone(null) }) { Text("Cancel") } },
    )
}
