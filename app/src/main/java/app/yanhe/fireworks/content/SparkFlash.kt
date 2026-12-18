package app.yanhe.fireworks.content

/** Replayable individual sparks, sampled in real seconds without a per-frame RNG. */
internal object SparkFlash {
    private fun mix(x: Int): Int {
        val a = (x xor (x ushr 16)) * 0x7feb352d
        val b = (a xor (a ushr 15)) * 0x846ca68b.toInt()
        return b xor (b ushr 16)
    }

    fun key(seed: Int, ray: Int) = mix(seed + ray * 0x9e3779b9.toInt())
    fun group(key: Int) = (key ushr 1) % 100

    // 65% steady, 25% scattered points, 7% star glints, 3% one late ember.
    fun pulse(key: Int, seconds: Float, progress: Float): Float {
        val group = group(key)
        if (group < 65 || progress <= .12f || progress >= 1f) return 0f
        val t: Float
        val bits: Int
        if (group >= 97) {
            val onset = .64f + (key ushr 24) * (.18f / 255f)
            t = (progress - onset) * (seconds / progress)
            bits = key
        } else {
            // Independent offset and onset jitter prevent a shared clock edge.
            val time = seconds + (key ushr 24) * (.318f / 256f)
            val slot = (time / .318f).toInt()
            bits = mix(key xor (slot * 0x45d9f3b))
            if ((bits and 3) == 0) return 0f
            t = time - slot * .318f - .018f - (bits ushr 24) * (.182f / 255f)
        }
        val decay = .042f + ((bits ushr 8) and 255) * (.048f / 255f)
        if (t <= 0f || t >= .016f + decay) return 0f
        val envelope = if (t < .016f) sparkEase(t / .016f) else sparkEase(1f - (t - .016f) / decay)
        return envelope * sparkEase((progress - .12f) / .12f)
    }
}
