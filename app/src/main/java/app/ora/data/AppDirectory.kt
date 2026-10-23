package app.ora.data

import android.content.Context
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.util.concurrent.ConcurrentHashMap

/** App names, icons and the category each app declares about itself. Cached per process. */
class AppDirectory(private val context: Context) {

    private val pm = context.packageManager
    private val labels = ConcurrentHashMap<String, String>()
    private val icons = ConcurrentHashMap<String, ImageBitmap>()

    private fun info(pkg: String): ApplicationInfo? =
        runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull()

    fun label(pkg: String): String = labels.getOrPut(pkg) {
        info(pkg)?.let { pm.getApplicationLabel(it).toString() }
            ?: pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }
    }

    fun declaredCategory(pkg: String): Int? = info(pkg)?.category

    fun icon(pkg: String, sizePx: Int): ImageBitmap? {
        icons[pkg]?.let { return it }
        val drawable = runCatching { pm.getApplicationIcon(pkg) }.getOrNull() ?: return null
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, sizePx, sizePx)
        drawable.draw(Canvas(bmp))
        return bmp.asImageBitmap().also { icons[pkg] = it }
    }

}
