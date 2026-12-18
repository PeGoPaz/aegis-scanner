package tech.vladr.aegis.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings

// Implicit intents: they say what should be done, not which app does it.

/** Opens Android's Wi-Fi settings, where you can leave or forget a network. */
fun openWifiSettings(context: Context) {
    try {
        // We only say what we want; Android finds the Settings app itself.
        context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
    } catch (_: ActivityNotFoundException) {
        // A phone without that screen (some TVs, car units): the general settings will do.
        context.startActivity(Intent(Settings.ACTION_SETTINGS))
    }
}

/** Offers a text to any app that can send it: messages, email, notes. */
fun shareText(context: Context, subject: String, text: String) {
    // ACTION_SEND with plain text: Gmail, WhatsApp, Notes and others can take it.
    val send = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_SUBJECT, subject)
        .putExtra(Intent.EXTRA_TEXT, text)
    // The chooser lets the user pick the app every time.
    context.startActivity(Intent.createChooser(send, "Share report"))
}
