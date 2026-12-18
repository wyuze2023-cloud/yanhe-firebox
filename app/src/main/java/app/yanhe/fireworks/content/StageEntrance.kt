package app.yanhe.fireworks.content

/** In Mixed the panorama and its reflection layers fade together, independently of playback. */
internal object StageEntrance {
    const val ExpandMs = 1480
    const val MaxWaitMs = 2200L
    const val SkyFadeMs = 1060
    const val SwitchMs = 380
    const val QuietAfterMs = 2800L

    // Start gently around the case; slow again before the first cue.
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
