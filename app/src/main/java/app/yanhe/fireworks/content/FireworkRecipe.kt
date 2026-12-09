package app.yanhe.fireworks.content

import androidx.annotation.StringRes
import app.yanhe.fireworks.R

internal enum class FireworkPattern(val apiId: String, @StringRes val title: Int) {
    SpiralGalaxy("SPIRAL_GALAXY", R.string.pattern_spiral_galaxy),
    DoubleHelix("DOUBLE_HELIX", R.string.pattern_double_helix),
    Crown("CROWN", R.string.pattern_crown),
    TidalWave("TIDAL_WAVE", R.string.pattern_tidal_wave),
    WillowRain("WILLOW_RAIN", R.string.pattern_willow_rain),
    PrismOrbit("PRISM_ORBIT", R.string.pattern_prism_orbit),
}

internal data class FireworkRecipe(
    val pattern: FireworkPattern,
    val primaryColor: Int,
    val secondaryColor: Int,
    val accentColor: Int,
    val spread: Float,
    val depth: Float,
    val twist: Float,
    val gravity: Float,
) {
    init {
        require(primaryColor in 0..0xFFFFFF)
        require(secondaryColor in 0..0xFFFFFF)
        require(accentColor in 0..0xFFFFFF)
        require(spread.isFinite() && spread in 0.65f..1.25f)
        require(depth.isFinite() && depth in 0.08f..0.85f)
        require(twist.isFinite() && twist in -2.4f..2.4f)
        require(gravity.isFinite() && gravity in 0.008f..0.15f)
    }

    fun colorAt(progress: Float, accent: Boolean): Int {
        if (accent) return accentColor
        val amount = progress.coerceIn(0f, 1f)
        val red = (((primaryColor shr 16) and 0xFF) * (1f - amount) + ((secondaryColor shr 16) and 0xFF) * amount).toInt()
        val green = (((primaryColor shr 8) and 0xFF) * (1f - amount) + ((secondaryColor shr 8) and 0xFF) * amount).toInt()
        val blue = ((primaryColor and 0xFF) * (1f - amount) + (secondaryColor and 0xFF) * amount).toInt()
        return (red shl 16) or (green shl 8) or blue
    }
}
