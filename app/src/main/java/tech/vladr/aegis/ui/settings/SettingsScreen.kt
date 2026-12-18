package tech.vladr.aegis.ui.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import tech.vladr.aegis.BuildConfig
import tech.vladr.aegis.detection.Sensitivity
import tech.vladr.aegis.scan.TripEvery
import tech.vladr.aegis.ui.components.ScreenTitle
import tech.vladr.aegis.ui.openWifiSettings
import tech.vladr.aegis.ui.theme.Suspicious

/** How Aegis scans, the way to your own devices, and wiping what it saved. */
@Composable
fun SettingsScreen(onTrustedDevices: () -> Unit, viewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory)) {
    // The current settings, from DataStore.
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    // Is the "Delete everything?" dialog open?
    var confirmDelete by remember { mutableStateOf(false) }
    val context = LocalContext.current
    // Android 13 and later ask before an app may notify.
    val askToNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}

    // Turning notifications on also asks Android for the permission if needed.
    fun setFollowingNotifications(on: Boolean) {
        viewModel.setFollowingNotifications(on)
        if (on && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            askToNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // The list of settings; it scrolls.
    Column(Modifier.verticalScroll(rememberScrollState())) {
        ScreenTitle("Settings")
        // Opens the Trusted devices screen.
        Entry("Trusted devices", "Your own devices and networks, which never trigger alerts", onClick = onTrustedDevices)
        Divider()
        // Each Toggle is a switch that saves its value straight away.
        Toggle("Show hidden networks", "List networks that do not broadcast their name", settings.showHiddenNetworks, viewModel::setShowHiddenNetworks)
        Toggle(
            "Save scans without a location",
            "Keep a scan even when the phone had no GPS fix; it will not be on the map",
            settings.saveWithoutLocation,
            viewModel::setSaveWithoutLocation,
        )
        Toggle("Unsafe network alerts", "Warn about open and WEP networks", settings.unsafeNetworkAlerts, viewModel::setUnsafeNetworkAlerts)
        Toggle(
            "Notify when a device follows you",
            "A notification as well as the alert, so you see it with Aegis closed",
            settings.followingNotifications,
            ::setFollowingNotifications,
        )
        // High, Normal or Low (Sensitivity.kt).
        Chooser("Following sensitivity", Sensitivity.entries, settings.followingSensitivity, { it.label }, { it.explanation }, viewModel::setFollowingSensitivity)
        // 1, 2 or 5 minutes (TripEvery.kt).
        Chooser("Trip mode scans", TripEvery.entries, settings.tripEvery, { it.label }, { it.explanation }, viewModel::setTripEvery)
        // Implicit intent to Android's Wi-Fi settings.
        Entry("Wi-Fi settings", "Android's own: join, leave or forget networks", onClick = { openWifiSettings(context) })
        Divider()
        // In red, and it asks first in a dialog.
        Entry("Delete everything", "Every network, sighting and alert Aegis has saved", color = Suspicious, onClick = { confirmDelete = true })
        Divider()
        // The version number comes from the Gradle build.
        Entry("About", "Aegis ${BuildConfig.VERSION_NAME}. Listens only; everything stays on this phone.")
    }

    // The confirm dialog.
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete everything?") },
            text = { Text("All networks, their history, your trusted devices and alerts are deleted from this phone. This cannot be undone.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; viewModel.deleteEverything() }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

/** A row with a title and a grey line; it can be tapped when onClick is given. */
@Composable
private fun Entry(title: String, detail: String, color: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onBackground, onClick: (() -> Unit)? = null) {
    ListItem(
        headlineContent = { Text(title, color = color) },
        supportingContent = { Text(detail) },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
        modifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
    )
}

/** A row with a switch on the right; tapping the row flips it too. */
@Composable
private fun Toggle(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(detail) },
        trailingContent = { Switch(checked = checked, onCheckedChange = onChange) },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
        modifier = Modifier.clickable { onChange(!checked) },
    )
}

/** One of a few choices as a row of segmented buttons, with what the chosen one does. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> Chooser(title: String, entries: List<T>, current: T, label: (T) -> String, explanation: (T) -> String, onChoose: (T) -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(explanation(current))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    entries.forEachIndexed { index, entry ->
                        SegmentedButton(
                            selected = current == entry,
                            onClick = { onChoose(entry) },
                            shape = SegmentedButtonDefaults.itemShape(index, entries.size),
                            // The app's teal, not Material's default purple.
                            colors = SegmentedButtonDefaults.colors(
                                activeContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                                activeContentColor = MaterialTheme.colorScheme.onBackground,
                            ),
                            label = { Text(label(entry)) },
                        )
                    }
                }
            }
        },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
    )
}

/** A thin line between groups of rows. */
@Composable
private fun Divider() = HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
