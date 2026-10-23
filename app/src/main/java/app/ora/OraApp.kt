package app.ora

import android.app.Application
import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import app.ora.data.AppDirectory
import app.ora.data.OraDatabase
import app.ora.data.SettingsStore
import app.ora.data.UsageRepository
import app.ora.data.UsageSource
import app.ora.tracking.SyncWorker
import java.util.concurrent.TimeUnit

/** Hand-wired dependencies. Small enough that a DI framework would be more code than it saves. */
class AppGraph(context: Context) {
    val app: Context = context.applicationContext
    val db = OraDatabase.create(context)
    val settings = SettingsStore(context)
    val apps = AppDirectory(context)
    val usageSource = UsageSource(context)
    val usage = UsageRepository(usageSource, db.usage(), apps)
}

class OraApp : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "sync-days",
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<SyncWorker>(6, TimeUnit.HOURS).build(),
        )
    }
}
