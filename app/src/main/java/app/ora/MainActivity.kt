package app.ora

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Notifications.ensureChannels(this)
        setContent {
            val settings: Settings? by graph.settings.settings.collectAsStateWithLifecycle(initialValue = null)
            OraTheme(settings?.theme ?: ThemeMode.SYSTEM) {
                Box(Modifier.fillMaxSize().background(Ora.colors.bg)) {
                    when {
                        settings == null -> Unit // first frame, before DataStore answers
                        !settings!!.onboarded -> Onboarding(graph)
                        else -> MainScreen(graph)
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // If the system killed the indicator (battery saver, force stop), opening ORA brings it back.
        lifecycleScope.launch {
            val s = graph.settings.now()
            if (s.indicatorOn && !s.paused && graph.usageSource.hasAccess()) LiveSessionService.start(this@MainActivity)
        }
    }
}
