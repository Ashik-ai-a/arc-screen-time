package app.ora.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import app.ora.ui.guide.GuideScreen
import app.ora.ui.guide.SetupBanner
import app.ora.ui.limits.LimitsScreen
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.ora.AppGraph
import app.ora.core.PeriodKind
import app.ora.ui.analytics.AnalyticsScreen
import app.ora.ui.analytics.AnalyticsViewModel
import app.ora.ui.analytics.AppDetailScreen
import app.ora.ui.growth.GrowthScreen
import app.ora.ui.growth.GrowthViewModel
import app.ora.ui.profile.ProfileScreen
import app.ora.ui.theme.Ora
import app.ora.ui.theme.Type
import app.ora.ui.today.TodayScreen
import app.ora.ui.today.TodayViewModel

private val tabs = listOf("today" to "Today", "analytics" to "Analytics", "growth" to "Growth", "profile" to "Profile")

@Composable
fun MainScreen(graph: AppGraph, open: String? = null, onOpened: () -> Unit = {}) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route

    fun go(r: String) = nav.navigate(r) {
        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }

    LaunchedEffect(open) {
        if (open != null) {
            nav.navigate(open) { launchSingleTop = true }
            onOpened()
        }
    }

    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
        Box(Modifier.weight(1f)) {
            NavHost(nav, startDestination = "today") {
                composable("today") {
                    val vm = viewModel { TodayViewModel(graph) }
                    TodayScreen(
                        vm,
                        onOpenApp = { nav.navigate("app/$it/DAY/0") },
                        onOpenGrowth = { go("growth") },
                        onOpenLimits = { nav.navigate("limits") { launchSingleTop = true } },
                        banner = { SetupBanner(graph) { nav.navigate("guide") { launchSingleTop = true } } },
                    )
                }
                composable("analytics") {
                    val vm = viewModel { AnalyticsViewModel(graph) }
                    AnalyticsScreen(vm) { pkg, kind, offset -> nav.navigate("app/$pkg/${kind.name}/$offset") }
                }
                composable("growth") {
                    val vm = viewModel { GrowthViewModel(graph) }
                    GrowthScreen(vm)
                }
                composable("profile") {
                    ProfileScreen(
                        graph,
                        onOpenLimits = { nav.navigate("limits") { launchSingleTop = true } },
                        onOpenGuide = { nav.navigate("guide") { launchSingleTop = true } },
                    )
                }
                composable("limits") { LimitsScreen(graph, onBack = { nav.popBackStack() }, onOpenGuide = { nav.navigate("guide") { launchSingleTop = true } }) }
                composable("guide") { GuideScreen(graph, onBack = { nav.popBackStack() }) }
                composable(
                    "app/{pkg}/{kind}/{offset}",
                    arguments = listOf(
                        navArgument("pkg") { type = NavType.StringType },
                        navArgument("kind") { type = NavType.StringType },
                        navArgument("offset") { type = NavType.IntType },
                    ),
                ) { e ->
                    val a = e.arguments!!
                    AppDetailScreen(
                        graph,
                        pkg = a.getString("pkg")!!,
                        kind = PeriodKind.valueOf(a.getString("kind")!!),
                        offset = a.getInt("offset"),
                        onBack = { nav.popBackStack() },
                    )
                }
            }
        }
        TabBar(current = route, onSelect = ::go)
    }
}

@Composable
private fun TabBar(current: String?, onSelect: (String) -> Unit) {
    val c = Ora.colors
    Column(Modifier.fillMaxWidth().background(c.bg)) {
        Hairline()
        Row(
            Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            tabs.forEach { (route, label) ->
                val on = current == route || (route == "analytics" && current?.startsWith("app/") == true)
                Column(
                    Modifier
                        .weight(1f)
                        .heightIn(min = 56.dp)
                        .clickable(role = Role.Tab) { onSelect(route) }
                        .semantics { selected = on }
                        .padding(vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(label, style = if (on) Type.small.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium) else Type.small, color = if (on) c.ink else c.muted)
                    Spacer(Modifier.height(5.dp))
                    Box(Modifier.size(4.dp).clip(CircleShape).background(if (on) c.accent else Color.Transparent))
                }
            }
        }
    }
}
