package tech.vladr.aegis.sensors

// Small helpers for compass angles.

/** The same direction as [degrees], in 0 (included) to 360 (not included). */
fun normalise(degrees: Float): Float {
    val wrapped = ((degrees % FULL_TURN) + FULL_TURN) % FULL_TURN
    // -0.00001 wraps to 359.99999, which a Float rounds up to exactly 360.
    return if (wrapped >= FULL_TURN) 0f else wrapped
}

/** The shortest turn from [from] to [to]. */
fun turn(from: Float, to: Float): Float {
    val clockwise = normalise(to - from)
    return if (clockwise > HALF_TURN) clockwise - FULL_TURN else clockwise
}

/** Moves [previous] a [fraction] of the shortest way towards [reading]. */
fun smooth(previous: Float?, reading: Float, fraction: Float = SMOOTHING): Float =
    if (previous == null) normalise(reading) else normalise(previous + turn(previous, reading) * fraction)

private const val FULL_TURN = 360f
private const val HALF_TURN = 180f

/** Each compass reading moves the heading a quarter of the way, so it does not shake. */
const val SMOOTHING = 0.25f
