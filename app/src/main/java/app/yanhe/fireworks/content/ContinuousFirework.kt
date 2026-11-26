package app.yanhe.fireworks.content

import android.os.Debug
import android.os.Process
import android.os.SystemClock
import android.os.Trace
import android.util.Log
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.Component
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.DrawOrderGroup
import com.pico.spatial.core.ecs.EntityQueryCondition
import com.pico.spatial.core.ecs.SceneUpdateContext
import com.pico.spatial.core.ecs.System
import com.pico.spatial.core.ecs.resource.RawMeshBufferWriter
import com.pico.spatial.core.math.Vector3
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

private const val ShowPointCount = 1200
private const val CycleSeconds = 3.2f
private const val LaunchSeconds = 0.65f
private const val FadeSeconds = 2.23f
private const val LogTag = "YanheShow"
private val PulseX = FloatArray(25) { cos(it * 2.0 * PI / 24).toFloat() }
private val PulseY = FloatArray(25) { sin(it * 2.0 * PI / 24).toFloat() }

internal class ContinuousFireworkSystem : System() {
    private val condition = EntityQueryCondition.hasComponent(ContinuousFirework::class.java)

    override fun update(context: SceneUpdateContext) {
        Trace.beginSection("Yanhe: firework system")
        try {
            for (entity in context.scene.queryEntity(condition)) {
                entity.components[ContinuousFirework::class.java]?.advance(context.deltaTime)
            }
        } finally {
            Trace.endSection()
        }
    }
}

internal class ContinuousFirework(private val owner: Entity) : Component(), AutoCloseable {
    private val meshes = mutableMapOf<Int, AnimatedFireworkMesh>()
    private var activeMesh: AnimatedFireworkMesh? = null
    private var playing = false
    private var benchmarking = false
    private var benchmark: FireworkBenchmark? = null
    private var elapsed = 0f

    fun start(measure: Boolean) {
        if (playing && benchmarking == measure) return
        playing = true
        benchmarking = measure
        elapsed = 0f
        benchmark = if (measure) FireworkBenchmark() else null
        selectMesh(benchmark?.pointCount ?: ShowPointCount)
        Log.i(LogTag, if (measure) "Benchmark started" else "Show started: $ShowPointCount points")
    }

    fun stop() {
        if (!playing) return
        playing = false
        benchmark = null
        selectMesh(0)
        Log.i(LogTag, "Show stopped")
    }

    fun advance(deltaSeconds: Float) {
        if (!playing) return
        val measurement = benchmark
        val measureFrame = measurement?.sampling == true
        val callerTid = if (measureFrame) Process.myTid() else 0
        val cpuStart = if (measureFrame) Debug.threadCpuTimeNanos() else 0L
        val wallStart = if (measureFrame) SystemClock.elapsedRealtimeNanos() else 0L
        val frame = activeMesh
        Trace.beginSection(frame?.traceLabel ?: "Yanhe: firework frame 0")
        val updated = try {
            elapsed = (elapsed + deltaSeconds.coerceIn(0f, 0.1f)) % (2f * CycleSeconds)
            frame?.update(elapsed, callerTid) ?: true
        } finally {
            Trace.endSection()
        }
        if (!updated) {
            Log.e(LogTag, "Dynamic RawMesh rejected a firework frame")
            stop()
            return
        }
        if (measurement != null) {
            val cpu = if (measureFrame) {
                Debug.threadCpuTimeNanos() - cpuStart + (frame?.otherThreadCpuNanos ?: 0L)
            } else {
                0L
            }
            val wall = if (measureFrame) SystemClock.elapsedRealtimeNanos() - wallStart else 0L
            if (measurement.record(cpu, wall)) {
                if (measurement.finished) benchmark = null else selectMesh(measurement.pointCount)
            }
        }
    }

    private fun selectMesh(pointCount: Int) {
        val nextMesh = if (pointCount == 0) null else meshes.getOrPut(pointCount) {
            AnimatedFireworkMesh(owner, pointCount)
        }
        if (activeMesh === nextMesh) return
        activeMesh?.setVisible(false)
        activeMesh = nextMesh
        nextMesh?.setVisible(true)
    }

    override fun close() {
        stop()
        meshes.values.forEach { it.close() }
        meshes.clear()
    }
}

internal class AnimatedFireworkMesh(
    owner: Entity,
    private val pointCount: Int,
    private val shot: ProgramShot? = null,
    drawOrderGroup: DrawOrderGroup? = null,
) : AutoCloseable {
    val traceLabel = "Yanhe: firework frame $pointCount"
    private val rayCount = (pointCount - 64) / 4
    private val raysX = FloatArray(rayCount)
    private val raysY = FloatArray(rayCount)
    private val raysZ = FloatArray(rayCount)
    private val trajectoryScales = FloatArray(rayCount) { 1f }
    private val sizes = FloatArray(rayCount)
    private val brightness = FloatArray(rayCount)
    private val lifetimes = FloatArray(rayCount)
    private var seconds = 0f
    private var measuredCallerTid = 0
    var otherThreadCpuNanos = 0L
        private set
    private val writer = RawMeshBufferWriter { buffer ->
        val onOtherThread = measuredCallerTid != 0 && Process.myTid() != measuredCallerTid
        val cpuStart = if (onOtherThread) Debug.threadCpuTimeNanos() else 0L
        Trace.beginSection("Yanhe: write firework vertices")
        try {
            writeFrame(buffer)
            true
        } finally {
            Trace.endSection()
            if (onOtherThread) otherThreadCpuNanos = Debug.threadCpuTimeNanos() - cpuStart
        }
    }
    private val mesh: PointMesh
    private var pointSizeScale = 1f

    init {
        // Reserve 64 slots for two expanding rings, scattered embers, and the burst flash.
        require(pointCount > 64 && pointCount % 4 == 0)
        val goldenAngle = PI * (3.0 - sqrt(5.0))
        val phase = (shot?.seed ?: 0) * goldenAngle
        val random = Random(shot?.seed ?: 238)
        for (ray in 0 until rayCount) {
            val height = 1f - 2f * (ray + 0.5f) / rayCount
            val horizontal = sqrt(1f - height * height)
            val speed = 0.66f + (ray * 37 % 61) * 0.0057f
            val angle = ray * goldenAngle + phase
            val layeredShape = shot?.shape == BurstShape.Ring || shot?.shape == BurstShape.Heart
            if (layeredShape && ray % 4 == 0) {
                // A compact inner star shell borrows the real-world pistil arrangement.
                raysX[ray] = horizontal * cos(angle).toFloat() * speed
                raysY[ray] = height * speed
                raysZ[ray] = horizontal * sin(angle).toFloat() * speed
                trajectoryScales[ray] = 0.44f
            } else when (shot?.shape) {
                BurstShape.Ring -> {
                    // A toroidal shell keeps the ring readable while wrapping stars around depth.
                    val tubeAngle = ray * goldenAngle * 1.73f
                    val majorRadius = 0.84f + cos(tubeAngle).toFloat() * 0.10f
                    raysX[ray] = cos(angle).toFloat() * majorRadius
                    raysY[ray] = sin(angle).toFloat() * majorRadius
                    raysZ[ray] = sin(tubeAngle).toFloat() * 0.24f + cos(angle).toFloat() * 0.07f
                }
                BurstShape.Heart -> {
                    val sine = sin(angle)
                    val shellLayer = (ray % 3 - 1) * 0.045f
                    val outline = 0.89f + (ray % 17) * 0.013f + shellLayer
                    raysX[ray] = (sine * sine * sine * outline).toFloat()
                    raysY[ray] = ((13 * cos(angle) - 5 * cos(2 * angle) -
                        2 * cos(3 * angle) - cos(4 * angle) + 2) * outline / 16).toFloat()
                    // Front and rear arcs form a twisted shell around the familiar heart outline.
                    raysZ[ray] = (0.24f * sin(angle * 2.0).toFloat() + shellLayer * 1.4f + raysX[ray] * 0.12f)
                }
                else -> {
                    raysX[ray] = horizontal * cos(angle).toFloat() * speed
                    raysY[ray] = height * speed
                    raysZ[ray] = horizontal * sin(angle).toFloat() * speed
                }
            }
            sizes[ray] = 0.0048f + random.nextFloat() * 0.0024f
            brightness[ray] = 0.75f + random.nextFloat() * 0.25f
            // Every spark finishes within the existing 2.88-second shot window.
            lifetimes[ray] = 1.85f + random.nextFloat() * (FadeSeconds - 1.85f)
        }
        mesh = PointMesh.attach(
            owner,
            shot?.let { "program-shot-${it.id}" } ?: "firework-show-$pointCount",
            pointCount,
            BoundingBox(
                center = Vector3(0f, 0.02f, 0f),
                halfExtent = if (shot == null) Vector3(0.50f, 0.54f, 0.48f) else Vector3(0.78f, 0.73f, 0.48f),
            ),
            writer = writer,
            drawOrderGroup = drawOrderGroup,
        )
    }

    fun setVisible(visible: Boolean) {
        mesh.entity.enabled = visible
    }

    fun setPointSizeScale(scale: Float) {
        pointSizeScale = scale.coerceIn(0.20f, 1f)
    }

    fun update(elapsed: Float, callerTid: Int): Boolean {
        seconds = elapsed
        measuredCallerTid = callerTid
        otherThreadCpuNanos = 0L
        return mesh.update(writer)
    }

    override fun close() = mesh.close()

    private fun writeFrame(buffer: ByteBuffer) {
        val cool = shot == null && seconds >= CycleSeconds
        val time = if (cool) seconds - CycleSeconds else seconds
        val launching = time < LaunchSeconds
        val launch = (time / LaunchSeconds).coerceAtMost(1f)
        val age = (time - LaunchSeconds).coerceAtLeast(0f)
        val x = shot?.position?.x ?: if (cool) 0.068f else -0.068f
        val y = (if (shot == null) -0.30f else -0.15f) + 0.405f * launch * (2f - launch)
        val palette = shot?.palette ?: if (cool) ShotPalette.Blue else ShotPalette.Gold
        if (launching) {
            writeLaunch(buffer, x, y, launch, palette)
            return
        }
        val reach = if (shot == null) 0.40f else 0.36f
        val spread = age / (age + 0.32f) * reach
        for (ray in 0 until rayCount) {
            val point = ray * 4
            val progress = (age / lifetimes[ray]).coerceIn(0f, 1f)
            val fade = 1f - progress * progress * progress
            val shimmer = 1f - 0.18f * progress + 0.18f * progress * sin(age * 31f + ray * 2.4f)
            val light = 255f * fade * brightness[ray] * shimmer
            val radius = sizes[ray] * (1f - progress * 0.42f) * pointSizeScale
            val baseColor = when (ray % 8) {
                0 -> 0xFF65D8
                1 -> 0xEFFF54
                2 -> if (palette == ShotPalette.Gold) 0xFF9A5A else 0x64CFFF
                else -> palette.spark
            }
            val cooling = if (palette == ShotPalette.Gold) 0x185AC4 else 0xD85475
            val rgb = blendSparkColor(baseColor, cooling, progress * progress * 0.7f)
            val core = blendSparkColor(rgb, 0xF4F7FF, (1f - progress) * 0.42f)
            val raySpread = spread * trajectoryScales[ray]
            val headX = x + raysX[ray] * raySpread
            val headY = y + raysY[ray] * raySpread - 0.061f * age * age
            val headZ = raysZ[ray] * raySpread
            writeGlowPoint(buffer, point, headX, headY, headZ, radius, core, light.toInt())
            writeGlowPoint(buffer, point + 1, headX, headY, headZ, radius * 3.1f, rgb, (light * 0.50f).toInt())
            var previousX = headX
            var previousY = headY
            var previousZ = headZ
            for (section in 0..1) {
                val sampleAge = (age - (section + 1) * 0.12f).coerceAtLeast(0f)
                val sampleSpread = sampleAge / (sampleAge + 0.32f) * reach
                val trailSpread = sampleSpread * trajectoryScales[ray]
                val tailX = x + raysX[ray] * trailSpread
                val tailY = y + raysY[ray] * trailSpread - 0.061f * sampleAge * sampleAge
                val tailZ = raysZ[ray] * trailSpread
                writeGlowStreak(
                    buffer, point + 2 + section,
                    previousX, previousY, previousZ, tailX, tailY, tailZ,
                    radius * (1.15f - section * 0.4f), rgb,
                    (light * (0.82f - section * 0.38f)).toInt(),
                )
                previousX = tailX
                previousY = tailY
                previousZ = tailZ
            }
        }
        writeBurstLayers(buffer, x, y, age, palette)
    }

    private fun writeLaunch(buffer: ByteBuffer, x: Float, y: Float, launch: Float, palette: ShotPalette) {
        val alpha = (launch * 6.25f).coerceAtMost(1f)
        for (ray in 0 until rayCount) {
            val point = ray * 4
            val tail = (ray % 29) * 0.0036f * launch
            val spread = 0.008f * launch
            val raySpread = spread * trajectoryScales[ray]
            val headX = x + raysX[ray] * raySpread
            val headY = y + raysY[ray] * raySpread - tail
            val headZ = raysZ[ray] * raySpread
            val light = if (ray % 7 == 0) 175f * alpha else 10f * alpha
            writeGlowPoint(buffer, point, headX, headY, headZ, sizes[ray] * pointSizeScale, 0xF4F7FF, light.toInt())
            writeGlowPoint(buffer, point + 1, headX, headY, headZ, sizes[ray] * 3f * pointSizeScale,
                palette.spark, (light * 0.18f).toInt())
            writeGlowStreak(buffer, point + 2, headX, headY, headZ,
                headX, headY - 0.014f * launch, headZ, sizes[ray] * 0.7f * pointSizeScale, palette.spark, (light * 0.6f).toInt())
            writeGlowPoint(buffer, point + 3, headX, headY, headZ, 0f, palette.spark, 0)
        }
        for (point in rayCount * 4 until pointCount) {
            writeGlowPoint(buffer, point, x, y, 0f, 0f, 0, 0)
        }
    }

    private fun writeBurstLayers(buffer: ByteBuffer, x: Float, y: Float, age: Float, palette: ShotPalette) {
        val start = rayCount * 4
        // Two independent pulses expand and fade on different envelopes.
        for (ring in 0..1) {
            val ringAge = age - ring * 0.10f
            val progress = (ringAge / 0.64f).coerceIn(0f, 1f)
            val reach = if (shot == null) 0.34f else 0.39f
            val radius = 0.025f + reach * progress * (2f - progress)
            val light = if (ringAge < 0f) 0 else ((1f - progress) * (1f - progress) * 235f).toInt()
            for (segment in 0 until 24) {
                val headX = PulseX[segment] * radius
                val tailX = PulseX[segment + 1] * radius
                val headY = PulseY[segment] * radius
                val tailY = PulseY[segment + 1] * radius
                writeGlowStreak(buffer, start + ring * 24 + segment,
                    x + headX, y + headY, headX * 0.18f,
                    x + tailX, y + tailY, tailX * 0.18f,
                    (0.007f * (1f - progress) + 0.001f) * pointSizeScale, palette.core, light)
            }
        }
        for (ember in 0 until 12) {
            val ray = ember * rayCount / 12
            val progress = (age / FadeSeconds).coerceIn(0f, 1f)
            val spread = age / (age + 0.5f) * 0.21f
            val light = ((1f - progress) * (1f - progress) * 185f).toInt()
            writeGlowPoint(buffer, start + 48 + ember,
                x + raysX[ray] * spread, y + raysY[ray] * spread - 0.048f * age * age,
                raysZ[ray] * spread, 0.009f * (1f - progress) * pointSizeScale, palette.core, light)
        }
        val flash = (1f - age / 0.34f).coerceIn(0f, 1f)
        writeGlowPoint(buffer, start + 60, x, y, 0f, (0.11f + age.coerceAtMost(0.34f) * 0.23f) * pointSizeScale,
            palette.spark, (flash * flash * 170f).toInt())
        writeGlowPoint(buffer, start + 61, x, y, 0f, 0.045f * pointSizeScale, palette.core, (flash * 240f).toInt())
        writeGlowStreak(buffer, start + 62, x - 0.09f * flash, y, 0f, x + 0.09f * flash, y, 0f,
            0.004f * pointSizeScale, palette.core, (flash * 200f).toInt())
        writeGlowPoint(buffer, start + 63, x, y, 0f, 0.014f * pointSizeScale, 0xF4F7FF, (flash * 255f).toInt())
    }
}

private fun blendSparkColor(from: Int, to: Int, amount: Float): Int {
    val weight = amount.coerceIn(0f, 1f)
    val red = ((from and 255) * (1f - weight) + (to and 255) * weight).toInt()
    val green = (((from ushr 8) and 255) * (1f - weight) + ((to ushr 8) and 255) * weight).toInt()
    val blue = (((from ushr 16) and 255) * (1f - weight) + ((to ushr 16) and 255) * weight).toInt()
    return red or (green shl 8) or (blue shl 16)
}

private class FireworkBenchmark {
    private val counts = intArrayOf(0, 400, 800, ShowPointCount)
    private val cpu = LongArray(SampleFrames)
    private val wall = LongArray(SampleFrames)
    private var phase = 0
    private var frame = 0
    val pointCount: Int get() = counts[phase]
    val sampling: Boolean get() = frame >= WarmupFrames
    val finished: Boolean get() = phase == counts.size

    fun record(cpuNanos: Long, wallNanos: Long): Boolean {
        if (sampling) {
            cpu[frame - WarmupFrames] = cpuNanos
            wall[frame - WarmupFrames] = wallNanos
        }
        frame++
        if (frame < WarmupFrames + SampleFrames) return false
        cpu.sort()
        wall.sort()
        Log.i(
            LogTag,
            "Benchmark points=$pointCount frames=$SampleFrames warmup=$WarmupFrames " +
                "cpuP50Ns=${cpu[499]} cpuP95Ns=${cpu[949]} " +
                "wallP50Ns=${wall[499]} wallP95Ns=${wall[949]}",
        )
        phase++
        frame = 0
        if (finished) Log.i(LogTag, "Benchmark complete")
        return true
    }

    private companion object {
        const val WarmupFrames = 90
        const val SampleFrames = 1000
    }
}
