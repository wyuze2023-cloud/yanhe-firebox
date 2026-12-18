package app.yanhe.fireworks.content

import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.DrawOrderGroup
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.resource.RawMeshBufferWriter
import com.pico.spatial.core.math.Vector3
import java.nio.ByteBuffer
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

// Stretch each vertical trajectory without changing flight time or lateral travel.
internal enum class GroundStyle(val heightScale: Float) {
    Fountain(1.78f), Candle(1.46f), Lance(1.60f)
}

/** One shared, mirrored low-level effect per round. No blast, extra score slots or audio cues. */
internal class GroundCue(round: List<ProgramShot>, index: Int) {
    private val lead = round.firstOrNull { it.position == LaunchPosition.Center } ?: round.first()
    private val direction = lead.formation.direction
    val style = when {
        direction != 0 -> GroundStyle.Candle
        lead.formation == SalvoFormation.Crown -> GroundStyle.Fountain
        else -> GroundStyle.entries[index % GroundStyle.entries.size]
    }
    // Multi-shell volleys fire all lanes together. In a chase the two half-beats
    // fill the gaps between main tubes. Singles alternate unison, call and response.
    private val paired = round.size > 1
    private val firstSide = when (lead.position) {
        LaunchPosition.Left -> -1
        LaunchPosition.Right -> 1
        LaunchPosition.Center -> if (index % 2 == 1) -1 else 1
    }
    fun offset(side: Int) = when {
        direction != 0 -> .2f + .1f * direction * side
        paired || style == GroundStyle.Fountain -> 0f
        style == GroundStyle.Lance -> FireworkTiming.LaunchSeconds
        side == firstSide -> CandleBeat / 2f
        else -> CandleBeat
    }

    val soundVariant = (lead.seed xor index) and Int.MAX_VALUE
    val lastBurst = FireworkTiming.LaunchSeconds + round.maxOf { it.delaySeconds }
    val firstBurst = FireworkTiming.LaunchSeconds + round.minOf { it.delaySeconds }
    private val tint = lead.recipe?.primaryColor ?: lead.palette.spark
    private val hot = lead.recipe?.accentColor ?: lead.palette.core
    private val random = Random(lead.seed xor 0x47524F55)

    // Particle time is absolute within a round. A seek, replay or missed frame
    // produces the same vertices. The two sides use identical local trajectories.
    private class Star(
        val start: Float, val life: Float, val vx: Float, val vy: Float, val vz: Float,
        val gravity: Float, val radius: Float, val color: Int, val wake: Float,
        val head: Boolean = false,
    ) {
        fun rise(age: Float) = age * (vy - gravity * age)
    }

    private val stars = Array(Stars) { i ->
        val a = random.nextFloat() * 6.2831855f
        val r = random.nextFloat()
        val u = (i + random.nextFloat()) / Stars
        val color = when (i % 9) {
            0 -> 0xFFBA50
            1, 2 -> hot
            else -> tint
        }
        when (style) {
            GroundStyle.Fountain -> {
                // A dense central plume, then a fringe of heavier curved gold rain.
                val v = .81f + .42f * random.nextFloat() - .15f * r
                Star(u * 1.05f, v / 1.36f, .045f + .196f * r * cos(a), v,
                    .162f * r * sin(a), 1.36f, .0043f + .0032f * r, color, .076f)
            }
            GroundStyle.Candle -> {
                // Three discrete comets shed fine sparks along their own flight path.
                val beat = i % 3
                val head = i < 3
                val lag = if (head) 0f else random.nextFloat() * .27f
                val fan = .074f + beat * .052f
                val v = .96f + beat * .087f
                Star(beat * CandleBeat + lag, if (head) .71f else .45f + .15f * r,
                    fan + .048f * cos(a) * lag * 3f, (v - .55f * lag), .041f * sin(a) * lag * 3f,
                    .83f, if (head) .013f else .004f + .001f * r,
                    if (head) hot else color, if (head) .115f else .065f, head)
            }
            GroundStyle.Lance -> {
                // A rapidly rising narrow jet with a feathered tip, no falling shell.
                val speed = 1.02f + .45f * random.nextFloat()
                Star(u * .63f, .18f + .105f * r, .046f + .068f * cos(a) * r,
                    speed, .074f * sin(a) * r, .74f, .004f + .0024f * r, color, .092f)
            }
        }
    }

    private val start = minOf(offset(-1), offset(1))
    private val end = maxOf(offset(-1), offset(1)) + stars.maxOf { it.start + it.life }
    fun activeAt(age: Float) = age >= start && age < end

    fun write(buffer: ByteBuffer, elapsed: Float, scale: Float) {
        for (side in -1..1 step 2) {
            val age = elapsed - offset(side)
            val x = origin(side)
            var slot = if (side < 0) 0 else Slots / 2
            val heat = when (style) {
                GroundStyle.Fountain -> sparkEase(age / .065f) * sparkEase((1.20f - age) / .24f)
                GroundStyle.Lance -> sparkEase(age / .055f) * sparkEase((.78f - age) / .19f)
                GroundStyle.Candle -> {
                    val phase = age % CandleBeat
                    if (age < .99f) sparkEase(phase / .028f) * sparkEase((.18f - phase) / .15f) else 0f
                }
            }
            writeGlowPoint(buffer, slot++, x, Base, 0f, .038f * scale, meshRgb(tint), (heat * 96).toInt())
            writeGlowStreak(buffer, slot++, x, Base + .057f * heat, 0f, x, Base, 0f,
                .018f * scale, meshRgb(hot), (heat * 195).toInt())
            for (star in stars) {
                val t = age - star.start
                if (t <= 0f || t >= star.life) {
                    writeGlowPoint(buffer, slot++, x, Base, 0f, 0f, 0, 0)
                    writeGlowPoint(buffer, slot++, x, Base, 0f, 0f, 0, 0)
                    continue
                }
                val progress = t / star.life
                val alpha = sparkEase(t / .034f) * sparkEase((1f - progress) / if (style == GroundStyle.Fountain) .46f else .32f)
                val tail = (t - star.wake).coerceAtLeast(0f)
                val hx = x + side * star.vx * t
                val hy = Base + star.rise(t) * style.heightScale
                val hz = star.vz * t
                val radius = star.radius * scale * (1.18f - .31f * progress)
                val rgb = meshRgb(blendSparkColor(star.color, 0xE86018, sparkEase((progress - .59f) / .41f)))
                writeGlowPoint(buffer, slot++, hx, hy, hz, radius, rgb,
                    (alpha * if (star.head) 255 else 196).toInt())
                writeGlowStreak(buffer, slot++, hx, hy, hz, x + side * star.vx * tail,
                    Base + star.rise(tail) * style.heightScale, star.vz * tail, radius * 1.25f, rgb,
                    (alpha * if (star.head) 230 else 145).toInt())
            }
        }
    }

    companion object {
        const val Base = -.15f
        const val CandleBeat = .39f
        // Longest plume ends before 1.96 s, even a response at the burst fits a 3 s round.
        const val Duration = 2f + FireworkTiming.LaunchSeconds
        private const val Stars = 144
        const val Slots = 2 * (2 + Stars * 2)
        fun origin(side: Int): Float {
            val wing = if (side < 0) LaunchPosition.Left else LaunchPosition.Right
            return (wing.x + LaunchPosition.Center.x) * .5f
        }
    }
}

internal class GroundMesh(owner: Entity, group: DrawOrderGroup?, private var cue: GroundCue) : AutoCloseable {
    private var elapsed = 0f
    private var scale = 1f
    private val writer = RawMeshBufferWriter { buffer ->
        cue.write(buffer, elapsed, scale)
        true
    }
    private val mesh = PointMesh.attach(owner, "program-ground-pair", GroundCue.Slots,
        BoundingBox(center = Vector3(0f, .14f, 0f), halfExtent = Vector3(.45f, .36f, .18f)),
        group, writer).also { it.entity.enabled = false }

    private var visible = false
    fun update(next: GroundCue, age: Float, size: Float) {
        if (!next.activeAt(age)) {
            hide()
            return
        }
        if (next !== cue) hide()
        cue = next
        elapsed = age
        scale = size
        when (mesh.updateAnimation(writer)) {
            MeshWrite.Updated -> if (!visible) {
                mesh.entity.enabled = true
                visible = true
            }
            MeshWrite.Deferred -> Unit
            MeshWrite.Failed -> hide()
        }
    }

    fun hide() {
        if (visible) mesh.entity.enabled = false
        visible = false
    }
    override fun close() = mesh.close()
}
