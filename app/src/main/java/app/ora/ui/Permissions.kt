package app.ora.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.net.toUri
import app.ora.tracking.OtherIslands

/**
 * Usage access can't be requested with a dialog — the user has to flip it in Settings.
 * Some devices honour a package URI and jump straight to ARC's row; others don't, so fall back.
 */
fun openUsageAccessSettings(context: Context) {
    val direct = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, "package:${context.packageName}".toUri())
    val list = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
    try {
        context.startActivity(direct)
    } catch (_: ActivityNotFoundException) {
        try {
            context.startActivity(list)
        } catch (_: ActivityNotFoundException) {
            context.startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }
}

fun openNotificationSettings(context: Context) {
    val i = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    runCatching { context.startActivity(i) }
}

fun openOverlaySettings(context: Context) {
    val i = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:${context.packageName}".toUri())
    runCatching { context.startActivity(i) }.onFailure { runCatching { context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)) } }
}

/** Straight to ARC's notification-access switch where Android allows it, else the list. */
fun openNotificationAccessSettings(context: Context) {
    if (Build.VERSION.SDK_INT >= 30) {
        val i = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, OtherIslands.component(context).flattenToString())
        if (runCatching { context.startActivity(i) }.isSuccess) return
    }
    runCatching { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
}

/** Android doesn't let apps deep-link to their own accessibility toggle everywhere, so open the list. */
fun openAccessibilitySettings(context: Context) {
    runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
}

/** Where "Allow restricted settings" lives for apps installed from a file. */
fun openAppInfo(context: Context) {
    val i = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())
    runCatching { context.startActivity(i) }
}
