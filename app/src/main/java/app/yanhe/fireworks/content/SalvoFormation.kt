package app.yanhe.fireworks.content

/** Stage-local metres. Old saves and all single cues use the original trajectory. */
internal enum class SalvoFormation(val label: String, val direction: Int = 0) {
    Flat("平排"), Fan("扇形"), Crown("中高两低"), Rightward("向右追逐", 1), Leftward("向左追逐", -1);

    val chase get() = direction != 0

    fun delay(lane: LaunchPosition): Float =
        if (chase) (1 + direction * (lane.ordinal - 1)) * .20f else 0f

    fun x(lane: LaunchPosition, progress: Float): Float {
        val t = progress.coerceIn(0f, 1f)
        val outward = when (this) {
            Flat -> 0f
            Fan -> .34f
            Crown -> .19f
            else -> .24f
        }
        return lane.x * (1f + outward * t * (2f - t))
    }

    fun y(lane: LaunchPosition, progress: Float, extraRise: Float = 0f): Float {
        val t = progress.coerceIn(0f, 1f)
        val lift = when (this) {
            Flat -> 0f
            Fan -> if (lane == LaunchPosition.Center) -.062f else .042f
            Crown -> if (lane == LaunchPosition.Center) .060f else -.078f
            else -> .085f * direction * (lane.ordinal - 1)
        }
        return FireworkTiming.launchHeight(-.15f, t) + (lift + extraRise) * t * (2f - t)
    }

    fun radiusScale(lane: LaunchPosition) = when {
        this == Flat -> 1f
        this == Crown && lane == LaunchPosition.Center -> .91f
        this == Crown -> .76f
        this == Fan -> .83f
        else -> .84f
    }
}
