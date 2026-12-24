package tech.vladr.aegis.ui.scan

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt
import tech.vladr.aegis.ble.BleDevice
import tech.vladr.aegis.data.DeviceStatus
import tech.vladr.aegis.data.Security
import tech.vladr.aegis.scan.BatteryUse
import tech.vladr.aegis.scan.Trip
import tech.vladr.aegis.scan.TripEvery
import tech.vladr.aegis.scan.batteryWords
import tech.vladr.aegis.scan.tripWords
import tech.vladr.aegis.scan.WifiNetwork
import tech.vladr.aegis.scan.isPrivateAddress
import tech.vladr.aegis.scan.isUnsafe
import tech.vladr.aegis.ui.components.EmptyState
import tech.vladr.aegis.ui.components.ScreenTitle
import tech.vladr.aegis.ui.components.SignalBars
import tech.vladr.aegis.ui.components.StatusTag
import tech.vladr.aegis.ui.components.Tag
import tech.vladr.aegis.ui.theme.Suspicious
import tech.vladr.aegis.ui.theme.Warning

/** The permissions a scan needs: location for Wi-Fi, "nearby devices" for Bluetooth, notifications. */
private val SCAN_PERMISSIONS = listOfNotNull(
    Manifest.permission.ACCESS_FINE_LOCATION,
    Manifest.permission.ACCESS_COARSE_LOCATION,
    Manifest.permission.BLUETOOTH_SCAN,
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.POST_NOTIFICATIONS else null,
).toTypedArray()

/** Networks from the latest scan, strongest signal first, and the button that scans. */
@Composable
fun ScanScreen(onDeviceClick: (Long) -> Unit = {}, viewModel: ScanViewModel = viewModel(factory = ScanViewModel.Factory)) {
    // Everything the screen shows comes from the ViewModel; it redraws when this changes.
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // A warning to show, like "location is off".
    var problem by remember { mutableStateOf<String?>(null) }
    // So the permission dialog is shown only once.
    var askedOnce by remember { mutableStateOf(false) }

    // Scans only when Android will return networks: with the permission, and with location on.
    fun scanIfAllowed(askIfNeeded: () -> Unit) {
        when {
            !hasLocationPermission(context) -> askIfNeeded()
            !isLocationOn(context) -> problem = LOCATION_OFF
            else -> {
                problem = null
                viewModel.scan()
            }
        }
    }

    // Asks for the location permission; Android shows its own dialog and tells us the answer.
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        scanIfAllowed(askIfNeeded = { problem = NO_PERMISSION })
    }

    // What the Scan button does.
    fun startScan() {
        // Asked together, once each: Android stops showing a dialog the user has turned down twice.
        val missing = SCAN_PERMISSIONS.filter { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty() && !askedOnce) {
            askedOnce = true
            askPermission.launch(missing.toTypedArray())
        } else {
            scanIfAllowed(askIfNeeded = { askPermission.launch(SCAN_PERMISSIONS) })
        }
    }

    // Top to bottom: title, info lines, Trip mode, the list, the Scan button.
    Column(Modifier.fillMaxSize()) {
        // "Live Scan" and how many things the last scan found.
        ScreenTitle(
            title = "Live Scan",
            subtitle = if (state.lastScanAt == null) "No scan yet" else "${state.networks.size} networks, ${state.bluetooth.size} Bluetooth devices nearby",
        )
        // Teal line: when the last scan was and how exact the location was.
        state.lastScanAt?.let { at ->
            val place = state.fix?.let { fix -> fix.accuracyMetres?.let { "location ±${it.roundToInt()} m" } ?: "location found" }
                ?: "no location fix, saved without a place"
            InfoLine("Last scan at ${DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(at))} · $place")
        }
        // Yellow warning, for example no permission or old results.
        (problem ?: state.notice)?.let { message ->
            InfoLine(message, color = Warning)
            // Button that opens Android's location settings.
            if (problem == LOCATION_OFF) {
                TextButton(
                    onClick = { context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) },
                    modifier = Modifier.padding(horizontal = 12.dp),
                ) { Text("Turn on location") }
            }
        }
        // Yellow warning when Bluetooth is off or not allowed.
        state.bluetoothNotice?.let { InfoLine(it, color = Warning) }
        // Trip mode switch; it asks for location first if needed.
        TripRow(state.trip, state.tripEvery, state.battery) { on ->
            if (on && !hasLocationPermission(context)) askPermission.launch(SCAN_PERMISSIONS) else viewModel.setTripMode(on)
        }
        // The list takes all the space between Trip mode and the button.
        Box(Modifier.weight(1f)) {
            // Nothing found yet: a grey hint in the middle.
            if (state.networks.isEmpty() && state.bluetooth.isEmpty()) {
                EmptyState(
                    if (state.lastScanAt == null) "Press Scan to see the Wi-Fi networks and Bluetooth devices around you." else "Nothing found.",
                )
            } else {
                // LazyColumn only draws the rows that are on screen.
                LazyColumn {
                    // Bluetooth devices first (trackers at the top), then Wi-Fi.
                    if (state.bluetooth.isNotEmpty()) {
                        item(key = "bluetooth") { SectionTitle("Bluetooth") }
                        items(state.bluetooth, key = { "ble-${it.address}" }) { heard ->
                            // Saved in the database? Then the row can be tapped to open its page.
                            val device = state.known[heard.address]
                            BluetoothRow(heard, modifier = if (device != null) Modifier.clickable { onDeviceClick(device.id) } else Modifier)
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                        }
                        item(key = "wifi") { SectionTitle("Wi-Fi") }
                    }
                    // One row per Wi-Fi network, strongest first.
                    items(state.networks, key = { it.bssid }) { network ->
                        val device = state.known[network.bssid]
                        NetworkRow(
                            network,
                            status = device?.status,
                            // Saved networks open their page; one not saved (an old result) has none yet.
                            modifier = if (device != null) Modifier.clickable { onDeviceClick(device.id) } else Modifier,
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                    }
                }
            }
        }
        // The big teal Scan button; greyed out while a scan runs.
        Button(
            onClick = ::startScan,
            enabled = !state.scanning,
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
            modifier = Modifier.fillMaxWidth().padding(16.dp),
        ) {
            // Spinner while scanning, magnifier icon otherwise.
            if (state.scanning) {
                CircularProgressIndicator(Modifier.size(18.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 2.dp)
            } else {
                Icon(Icons.Filled.Search, contentDescription = null)
            }
            Text(if (state.scanning) "  Scanning..." else "  Scan", style = MaterialTheme.typography.titleMedium)
        }
    }
}

/** The Trip mode switch, and what it is doing now. */
@Composable
private fun TripRow(trip: Trip, every: TripEvery, battery: BatteryUse?, onChange: (Boolean) -> Unit) {
    // The grey line under "Trip mode" says what it is doing right now, and the battery it has used.
    val detail = listOfNotNull(tripWords(trip, every), battery?.takeIf { trip != Trip.OFF }?.let(::batteryWords)).joinToString("\n")
    // ListItem gives a title, a line under it and the switch on the right.
    ListItem(
        headlineContent = { Text("Trip mode") },
        supportingContent = { Text(detail) },
        trailingContent = { Switch(checked = trip != Trip.OFF, onCheckedChange = onChange) },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
    )
}

/** A line of text in a rounded box: teal for info, yellow for warnings. */
@Composable
private fun InfoLine(text: String, color: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.primary) {
    Text(
        text,
        color = color,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(12.dp))
            .padding(12.dp),
    )
}

/** One network: its name, address and protection, and how strong its signal is. */
@Composable
fun NetworkRow(network: WifiNetwork, modifier: Modifier = Modifier, status: DeviceStatus? = null) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Icon on the left: yellow warning for open or WEP, grey lock otherwise.
        Box(
            Modifier.size(44.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (network.security.isUnsafe) Icons.Filled.Warning else Icons.Filled.Lock,
                contentDescription = null,
                tint = if (network.security.isUnsafe) Warning else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // Middle: the name with its tags, then the grey details line.
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    network.ssid.ifEmpty { "Hidden network" },
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                // TRUSTED, HOME or SUSPICIOUS, if you marked it.
                StatusTag(status)
                // OPEN or WEP tag for unsafe networks.
                when (network.security) {
                    Security.OPEN -> Tag("OPEN", Warning)
                    Security.WEP -> Tag("WEP", Suspicious)
                    else -> Unit
                }
            }
            Text(
                // Details line: BSSID, "private MAC", protection and band, joined with dots.
                listOfNotNull(
                    network.bssid.uppercase(),
                    "private MAC".takeIf { isPrivateAddress(network.bssid) },
                    securityLabel(network.security),
                    band(network.frequencyMhz),
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // Right side: signal bars and the dBm number.
        Column(horizontalAlignment = Alignment.End) {
            SignalBars(network.rssi)
            Text("${network.rssi} dBm", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp),
    )
}

/** One Bluetooth device. */
@Composable
fun BluetoothRow(device: BleDevice, modifier: Modifier = Modifier) {
    // Set when the advertisement matched a known tracker (Trackers.kt).
    val tracker = device.tracker
    Row(
        modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Pin icon for trackers (yellow when away from the owner), info icon for others.
        Box(
            Modifier.size(44.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (tracker != null) Icons.Filled.LocationOn else Icons.Filled.Info,
                contentDescription = null,
                tint = if (tracker?.separated == true) Warning else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // Middle: the name, or the tracker type when it has no name.
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    device.name.ifEmpty { tracker?.kind?.label ?: "Bluetooth device" },
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                // AirTags say in their message when they are away from their owner.
                if (tracker?.separated == true) Tag("AWAY FROM OWNER", Warning)
            }
            Text(
                listOfNotNull(device.address.uppercase(), tracker?.let { "tracker" }, "Bluetooth LE").joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // Right side: signal bars and the dBm number.
        Column(horizontalAlignment = Alignment.End) {
            SignalBars(device.rssi)
            Text("${device.rssi} dBm", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** The protection as written in the details line. */
fun securityLabel(security: Security): String = when (security) {
    Security.OPEN -> "open"
    Security.OWE -> "Enhanced Open"
    Security.UNKNOWN -> "unknown"
    else -> security.name
}

/** The Wi-Fi band, from the channel frequency. */
private fun band(frequencyMhz: Int): String = when {
    frequencyMhz >= 5925 -> "6 GHz"
    frequencyMhz >= 5000 -> "5 GHz"
    else -> "2.4 GHz"
}

// Texts of the yellow warnings.
private const val LOCATION_OFF = "Location is off. Android returns no Wi-Fi networks while it is."
private const val NO_PERMISSION = "Aegis needs the precise location permission: Android shows Wi-Fi networks only to apps that have it."

/** Has the user allowed precise location? */
private fun hasLocationPermission(context: Context) =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

/** Is location turned on in the phone's settings? */
private fun isLocationOn(context: Context) =
    context.getSystemService(LocationManager::class.java).isLocationEnabled
