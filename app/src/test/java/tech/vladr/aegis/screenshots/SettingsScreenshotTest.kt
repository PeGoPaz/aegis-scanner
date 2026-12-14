package tech.vladr.aegis.screenshots

import android.content.Context
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tech.vladr.aegis.data.AegisDatabase
import tech.vladr.aegis.data.AegisRepository
import tech.vladr.aegis.data.DeviceStatus
import tech.vladr.aegis.data.SettingsStore
import tech.vladr.aegis.ui.settings.SettingsScreen
import tech.vladr.aegis.ui.settings.SettingsViewModel
import tech.vladr.aegis.ui.settings.TrustedDevicesScreen
import tech.vladr.aegis.ui.settings.TrustedDevicesViewModel

/** Settings and Trusted Devices, with the real settings store and an in-memory database. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class SettingsScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: AegisDatabase
    private lateinit var repository: AegisRepository

    @Before
    fun open() {
        fixLocale()
        db = Room.inMemoryDatabaseBuilder(context, AegisDatabase::class.java).build()
        repository = AegisRepository(db)
    }

    @After
    fun close() = db.close()

    @Test
    fun settings() {
        val viewModel = SettingsViewModel(SettingsStore(context), repository)
        compose.setContent { Screen { SettingsScreen(onTrustedDevices = {}, viewModel = viewModel) } }
        compose.waitUntilAtLeastOneExists(hasText("Following sensitivity"), timeoutMillis = 5_000)
        compose.onRoot().captureRoboImage("$SCREENSHOTS/settings.png")
    }

    @Test
    fun tripModeChoice() {
        val viewModel = SettingsViewModel(SettingsStore(context), repository)
        compose.setContent { Screen { SettingsScreen(onTrustedDevices = {}, viewModel = viewModel) } }
        compose.waitUntilAtLeastOneExists(hasText("Trip mode scans"), timeoutMillis = 5_000)
        compose.onNodeWithText("Trip mode scans").performScrollTo()
        compose.onRoot().captureRoboImage("$SCREENSHOTS/settings-trip.png")
    }

    @Test
    fun trustedDevices() {
        runBlocking {
            // Made-up addresses: a phone's own hotspot, earbuds and the home router.
            repository.addOwnDevice("da:5e:60:00:00:04", "My phone's hotspot", DeviceStatus.TRUSTED, time = EVENING)
            repository.addOwnDevice("c4:11:22:33:44:55", "Earbuds", DeviceStatus.TRUSTED, time = EVENING)
            repository.addOwnDevice("a4:5e:60:00:00:03", "Home router", DeviceStatus.HOME, time = EVENING)
        }
        val viewModel = TrustedDevicesViewModel(repository) { EVENING }
        compose.setContent { Screen { TrustedDevicesScreen(onBack = {}, viewModel = viewModel) } }
        compose.waitUntilAtLeastOneExists(hasText("Earbuds"), timeoutMillis = 5_000)
        compose.onRoot().captureRoboImage("$SCREENSHOTS/trusted-devices.png")
    }
}
