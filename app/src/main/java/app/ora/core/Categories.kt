package app.ora.core

enum class Category(val label: String) {
    SOCIAL("Social"),
    VIDEO("Video & entertainment"),
    LEARNING("Learning"),
    WORK("Work"),
    COMMUNICATION("Messages & calls"),
    GAMES("Games"),
    OTHER("Other"),
}

/**
 * Default categories are only a starting point — people use YouTube to study and
 * LinkedIn to procrastinate. Anything here can be changed per app in the app's detail screen.
 */
object Categories {

    private val known: Map<String, Category> = buildMap {
        listOf(
            "com.instagram.android", "com.instagram.barcelona", "com.facebook.katana", "com.facebook.lite",
            "com.twitter.android", "com.zhiliaoapp.musically", "com.ss.android.ugc.trill", "com.snapchat.android",
            "com.reddit.frontpage", "com.pinterest", "com.linkedin.android", "com.bereal.ft", "com.tumblr",
            "org.joinmastodon.android", "xyz.blueskyweb.app", "com.sharechat.app", "in.mohalla.sharechat",
            "com.moj.app", "com.josh.app",
        ).forEach { put(it, Category.SOCIAL) }
        listOf(
            "com.google.android.youtube", "com.google.android.apps.youtube.music", "com.netflix.mediaclient",
            "in.startv.hotstar", "com.amazon.avod.thirdpartyclient", "com.jio.media.ondemand", "tv.twitch.android.app",
            "com.mxtech.videoplayer.ad", "com.spotify.music", "com.disney.disneyplus", "com.sonyliv",
        ).forEach { put(it, Category.VIDEO) }
        listOf(
            "com.whatsapp", "com.whatsapp.w4b", "org.telegram.messenger", "org.thoughtcrime.securesms",
            "com.google.android.apps.messaging", "com.samsung.android.messaging", "com.discord",
            "com.google.android.dialer", "com.samsung.android.dialer", "com.facebook.orca",
        ).forEach { put(it, Category.COMMUNICATION) }
        listOf(
            "com.duolingo", "org.coursera.android", "org.khanacademy.android", "com.udemy.android",
            "com.byjus.thelearningapp", "com.google.android.apps.classroom", "com.amazon.kindle",
            "com.google.android.apps.books", "com.quizlet.quizletandroid", "com.brilliant.android",
            "com.unacademyapp", "com.physicswallah.live",
        ).forEach { put(it, Category.LEARNING) }
        listOf(
            "com.google.android.apps.docs", "com.google.android.apps.docs.editors.docs",
            "com.google.android.apps.docs.editors.sheets", "com.google.android.apps.docs.editors.slides",
            "com.google.android.gm", "com.microsoft.office.outlook", "com.microsoft.teams", "com.Slack",
            "notion.id", "com.todoist", "com.google.android.calendar", "com.microsoft.office.officehubrow",
            "com.google.android.keep", "md.obsidian", "com.github.android", "com.linear",
        ).forEach { put(it, Category.WORK) }
    }

    // ApplicationInfo.CATEGORY_* values, inlined so this file stays free of Android imports.
    private fun fromDeclared(declared: Int?): Category? = when (declared) {
        0 -> Category.GAMES
        1, 2 -> Category.VIDEO
        4 -> Category.SOCIAL
        7 -> Category.WORK
        else -> null
    }

    fun resolve(packageName: String, declared: Int?, override: Category?): Category =
        override ?: known[packageName] ?: fromDeclared(declared) ?: Category.OTHER
}
