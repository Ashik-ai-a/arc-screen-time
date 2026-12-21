package app.ora.tracking

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationManagerCompat
import app.ora.core.LiveItems
import app.ora.core.NoticeShape
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Optional: with "Notification access" on, ARC knows when another app has something live in the phone's
 * own island — music, a call, navigation, a timer, an Android 16 Live Update — and steps aside for it.
 *
 * Android hands a listener whole notifications. This one looks only at each notification's flags and
 * category ([NoticeShape]) and keeps the package name of the live ones. It never reads, stores or sends the
 * title, text, pictures or anything else.
 */
class OtherIslands : NotificationListenerService() {

    override fun onListenerConnected() = refresh()

    override fun onNotificationPosted(sbn: StatusBarNotification?) = refresh()

    override fun onNotificationRemoved(sbn: StatusBarNotification?) = refresh()

    override fun onListenerDisconnected() {
        _live.value = emptySet()
    }

    private fun refresh() {
        val all = runCatching { activeNotifications }.getOrNull() ?: return
        _live.value = all.filter { it.packageName != packageName && LiveItems.isLive(shape(it.notification)) }
            .map { it.packageName }
            .toSet()
    }

    private fun shape(n: Notification) = NoticeShape(
        ongoing = n.flags and Notification.FLAG_ONGOING_EVENT != 0,
        foregroundService = n.flags and Notification.FLAG_FOREGROUND_SERVICE != 0,
        category = n.category,
        hasMediaSession = n.extras?.containsKey(Notification.EXTRA_MEDIA_SESSION) == true,
        usesChronometer = n.extras?.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER) == true,
        promoted = Build.VERSION.SDK_INT >= 36 && n.flags and Notification.FLAG_PROMOTED_ONGOING != 0,
    )

    companion object {
        private val _live = MutableStateFlow<Set<String>>(emptySet())

        /** Apps with something live in the phone's island right now. Empty when notification access is off. */
        val live: StateFlow<Set<String>> = _live.asStateFlow()

        fun enabled(context: Context): Boolean =
            context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)

        fun component(context: Context) = ComponentName(context, OtherIslands::class.java)
    }
}
