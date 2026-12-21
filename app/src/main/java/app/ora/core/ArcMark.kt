package app.ora.core

/**
 * The ARC mark: a ring with a dot that travels round it. The dot starts at 12 o'clock and moves
 * 6° clockwise for every minute of the current session, so one lap is one hour.
 */
object ArcMark {
    const val MINUTES_PER_LAP = 60

    private fun minutes(ms: Long) = ms.coerceAtLeast(0) / 60_000L

    /** Degrees clockwise from 12 o'clock. Whole minutes, so the dot steps once a minute rather than creeping. */
    fun sweep(ms: Long): Float = (minutes(ms) % MINUTES_PER_LAP) * 360f / MINUTES_PER_LAP

    /** Hours already gone round. After the first, the whole ring is drawn lit underneath the dot. */
    fun laps(ms: Long): Int = (minutes(ms) / MINUTES_PER_LAP).toInt()
}
