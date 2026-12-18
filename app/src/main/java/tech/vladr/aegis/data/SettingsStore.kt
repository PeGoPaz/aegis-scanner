package tech.vladr.aegis.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import tech.vladr.aegis.detection.Sensitivity
import tech.vladr.aegis.scan.TripEvery

/** Your choices on the Settings screen. */
data class Settings(
    /** List networks that hide their name. */
    val showHiddenNetworks: Boolean = true,
    /** Save a scan even when the phone had no location fix; it then has no place on the map. */
    val saveWithoutLocation: Boolean = true,
    /** Raise alerts for open and WEP networks. */
    val unsafeNetworkAlerts: Boolean = true,
    /** Show a notification when a device starts following you, not only an alert in the app. */
    val followingNotifications: Boolean = true,
    /** How readily a device counts as following you. */
    val followingSensitivity: Sensitivity = Sensitivity.NORMAL,
    /** How often Trip mode scans while you walk. */
    val tripEvery: TripEvery = TripEvery.ONE_MINUTE,
)

// One DataStore file called "settings" for the whole app.
private val Context.dataStore by preferencesDataStore(name = "settings")

/** Where the settings come from: the DataStore file, or fixed values in tests. */
interface SettingsSource {
    val settings: Flow<Settings>
}

/** The settings, kept with Jetpack DataStore. */
class SettingsStore(private val context: Context) : SettingsSource {
    // The names the values are saved under.
    private object Keys {
        val showHidden = booleanPreferencesKey("show_hidden_networks")
        val saveWithoutLocation = booleanPreferencesKey("save_without_location")
        val unsafeAlerts = booleanPreferencesKey("unsafe_network_alerts")
        val followingNotifications = booleanPreferencesKey("following_notifications")
        val sensitivity = stringPreferencesKey("following_sensitivity")
        val tripEvery = stringPreferencesKey("trip_every")
    }

    // Read every key; a key never set gets its default.
    override val settings: Flow<Settings> = context.dataStore.data.map { prefs ->
        val defaults = Settings()
        Settings(
            showHiddenNetworks = prefs[Keys.showHidden] ?: defaults.showHiddenNetworks,
            saveWithoutLocation = prefs[Keys.saveWithoutLocation] ?: defaults.saveWithoutLocation,
            unsafeNetworkAlerts = prefs[Keys.unsafeAlerts] ?: defaults.unsafeNetworkAlerts,
            followingNotifications = prefs[Keys.followingNotifications] ?: defaults.followingNotifications,
            // Stored by name; a name a later version no longer knows falls back to the default.
            followingSensitivity = Sensitivity.entries.find { it.name == prefs[Keys.sensitivity] } ?: defaults.followingSensitivity,
            tripEvery = TripEvery.entries.find { it.name == prefs[Keys.tripEvery] } ?: defaults.tripEvery,
        )
    }

    suspend fun setShowHiddenNetworks(value: Boolean) = set(Keys.showHidden, value)
    suspend fun setSaveWithoutLocation(value: Boolean) = set(Keys.saveWithoutLocation, value)
    suspend fun setUnsafeNetworkAlerts(value: Boolean) = set(Keys.unsafeAlerts, value)
    suspend fun setFollowingNotifications(value: Boolean) = set(Keys.followingNotifications, value)

    suspend fun setFollowingSensitivity(value: Sensitivity) {
        context.dataStore.edit { it[Keys.sensitivity] = value.name }
    }

    suspend fun setTripEvery(value: TripEvery) {
        context.dataStore.edit { it[Keys.tripEvery] = value.name }
    }

    private suspend fun set(key: Preferences.Key<Boolean>, value: Boolean) {
        context.dataStore.edit { it[key] = value }
    }
}
