package app.yanhe.fireworks.content

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/** All dimensions live in the same local frame as the launch markers. */
internal object DisplayCase {
    const val HalfWidth = .767f
    const val HalfDepth = .526f
    const val Radius = .106f
    const val Floor = -.170f
    const val Top = .944f
    const val Base = -.216f
    const val Pad = -.162f
    const val PreviewScale = .54f
    const val PreviewY = -.195f

    // Anchor the bottom, not the field origin. Once the case and plinth
    // disappear the visible launch pad becomes the contact surface.
    fun tableLift(expansion: Float): Float {
        val t = ((expansion - .38f) / .12f).coerceIn(0f, 1f)
        val contact = Base + (Pad - Base) * t * t * (3f - 2f * t)
        return -contact * fieldScale(expansion, anchored = true)
    }

    fun fieldScale(expansion: Float, anchored: Boolean): Float {
        val t = expansion.coerceIn(0f, 1f)
        val original = 1f + 2.2f * t
        return if (anchored) original else original - .28f * opacity(t)
    }

    fun opacity(expansion: Float): Float {
        val u = (expansion / .38f).coerceIn(0f, 1f)
        return 1f - u * u * (3f - 2f * u)
    }

    fun poolIntensity(seconds: Float): Float {
        val age = seconds - FireworkTiming.LaunchSeconds
        return if (age < 0f) .42f * (1f - seconds / FireworkTiming.LaunchSeconds).coerceIn(0f, 1f)
        else .72f * (1f - age / 1.4f).coerceIn(0f, 1f).let { it * it }
    }

    // The rim picks up a short launch glint and the longer reflected burst.
    fun rimIntensity(age: Float, shape: BurstShape, count: Int): Float {
        if (age < 0f) return 0f
        val launch = (1f - age / .32f).coerceAtLeast(0f)
        return (.17f * launch * launch + 2.8f * NightLight.energy(age, shape)) /
            kotlin.math.sqrt(count.coerceAtLeast(1).toFloat())
    }

    // Thin strips on the front and rear bevels only. No bright surface in front of the particles.
    fun rimGeometry(lane: LaunchPosition): Geometry {
        val vertices = ArrayList<Vertex>()
        val indices = ArrayList<Int>()
        val span = HalfWidth - Radius
        fun strip(y: Float, z: Float, dy: Float, dz: Float, gain: Float) {
            val start = vertices.size
            for (i in 0..48) {
                val x = span * (i / 24f - 1f)
                val d = x - lane.x * 1.47f
                // Start fading only near the rounded ends. The wider wing lanes
                // otherwise move the brightest reflection back towards the centre.
                val edge = ((span - abs(x)) / .15f).coerceIn(0f, 1f)
                val falloff = exp(-10f * d * d) * edge * edge * (3f - 2f * edge)
                for (j in -1..1) {
                    val value = if (j == 0) (255f * gain * falloff).toInt() else 0
                    vertices += Vertex(x, y + j * dy, z + j * dz, color(value * 0x010101, 1f))
                }
                if (i > 0) for (j in 0..1) {
                    val k = start + (i - 1) * 3 + j
                    indices.addAll(listOf(k, k+1, k+3, k+1, k+4, k+3))
                }
            }
        }
        for (side in listOf(1f, -1f)) {
            strip(Top - .024f, side * (HalfDepth - .024f), .012f, -.012f * side, .77f)
            strip(Top - .006f, side * (HalfDepth - .052f), .002f, -.005f * side, 1f)
            strip(Floor - .004f, side * (HalfDepth - .003f), .006f, -.003f * side, .84f)
        }
        return Geometry(vertices, indices)
    }

    // Packed little-endian RGBA as used by PointMesh.
    data class Vertex(val x: Float, val y: Float, val z: Float, val rgba: Int)
    data class Geometry(val vertices: List<Vertex>, val indices: List<Int>)

    private fun color(rgb: Int, alpha: Float): Int =
        ((alpha.coerceIn(0f, 1f) * 255f + .5f).toInt() shl 24) or
            ((rgb and 255) shl 16) or (rgb and 0xff00) or ((rgb ushr 16) and 255)

    /** Rounded XZ contours swept through a second set of arcs in elevation.
     * Baked reflection bands work without an environment map in Shared Space. */
    fun geometry(): Geometry {
        val vertices = ArrayList<Vertex>()
        val indices = ArrayList<Int>()
        var last = -1
        var count = 0

        fun ring(y: Float, inset: Float, tint: (Float, Float, Float) -> Int) {
            val start = vertices.size
            val r = Radius - inset
            val dx = HalfWidth - Radius
            val dz = HalfDepth - Radius
            // Rear arcs first, then the front. Include straight-edge samples for
            // a travelling softbox highlight instead of four uniformly lit rails.
            for (i in 0..3) {
                val sx = if (i == 0 || i == 3) -1f else 1f
                val sz = if (i < 2) -1f else 1f
                for (j in 0..16) {
                    val angle = (2 + i + j / 16.0) * PI / 2
                    val x = sx * dx + r * cos(angle).toFloat()
                    val z = sz * dz + r * sin(angle).toFloat()
                    val shine = sin(j * PI / 16).toFloat()
                    vertices.add(Vertex(x, y, z, tint(x, z, shine)))
                }
                val steps = if (i % 2 == 0) 24 else 16
                for (j in 1 until steps) {
                    val u = 1f - 2f * j / steps
                    val x = if (i % 2 == 0) sx * dx * u else sx * (dx + r)
                    val z = if (i % 2 == 0) sz * (dz + r) else sz * dz * u
                    vertices.add(Vertex(x, y, z, tint(x, z, 0f)))
                }
            }
            count = vertices.size - start
            if (last >= 0) for (i in 0 until count) {
                val next = (i + 1) % count
                indices.addAll(listOf(last+i, start+i, start+next, last+i, start+next, last+next))
            }
            last = start
        }

        fun cap(y: Float, rgba: Int, bottom: Boolean) {
            val center = vertices.size
            vertices.add(Vertex(0f, y, 0f, rgba))
            for (j in 0 until count) {
                val a = last + j
                val b = last + (j + 1) % count
                indices.addAll(if (bottom) listOf(center, a, b) else listOf(center, b, a))
            }
        }

        fun trim(y: Float, inset: Float, rgb: Int, alpha: Float) {
            ring(y, inset) { _, _, glint ->
                color(rgb, alpha * (.87f + .13f * glint))
            }
        }
        // A smoked edge with a narrow opal seam under the launch plane.
        ring(Base, .024f) { _, _, _ -> color(0x10192a, .85f) }
        cap(Base, color(0x0a1328, .78f), true)
        trim(Base + .008f, .006f, 0x111c35, .95f)
        trim(Base + .014f, .002f, 0x364965, .90f)
        trim(Base + .017f, 0f, 0x90ddff, .85f)
        trim(Base + .020f, 0f, 0x5c83b4, .80f)
        trim(Floor - .009f, 0f, 0x182444, .94f)
        trim(Floor - .003f, .004f, 0x537695, .88f)
        trim(Floor, .009f, 0xc1eaff, .65f)
        // Keep the bright bevel out of the cap interpolation, including its corner glints.
        ring(Floor, .018f) { _, _, _ -> color(0x142441, .89f) }
        ring(Floor, .041f) { _, _, _ -> color(0x091021, .91f) }
        cap(Floor, color(0x0d1425, .72f), false)
        last = -1
        fun wall(y: Float, inset: Float, rim: Float) {
            ring(y, inset) { x, z, highlight ->
                val side = abs(x) > HalfWidth - Radius
                val sweep = x + .29f * y + .59f * z
                val glint = exp(-65f * (sweep - .61f) * (sweep - .61f))
                val corner = highlight * highlight
                val front = z > .0f
                val rear = z < -HalfDepth + .018f && y <= Top - .084f && !side
                val tint = when {
                    rear -> 0x060e26
                    glint > .60f && rim > .16f -> 0xffefd4
                    rim > .27f || corner > .89f -> 0xe5faff
                    x < 0 -> 0x7fcfe9
                    else -> 0xa5afed
                }
                val face = when {
                    rear -> .64f * ((Top - .084f - y) / .17f).coerceIn(0f, 1f)
                    side -> .046f
                    front -> .006f
                    else -> .028f
                }
                val a = face + corner * (.12f + .25f * corner * corner) +
                    glint * (.038f + rim * .62f) + rim * (.74f + .23f * sin(6f*x + 3f*z))
                color(tint, a * if (front) 1f else .60f)
            }
        }
        wall(Floor, .010f, .36f)
        wall(Floor + .016f, .004f, .15f)
        wall(Floor + .046f, 0f, .025f)
        val shoulder = Top - .084f
        for (i in 1..7) wall(Floor + .046f + (shoulder - Floor - .046f) * i / 8, 0f, 0f)
        val band = floatArrayOf(.012f,.046f,.12f,.27f,.085f,.038f,.020f,.032f,.063f,.19f,.43f,.13f,.046f)
        for (i in band.indices) {
            val t = i * PI / 24
            wall(shoulder + .084f * sin(t).toFloat(), .084f * (1 - cos(t).toFloat()), band[i])
        }
        ring(Top, .095f) { _, _, _ -> color(0xbbdcff, .022f) }
        cap(Top, color(0xbbdcff, .018f), false)
        // Three small engraved star points on the front bevel.
        for (i in -1..1) {
            val cx = i * .041f
            val cy = Base + .024f
            val size = if (i == 0) .019f else .008f
            val first = vertices.size
            vertices.add(Vertex(cx, cy, HalfDepth + .001f, color(0xfff6da, .96f)))
            for (j in 0..7) {
                val radius = if (j % 2 == 0) size else size * .32f
                val angle = j * PI / 4
                vertices.add(Vertex(cx + radius * cos(angle).toFloat(), cy + radius * sin(angle).toFloat(),
                    HalfDepth + .001f, color(0xffdaa0, .86f)))
                indices.addAll(listOf(first, first + 1 + j, first + 1 + (j + 1) % 8))
            }
        }
        return Geometry(vertices, indices)
    }
}
