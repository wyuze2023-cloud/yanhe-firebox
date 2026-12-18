package app.yanhe.fireworks.content

import android.os.Debug
import android.os.Process
import android.os.SystemClock
import android.os.Trace
import android.util.Log
import app.yanhe.fireworks.content.FireworkTiming.MotionSeconds
import app.yanhe.fireworks.content.FireworkTiming.LaunchSeconds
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
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

private const val ShowPointCount = 3400
private const val CycleSeconds = 4.0f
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
            frame?.update(elapsed, callerTid) != MeshWrite.Failed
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
    reflected: Boolean = false,
) : AutoCloseable {
    val traceLabel = "Yanhe: firework frame $pointCount"
    private val geometry = FireworkFrame(pointCount, shot, reflected)
    private var seconds = 0f
    private var measuredCallerTid = 0
    var otherThreadCpuNanos = 0L
        private set
    private val writer = RawMeshBufferWriter { buffer ->
        val onOtherThread = measuredCallerTid != 0 && Process.myTid() != measuredCallerTid
        val cpuStart = if (onOtherThread) Debug.threadCpuTimeNanos() else 0L
        Trace.beginSection("Yanhe: write firework vertices")
        try {
            geometry.writeFrame(buffer, seconds)
            true
        } finally {
            Trace.endSection()
            if (onOtherThread) otherThreadCpuNanos = Debug.threadCpuTimeNanos() - cpuStart
        }
    }
    private val mesh: PointMesh

    init {
        mesh = PointMesh.attach(
            owner,
            shot?.let { "program-shot-${it.id}" } ?: "firework-show-$pointCount",
            pointCount,
            BoundingBox(
                center = Vector3(0f, 0.02f, 0f),
                halfExtent = if (shot == null) Vector3(0.50f, 0.62f, 0.48f) else Vector3(1.32f, 1.77f, 1f),
            ),
            writer = writer,
            drawOrderGroup = drawOrderGroup,
        )
    }

    fun setVisible(visible: Boolean) {
        mesh.entity.enabled = visible
    }

    fun setLayout(layout: ShowLayout) = geometry.setLayout(layout)

    fun update(elapsed: Float, callerTid: Int): MeshWrite {
        seconds = elapsed
        measuredCallerTid = callerTid
        otherThreadCpuNanos = 0L
        return mesh.updateAnimation(writer)
    }

    override fun close() = mesh.close()
}

/** The same time and seed produce the same vertices on replay, without a history buffer. */
internal class FireworkFrame(private val pointCount: Int, private val shot: ProgramShot?, reflected: Boolean = false) {
    private val side = if (reflected) -1f else 1f
    var pointSizeScale = 1f
    private var bloomScale = 1f
    private var extraRise = 0f
    private var sinPitch = 0f
    private var cosPitch = 1f
    private var sinYaw = 0f
    private var cosYaw = 1f

    fun setLayout(layout: ShowLayout) {
        pointSizeScale = layout.pointScale.coerceIn(.20f, 1f)
        bloomScale = layout.bloomScale
        extraRise = layout.extraRise
        if (shot == null || shot.recipe != null ||
            (shot.shape != BurstShape.Heart && shot.shape != BurstShape.Ring)) return
        // Aim the whole shell at the nominal seat, never at a moving head. Inverse
        // mirror the bearing because paired shots are reflected after rotation.
        val dx = (layout.origin.x + shot.burstX * layout.fieldScale) * side
        val dy = layout.origin.y + (shot.burstY + extraRise) * layout.fieldScale - ShowEyeHeight
        val distance = -layout.origin.z
        val weight = layout.facingWeight
        val pitch = atan2(dy, sqrt(dx * dx + distance * distance)) * weight
        val yaw = atan2(-dx, distance) * weight
        sinPitch = sin(pitch)
        cosPitch = cos(pitch)
        sinYaw = sin(yaw)
        cosYaw = cos(yaw)
    }

    private val rayCount = (pointCount - 64) / 3
    private val flashKeys = IntArray(rayCount) { SparkFlash.key(shot?.seed ?: 238, it) }
    private val raysX = FloatArray(rayCount)
    private val raysY = FloatArray(rayCount)
    private val raysZ = FloatArray(rayCount)
    private val subX = FloatArray(rayCount)
    private val subY = FloatArray(rayCount)
    private val subZ = FloatArray(rayCount)
    private val stageDelays = FloatArray(rayCount)
    private val trajectoryScales = FloatArray(rayCount) { 1f }
    private val sizes = FloatArray(rayCount)
    private val brightness = FloatArray(rayCount)
    private val lifetimes = FloatArray(rayCount)

    init {
        // Reserve 64 slots for two expanding rings, scattered embers, and the burst flash.
        require(pointCount > 64 && pointCount % 4 == 0)
        val goldenAngle = PI * (3.0 - sqrt(5.0))
        val phase = (shot?.seed ?: 0) * goldenAngle
        val random = Random(shot?.seed ?: 238)
        val recipe = shot?.recipe
        val recipePhase = (((shot?.seed ?: 0) % 1024) / 1024.0 * 2.0 * PI).toFloat()
        val heartSamples = (rayCount + 2) / 3
        val heartOutlineSamples = (heartSamples - (heartSamples + 8) / 9).coerceAtLeast(1)
        val shape = shot?.shape
        for (ray in 0 until rayCount) {
            val height = 1f - 2f * (ray + 0.5f) / rayCount
            val horizontal = sqrt(1f - height * height)
            // Wide speed spread (3x) breaks the uniform 'flower petals' look.
            val speed = 0.44f + ((ray * 37 % 61) / 60f) * 0.88f
            val isHeart = shape == BurstShape.Heart
            val heartSample = ray / 3
            val layeredShape = shape == BurstShape.Ring || shape == BurstShape.Heart ||
                shape == BurstShape.Chrysanthemum
            val innerStar = when (shape) {
                BurstShape.Ring -> ray % 7 == 0
                BurstShape.Heart -> heartSample % 9 == 0
                BurstShape.Chrysanthemum -> ray % 5 == 0
                else -> false
            }
            val angle = if (isHeart && !innerStar) {
                // Skip the inner-star groups so the remaining contour has evenly spaced samples.
                val contourSample = heartSample - heartSample / 9 - 1
                HeartContour.angleAt(contourSample.toDouble() / heartOutlineSamples + phase / (2 * PI))
            } else {
                (if (isHeart) heartSample else ray) * goldenAngle + phase
            }
            val recipeDirection = recipe?.let {
                recipeDirection(it, ray, rayCount, goldenAngle.toFloat(), recipePhase)
            }
            if (recipeDirection != null) {
                raysX[ray] = recipeDirection.x
                raysY[ray] = recipeDirection.y
                raysZ[ray] = recipeDirection.z * recipe.depth
            } else if (layeredShape && innerStar) {
                // A compact inner star shell borrows the real-world pistil arrangement.
                raysX[ray] = horizontal * cos(angle).toFloat() * speed
                raysY[ray] = height * speed
                raysZ[ray] = horizontal * sin(angle).toFloat() * speed
                trajectoryScales[ray] = when (shape) {
                    BurstShape.Chrysanthemum -> .48f
                    BurstShape.Ring -> .24f
                    else -> .44f
                }
            } else when (shape) {
                BurstShape.Ring -> {
                    // A toroidal shell keeps the ring readable while wrapping stars around depth.
                    val tubeAngle = ray * goldenAngle * 1.73f
                    val majorRadius = 0.92f + cos(tubeAngle).toFloat() * 0.068f
                    raysX[ray] = cos(angle).toFloat() * majorRadius
                    raysY[ray] = sin(angle).toFloat() * majorRadius
                    raysZ[ray] = sin(tubeAngle).toFloat() * 0.15f + cos(angle).toFloat() * 0.14f
                }
                BurstShape.Heart -> {
                    val shell = ray % 3
                    val depthLayer = shell - 1
                    val shellScale = if (shell == 1) 1f else 0.94f
                    val shellAngle = angle + depthLayer * 0.025f
                    val shellSine = sin(shellAngle)
                    val outline = shellScale + sin(ray * 2.17f) * 0.012f
                    raysX[ray] = (shellSine * shellSine * shellSine * outline).toFloat()
                    raysY[ray] = ((13 * cos(shellAngle) - 5 * cos(2 * shellAngle) -
                        2 * cos(3 * shellAngle) - cos(4 * shellAngle) + 2) * outline / 16).toFloat()
                    // Symmetric depth, tapering at the cleft and the tip so the layers meet.
                    raysZ[ray] = depthLayer * (.045f + .125f * (shellSine * shellSine).toFloat())
                }
                BurstShape.Chrysanthemum -> {
                    // 29/47 nearly cancels the golden-angle step. That locked short
                    // rays to one sector, leaving a straight notch in the outer shell.
                    val shellSpeed = .78f + random.nextFloat() * .36f
                    raysX[ray] = horizontal * cos(angle).toFloat() * shellSpeed
                    raysY[ray] = height * shellSpeed
                    raysZ[ray] = horizontal * sin(angle).toFloat() * shellSpeed
                }
                BurstShape.Willow -> {
                    // Bundles of descending branches, with each bundle sharing a
                    // bearing and shedding slower, lower sparks along its length.
                    val branch = ray % 71
                    val bearing = branch * goldenAngle + phase + (random.nextFloat() - .5f) * .047f
                    val heightBand = (branch * 29 % 71) / 70f
                    val canopySpeed = .70f + random.nextFloat() * .36f
                    val span = (.98f - .45f * heightBand * heightBand) * canopySpeed
                    raysX[ray] = cos(bearing).toFloat() * span
                    raysY[ray] = (.02f + heightBand * .84f) * canopySpeed
                    raysZ[ray] = sin(bearing).toFloat() * span
                }
                BurstShape.Palm -> {
                    val arm = ray % 7
                    val armIndex = ray / 7
                    val armAzimuth = arm * (2.0 * PI / 7.0) + phase + ((armIndex % 5) - 2) * 0.045
                    val armElevation = 0.28f + (arm % 3) * 0.18f + ((armIndex % 7) - 3) * 0.035f
                    val armHoriz = sqrt((1f - armElevation * armElevation).coerceAtLeast(0.05f))
                    val armSpeed = 0.65f + (armIndex % 13) / 12f * 0.55f
                    raysX[ray] = armHoriz * cos(armAzimuth).toFloat() * armSpeed
                    raysY[ray] = armElevation * armSpeed
                    raysZ[ray] = armHoriz * sin(armAzimuth).toFloat() * armSpeed
                }
                BurstShape.Saturn -> {
                    if (ray % 3 == 0) {
                        // Tilted equatorial ring around the central sphere.
                        val ringAngle = (ray / 3) * goldenAngle * 2.1f + phase
                        val tubeAngle = ray * 1.37f
                        val rx = cos(ringAngle).toFloat() * (0.98f + cos(tubeAngle).toFloat() * 0.07f)
                        val ry = sin(tubeAngle).toFloat() * 0.08f
                        val rz = sin(ringAngle).toFloat() * (0.98f + cos(tubeAngle).toFloat() * 0.07f)
                        val tiltX = 0.48f
                        val tiltZ = -0.34f
                        val y1 = ry * cos(tiltX) - rz * sin(tiltX)
                        val z1 = ry * sin(tiltX) + rz * cos(tiltX)
                        raysX[ray] = rx * cos(tiltZ) - y1 * sin(tiltZ)
                        raysY[ray] = rx * sin(tiltZ) + y1 * cos(tiltZ)
                        raysZ[ray] = z1
                    } else {
                        val coreSpeed = 0.68f + ((ray * 23 % 31) / 30f) * 0.34f
                        raysX[ray] = horizontal * cos(angle).toFloat() * coreSpeed
                        raysY[ray] = height * coreSpeed
                        raysZ[ray] = horizontal * sin(angle).toFloat() * coreSpeed
                        trajectoryScales[ray] = 0.50f
                    }
                }
                BurstShape.DoublePeony -> {
                    val isInnerStage = ray % 2 == 1
                    val peonySpeed = if (isInnerStage) {
                        0.70f + ((ray * 31 % 43) / 42f) * 0.35f
                    } else {
                        0.82f + ((ray * 37 % 53) / 52f) * 0.38f
                    }
                    raysX[ray] = horizontal * cos(angle).toFloat() * peonySpeed
                    raysY[ray] = height * peonySpeed
                    raysZ[ray] = horizontal * sin(angle).toFloat() * peonySpeed
                    trajectoryScales[ray] = if (isInnerStage) 0.72f else 1.05f
                    stageDelays[ray] = if (isInnerStage) FireworkEventTiming.DoublePeonyDelay else 0f
                }
                BurstShape.Crossette -> {
                    val cluster = ray / 4
                    val sub = ray % 4
                    val clusterCount = (rayCount + 3) / 4
                    val ch = 1f - 2f * (cluster + 0.5f) / clusterCount
                    val choriz = sqrt((1f - ch * ch).coerceAtLeast(0f))
                    val cangle = cluster * goldenAngle + phase
                    val cspeed = 0.78f + ((cluster * 17 % 29) / 28f) * 0.34f
                    val dx = choriz * cos(cangle).toFloat()
                    val dy = ch
                    val dz = choriz * sin(cangle).toFloat()
                    raysX[ray] = dx * cspeed
                    raysY[ray] = dy * cspeed
                    raysZ[ray] = dz * cspeed
                    // Build two orthonormal tangent vectors for the 4-way cross split.
                    val ux = if (kotlin.math.abs(dy) < 0.9f) -dz else 1f
                    val uy = 0f
                    val uz = if (kotlin.math.abs(dy) < 0.9f) dx else 0f
                    val uLen = sqrt(ux * ux + uy * uy + uz * uz).coerceAtLeast(0.001f)
                    val t1x = ux / uLen
                    val t1y = uy / uLen
                    val t1z = uz / uLen
                    val t2x = dy * t1z - dz * t1y
                    val t2y = dz * t1x - dx * t1z
                    val t2z = dx * t1y - dy * t1x
                    when (sub) {
                        0 -> { subX[ray] = t1x; subY[ray] = t1y; subZ[ray] = t1z }
                        1 -> { subX[ray] = -t1x; subY[ray] = -t1y; subZ[ray] = -t1z }
                        2 -> { subX[ray] = t2x; subY[ray] = t2y; subZ[ray] = t2z }
                        else -> { subX[ray] = -t2x; subY[ray] = -t2y; subZ[ray] = -t2z }
                    }
                    stageDelays[ray] = FireworkEventTiming.crossetteDelay(cluster)
                }
                BurstShape.Crackling -> {
                    val clusterCount = 20
                    val cluster = ray % clusterCount
                    val ch = 1f - 2f * (cluster + 0.5f) / clusterCount
                    val choriz = sqrt((1f - ch * ch).coerceAtLeast(0f))
                    val cangle = cluster * goldenAngle + phase
                    val cspeed = 0.65f + ((cluster * 13 % 19) / 18f) * 0.42f
                    raysX[ray] = choriz * cos(cangle).toFloat() * cspeed
                    raysY[ray] = ch * cspeed
                    raysZ[ray] = choriz * sin(cangle).toFloat() * cspeed
                    val localH = 1f - 2f * ((ray / clusterCount) + 0.5f) / (rayCount / clusterCount + 1)
                    val localHoriz = sqrt((1f - localH * localH).coerceAtLeast(0f))
                    val localAngle = ray * goldenAngle * 2.3f
                    val localSpeed = 0.55f + random.nextFloat() * 0.55f
                    subX[ray] = localHoriz * cos(localAngle).toFloat() * localSpeed
                    subY[ray] = localH * localSpeed
                    subZ[ray] = localHoriz * sin(localAngle).toFloat() * localSpeed
                    stageDelays[ray] = FireworkEventTiming.cracklingDelay(cluster)
                }
                else -> {
                    raysX[ray] = horizontal * cos(angle).toFloat() * speed
                    raysY[ray] = height * speed
                    raysZ[ray] = horizontal * sin(angle).toFloat() * speed
                }
            }
            val heroRay = ray % 7 == 0
            val sizeBoost = when (shape) {
                BurstShape.Palm -> 1.28f
                BurstShape.Ring -> if (innerStar) 1f else 1.19f
                else -> 1f
            }
            sizes[ray] = ((if (heroRay) 0.0072f else 0.0046f) + random.nextFloat() * 0.0028f) * sizeBoost
            stageDelays[ray] *= FireworkTiming.MotionRate
            brightness[ray] = 0.75f + random.nextFloat() * 0.25f
            // Burst age excludes ascent. All sparks reach zero before the mesh is hidden.
            lifetimes[ray] = when {
                shape == BurstShape.Heart || shape == BurstShape.Willow ->
                    MotionSeconds * (0.95f + random.nextFloat() * 0.05f)
                stageDelays[ray] > 0f && shape == BurstShape.DoublePeony ->
                    (MotionSeconds - stageDelays[ray]) * (0.92f + random.nextFloat() * 0.08f)
                else -> 1.85f + random.nextFloat() * (MotionSeconds - 1.85f)
            }
        }
    }

    fun writeFrame(buffer: ByteBuffer, seconds: Float) {
        val cool = shot == null && seconds >= CycleSeconds
        val time = if (cool) seconds - CycleSeconds else seconds
        val launching = time < LaunchSeconds
        val launch = (time / LaunchSeconds).coerceAtMost(1f)
        val age = (time - LaunchSeconds).coerceAtLeast(0f) * FireworkTiming.MotionRate
        val x = shot?.let { it.formation.x(it.position, launch) } ?: if (cool) 0.068f else -0.068f
        val y = shot?.let { it.formation.y(it.position, launch, extraRise) } ?: FireworkTiming.launchHeight(-0.30f, launch)
        val palette = shot?.palette ?: if (cool) ShotPalette.Blue else ShotPalette.Gold
        val recipe = shot?.recipe
        if (launching) {
            writeLaunch(buffer, x, y, launch, palette, recipe)
            return
        }
        val reach = if (shot == null) 0.40f else 0.36f * shot.formation.radiusScale(shot.position) * bloomScale
        val shape = shot?.shape
        val isHeart = shape == BurstShape.Heart
        val isWillow = recipe?.pattern == FireworkPattern.WillowRain || shape == BurstShape.Willow
        val gravity = recipe?.gravity ?: when (shape) {
            BurstShape.Heart -> 0.008f
            BurstShape.Ring -> .022f
            BurstShape.Willow -> .143f
            BurstShape.Palm -> 0.082f
            BurstShape.Chrysanthemum -> 0.048f
            else -> 0.061f
        }
        val drag = when {
            isHeart -> 2.8f
            shape == BurstShape.Ring || shape == BurstShape.Saturn -> 2.4f
            shape == BurstShape.Chrysanthemum -> 1.45f
            isWillow -> 1.1f
            shape == BurstShape.Palm -> 1.35f
            else -> 1.8f
        }
        val initialSpeed = when {
            isHeart -> 1.38f
            shape == BurstShape.Ring || shape == BurstShape.Saturn -> 1.28f
            shape == BurstShape.Chrysanthemum -> 1.32f
            shape == BurstShape.Palm -> 1.26f
            else -> 1.18f
        } * (recipe?.spread ?: 1f)
        // Closed-form quadratic drag: x(t) = ln(1 + c * v0 * t) / c
        val spread = (ln(1f + drag * initialSpeed * age) / drag) * reach
        val swirlAngle = when (recipe?.pattern) {
            FireworkPattern.SpiralGalaxy -> age * 1.45f
            FireworkPattern.DoubleHelix -> age * 1.85f
            FireworkPattern.PrismOrbit -> age * 1.15f
            FireworkPattern.TidalWave -> age * 0.65f
            else -> 0f
        }
        val cosSwirl = cos(swirlAngle)
        val sinSwirl = sin(swirlAngle)
        for (ray in 0 until rayCount) {
            val point = ray * 3
            val delay = stageDelays[ray]
            val isDoubleStage = shape == BurstShape.DoublePeony && delay > 0f
            val rayAge = if (isDoubleStage) (age - delay).coerceAtLeast(0f) else age
            if (isDoubleStage && age < delay) {
                writeGlowPoint(buffer, point, x, y, 0f, 0f, 0, 0)
                writeGlowPoint(buffer, point + 1, x, y, 0f, 0f, 0, 0)
                writeGlowPoint(buffer, point + 2, x, y, 0f, 0f, 0, 0)
                continue
            }
            val progress = (rayAge / lifetimes[ray]).coerceIn(0f, 1f)
            val fade = if (isHeart) FireworkTiming.heartOpacity(rayAge, lifetimes[ray])
                else 1f - progress * progress * progress
            val key = flashKeys[ray]
            val group = SparkFlash.group(key)
            val twinkle = SparkFlash.pulse(key, rayAge / FireworkTiming.MotionRate, progress)
            val crackle = if (shape == BurstShape.Crackling) sparkEase((age - delay) / .14f) else 0f
            val secondary = if (shape == BurstShape.Crossette || shape == BurstShape.Crackling) {
                sparkEase((age - delay) / .045f) * sparkEase((delay + .22f - age) / .11f)
            } else 0f
            val shimmer = 1f - .18f * progress + .36f * twinkle
            val ignition = if (isDoubleStage) sparkEase(rayAge / .075f) else 1f
            val light = 255f * fade * brightness[ray] * shimmer * ignition
            val radius = sizes[ray] * (1f - progress * 0.42f) * pointSizeScale
            // Preserve the chosen hue through the readable part of the shell.
            // Use a pale metal ring, a delayed inner crown and gold-tipped willow strands.
            val body = recipe?.colorAt(ray.toFloat() / rayCount, ray % 9 == 0) ?: when {
                shape == BurstShape.Saturn && ray % 3 == 0 -> blendSparkColor(palette.core, 0xFFF0C4, .54f)
                isDoubleStage -> blendSparkColor(palette.core, 0xFFCE60, .38f)
                isWillow && ray % 6 == 0 -> 0xFFD078
                shape == BurstShape.Chrysanthemum && ray % 5 == 0 -> palette.core
                ray % 11 == 0 -> palette.core
                else -> palette.spark
            }
            val color = if (recipe != null) body else when {
                crackle > 0f -> blendSparkColor(body, 0xFFDA86, crackle)
                secondary > 0f -> blendSparkColor(body, palette.core, secondary)
                else -> body
            }
            val cooling = recipe?.secondaryColor ?: when {
                isWillow && ray % 6 == 0 -> 0xFF801D
                crackle > 0f -> blendSparkColor(palette.cooling, 0xF78330, crackle)
                else -> palette.cooling
            }
            val rgb = meshRgb(when {
                progress < .13f -> blendSparkColor(0xFFF4E8, color, sparkEase(progress / .13f))
                progress < .48f -> color
                progress < .82f -> blendSparkColor(color, cooling, sparkEase((progress - .48f) / .34f))
                else -> blendSparkColor(cooling, 0x49180C, sparkEase((progress - .82f) / .18f))
            })
            val core = blendSparkColor(rgb, 0xFFFFFF, (1f - progress) * .32f)
            // Rigid pitch then yaw preserves distances and applies equally to the head and its trail.
            val pitchedZ = sinPitch * raysY[ray] + cosPitch * raysZ[ray]
            val rawX = cosYaw * raysX[ray] + sinYaw * pitchedZ
            val rawY = cosPitch * raysY[ray] - sinPitch * raysZ[ray]
            val rawZ = cosYaw * pitchedZ - sinYaw * raysX[ray]
            val dirX = if (swirlAngle == 0f) rawX else rawX * cosSwirl - rawZ * sinSwirl
            val dirZ = if (swirlAngle == 0f) rawZ else rawX * sinSwirl + rawZ * cosSwirl
            val raySpread = if (isDoubleStage) {
                (ln(1f + drag * initialSpeed * rayAge) / drag) * reach * trajectoryScales[ray]
            } else {
                spread * trajectoryScales[ray]
            }
            val subAge = if ((shape == BurstShape.Crossette || shape == BurstShape.Crackling) && age > delay) {
                age - delay
            } else 0f
            val subReach = when (shape) {
                BurstShape.Crossette -> if (subAge > 0f) (ln(1f + 3.2f * 0.95f * subAge) / 3.2f) * 0.24f * bloomScale else 0f
                BurstShape.Crackling -> if (subAge > 0f) (ln(1f + 3.6f * 1.15f * subAge) / 3.6f) * 0.18f * bloomScale else 0f
                else -> 0f
            }
            val breezeWeight = ((progress - 0.45f) / 0.55f).coerceIn(0f, 1f)
            val breezeScale = if (isWillow || shape == BurstShape.Palm || shape == BurstShape.Chrysanthemum) 0.022f else 0.009f
            val breezeX = breezeWeight * breezeScale * sin(age * 1.9f + ray * 0.13f)
            val breezeZ = breezeWeight * breezeScale * cos(age * 1.6f + ray * 0.17f)
            val dx = side * (dirX * raySpread + subX[ray] * subReach + breezeX)
            val dz = dirZ * raySpread + subZ[ray] * subReach + breezeZ
            val headX = x + dx
            val fall = if (shape == BurstShape.Willow && recipe == null)
                gravity * (1.22f - .53f * rawY) else gravity
            val headY = y + rawY * raySpread - fall * rayAge * rayAge + subY[ray] * subReach
            val headZ = dz
            val glint = maxOf(secondary, when {
                group >= 90 -> twinkle
                else -> .54f * twinkle
            })
            var previousX = headX
            var previousY = headY
            var previousZ = headZ
            val isCrossette = shape != BurstShape.Crossette && shape != BurstShape.Ring && ray % 11 == 0 && !isHeart && progress > 0.44f
            val trailStep = when {
                isHeart -> .092f
                shape == BurstShape.Ring -> .106f
                isWillow -> .32f
                shape == BurstShape.Chrysanthemum || shape == BurstShape.Palm -> 0.23f
                else -> 0.16f
            }
            for (section in 0..1) {
                val sampleAge = (rayAge - (section + 1) * trailStep).coerceAtLeast(0f)
                val sampleSpread = (ln(1f + drag * initialSpeed * sampleAge) / drag) * reach
                val trailSpread = sampleSpread * trajectoryScales[ray]
                val sampleSubAge = if ((shape == BurstShape.Crossette || shape == BurstShape.Crackling) && !isDoubleStage) {
                    (sampleAge - delay).coerceAtLeast(0f)
                } else 0f
                val sampleSubReach = when (shape) {
                    BurstShape.Crossette -> if (sampleSubAge > 0f) (ln(1f + 3.2f * 0.95f * sampleSubAge) / 3.2f) * 0.24f * bloomScale else 0f
                    BurstShape.Crackling -> if (sampleSubAge > 0f) (ln(1f + 3.6f * 1.15f * sampleSubAge) / 3.6f) * 0.18f * bloomScale else 0f
                    else -> 0f
                }
                val sampleBreeze = ((sampleAge / lifetimes[ray] - 0.45f) / 0.55f).coerceIn(0f, 1f)
                // A rotating recipe leaves its tail where it was, not on the current spoke.
                val previousAngle = if (age > 0f) swirlAngle * (age - rayAge + sampleAge) / age else 0f
                val previousCos = if (swirlAngle == 0f) 1f else cos(previousAngle)
                val previousSin = if (swirlAngle == 0f) 0f else sin(previousAngle)
                var tailX = x + side * ((rawX * previousCos - rawZ * previousSin) * trailSpread + subX[ray] * sampleSubReach +
                    sampleBreeze * breezeScale * sin(sampleAge * 1.9f + ray * 0.13f))
                var tailY = y + rawY * trailSpread - fall * sampleAge * sampleAge + subY[ray] * sampleSubReach
                var tailZ = (rawX * previousSin + rawZ * previousCos) * trailSpread + subZ[ray] * sampleSubReach +
                    sampleBreeze * breezeScale * cos(sampleAge * 1.6f + ray * 0.17f)
                if (section == 0) {
                    // Approximate 13 ms of travel, bounded to the distance already covered.
                    val exposure = .013f * FireworkTiming.MotionRate / (rayAge - sampleAge).coerceAtLeast(.013f)
                    writeStarGlint(
                        buffer, point, headX, headY, headZ,
                        radius * (1f + glint * (.25f + .2f * twinkle)), core, light.toInt(),
                        spikeScale = 2.8f, angleOffset = age * 2.2f + ray * .7f, strength = glint,
                        travelX = (headX - tailX) * exposure,
                        travelY = (headY - tailY) * exposure,
                        travelZ = (headZ - tailZ) * exposure,
                    )
                }
                if (isCrossette && section == 1) {
                    val split = (progress - 0.44f) * 0.14f
                    val sign = if (ray % 2 == 0) 1f else -1f
                    tailX += side * dirZ * split * sign
                    tailZ -= dirX * split * sign
                    tailY -= split * 0.35f
                }
                // Sample the light deposited earlier. No fast strobe is applied to old embers.
                val trailAge = rayAge - (rayAge - sampleAge) * .65f
                val trailLife = lifetimes[ray] + .10f + section * .055f
                val trailProgress = (trailAge / trailLife).coerceIn(0f, 1f)
                val trailFade = if (isHeart) FireworkTiming.heartOpacity(trailAge, trailLife)
                    else 1f - trailProgress * trailProgress * trailProgress
                val cutoff = sparkEase(minOf(lifetimes[ray] + .19f - rayAge, MotionSeconds - age) / .30f)
                val warmth = 1f - .20f * progress
                val trailLight = 255f * brightness[ray] * trailFade * cutoff * warmth * ignition
                writeGlowStreak(
                    buffer, point + 1 + section,
                    previousX, previousY, previousZ, tailX, tailY, tailZ,
                    radius * (1.25f - section * 0.42f), rgb,
                    (trailLight * (0.88f - section * 0.38f)).toInt(),
                )
                previousX = tailX
                previousY = tailY
                previousZ = tailZ
            }
        }
        writeBurstLayers(buffer, x, y, age, palette, gravity, recipe)
    }

    private fun writeLaunch(
        buffer: ByteBuffer,
        x: Float,
        y: Float,
        launch: Float,
        palette: ShotPalette,
        recipe: FireworkRecipe?,
    ) {
        val alpha = (launch * 6.25f).coerceAtMost(1f)
        val cometColor = meshRgb(recipe?.accentColor ?: palette.core)
        val tailColor = meshRgb(recipe?.secondaryColor ?: palette.spark)
        // Keep the luminous wake on the same sloping path as the comet.
        val slope = if (shot == null) 0f else (shot.burstX - shot.position.x) / (shot.burstY + extraRise + .15f)
        val spiral = launch * 14f
        val headWobbleX = side * cos(spiral) * 0.008f * (1f - launch * 0.5f)
        val headWobbleZ = sin(spiral) * 0.008f * (1f - launch * 0.5f)
        for (ray in 0 until rayCount) {
            val point = ray * 3
            if (ray == 0) {
                writeStarGlint(
                    buffer, point, x + headWobbleX, y, headWobbleZ,
                    0.014f * pointSizeScale, 0xFFFFFF, (240f * alpha).toInt(),
                    spikeScale = 3.2f, angleOffset = spiral,
                )
                writeGlowStreak(
                    buffer, point + 1, x + headWobbleX, y, headWobbleZ,
                    x - slope * .095f * launch, y - 0.095f * launch, 0f, 0.0085f * pointSizeScale,
                    cometColor, (200f * alpha).toInt(),
                )
                writeGlowPoint(buffer, point + 2, x + headWobbleX, y, headWobbleZ, 0.022f * pointSizeScale, tailColor, (130f * alpha).toInt())
                continue
            }
            val shed = (ray % 37) / 36f
            val lag = shed * 0.14f * launch
            val shedAngle = spiral - shed * 9f
            val sway = 0.014f * shed * launch
            val headX = x - slope * lag + side * (cos(shedAngle) * sway + raysX[ray] * 0.005f)
            val headY = y - lag
            val headZ = sin(shedAngle) * sway + raysZ[ray] * 0.005f
            // A slim coloured wake behind one hot comet. Stacking hundreds of
            // coincident additive points here washed every launch to white.
            val light = if (ray % 9 == 0) 161f * (1f - shed * .79f) * alpha else 0f
            writeGlowPoint(buffer, point, headX, headY, headZ, sizes[ray] * 0.76f * pointSizeScale, tailColor, light.toInt())
            writeGlowStreak(
                buffer, point + 1, headX, headY, headZ,
                headX - slope * .022f * launch, headY - 0.022f * launch, headZ, sizes[ray] * 0.65f * pointSizeScale,
                tailColor, (light * 0.7f).toInt(),
            )
            writeGlowPoint(buffer, point + 2, headX, headY, headZ, 0f, tailColor, 0)
        }
        for (point in rayCount * 3 until pointCount) {
            writeGlowPoint(buffer, point, x, y, 0f, 0f, 0, 0)
        }
    }

    private fun writeBurstLayers(
        buffer: ByteBuffer,
        x: Float,
        y: Float,
        age: Float,
        palette: ShotPalette,
        gravity: Float,
        recipe: FireworkRecipe?,
    ) {
        val start = rayCount * 3
        val coreColor = meshRgb(recipe?.accentColor ?: palette.core)
        val outerColor = meshRgb(recipe?.primaryColor ?: palette.spark)
        // Two tilted 3D broken shockwave arcs avoid flat 2D reticle circles.
        for (ring in 0..1) {
            val ringAge = age - ring * 0.10f
            val progress = (ringAge / 0.64f).coerceIn(0f, 1f)
            val reach = if (shot == null) 0.34f else 0.39f * shot.formation.radiusScale(shot.position) * bloomScale
            val radius = 0.025f + reach * progress * (2f - progress)
            val tiltX = if (ring == 0) 0.55f else -0.62f
            val tiltZ = if (ring == 0) 0.32f else -0.44f
            val sinX = sin(tiltX)
            val cosX = cos(tiltX)
            val sinZ = sin(tiltZ)
            val cosZ = cos(tiltZ)
            for (segment in 0 until 24) {
                val gap = (segment % 8) >= 5
                val arcWeight = if (gap || ringAge < 0f) 0f else (1f - (segment % 8) * 0.14f)
                val light = ((1f - progress) * (1f - progress) * 225f * arcWeight).toInt()
                val hx0 = PulseX[segment] * radius
                val hy0 = PulseY[segment] * radius
                val tx0 = PulseX[segment + 1] * radius
                val ty0 = PulseY[segment + 1] * radius
                val headX = side * (hx0 * cosZ - hy0 * sinZ)
                val headY = (hx0 * sinZ + hy0 * cosZ) * cosX
                val headZ = (hx0 * sinZ + hy0 * cosZ) * sinX
                val tailX = side * (tx0 * cosZ - ty0 * sinZ)
                val tailY = (tx0 * sinZ + ty0 * cosZ) * cosX
                val tailZ = (tx0 * sinZ + ty0 * cosZ) * sinX
                writeGlowStreak(buffer, start + ring * 24 + segment,
                    x + headX, y + headY, headZ,
                    x + tailX, y + tailY, tailZ,
                    (0.0085f * (1f - progress) + 0.0015f) * pointSizeScale, coreColor, light)
            }
        }
        for (ember in 0 until 12) {
            val ray = ember * rayCount / 12
            val progress = (age / MotionSeconds).coerceIn(0f, 1f)
            val spread = age / (age + 0.5f) * 0.21f * bloomScale
            val light = ((1f - progress) * (1f - progress) * 185f).toInt()
            writeStarGlint(buffer, start + 48 + ember,
                x + side * raysX[ray] * spread, y + raysY[ray] * spread - gravity * 0.8f * age * age,
                raysZ[ray] * spread, 0.011f * (1f - progress) * pointSizeScale, coreColor, light,
                spikeScale = 2.6f, angleOffset = age * 3f + ember)
        }
        val flash = (1f - age / 0.34f).coerceIn(0f, 1f)
        writeGlowPoint(buffer, start + 60, x, y, 0f, (0.055f + age.coerceAtMost(0.34f) * 0.115f) * pointSizeScale,
            outerColor, (flash * flash * 170f).toInt())
        writeStarGlint(buffer, start + 61, x, y, 0f, 0.032f * pointSizeScale, coreColor, (flash * 245f).toInt(),
            spikeScale = 3.4f, angleOffset = age * 1.8f)
        writeGlowStreak(buffer, start + 62, x - 0.13f * flash, y - 0.02f * flash, 0f, x + 0.13f * flash, y + 0.02f * flash, 0f,
            0.005f * pointSizeScale, coreColor, (flash * 210f).toInt())
        writeGlowPoint(buffer, start + 63, x, y, 0f, 0.014f * pointSizeScale, meshRgb(0xF4F7FF), (flash * 255f).toInt())
        for (point in start + 64 until pointCount) {
            writeGlowPoint(buffer, point, x, y, 0f, 0f, 0, 0)
        }
    }

}

internal fun sparkEase(value: Float): Float {
    val t = value.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** Palette, recipe and shader-independent constants are RGB. UBYTE4 is RGBA in memory. */
internal fun meshRgb(rgb: Int): Int =
    ((rgb and 255) shl 16) or (rgb and 0xff00) or ((rgb ushr 16) and 255)

internal fun blendSparkColor(from: Int, to: Int, amount: Float): Int {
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
