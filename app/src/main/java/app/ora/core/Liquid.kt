package app.ora.core

/**
 * What the liquid is doing for the app in front.
 *
 * [level]: 0 = nothing on screen, 1 = the drips at their fullest. [wall]: the limit (plus any time bought)
 * is used up and the screen is covered. [leftMs]: time before the wall, 0 once it's up.
 */
enum class UpiOutcome { PAID, PENDING, FAILED, CANCELLED }

data class LiquidState(val level: Float, val wall: Boolean, val leftMs: Long)

/**
 * The daily limit on an app, as something you can see coming: nothing for the first half of the limit,
 * then liquid dripping from the island more and more, then a dark wall once the limit is spent.
 * Buying time moves the wall back; the drips stay full, as a reminder that this is extra time.
 */
object Liquid {

    /** The share of the limit after which the first drops fall. */
    const val STARTS_AT = 0.5f

    fun state(usedMs: Long, limitMs: Long, boughtMs: Long): LiquidState {
        if (limitMs <= 0) return LiquidState(0f, wall = false, leftMs = Long.MAX_VALUE)
        val allowed = limitMs + boughtMs.coerceAtLeast(0)
        if (usedMs >= allowed) return LiquidState(1f, wall = true, leftMs = 0)
        val share = usedMs.toFloat() / limitMs
        val level = ((share - STARTS_AT) / (1f - STARTS_AT)).coerceIn(0f, 1f)
        return LiquidState(level, wall = false, leftMs = allowed - usedMs)
    }

    /** "pkg|minutes" pairs, the way limits are kept in settings. Anything malformed is dropped. */
    fun parseLimits(raw: Set<String>): Map<String, Int> = raw.mapNotNull { line ->
        val pkg = line.substringBeforeLast('|', "")
        val minutes = line.substringAfterLast('|').toIntOrNull()
        if (pkg.isEmpty() || minutes == null || minutes <= 0) null else pkg to minutes
    }.toMap()

    fun formatLimits(limits: Map<String, Int>): Set<String> = limits.map { (pkg, minutes) -> "$pkg|$minutes" }.toSet()

    /**
     * What a UPI app says when a payment link comes back: "txnId=…&Status=SUCCESS&…". Apps differ in
     * capitals, and a cancelled payment often returns nothing at all.
     */
    fun upiSucceeded(response: String?): Boolean = upiOutcome(response) == UpiOutcome.PAID

    /** How a payment ended, from the UPI app's answer. No answer at all means the user backed out. */
    fun upiOutcome(response: String?): UpiOutcome {
        if (response.isNullOrBlank()) return UpiOutcome.CANCELLED
        val status = response.split('&')
            .map { it.split('=', limit = 2) }
            .firstOrNull { it.size == 2 && it[0].trim().equals("status", ignoreCase = true) }
            ?.get(1)?.trim()?.lowercase() ?: return UpiOutcome.FAILED
        return when (status) {
            "success" -> UpiOutcome.PAID
            "submitted", "pending" -> UpiOutcome.PENDING
            else -> UpiOutcome.FAILED
        }
    }

    /** A UPI ID is name@bank. Checked only enough to catch typos before a payment app refuses it. */
    fun looksLikeUpiId(id: String): Boolean = Regex("^[A-Za-z0-9._-]{2,}@[A-Za-z][A-Za-z0-9.]{1,}$").matches(id.trim())
}
