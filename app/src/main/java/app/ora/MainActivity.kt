package app.ora

import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import app.ora.data.Settings
import app.ora.data.ThemeMode
import app.ora.tracking.LiveSessionService
import app.ora.tracking.Notifications
import app.ora.ui.MainScreen
import app.ora.ui.onboarding.Onboarding
import app.ora.ui.theme.Ora
import app.ora.ui.theme.OraTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val graph get() = (application as OraApp).graph

    // A screen to open straight away, when ARC is opened from the limit wall.
    private var route by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        preferHighestRefreshRate()
        Notifications.ensureChannels(this)
        route = intent.getStringExtra(ROUTE)
        setContent {
            val settings: Settings? by graph.settings.settings.collectAsStateWithLifecycle(initialValue = null)
            OraTheme(settings?.theme ?: ThemeMode.SYSTEM) {
                // ARC's theme can differ from the system's, so the bar icons follow ours.
                val dark = Ora.colors.dark
                DisposableEffect(dark) {
                    val style = if (dark) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    }
                    enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                    onDispose { }
                }
                Box(Modifier.fillMaxSize().background(Ora.colors.bg)) {
                    when {
                        settings == null -> Unit // first frame, before DataStore answers
                        !settings!!.onboarded -> Onboarding(graph)
                        else -> MainScreen(graph, route) { route = null }
                    }
                }
            }
        }
    }

    /**
     * Some phones keep apps at 60 Hz unless they ask. Pick the fastest mode at the current
     * resolution — 90 or 120 Hz where the panel supports it; 60 Hz screens stay at 60.
     * Variable-refresh panels still drop the rate on static screens to save battery.
     */
    private fun preferHighestRefreshRate() {
        val d = (if (Build.VERSION.SDK_INT >= 30) display else @Suppress("DEPRECATION") windowManager.defaultDisplay) ?: return
        val current = d.mode
        val best = d.supportedModes
            .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
            .maxByOrNull { it.refreshRate } ?: return
        window.attributes = window.attributes.apply { preferredDisplayModeId = best.modeId }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(ROUTE)?.let { route = it }
    }

    override fun onResume() {
        super.onResume()
        // If the system killed the indicator (battery saver, force stop), opening ARC brings it back.
        lifecycleScope.launch {
            val s = graph.settings.now()
            if (s.runs && graph.usageSource.hasAccess()) LiveSessionService.start(this@MainActivity)
        }
    }

    companion object {
        const val ROUTE = "route"
    }
}
