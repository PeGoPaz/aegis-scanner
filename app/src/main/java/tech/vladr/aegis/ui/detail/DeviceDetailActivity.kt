package tech.vladr.aegis.ui.detail

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import tech.vladr.aegis.ui.theme.AegisTheme

/** The page of one device. */
class DeviceDetailActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Which device to show, from the intent that opened this activity.
        val deviceId = intent.getLongExtra(EXTRA_DEVICE_ID, -1)
        // No id: nothing to show, so close.
        if (deviceId < 0) {
            finish()
            return
        }
        setContent {
            AegisTheme {
                // The ViewModel gets the id through its factory.
                DeviceDetailScreen(
                    viewModel = viewModel(factory = DeviceDetailViewModel.factory(deviceId)),
                    onBack = ::finish,
                )
            }
        }
    }

    companion object {
        // The key the device id is stored under in the intent.
        private const val EXTRA_DEVICE_ID = "tech.vladr.aegis.DEVICE_ID"

        /** The explicit intent that opens a device's page. */
        fun intent(context: Context, deviceId: Long): Intent =
            Intent(context, DeviceDetailActivity::class.java).putExtra(EXTRA_DEVICE_ID, deviceId)
    }
}
