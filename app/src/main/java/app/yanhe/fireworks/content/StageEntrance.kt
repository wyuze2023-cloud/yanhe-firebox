package app.yanhe.fireworks.content

/** In Mixed the panorama and its reflection layers fade together, independently of playback. */
internal object StageEntrance {
    const val ExpandMs = 1100
    const val ResizeMs = 860
    const val PanelMs = 115
    const val CoverFadeMs = 135
    const val CursorMs = 95
    const val PreviewRate = 1.6f
    const val MaxWaitMs = 1550L
    const val SkyFadeMs = 720
    const val SwitchMs = 245
    const val QuietAfterMs = 2800L

    // Short acceleration ramps keep the faster entry below 1.8% per frame at 60 Hz.
    // The field itself still eases away after the acrylic case disappears.
    fun entranceProgress(progress: Float): Float {
        val u = progress.coerceIn(0f, 1f)
        val ramp = .14f
        val speed = 1f / (1f - ramp)
        return when {
            u < ramp -> u * u * speed / (2f * ramp)
            u > 1f - ramp -> 1f - (1f - u) * (1f - u) * speed / (2f * ramp)
            else -> (u - .5f * ramp) * speed
        }
    }

    fun expansion(progress: Float): Float {
        val t = progress.coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    // The panorama has its own clock so late uploads cannot pop into a fully open scene.
    fun skyTarget(room: Boolean, available: Boolean) = if (!room && available) 1f else 0f

    fun skyOpacity(progress: Float, showcase: Boolean, field: Float): Float =
        if (showcase) expansion(progress) else .92f * field.coerceIn(0f, 1f)

    fun canSimplify(phase: PlaybackPhase, tool: String, loading: Boolean, error: Boolean) =
        phase == PlaybackPhase.Playing && tool.isEmpty() && !loading && !error
}
