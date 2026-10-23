package app.ora.data

import app.ora.core.Categories
import app.ora.core.Category
import app.ora.core.DayWindow
import app.ora.core.Session
import app.ora.core.clipTo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.time.ZoneId

/**
 * Sessions for any time range. Today always comes live from Android; finished days are
 * read once and kept in Room, because Android drops detailed events after a few days.
 */
class UsageRepository(
    private val source: UsageSource,
    private val dao: UsageDao,
    private val apps: AppDirectory,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) {
    fun hasAccess() = source.hasAccess()

    suspend fun sessions(from: Long, to: Long): List<Session> = withContext(Dispatchers.IO) {
        val now = clock()
        val z = zone()
        val today = DayWindow.of(now, z)
        val out = ArrayList<Session>()
        var day = DayWindow.of(from, z)
        while (day.start < to) {
            out += if (day.end <= today.start) pastDay(day, now) else source.sessions(day.start, minOf(day.end, now))
            day = DayWindow.of(day.end, z)
        }
        out.clipTo(from, to)
    }

    private suspend fun pastDay(day: DayWindow, now: Long): List<Session> {
        if (dao.isSynced(day.start)) {
            return dao.sessions(day.start, day.end).map { Session(it.packageName, it.start, it.end) }
        }
        val live = source.sessions(day.start, day.end)
        // Only cache once we can read usage at all, otherwise we'd freeze an empty day forever.
        if (source.hasAccess() && now - day.end > SETTLE_MS) {
            dao.replaceDay(day.start, day.end, live.map { SessionRow(it.packageName, it.start, it.end) })
        }
        return live
    }

    /** Copies recent finished days into the database. Called from the periodic worker. */
    suspend fun syncRecentDays(days: Int = 7) = withContext(Dispatchers.IO) {
        if (!source.hasAccess()) return@withContext
        val z = zone()
        var day = DayWindow.of(clock(), z)
        repeat(days) {
            day = DayWindow.of(day.start - 1, z)
            pastDay(day, clock())
        }
    }

    val overrides: Flow<Map<String, Category>> = dao.overrides().map { list ->
        list.mapNotNull { o -> runCatching { Category.valueOf(o.category) }.getOrNull()?.let { o.packageName to it } }.toMap()
    }

    fun category(pkg: String, overrides: Map<String, Category>): Category =
        Categories.resolve(pkg, apps.declaredCategory(pkg), overrides[pkg])

    suspend fun overridesNow(): Map<String, Category> =
        dao.overridesNow().mapNotNull { o -> runCatching { Category.valueOf(o.category) }.getOrNull()?.let { o.packageName to it } }.toMap()

    suspend fun setCategory(pkg: String, category: Category?) {
        if (category == null) dao.clearOverride(pkg) else dao.setOverride(CategoryOverride(pkg, category.name))
    }

    private companion object {
        // Give Android a little while after midnight to flush the last events of the day.
        const val SETTLE_MS = 30 * 60 * 1000L
    }
}
