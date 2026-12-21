package app.ora.ui.guide

import android.os.Build

/**
 * Where each switch lives on the big Android brands. Every button in the guide opens the right page by
 * itself; these paths are for when a phone opens somewhere else, or the user wants to find it by hand.
 * Menu names move a little between versions, so each brand also gets the Settings search word.
 */
enum class PhoneBrand(
    val label: String,
    val usage: String,
    val accessibility: String,
    val overlay: String,
    val battery: String,
    /** A second "keep running" switch some brands add on top of battery. */
    val autostart: String?,
    val island: String,
) {
    PIXEL(
        "Pixel / stock Android",
        usage = "Settings → Apps → Special app access → Usage access → ARC",
        accessibility = "Settings → Accessibility → Downloaded apps → ARC island",
        overlay = "Settings → Apps → Special app access → Display over other apps → ARC",
        battery = "App info → App battery usage → Unrestricted",
        autostart = null,
        island = "Android 16: ARC's notification settings → Live updates on.",
    ),
    SAMSUNG(
        "Samsung (One UI)",
        usage = "Settings → Apps → ⋮ → Special access → Usage data access → ARC",
        accessibility = "Settings → Accessibility → Installed apps → ARC island",
        overlay = "Settings → Apps → ⋮ → Special access → Appear on top → ARC",
        battery = "App info → Battery → Unrestricted. Also Settings → Battery → Background usage limits: keep ARC off the Sleeping lists.",
        autostart = null,
        island = "Samsung shows ARC's live notification as a Now Bar / status-bar chip on One UI 7 and later.",
    ),
    XIAOMI(
        "Xiaomi / Redmi / POCO",
        usage = "Settings → Privacy protection (or Passwords & security → Privacy) → Special permissions → Usage access → ARC",
        accessibility = "Settings → Additional settings → Accessibility → Downloaded apps → ARC island",
        overlay = "App info → Other permissions → Display pop-up windows → Always allow. Also turn on “Display pop-up windows while running in the background”.",
        battery = "App info → Battery saver → No restrictions",
        autostart = "App info → Autostart. Then open Recents and pull ARC down to lock it.",
        island = "HyperOS shows ARC's live time in the status bar.",
    ),
    ONEPLUS(
        "OnePlus / OPPO / realme",
        usage = "Settings → Apps → Special app access → Usage access → ARC",
        accessibility = "Settings → Additional settings → Accessibility → Downloaded apps → ARC island (OxygenOS 15: Settings → Accessibility & convenience → Accessibility)",
        overlay = "Settings → Apps → Special app access → Display over other apps → ARC",
        battery = "App info → Battery usage → Allow background activity. Also turn Optimise battery use off.",
        autostart = "App info → Allow auto launch",
        island = "Settings → Notifications & Quick Settings → Live Alerts → ARC on.",
    ),
    VIVO(
        "vivo / iQOO",
        usage = "Settings → Apps → Special access → Usage access → ARC",
        accessibility = "Settings → Shortcuts & accessibility → Accessibility → Downloaded services → ARC island",
        overlay = "Settings → Apps → Special access → Display over other apps → ARC",
        battery = "Settings → Battery → Background power consumption management → ARC → Allow",
        autostart = "Settings → Apps → Autostart (or i Manager → App manager → Autostart) → ARC",
        island = "OriginOS shows ARC's live time as an Origin Island / status-bar chip.",
    ),
    MOTOROLA(
        "Motorola / Nothing / others",
        usage = "Settings → Apps → Special app access → Usage access → ARC",
        accessibility = "Settings → Accessibility → Downloaded apps (or Installed services) → ARC island",
        overlay = "Settings → Apps → Special app access → Display over other apps → ARC",
        battery = "App info → App battery usage → Unrestricted",
        autostart = null,
        island = "Android 16: ARC's notification settings → Live updates on.",
    ),
    ;

    companion object {
        fun ofThisPhone(): PhoneBrand {
            val m = (Build.MANUFACTURER + " " + Build.BRAND).lowercase()
            return when {
                "samsung" in m -> SAMSUNG
                listOf("xiaomi", "redmi", "poco").any { it in m } -> XIAOMI
                listOf("oneplus", "oppo", "realme").any { it in m } -> ONEPLUS
                listOf("vivo", "iqoo").any { it in m } -> VIVO
                "google" in m -> PIXEL
                else -> MOTOROLA
            }
        }
    }
}
