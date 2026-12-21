package app.ora.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.OutputStream

@Serializable
private data class ExportFile(
    val format: String = "ora-export-1",
    val exportedAt: Long,
    val note: String = "Times are Unix milliseconds. Sessions are only those ARC has copied from Android's usage log.",
    val sessions: List<SessionRow>,
    val categoryOverrides: List<CategoryOverride>,
    val goals: List<Goal>,
    val activityLogs: List<ActivityLog>,
    val reflections: List<Reflection>,
    val shortVideoSwipes: List<Swipe> = emptyList(),
    val unlocks: List<Unlock> = emptyList(),
)

object DataExport {
    private val json = Json { prettyPrint = true; encodeDefaults = true }

    suspend fun write(db: OraDatabase, out: OutputStream) {
        val file = ExportFile(
            exportedAt = System.currentTimeMillis(),
            sessions = db.usage().allSessions(),
            categoryOverrides = db.usage().overridesNow(),
            goals = db.growth().allGoals(),
            activityLogs = db.growth().allLogs(),
            reflections = db.growth().allReflections(),
            shortVideoSwipes = db.swipes().all(),
            unlocks = db.unlocks().all(),
        )
        out.bufferedWriter().use { it.write(json.encodeToString(ExportFile.serializer(), file)) }
    }
}
