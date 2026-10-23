package app.ora.tracking

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

/**
 * Exists only so ORA can draw its island *above* the status bar, which is the one place Android
 * lets a pill around the camera receive taps. It subscribes to no events and cannot read the
 * screen (see res/xml/island_service.xml) — onAccessibilityEvent never fires.
 */
class IslandService : AccessibilityService() {

    override fun onServiceConnected() {
        instance = this
        super.onServiceConnected()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (instance === this) instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    companion object {
        @Volatile
        var instance: IslandService? = null
            private set
    }
}
