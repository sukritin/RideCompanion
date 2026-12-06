package app.ridecompanion.core

/** Rider-chosen strictness while moving. Default is [GENTLE]: nothing is blocked. */
enum class SafetyLevel { OFF, GENTLE, STRICT }

/** What the UI should do with an input that needs typing or a deep screen, at the current speed. */
enum class TypingDecision { ALLOW, CONFIRM_ONCE, BLOCK }

object SafetyPolicy {
    /** Speed above which the rider counts as moving. */
    const val MOVING_KMH = 10f

    fun typing(level: SafetyLevel, speedKmh: Float): TypingDecision {
        if (speedKmh < MOVING_KMH) return TypingDecision.ALLOW
        return when (level) {
            SafetyLevel.OFF -> TypingDecision.ALLOW
            SafetyLevel.GENTLE -> TypingDecision.CONFIRM_ONCE
            SafetyLevel.STRICT -> TypingDecision.BLOCK
        }
    }

    /** Touch-target scale: Gentle grows controls 1.5x while moving. */
    fun targetScale(level: SafetyLevel, speedKmh: Float): Float =
        if (level == SafetyLevel.GENTLE && speedKmh >= MOVING_KMH) 1.5f else 1f
}
