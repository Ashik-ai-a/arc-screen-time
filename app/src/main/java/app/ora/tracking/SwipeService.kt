package app.ora.tracking

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import app.ora.BuildConfig
import app.ora.OraApp
import app.ora.core.ScrollSignal
import app.ora.core.SwipeCounter
import app.ora.data.Swipe
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Experimental short-video counter. Android only delivers events from the packages listed in
 * res/xml/swipe_service.xml, and this reads nothing but the geometry of scrolling lists —
 * never text, descriptions or anything the user typed. The decision itself lives in [SwipeCounter].
 */
class SwipeService : AccessibilityService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val counter = SwipeCounter(ShortVideo.packages)
    private val rect = Rect()

    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        if (BuildConfig.DEBUG) {
            Log.v(TAG, "event type=${AccessibilityEvent.eventTypeToString(e.eventType)} pkg=${e.packageName} cls=${e.className} hasSource=${e.source != null}")
        }
        if (e.eventType != AccessibilityEvent.TYPE_VIEW_SCROLLED) return
        val pkg = e.packageName?.toString() ?: return
        val src = e.source ?: return
        val screenH = resources.displayMetrics.heightPixels.coerceAtLeast(1)

        var tallest = 0
        for (i in 0 until src.childCount) {
            val child = src.getChild(i) ?: continue
            child.getBoundsInScreen(rect)
            tallest = maxOf(tallest, rect.height())
        }
        val signal = ScrollSignal(
            packageName = pkg,
            at = System.currentTimeMillis(),
            listKey = "${e.windowId}/${src.viewIdResourceName ?: e.className}",
            index = e.fromIndex,
            pageFraction = tallest.toFloat() / screenH,
        )
        val counted = counter.onScroll(signal)
        if (BuildConfig.DEBUG) {
            Log.d(TAG, "pkg=$pkg list=${signal.listKey} from=${e.fromIndex} to=${e.toIndex} count=${e.itemCount} page=${"%.2f".format(signal.pageFraction)} counted=$counted")
        }
        if (counted) {
            val graph = (application as OraApp).graph
            scope.launch {
                graph.db.swipes().add(Swipe(packageName = pkg, at = signal.at))
                ShortVideo.counted(pkg)
            }
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val TAG = "OraSwipe"
    }
}
