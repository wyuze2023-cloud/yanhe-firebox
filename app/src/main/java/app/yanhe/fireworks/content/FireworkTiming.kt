package app.yanhe.fireworks.content

internal object FireworkTiming {
    const val LaunchSeconds = 0.65f
    const val LaunchRiseMeters = 0.55f
    const val FadeSeconds = 2.23f
    const val ShotSeconds = LaunchSeconds + FadeSeconds

    fun launchHeight(baseY: Float, progress: Float): Float {
        val launch = progress.coerceIn(0f, 1f)
        return baseY + LaunchRiseMeters * launch * (2f - launch)
    }

    fun heartOpacity(burstAge: Float, lifetime: Float): Float {
        // Hold the contour through the first 55% of its life, then ease to zero.
        val fade = ((burstAge / lifetime - 0.55f) / 0.45f).coerceIn(0f, 1f)
        return 1f - fade * fade * (3f - 2f * fade)
    }
}
