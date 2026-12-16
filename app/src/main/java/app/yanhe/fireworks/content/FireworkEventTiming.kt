package app.yanhe.fireworks.content

/** Visual stages and the offline sound generator read these same timing constants. */
internal object FireworkEventTiming {
    const val DoublePeonyDelay = 0.672f
    const val CrossetteDelay = 0.696f
    const val CrossetteStep = 0.060f
    const val CracklingDelay = 0.552f
    const val CracklingStep = 0.156f

    fun crossetteDelay(cluster: Int): Float = CrossetteDelay + (cluster % 4) * CrossetteStep
    fun cracklingDelay(cluster: Int): Float = CracklingDelay + (cluster % 5) * CracklingStep
}
