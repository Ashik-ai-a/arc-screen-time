package app.ora.tracking

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.InputMethodManager
import app.ora.OraApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Lets ARC draw its island *above* the status bar — the one place Android lets a pill around the camera
 * receive taps — and tells it the moment the app in front changes, so the icon and time switch at once
 * instead of waiting seconds for Android's usage log.
 *
 * It listens to one event type, "a window came to the front", and keeps only the package name from it.
 * It cannot read the screen (canRetrieveWindowContent is false in res/xml/island_service.xml).
 */
class IslandService : AccessibilityService() {

    /** The app in front, or null for the home screen and ARC itself, and when it came to the front. */
    data class Front(val pkg: String?, val since: Long)

    private val launchers: Set<String> by lazy {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        packageManager.queryIntentActivities(home, 0).map { it.activityInfo.packageName }.toSet()
    }

    /** Windows that pop over an app without replacing it: the shade, the keyboard, volume, ARC's island. */
    private val passing: Set<String> by lazy {
        val keyboards = getSystemService(InputMethodManager::class.java)?.enabledInputMethodList?.map { it.packageName }.orEmpty()
        keyboards.toSet() + setOf("com.android.systemui", "android")
    }

    override fun onServiceConnected() {
        instance = this
        super.onServiceConnected()
        // Android binds this after a reboot, an update, or ARC being killed. Bring the island straight back
        // rather than waiting for ARC to be opened.
        CoroutineScope(Dispatchers.IO).launch {
            runCatching {
                val graph = (application as OraApp).graph
                val s = graph.settings.now()
                if (s.runs && graph.usageSource.hasAccess()) LiveSessionService.start(this@IslandService)
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg in passing) return
        val app = when {
            pkg in launchers -> null
            // ARC's own screens count as "no app" (the island shows the day's total there); its island
            // window and anything else of ARC's pass by.
            pkg == packageName -> if (event.className?.toString() == "app.ora.MainActivity") null else return
            else -> pkg
        }
        if (_front.value?.pkg != app || _front.value == null) _front.value = Front(app, System.currentTimeMillis())
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        if (instance === this) instance = null
        _front.value = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        _front.value = null
        super.onDestroy()
    }

    companion object {
        @Volatile
        var instance: IslandService? = null
            private set

        private val _front = MutableStateFlow<Front?>(null)

        /** Null until the service is on and has seen a window change. */
        val front: StateFlow<Front?> = _front.asStateFlow()
    }
}
