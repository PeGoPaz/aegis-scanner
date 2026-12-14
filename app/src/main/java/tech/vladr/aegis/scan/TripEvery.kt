package tech.vladr.aegis.scan

/** How often Trip mode scans while you walk, chosen in Settings. */
enum class TripEvery(val label: String, val words: String, val explanation: String, val ms: Long) {
    // Android allows four Wi-Fi scans per two minutes, so one a minute is the most.
    ONE_MINUTE("1 min", "every minute", "A scan every minute while you walk. Finds the most, uses the most battery.", 60_000L),
    TWO_MINUTES("2 min", "every two minutes", "A scan every two minutes while you walk.", 120_000L),
    FIVE_MINUTES("5 min", "every five minutes", "A scan every five minutes while you walk. Saves battery, can miss a device that passes by.", 300_000L),
}
