package app.yanhe.fireworks.content

internal object FireworkTiming {
    const val LaunchSeconds = 0.85f
    const val LaunchRiseMeters = 0.625f
    const val FadeSeconds = 2.676f
    // Integrate the original trajectories on a slower clock. Extending lifetime
    // alone would enlarge the burst and increase the final drop quadratically.
    const val MotionSeconds = 2.23f
    const val MotionRate = MotionSeconds / FadeSeconds
    const val ShotSeconds = LaunchSeconds + FadeSeconds

    // Legacy scores may launch at 177 s. Ease just the last embers to zero
    // before the 180 s hard stop without moving the launch or secondary hits.
    fun visualAge(age: Float, launchTime: Float): Float {
        val available = MaxProgramDurationSeconds - launchTime
        if (available >= ShotSeconds || age <= 2.2f) return age
        val u = ((age - 2.2f) / (available - 2.2f)).coerceIn(0f, 1f)
        return age + (ShotSeconds - available) * u * u
    }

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
