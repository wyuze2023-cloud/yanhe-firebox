package app.yanhe.fireworks.content

internal object NightLight {
    // The acrylic preview retains its short, low reflection.
    fun energy(seconds: Float, shape: BurstShape = BurstShape.Sphere): Float {
        val t = seconds - FireworkTiming.LaunchSeconds
        if (t < 0f || t >= 1.65f) return 0f
        val flash = (1f - t / .28f).coerceAtLeast(0f)
        val tail = 1f - t / 1.65f
        return .105f * flash * flash + .058f * tail * tail + .034f * echo(shape, t)
    }

    const val AfterglowSeconds = 2.60f

    // The panorama masks carry terrain detail. Keep their brightest colour below
    // sqrt(energy) * 1.7 == 1, and let a salvo share a bounded light budget.
    fun reflectedEnergy(seconds: Float, shape: BurstShape, count: Int, remaining: Float): Float {
        val t = seconds - FireworkTiming.LaunchSeconds
        if (t < 0f || t >= AfterglowSeconds || remaining <= 0f) return 0f
        val flash = (1f - t / .42f).coerceAtLeast(0f)
        val tail = 1f - t / AfterglowSeconds
        val energy = .13f * flash * flash + .16f * tail * tail + .035f * echo(shape, t)
        val n = count.coerceAtLeast(1).toFloat()
        val share = minOf(1f / kotlin.math.sqrt(n), 1.56f / n)
        return energy * share * sparkEase(remaining / .40f)
    }

    fun floorLight(seconds: Float): Float {
        val t = seconds - FireworkTiming.LaunchSeconds
        if (t < 0f) return DisplayCase.poolIntensity(seconds)
        val tail = (1f - t / 2.10f).coerceAtLeast(0f)
        return .92f * tail * tail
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
