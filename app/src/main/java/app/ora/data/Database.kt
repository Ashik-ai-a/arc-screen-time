package app.ora.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

// Android only keeps detailed usage events for a few days, so completed days are copied here.
@Serializable
@Entity(tableName = "sessions", primaryKeys = ["packageName", "start"], indices = [Index("start")])
data class SessionRow(val packageName: String, val start: Long, val end: Long)

@Entity(tableName = "synced_days")
data class SyncedDay(@PrimaryKey val dayStart: Long)

@Serializable
@Entity(tableName = "category_overrides")
data class CategoryOverride(@PrimaryKey val packageName: String, val category: String)

@Serializable
@Entity(tableName = "goals")
data class Goal(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val weekly: Boolean,
    val targetMinutes: Int,
    val nextAction: String = "",
    val createdAt: Long,
    val archived: Boolean = false,
)

@Serializable
@Entity(
    tableName = "activity_logs",
    foreignKeys = [ForeignKey(entity = Goal::class, parentColumns = ["id"], childColumns = ["goalId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("goalId"), Index("start")],
)
data class ActivityLog(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val goalId: Long,
    val start: Long,
    val durationMs: Long,
    val fromTimer: Boolean,
    val note: String = "",
)

@Serializable
@Entity(tableName = "reflections")
data class Reflection(
    @PrimaryKey val dayStart: Long,
    val wentWell: String,
    val changeTomorrow: String,
    val updatedAt: Long,
)

@Dao
interface UsageDao {
    @Query("SELECT * FROM sessions WHERE `end` > :from AND start < :to ORDER BY start")
    suspend fun sessions(from: Long, to: Long): List<SessionRow>

    @Query("SELECT EXISTS(SELECT 1 FROM synced_days WHERE dayStart = :dayStart)")
    suspend fun isSynced(dayStart: Long): Boolean

    @Query("DELETE FROM sessions WHERE start >= :from AND start < :to")
    suspend fun clear(from: Long, to: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(rows: List<SessionRow>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun markSynced(day: SyncedDay)

    @Transaction
    suspend fun replaceDay(dayStart: Long, dayEnd: Long, rows: List<SessionRow>) {
        clear(dayStart, dayEnd)
        insert(rows)
        markSynced(SyncedDay(dayStart))
    }

    @Query("SELECT * FROM category_overrides")
    fun overrides(): Flow<List<CategoryOverride>>

    @Query("SELECT * FROM category_overrides")
    suspend fun overridesNow(): List<CategoryOverride>

    @Upsert
    suspend fun setOverride(o: CategoryOverride)

    @Query("DELETE FROM category_overrides WHERE packageName = :pkg")
    suspend fun clearOverride(pkg: String)

    @Query("SELECT * FROM sessions ORDER BY start")
    suspend fun allSessions(): List<SessionRow>
}

@Dao
interface GrowthDao {
    @Query("SELECT * FROM goals WHERE archived = 0 ORDER BY createdAt")
    fun goals(): Flow<List<Goal>>

    @Query("SELECT * FROM goals ORDER BY createdAt")
    suspend fun allGoals(): List<Goal>

    @Upsert
    suspend fun saveGoal(g: Goal): Long

    @Query("DELETE FROM goals WHERE id = :id")
    suspend fun deleteGoal(id: Long)

    @Query("SELECT * FROM activity_logs WHERE start >= :from ORDER BY start DESC")
    fun logsSince(from: Long): Flow<List<ActivityLog>>

    @Query("SELECT * FROM activity_logs ORDER BY start")
    suspend fun allLogs(): List<ActivityLog>

    @Insert
    suspend fun log(l: ActivityLog)

    @Query("DELETE FROM activity_logs WHERE id = :id")
    suspend fun deleteLog(id: Long)

    @Query("SELECT * FROM reflections WHERE dayStart = :dayStart")
    fun reflection(dayStart: Long): Flow<Reflection?>

    @Query("SELECT * FROM reflections ORDER BY dayStart")
    suspend fun allReflections(): List<Reflection>

    @Upsert
    suspend fun saveReflection(r: Reflection)
}

@Database(
    entities = [SessionRow::class, SyncedDay::class, CategoryOverride::class, Goal::class, ActivityLog::class, Reflection::class],
    version = 1,
)
abstract class OraDatabase : RoomDatabase() {
    abstract fun usage(): UsageDao
    abstract fun growth(): GrowthDao

    companion object {
        fun create(context: Context) =
            Room.databaseBuilder(context, OraDatabase::class.java, "ora.db").build()
    }
}
