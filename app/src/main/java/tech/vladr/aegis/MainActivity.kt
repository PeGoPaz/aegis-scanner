package tech.vladr.aegis

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import tech.vladr.aegis.ui.AegisApp
import tech.vladr.aegis.ui.theme.AegisTheme

/** The one activity behind the main screens. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Draw behind the status and navigation bars; the screens keep clear of them themselves.
        enableEdgeToEdge()
        // Show the Compose UI, wrapped in the app's dark theme.
        setContent {
            AegisTheme {
                // AegisApp holds the bottom bar and the four main screens.
                AegisApp()
            }
        }
    }
}
