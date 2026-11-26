package app.yanhe.fireworks.content

import android.os.Debug
import android.os.Process
import android.os.SystemClock
import android.os.Trace
import android.util.Log
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.Component
import com.pico.spatial.core.ecs.Entity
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

private const val ShowPointCount = 1200
private const val CycleSeconds = 3.2f
private const val LaunchSeconds = 0.65f
private const val FadeSeconds = 2.23f
private const val LogTag = "YanheShow"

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
) : AutoCloseable {
    val traceLabel = "Yanhe: firework frame $pointCount"
    private val raysX = FloatArray(pointCount)
    private val raysY = FloatArray(pointCount)
    private val raysZ = FloatArray(pointCount)
    private val sizes = FloatArray(pointCount)
    private val brightness = FloatArray(pointCount)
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

    init {
        // Four samples share each trajectory, forming a head and a short luminous trail.
        val goldenAngle = PI * (3.0 - sqrt(5.0))
        val phase = (shot?.seed ?: 0) * goldenAngle
        val rayCount = (pointCount + 3) / 4
        for (index in 0 until pointCount) {
            val ray = index / 4
            val height = 1f - 2f * (ray + 0.5f) / rayCount
            val horizontal = sqrt(1f - height * height)
            val speed = 0.66f + (ray * 37 % 61) * 0.0057f
            val angle = ray * goldenAngle + phase
            when (shot?.shape) {
                BurstShape.Ring -> {
                    val ring = 0.94f + (ray % 13) * 0.01f
                    raysX[index] = cos(angle).toFloat() * ring
                    raysY[index] = sin(angle).toFloat() * ring
                    raysZ[index] = height * 0.13f + raysX[index] * 0.22f
                }
                BurstShape.Heart -> {
                    val sine = sin(angle)
                    val outline = 0.89f + (ray % 17) * 0.013f
                    raysX[index] = (sine * sine * sine * outline).toFloat()
                    raysY[index] = ((13 * cos(angle) - 5 * cos(2 * angle) -
                        2 * cos(3 * angle) - cos(4 * angle) + 2) * outline / 16).toFloat()
                    raysZ[index] = height * 0.21f + raysX[index] * 0.16f
                }
                else -> {
                    raysX[index] = horizontal * cos(angle).toFloat() * speed
                    raysY[index] = height * speed
                    raysZ[index] = horizontal * sin(angle).toFloat() * speed
                }
            }
            sizes[index] = 0.006f + (ray % 7) * 0.00055f
            brightness[index] = 0.72f + (ray * 13 % 17) * 0.017f
        }
        mesh = PointMesh.attach(
            owner,
            shot?.let { "program-shot-${it.id}" } ?: "firework-show-$pointCount",
            pointCount,
            BoundingBox(
                center = Vector3(0f, 0f, 0f),
                halfExtent = if (shot == null) Vector3(0.41f, 0.45f, 0.41f) else Vector3(0.62f, 0.52f, 0.41f),
            ),
            writer,
        )
    }

    fun setVisible(visible: Boolean) {
        mesh.entity.enabled = visible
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
        val progress = (age / FadeSeconds).coerceAtMost(1f)
        val alpha = (1f - progress) * (1f - progress * 0.35f)
        val x = shot?.position?.x ?: if (cool) 0.068f else -0.068f
        val y = (if (shot == null) -0.30f else -0.15f) + 0.405f * launch * (2f - launch)
        val launchAlpha = launch.coerceAtMost(0.16f) * 6.25f
        val palette = shot?.palette
        for (index in 0 until pointCount) {
            val ray = index / 4
            val trail = index % 4
            val highlight = ray % 7 == 0
            val rgb = when {
                launching || (highlight && trail == 0) -> 0xE8F7FF
                palette == ShotPalette.Gold -> when (ray % 5) {
                    0 -> 0x718BFF
                    1 -> 0xB5EFFF
                    else -> palette.spark
                }
                palette == ShotPalette.Blue -> when (ray % 5) {
                    0 -> 0xFF74C7
                    1 -> 0xFFF1A0
                    else -> palette.spark
                }
                cool -> if (ray % 3 == 0) 0xFFE27A else 0xFF9B39
                else -> if (ray % 3 == 0) 0x71DBFF else 0x258CFF
            }
            val sampleAge = (age - trail * 0.055f).coerceAtLeast(0f)
            val spread = if (launching) 0.008f * launch else sampleAge / (sampleAge + 0.49f) *
                if (shot == null) 0.36f else 0.29f
            val tail = if (launching) (ray % 29) * 0.0036f * launch else 0.061f * sampleAge * sampleAge
            val light = if (launching) {
                if (trail == 0 && highlight) 210f * launchAlpha else 12f * launchAlpha
            } else {
                255f * alpha * brightness[index] * (1f - trail * 0.18f)
            }
            writeGlowPoint(
                buffer, index,
                x + raysX[index] * spread,
                y + raysY[index] * spread - tail,
                raysZ[index] * spread,
                sizes[index] * (1f - trail * 0.12f), rgb, light.toInt(),
            )
        }
        // A brief, broad flash gives the burst a luminous center before the sparks spread.
        if (!launching && pointCount > 0) {
            val flash = (1f - age / 0.32f).coerceIn(0f, 1f)
            writeGlowPoint(buffer, pointCount - 1, x, y, 0f, 0.07f, palette?.core ?: 0xB8E7FF, (flash * 220).toInt())
        }
    }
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
