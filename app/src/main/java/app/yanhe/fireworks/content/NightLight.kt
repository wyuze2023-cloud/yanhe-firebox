package app.yanhe.fireworks.content

internal object NightLight {
    // Linear additive energy. A fast flash followed by a dimmer, longer reflection.
    fun energy(seconds: Float, shape: BurstShape = BurstShape.Sphere): Float {
        val t = seconds - FireworkTiming.LaunchSeconds
        if (t < 0f || t >= 1.65f) return 0f
        val flash = (1f - t / .28f).coerceAtLeast(0f)
        val tail = 1f - t / 1.65f
        return .105f * flash * flash + .058f * tail * tail + .034f * echo(shape, t)
    }

    // Group staggered secondary bursts into one softer pulse to avoid rapid full-field flicker.
    fun echo(shape: BurstShape, age: Float): Float {
        val onset = when (shape) {
            BurstShape.DoublePeony -> FireworkEventTiming.DoublePeonyDelay
            BurstShape.Crossette -> FireworkEventTiming.CrossetteDelay
            BurstShape.Crackling -> FireworkEventTiming.CracklingDelay
            else -> return 0f
        }
        val span = when (shape) {
            BurstShape.Crossette -> 3f * FireworkEventTiming.CrossetteStep
            BurstShape.Crackling -> 4f * FireworkEventTiming.CracklingStep
            else -> 0f
        }
        val t = age - onset
        val rise = (t / .075f).coerceIn(0f, 1f)
        val fall = (1f - (t - span - .075f) / .39f).coerceIn(0f, 1f)
        return rise * fall * fall / (1f + 2f * span)
    }

    // Desaturate the reflected light slightly so blue and amber retain terrain detail.
    fun channel(value: Int): Float {
        val s = value / 255f
        return .12f + .88f * s * s
    }
}
