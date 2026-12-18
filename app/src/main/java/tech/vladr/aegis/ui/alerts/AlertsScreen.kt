package tech.vladr.aegis.ui.alerts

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
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import java.text.DateFormat
import java.util.Date
import tech.vladr.aegis.data.AlertWithDevice
import tech.vladr.aegis.data.Security
import tech.vladr.aegis.data.AlertKind
import tech.vladr.aegis.detection.followingReason
import tech.vladr.aegis.detection.unsafeReason
import tech.vladr.aegis.ui.components.EmptyState
import tech.vladr.aegis.ui.openWifiSettings
import tech.vladr.aegis.ui.components.ScreenTitle
import tech.vladr.aegis.ui.components.Tag
import tech.vladr.aegis.ui.theme.Suspicious
import tech.vladr.aegis.ui.theme.Warning

/** Warnings about unsafe networks seen nearby and devices that move with you, newest first. */
@Composable
fun AlertsScreen(onDeviceClick: (Long) -> Unit = {}, viewModel: AlertsViewModel = viewModel(factory = AlertsViewModel.Factory)) {
    // null while loading, then the list of alerts.
    val alerts by viewModel.alerts.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        // Title and how many alerts there are.
        ScreenTitle("Alerts", subtitle = alerts?.let { if (it.isEmpty()) "Nothing to worry about" else "${it.size} to look at" })
        // Still loading: show nothing yet.
        val list = alerts ?: return@Column
        // No alerts: a grey hint.
        if (list.isEmpty()) {
            EmptyState("No alerts. Open and WEP networks you pass, and devices that keep turning up where you go, will be listed here.")
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(horizontal = 16.dp)) {
                // One card per alert, newest first.
                items(list, key = { it.alert.id }) { alert ->
                    AlertCard(alert, onOpen = { onDeviceClick(alert.alert.deviceId) }, onDismiss = { viewModel.dismiss(alert.alert.id) })
                }
            }
        }
    }
}

/** One alert as a card: icon, name, tag, the reason and the buttons. */
@Composable
private fun AlertCard(alert: AlertWithDevice, onOpen: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    // Two kinds: a device following you, or an unsafe network.
    val following = alert.alert.kind == AlertKind.FOLLOWING
    // Red for following and WEP, yellow for open networks.
    val color = if (following || alert.deviceSecurity == Security.WEP) Suspicious else Warning
    Column(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp))
            // Tap the card to open the device's page.
            .clickable(onClick = onOpen)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // Warning icon in a tinted square.
            Box(Modifier.size(40.dp).background(color.copy(alpha = 0.15f), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Warning, contentDescription = null, tint = color)
            }
            Column(Modifier.weight(1f)) {
                // Device name, then its address and when the alert was raised.
                Text(alert.displayName, style = MaterialTheme.typography.titleMedium)
                Text(
                    "${alert.deviceAddress.uppercase()} · seen ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(alert.alert.createdAt))}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // FOLLOWING, WEP or OPEN.
            Tag(
                when {
                    following -> "FOLLOWING"
                    alert.deviceSecurity == Security.WEP -> "WEP"
                    else -> "OPEN"
                },
                color,
            )
        }
        Text(
            // The text comes from the detection rules (FollowingRule.kt, UnsafeNetworkRule.kt).
            if (following) followingReason(alert.alert.places, alert.deviceTracker) else unsafeReason(alert.deviceSecurity),
            style = MaterialTheme.typography.bodyMedium,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            // If you are on this network now, Android's Wi-Fi settings are where you leave it.
            if (!following) TextButton(onClick = { openWifiSettings(context) }) { Text("Wi-Fi settings") }
            // Dismiss hides the alert; it stays in the database as dismissed.
            TextButton(onClick = onDismiss) { Text("Dismiss") }
        }
    }
}
