package app.ora.tracking

import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import app.ora.BuildConfig
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** Shared bits of the experimental short-video counter. Keep the package list in sync with res/xml/swipe_service.xml. */
object ShortVideo {

    private val nouns = mapOf(
        "com.instagram.android" to "reels",
        "com.facebook.katana" to "reels",
        "com.google.android.youtube" to "shorts",
        "com.zhiliaoapp.musically" to "videos",
        "com.ss.android.ugc.trill" to "videos",
        "com.snapchat.android" to "videos",
        "in.mohalla.video" to "videos",
        "com.moj.app" to "videos",
        "com.josh.app" to "videos",
    )

    // Debug builds also watch the pagerlab harness so the counter can be measured on an emulator.
    val packages: Set<String> = if (BuildConfig.DEBUG) nouns.keys + "app.ora.pagerlab" else nouns.keys

    fun noun(pkg: String): String = nouns[pkg] ?: "videos"

    /** True when the user has switched ARC's counter on in Android's accessibility settings. */
    fun counterEnabled(context: Context): Boolean {
        val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        val me = ComponentName(context, SwipeService::class.java)
        return enabled.split(':').any { ComponentName.unflattenFromString(it) == me }
    }

    private val _swipes = MutableSharedFlow<String>(extraBufferCapacity = 16)

    /** Emits the package name each time a swipe is counted, so the live UI can update at once. */
    val swipes: SharedFlow<String> = _swipes.asSharedFlow()

    internal fun counted(pkg: String) {
        _swipes.tryEmit(pkg)
    }
}
