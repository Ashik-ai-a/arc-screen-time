package app.ora.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.ora.core.Category
import app.ora.core.IslandStyle
import app.ora.core.QuietHours
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.LocalTime

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class Settings(
    val onboarded: Boolean = false,
    val focus: Set<String> = emptySet(),
    val indicatorOn: Boolean = false,
    val checkInMinutes: Int = 20, // 0 = no check-ins
    val watched: Set<Category> = setOf(Category.SOCIAL, Category.VIDEO),
    val quietOn: Boolean = true,
    val quietFrom: LocalTime = LocalTime.of(22, 30),
    val quietTo: LocalTime = LocalTime.of(7, 0),
    val headsUp: Boolean = false,
    val paused: Boolean = false,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val timerGoalId: Long? = null,
    val timerStartedAt: Long? = null,
    val reclaimFor: String? = null,
    val islandOn: Boolean = false,
    val islandStyle: IslandStyle = IslandStyle.TIME,
) {
    val quietHours: QuietHours? get() = if (quietOn) QuietHours(quietFrom, quietTo) else null
}

private val Context.store by preferencesDataStore("settings")

class SettingsStore(private val context: Context) {

    private object K {
        val onboarded = booleanPreferencesKey("onboarded")
        val focus = stringSetPreferencesKey("focus")
        val indicatorOn = booleanPreferencesKey("indicator_on")
        val checkIn = intPreferencesKey("check_in_minutes")
        val watched = stringSetPreferencesKey("watched")
        val quietOn = booleanPreferencesKey("quiet_on")
        val quietFrom = intPreferencesKey("quiet_from")
        val quietTo = intPreferencesKey("quiet_to")
        val headsUp = booleanPreferencesKey("heads_up")
        val paused = booleanPreferencesKey("paused")
        val theme = stringPreferencesKey("theme")
        val timerGoal = longPreferencesKey("timer_goal")
        val timerStart = longPreferencesKey("timer_start")
        val reclaimFor = stringPreferencesKey("reclaim_for")
        val islandOn = booleanPreferencesKey("island_on")
        val islandStyle = stringPreferencesKey("island_style")
    }

    val settings: Flow<Settings> = context.store.data.map(::read)

    suspend fun now(): Settings = settings.first()

    private fun read(p: Preferences): Settings {
        val d = Settings()
        return Settings(
            onboarded = p[K.onboarded] ?: d.onboarded,
            focus = p[K.focus] ?: d.focus,
            indicatorOn = p[K.indicatorOn] ?: d.indicatorOn,
            checkInMinutes = p[K.checkIn] ?: d.checkInMinutes,
            watched = p[K.watched]?.mapNotNull { runCatching { Category.valueOf(it) }.getOrNull() }?.toSet() ?: d.watched,
            quietOn = p[K.quietOn] ?: d.quietOn,
            quietFrom = p[K.quietFrom]?.let { LocalTime.ofSecondOfDay(it * 60L) } ?: d.quietFrom,
            quietTo = p[K.quietTo]?.let { LocalTime.ofSecondOfDay(it * 60L) } ?: d.quietTo,
            headsUp = p[K.headsUp] ?: d.headsUp,
            paused = p[K.paused] ?: d.paused,
            theme = p[K.theme]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: d.theme,
            timerGoalId = p[K.timerGoal],
            timerStartedAt = p[K.timerStart],
            reclaimFor = p[K.reclaimFor],
            islandOn = p[K.islandOn] ?: d.islandOn,
            islandStyle = p[K.islandStyle]?.let { runCatching { IslandStyle.valueOf(it) }.getOrNull() } ?: d.islandStyle,
        )
    }

    suspend fun update(change: (Settings) -> Settings) {
        context.store.edit { p ->
            val s = change(read(p))
            p[K.onboarded] = s.onboarded
            p[K.focus] = s.focus
            p[K.indicatorOn] = s.indicatorOn
            p[K.checkIn] = s.checkInMinutes
            p[K.watched] = s.watched.map { it.name }.toSet()
            p[K.quietOn] = s.quietOn
            p[K.quietFrom] = s.quietFrom.toSecondOfDay() / 60
            p[K.quietTo] = s.quietTo.toSecondOfDay() / 60
            p[K.headsUp] = s.headsUp
            p[K.paused] = s.paused
            p[K.theme] = s.theme.name
            p[K.islandOn] = s.islandOn
            p[K.islandStyle] = s.islandStyle.name
            if (s.reclaimFor != null) p[K.reclaimFor] = s.reclaimFor else p.remove(K.reclaimFor)
            if (s.timerGoalId != null && s.timerStartedAt != null) {
                p[K.timerGoal] = s.timerGoalId
                p[K.timerStart] = s.timerStartedAt
            } else {
                p.remove(K.timerGoal)
                p.remove(K.timerStart)
            }
        }
    }

    suspend fun clear() {
        context.store.edit { it.clear() }
    }
}
