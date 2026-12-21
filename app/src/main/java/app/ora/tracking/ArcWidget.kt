package app.ora.tracking

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.widget.RemoteViews
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.createBitmap
import app.ora.MainActivity
import app.ora.OraApp
import app.ora.R
import app.ora.core.ArcMark
import app.ora.core.DayWindow
import app.ora.core.Durations
import app.ora.ui.ArcPainter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.ZoneId

/**
 * The home-screen widget: today's screen time under the ARC mark, the dot at today's minute of the hour
 * (one lap an hour, the ring darkening with each lap), and the app that took most of it. Tap opens ARC.
 *
 * Drawn as one picture so it keeps ARC's own type and mark on every launcher. While ARC's service runs it
 * refreshes each minute ([push]); otherwise Android asks for a refresh every 30 minutes.
 */
class ArcWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                refresh(context)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private var lastPushed: String? = null

        /** Recount today from the usage log and redraw. */
        suspend fun refresh(context: Context) {
            val graph = (context.applicationContext as OraApp).graph
            if (graph.settings.now().paused || !graph.usageSource.hasAccess()) {
                push(context, null, null)
                return
            }
            val now = System.currentTimeMillis()
            val day = DayWindow.of(now, ZoneId.systemDefault())
            val sessions = graph.usageSource.sessions(day.start, now)
            val byApp = sessions.groupBy { it.packageName }.mapValues { (_, l) -> l.sumOf { it.durationMs } }
            val top = byApp.maxByOrNull { it.value }
            push(context, sessions.sumOf { it.durationMs }, top?.let { graph.apps.label(it.key) to it.value })
        }

        /** Redraw every placed widget with [totalMs] today and the [top] app; null total means ARC can't count yet. */
        fun push(context: Context, totalMs: Long?, top: Pair<String, Long>?) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(context, ArcWidget::class.java))
            if (ids.isEmpty()) return
            val dark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            val key = "${totalMs?.div(60_000)}|${top?.first}|${top?.second?.div(60_000)}|$dark"
            if (key == lastPushed) return
            lastPushed = key
            val views = RemoteViews(context.packageName, R.layout.widget_arc).apply {
                setImageViewBitmap(R.id.widget_image, draw(context, totalMs, top, dark))
                setContentDescription(
                    R.id.widget_image,
                    totalMs?.let { "Screen time today ${Durations.short(it)}" + (top?.let { t -> ", most in ${t.first}" } ?: "") } ?: "ARC: open to set up",
                )
                val open = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                setOnClickPendingIntent(R.id.widget_image, PendingIntent.getActivity(context, 4, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            }
            manager.updateAppWidget(ids, views)
        }

        private fun draw(context: Context, totalMs: Long?, top: Pair<String, Long>?, dark: Boolean): Bitmap {
            val w = 480
            val h = 480
            val paper = if (dark) 0xFF1C1B19.toInt() else 0xFFFBFAF6.toInt()
            val ink = if (dark) 0xFFECE8E0.toInt() else 0xFF1E1D1A.toInt()
            val muted = if (dark) 0xFFA29D93.toInt() else 0xFF6B675F.toInt()
            val accent = if (dark) 0xFF8CC2AE.toInt() else 0xFF2F5D50.toInt()
            val serif = ResourcesCompat.getFont(context, R.font.instrument_serif)
            val sans = ResourcesCompat.getFont(context, R.font.inter)

            val bmp = createBitmap(w, h)
            val c = Canvas(bmp)
            c.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), 64f, 64f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = paper })

            val ms = totalMs ?: 0L
            ArcPainter().draw(
                c, cx = w / 2f, cy = 150f, radius = 74f, stroke = 16f, dotRadius = 17f,
                sweep = if (totalMs == null) 240f else ArcMark.sweep(ms), laps = ArcMark.laps(ms), color = accent, glow = 0.3f,
            )
            val big = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = ink
                typeface = serif
                textSize = 104f
                textAlign = Paint.Align.CENTER
            }
            val small = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = muted
                typeface = sans
                textSize = 30f
                textAlign = Paint.Align.CENTER
            }
            if (totalMs == null) {
                big.textSize = 72f
                c.drawText("ARC", w / 2f, 330f, big)
                c.drawText("Open to set up", w / 2f, 392f, small)
            } else {
                c.drawText(Durations.short(ms), w / 2f, 340f, big)
                val line = top?.let { "most in ${it.first} · ${Durations.short(it.second)}" } ?: "today"
                c.drawText(ellipsize(line, small, w - 60f), w / 2f, 400f, small)
            }
            return bmp
        }

        private fun ellipsize(s: String, p: Paint, room: Float): String {
            if (p.measureText(s) <= room) return s
            val n = p.breakText(s, true, room - p.measureText("…"), null)
            return s.take(n.coerceAtLeast(0)) + "…"
        }
    }
}
