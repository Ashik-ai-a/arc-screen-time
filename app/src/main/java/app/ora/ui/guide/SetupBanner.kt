package app.ora.ui.guide

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ora.AppGraph
import app.ora.data.Settings
import app.ora.tracking.Notifications
import app.ora.ui.island.islandServiceEnabled
import app.ora.ui.island.overlayAllowed
import app.ora.ui.theme.Ora
import app.ora.ui.theme.Type

/**
 * A card at the top of Today while something ARC needs for what the user turned on is still off, so the
 * set-up guide can't be missed. Gone as soon as everything is on.
 */
@Composable
fun SetupBanner(graph: AppGraph, onOpen: () -> Unit) {
    val context = LocalContext.current
    val s by graph.settings.settings.collectAsStateWithLifecycle(Settings(onboarded = true))
    var missing by remember { mutableIntStateOf(0) }

    LifecycleResumeEffect(s) {
        val island = islandServiceEnabled(context)
        val overlay = overlayAllowed(context)
        missing = listOf(
            !graph.usageSource.hasAccess(),
            !Notifications.canPost(context),
            s.islandOn && !island,
            (s.islandOn && !island && !overlay) || (s.liquidOn && s.limits.isNotEmpty() && !overlay && !island),
            Build.VERSION.SDK_INT >= 36 && !s.islandOn && !Notifications.canPromote(context),
        ).count { it }
        onPauseOrDispose { }
    }

    if (missing == 0) return
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 20.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Ora.colors.accent)
            .clickable(role = Role.Button, onClick = onOpen)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Finish setting up ARC", style = Type.bodyStrong, color = Ora.colors.onAccent)
            Text(
                if (missing == 1) "1 switch left · step by step, with pictures" else "$missing switches left · step by step, with pictures",
                style = Type.small, color = Ora.colors.onAccent,
            )
        }
        Text("›", style = Type.heading, color = Ora.colors.onAccent)
    }
}
