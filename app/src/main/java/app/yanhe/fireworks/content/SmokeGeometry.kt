package app.yanhe.fireworks.content

import java.nio.ByteBuffer
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.roundToInt

/** A fixed-size mesh in field coordinates. Every sample is a pure function of show time. */
internal object SmokeGeometry {
    const val Stride = 24
    const val Wisps = 12
    const val Patches = FireworkSmoke.Banks * Wisps + 3
    const val VertexCount = Patches * 9
    const val IndexCount = Patches * 24

    fun indices(buffer: ByteBuffer) {
        var offset = 0
        fun put(i: Int) { buffer.putShort(offset, i.toShort()); offset += 2 }
        for (p in 0 until Patches) for (row in 0..1) for (col in 0..1) {
            val a = p * 9 + row * 3 + col
            put(a); put(a + 1); put(a + 3)
            put(a + 1); put(a + 4); put(a + 3)
        }
    }

    fun frame(buffer: ByteBuffer, shots: List<ProgramShot>, seconds: Float, duration: Float): Boolean {
        val time = seconds - FireworkTiming.LaunchSeconds
        val latest = shots.indexOfLast { it.launchTime <= time }
        val fade = FireworkSmoke.endFade(duration - seconds)
        if (latest < 0 || fade == 0f || time - shots[latest].launchTime >= FireworkSmoke.Lifetime) return false
        val source = shots[latest]
        var start = latest
        while (start > 0 && shots[start-1].seconds == source.seconds) start--
        val count = latest - start + 1
        var patch = 0
        for (bank in 0 until FireworkSmoke.Banks) {
            val shot = shots.getOrNull(latest - bank) ?: break
            val lightSource = if (shot.seconds == source.seconds) shot else source
            val lightAge = time - lightSource.launchTime
            val rgb = lightSource.recipe?.colorAt(lightAge / NightLight.AfterglowSeconds, false) ?: lightSource.palette.spark
            val echo = NightLight.echo(lightSource.shape, lightAge)
            val age = time - shot.launchTime
            if (age >= FireworkSmoke.Lifetime) break
            val density = FireworkSmoke.density(age)
            val phase = (shot.seed % 127) * .04947f
            val spread = sqrt(age)
            val lift = age * .016f
            val wind = FireworkSmoke.drift(age)
            val expansion = (.024f + .115f * age / (.36f + age) + .018f * spread)
            val willow = shot.shape == BurstShape.Willow || shot.recipe?.pattern == FireworkPattern.WillowRain
            val hollow = shot.shape == BurstShape.Ring || shot.shape == BurstShape.Heart
            for (i in 0 until Wisps) {
                // Stratified shell with a quieter inner column. Tilt and curl differ at each depth.
                val theta = phase + i * 2.399963f
                val g = sin(theta * 3.17f)
                val depth = cos(theta * 1.38f)
                val radial = expansion * (if (hollow) 1.13f else .78f + .31f * depth)
                val roll = theta + age * (.055f + .12f * g)
                val dx = cos(theta) * radial + wind * (1f + .48f * g)
                val dy = sin(theta) * radial * .78f + lift * (1f + .78f * depth) -
                    if (willow) .10f * age.coerceAtMost(1.8f) else 0f
                val dz = depth * expansion * (.68f + (shot.recipe?.depth ?: .32f) * .55f)
                val x = shot.burstX + dx
                val radius = (.065f + .094f * spread + .015f * age / (1f + age)) * (1f + .19f * g)
                val strength = fade * (1f + .25f * g) * (if (hollow) .73f else 1f)
                val light = FireworkSmoke.illumination(age, lightAge, 0f) + echo * .22f * density
                writePatch(buffer, patch++, i % 3, x, shot.burstY + dy, dz, radius, .76f,
                    roll, .63f * depth, .41f * g, lightSource.burstX, lightSource.burstY, rgb,
                    strength * .036f * density, strength * light * (if (bank < count) .67f else .90f))
            }
        }
        // A narrow glow travels out with the shock front. No white veil over the contour.
        for (i in start..latest) {
            val cue = shots[i]
            val cueAge = time - cue.launchTime
            val echo = NightLight.echo(cue.shape, cueAge)
            val halo = (.55f * (1f - cueAge / .55f).coerceAtLeast(0f) + echo * .16f) * fade
            if (halo > 0f) {
                val rgb = cue.recipe?.colorAt(cueAge / 1.9f, false) ?: cue.palette.spark
                writePatch(buffer, patch++, 3, cue.burstX, cue.burstY, 0f, .27f + .23f * cueAge,
                    1f, 0f, 0f, 0f, cue.burstX, cue.burstY, rgb, 0f, halo / sqrt(count.toFloat()))
            }
        }
        for (offset in patch * 9 * Stride until VertexCount * Stride step 8) buffer.putLong(offset, 0L)
        return true
    }

    private fun writePatch(
        buffer: ByteBuffer, patch: Int, tile: Int, x: Float, y: Float, z: Float,
        radius: Float, aspect: Float, roll: Float, yaw: Float, pitch: Float,
        sourceX: Float, sourceY: Float, rgb: Int, ambient: Float, light: Float,
    ) {
        val c = cos(roll)
        val s = sin(roll)
        val cy = cos(yaw)
        val sy = sin(yaw)
        val cp = cos(pitch)
        val sp = sin(pitch)
        val red = sqrt(NightLight.channel(rgb shr 16 and 255))
        val green = sqrt(NightLight.channel(rgb shr 8 and 255))
        val blue = sqrt(NightLight.channel(rgb and 255))
        var offset = patch * 9 * Stride
        for (row in -1..1) for (col in -1..1) {
            val u = radius * (col * c - row * s * aspect)
            val v = radius * (col * s + row * c * aspect)
            val bow = if (row == 0 && col == 0 && tile != 3) radius * .32f else 0f
            val px = x + u * cy + (v * sp + bow * cp) * sy
            val py = y + v * cp - bow * sp
            val pz = z - u * sy + (v * sp + bow * cp) * cy
            val distance2 = (px-sourceX)*(px-sourceX) + (py-sourceY)*(py-sourceY) + pz*pz
            val local = light / (1f + 5.2f * distance2)
            val color = encode(ambient * .72f + red * local) or
                (encode(ambient * .86f + green * local) shl 8) or
                (encode(ambient + blue * local) shl 16) or (255 shl 24)
            buffer.putFloat(offset, px)
            buffer.putFloat(offset+4, py)
            buffer.putFloat(offset+8, pz)
            buffer.putFloat(offset+12, (tile % 2) * .5f + .25f + col * .244f)
            buffer.putFloat(offset+16, 1f - (tile / 2) * .5f - .25f + row * .244f)
            buffer.putInt(offset+20, color)
            offset += Stride
        }
    }

    private fun encode(channel: Float) = (channel * sqrt(channel) * 330f).roundToInt().coerceIn(0,255)
}
