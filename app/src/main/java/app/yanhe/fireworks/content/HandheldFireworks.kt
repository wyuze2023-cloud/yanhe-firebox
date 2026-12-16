package app.yanhe.fireworks.content

import android.util.Log
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import app.yanhe.fireworks.R
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.Component
import com.pico.spatial.core.ecs.DrawOrderGroup
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.EntityQueryCondition
import com.pico.spatial.core.ecs.SceneUpdateContext
import com.pico.spatial.core.ecs.System
import com.pico.spatial.core.ecs.resource.RawMeshBufferWriter
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.hand.HandAim
import com.pico.spatial.tracking.hand.HandJoint
import com.pico.spatial.tracking.hand.HandPinch
import com.pico.spatial.tracking.hand.HandPose
import com.pico.spatial.tracking.hand.HandTrackingData
import com.pico.spatial.tracking.hand.HandTrackingProvider
import com.pico.spatial.ui.foundation.dsl.registerSystem
import com.pico.spatial.ui.foundation.dsl.unregisterSystem
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random
import java.nio.ByteBuffer

internal data class HandheldEffectProfile(
    val intervalSeconds: Float,
    val batchSize: Int,
    val lifetimeSeconds: Float,
    val gravity: Float,
    val radius: Float,
    val bridgeSparksPerEmission: Int = 0,
) {
    fun estimatedPeakSparks(maximumLifetimeScale: Float = MaximumSparkLifetimeScale): Int =
        kotlin.math.ceil(
            (batchSize + bridgeSparksPerEmission) * lifetimeSeconds * maximumLifetimeScale / intervalSeconds,
        ).toInt()
}

private const val MaximumSparkLifetimeScale = 1.28f
internal const val HandheldSparkCapacity = 1280

/** Distribute a profile's existing budget over its interval, including light-painting bridges. */
internal class HandheldEmissionClock {
    private var next = 0.0
    private var slot = 0

    fun reset() {
        next = 0.0
        slot = 0
    }

    fun advance(type: HandheldFireworkType, delta: Float, emit: (Int, Float) -> Unit): Int {
        val profile = type.effectProfile
        val total = profile.batchSize + profile.bridgeSparksPerEmission
        val period = profile.intervalSeconds.toDouble() / total
        var pulses = 0
        while (next < delta) {
            if (slot == 0) pulses++
            // Visit widely spaced angles successively so the fan doesn't sweep from side to side.
            val index = when (type) {
                HandheldFireworkType.FlameFan -> slot * 29 % total
                HandheldFireworkType.LightPainting -> slot * 5 % total
                else -> slot
            }
            emit(index, delta - next.toFloat())
            slot = (slot + 1) % total
            next += period
        }
        next -= delta
        return pulses
    }
}

internal enum class HandheldFireworkType(
    @StringRes val title: Int,
    val effectProfile: HandheldEffectProfile,
) {
    FairyWand(R.string.handheld_fairy_wand, HandheldEffectProfile(0.036f, 24, 0.78f, 1.15f, 0.0072f)),
    Gatling(R.string.handheld_gatling, HandheldEffectProfile(0.11f, 72, 0.72f, 0.45f, 0.0085f)),
    FlameFan(R.string.handheld_flame_fan, HandheldEffectProfile(0.095f, 68, 0.68f, 1.65f, 0.0095f)),
    LightPainting(
        R.string.handheld_light_painting,
        HandheldEffectProfile(0.026f, 12, 1.32f, 0.30f, 0.0062f, bridgeSparksPerEmission = 5),
    ),
    StarfallScepter(R.string.handheld_starfall_scepter, HandheldEffectProfile(0.12f, 52, 1.15f, 2.10f, 0.0092f)),
}

internal class HandheldFireworkSystem : System() {
    private val condition = EntityQueryCondition.hasComponent(HandheldFirework::class.java)

    override fun update(context: SceneUpdateContext) {
        for (entity in context.scene.queryEntity(condition)) {
            entity.components[HandheldFirework::class.java]?.advance(context.deltaTime)
        }
    }
}

internal class HandheldFirework(
    private val owner: Entity,
    private val provider: HandTrackingProvider,
    drawOrderGroup: DrawOrderGroup,
) : Component(), AutoCloseable {
    private val random = Random(62108)
    private val sparks = Array(HandheldSparkCapacity) { Spark() }
    private val sparkWriter = RawMeshBufferWriter { buffer ->
        writeSparks(buffer)
        true
    }
    private val sparkMesh = PointMesh.attach(
        parent = owner,
        name = "handheld-firework-sparks",
        pointCount = HandheldSparkCapacity,
        bounds = BoundingBox(center = Vector3.ZERO, halfExtent = Vector3(4f, 4f, 4f)),
        drawOrderGroup = drawOrderGroup,
        writer = sparkWriter,
    )
    private var selectedType: HandheldFireworkType? = null
    private var elapsed = 0f
    private val emissionClock = HandheldEmissionClock()
    private var nextSpark = 0
    private var activeSparkCount = 0
    private var peakSparkCount = 0
    private var meshNeedsClear = false
    private var holding = false
    private var previousFrame: EmissionFrame? = null
    private var previousHand: String? = null
    private var soundEnabled = true
    private val audio = HandheldFireworkAudio(owner)

    fun setSoundEnabled(enabled: Boolean) {
        soundEnabled = enabled
        if (!enabled) audio.stop()
    }

    fun select(type: HandheldFireworkType?) {
        if (selectedType == type) return
        if (selectedType != null) Log.i(Tag, "Handheld peak type=$selectedType active=$peakSparkCount")
        peakSparkCount = 0
        selectedType = type
        holding = false
        emissionClock.reset()
        previousFrame = null
        audio.stop()
        Log.i(Tag, "Selected handheld firework=$type")
    }

    fun advance(deltaSeconds: Float) {
        audio.advance(deltaSeconds.coerceIn(0f, 0.05f), soundEnabled)
        if (selectedType == null && activeSparkCount == 0 && !meshNeedsClear) return
        val delta = deltaSeconds.coerceIn(0f, 0.05f)
        elapsed += delta
        advanceSparks(delta)
        val type = selectedType
        val data = if (type == null) null else provider.latestData
        val grip = activeGrip(data)
        val wasHolding = holding
        holding = type != null && grip != null
        if (wasHolding && !holding) {
            Log.i(Tag, "Handheld peak type=$type active=$peakSparkCount")
        }

        if (holding && grip != null) {
            val frame = buildEmissionFrame(grip)
            if (!wasHolding) {
                Log.i(
                    Tag,
                    "Handheld pinch start type=$type hand=${grip.handLabel} dir=(${frame.forward.x},${frame.forward.y},${frame.forward.z})",
                )
            }
            val previous = if (previousHand == grip.handLabel) previousFrame else null
            if (previous == null) emissionClock.reset()
            val emitted = emissionClock.advance(type!!, delta) { index, age ->
                val sample = interpolateEmission(previous, frame, 1f - age / delta)
                emit(type, sample, index, age)
            }
            previousFrame = frame
            previousHand = grip.handLabel
            audio.update(type, frame.origin, soundEnabled, emissions = emitted)
        } else {
            previousFrame = null
            audio.release()
        }

        if (type != null) {
            val selectedSparkCount = sparks.count { it.active && it.type == type }
            peakSparkCount = maxOf(peakSparkCount, selectedSparkCount)
        }
        if (activeSparkCount > 0 || meshNeedsClear) {
            when (sparkMesh.updateAnimation(sparkWriter)) {
                MeshWrite.Updated -> {
                    if (!sparkMesh.entity.enabled) sparkMesh.entity.enabled = true
                    meshNeedsClear = activeSparkCount > 0
                }
                MeshWrite.Deferred -> meshNeedsClear = true
                MeshWrite.Failed -> {
                    Log.e(Tag, "Consecutive handheld mesh writes rejected, hiding stale sparks")
                    sparkMesh.entity.enabled = false
                    meshNeedsClear = false
                }
            }
        }
    }

    override fun close() {
        audio.close()
        sparkMesh.close()
    }

    private fun activeGrip(data: HandTrackingData?): ActivePinch? {
        if (data == null) return null
        val right = data.rightPinch
        if (right != null && right.isReady && right.pinchValue >= PinchThreshold) {
            return ActivePinch("right", right, data.right, data.rightAim)
        }
        val left = data.leftPinch
        if (left != null && left.isReady && left.pinchValue >= PinchThreshold) {
            return ActivePinch("left", left, data.left, data.leftAim)
        }
        return null
    }

    private fun buildEmissionFrame(grip: ActivePinch): EmissionFrame {
        val pinchPos = owner.convertPositionFrom(grip.pinch.pinchPose.position, null)
        val wristPos = grip.handPose?.joint(HandJoint.Index.WRIST)?.position?.let {
            owner.convertPositionFrom(it, null)
        }
        val palmPos = grip.handPose?.joint(HandJoint.Index.PALM)?.position?.let {
            owner.convertPositionFrom(it, null)
        }
        val fallbackRotation = if (grip.aim != null && grip.aim.isReady) {
            owner.convertRotationFrom(grip.aim.aimPose.rotation, null)
        } else {
            owner.convertRotationFrom(grip.pinch.pinchPose.rotation, null)
        }
        val fallbackForward = rotate(fallbackRotation, Vector3(0f, 0f, -1f))
        return computeEmissionFrame(
            pinchPos = pinchPos,
            wristPos = wristPos,
            palmPos = palmPos,
            fallbackForward = fallbackForward,
            forwardOffset = PinchTipForwardOffset,
        )
    }

    private fun emit(type: HandheldFireworkType, frame: EmissionFrame, index: Int, age: Float) {
        val config = type.effectProfile
        if (index >= config.batchSize) {
            spawn(type, frame.origin, frame.forward * .12f, index, age)
            return
        }
        val startOffset = when (type) {
            HandheldFireworkType.FairyWand ->
                frame.right * random.nextFloat(-0.010f, 0.010f) + frame.up * random.nextFloat(-0.010f, 0.010f)
            HandheldFireworkType.Gatling ->
                frame.right * random.nextFloat(-0.014f, 0.014f) + frame.up * random.nextFloat(-0.014f, 0.014f)
            HandheldFireworkType.FlameFan ->
                frame.right * random.nextFloat(-0.016f, 0.016f)
            HandheldFireworkType.LightPainting ->
                frame.right * random.nextFloat(-0.008f, 0.008f) + frame.up * random.nextFloat(-0.008f, 0.008f)
            HandheldFireworkType.StarfallScepter ->
                frame.right * random.nextFloat(-0.012f, 0.012f) + frame.up * random.nextFloat(-0.012f, 0.012f)
        }
        val direction = when (type) {
            HandheldFireworkType.FairyWand ->
                frame.forward * random.nextFloat(0.35f, 1.05f) +
                    frame.right * random.nextFloat(-0.72f, 0.72f) +
                    frame.up * random.nextFloat(-0.55f, 0.78f)
            HandheldFireworkType.Gatling ->
                frame.forward +
                    frame.right * random.nextFloat(-0.15f, 0.15f) +
                    frame.up * random.nextFloat(-0.15f, 0.15f)
            HandheldFireworkType.FlameFan -> {
                val angle = PI.toFloat() * (index.toFloat() / (config.batchSize - 1).coerceAtLeast(1) - 0.5f)
                frame.forward * (cos(angle) * 0.95f + 0.35f) +
                    frame.right * (sin(angle) * 1.15f) +
                    frame.up * random.nextFloat(-0.22f, 0.25f)
            }
            HandheldFireworkType.LightPainting -> {
                val angle = (elapsed - age) * 7.2f + index * 2f * PI.toFloat() / config.batchSize
                frame.forward * random.nextFloat(0.18f, 0.55f) +
                    frame.right * (cos(angle) * 0.42f) +
                    frame.up * (sin(angle) * 0.42f)
            }
            HandheldFireworkType.StarfallScepter ->
                frame.forward * random.nextFloat(0.92f, 1.48f) +
                    frame.right * random.nextFloat(-0.34f, 0.34f) +
                    frame.up * random.nextFloat(0.10f, 0.52f)
        }
        val speed = when (type) {
            HandheldFireworkType.FairyWand -> random.nextFloat(0.55f, 1.45f)
            HandheldFireworkType.Gatling -> random.nextFloat(2.4f, 3.8f)
            HandheldFireworkType.FlameFan -> random.nextFloat(1.25f, 2.45f)
            HandheldFireworkType.LightPainting -> random.nextFloat(0.28f, 0.72f)
            HandheldFireworkType.StarfallScepter -> random.nextFloat(1.65f, 2.65f)
        }
        val start = frame.origin + startOffset
        val velocity = direction * speed
        spawn(type, start, velocity, index, age)
    }

    private fun spawn(type: HandheldFireworkType, position: Vector3, velocity: Vector3, variantSeed: Int, age: Float) {
        val spark = sparks[nextSpark]
        nextSpark = (nextSpark + 1) % sparks.size
        if (!spark.active) activeSparkCount++
        spark.active = true
        spark.type = type
        spark.x = position.x
        spark.y = position.y
        spark.z = position.z
        spark.velocityX = velocity.x
        spark.velocityY = velocity.y
        spark.velocityZ = velocity.z
        spark.age = 0f
        spark.lifetime = type.effectProfile.lifetimeSeconds * random.nextFloat(0.78f, MaximumSparkLifetimeScale)
        spark.gravity = type.effectProfile.gravity
        spark.radius = type.effectProfile.radius * random.nextFloat(0.75f, 1.35f)
        spark.rgb = type.color(random.nextInt(4))
        spark.seed = variantSeed
        spark.drag = when (type) {
            HandheldFireworkType.FairyWand -> 3.4f
            HandheldFireworkType.Gatling -> 0.55f
            HandheldFireworkType.FlameFan -> 1.9f
            HandheldFireworkType.LightPainting -> 4.2f
            HandheldFireworkType.StarfallScepter -> 1.15f
        }
        meshNeedsClear = true
        moveSpark(spark, age)
    }

    private fun advanceSparks(delta: Float) {
        for (spark in sparks) {
            if (!spark.active) continue
            if (spark.age + delta >= spark.lifetime) {
                spark.active = false
                activeSparkCount--
                continue
            }
            moveSpark(spark, delta)
        }
    }

    private fun moveSpark(spark: Spark, delta: Float) {
        spark.age += delta
        val damping = exp(-spark.drag * delta)
        spark.velocityX *= damping
        spark.velocityY = spark.velocityY * damping - spark.gravity * delta
        spark.velocityZ *= damping
        if (spark.type == HandheldFireworkType.FlameFan) {
            // Curl-like buoyancy and vortex swirl make phoenix flame tongues lick upward.
            val swirl = sin(spark.age * 9f + spark.seed * 0.8f) * 1.15f
            spark.velocityX += swirl * delta
            spark.velocityY += 0.55f * delta
        } else if (spark.type == HandheldFireworkType.LightPainting) {
            val orbit = spark.age * 6f + spark.seed * 1.3f
            spark.velocityX += cos(orbit) * 0.24f * delta
            spark.velocityZ += sin(orbit) * 0.24f * delta
        }
        spark.x += spark.velocityX * delta
        spark.y += spark.velocityY * delta
        spark.z += spark.velocityZ * delta
    }

    private fun writeSparks(buffer: ByteBuffer) {
        for ((index, spark) in sparks.withIndex()) {
            if (!spark.active) {
                writeGlowPoint(buffer, index, 0f, 0f, 0f, 0f, 0, 0)
                continue
            }
            val progress = (spark.age / spark.lifetime).coerceIn(0f, 1f)
            val crackle = handheldShimmer(spark.type, progress, spark.age, spark.seed)
            val fade = ((1f - progress * progress) * crackle).coerceIn(0f, 1f)
            val tailSeconds = minOf(spark.age, when (spark.type) {
                HandheldFireworkType.Gatling -> 0.068f
                HandheldFireworkType.StarfallScepter -> 0.056f
                HandheldFireworkType.FlameFan -> 0.048f
                HandheldFireworkType.LightPainting -> 0.032f
                HandheldFireworkType.FairyWand -> 0.042f
            })
            val tailX = spark.x - spark.velocityX * tailSeconds
            val tailY = spark.y - spark.velocityY * tailSeconds
            val tailZ = spark.z - spark.velocityZ * tailSeconds
            val radius = spark.radius * (1f - progress * 0.30f)
            val coolTarget = when (spark.type) {
                HandheldFireworkType.FlameFan -> 0x102098
                HandheldFireworkType.Gatling -> 0x4890FF
                else -> 0x203890
            }
            val color = if (progress < 0.22f) {
                blendSparkColor(0xFFFFFF, spark.rgb, progress / 0.22f)
            } else {
                blendSparkColor(spark.rgb, coolTarget, ((progress - 0.22f) / 0.78f) * 0.72f)
            }
            val useGlint = spark.type != HandheldFireworkType.FlameFan && spark.seed % 4 == 0
            if (useGlint) {
                val glint = when (spark.type) {
                    HandheldFireworkType.Gatling -> maxOf(1f - sparkEase(spark.age / .10f), sparkEase((progress - .60f) / .20f))
                    HandheldFireworkType.StarfallScepter -> sparkEase((progress - .22f) / .20f)
                    else -> .84f + .16f * sin(spark.age * 15f + spark.seed)
                }
                writeStarGlint(
                    buffer, index, spark.x, spark.y, spark.z,
                    radius * (1f + glint * .45f), color, (255f * fade).toInt(),
                    spikeScale = 2.9f, angleOffset = spark.age * 3.5f + spark.seed,
                    strength = glint,
                    travelX = spark.velocityX * minOf(.013f, spark.age),
                    travelY = spark.velocityY * minOf(.013f, spark.age),
                    travelZ = spark.velocityZ * minOf(.013f, spark.age),
                )
            } else {
                val trailFade = (1f - progress * progress) * (.70f + .30f * crackle)
                writeGlowStreak(
                    buffer, index, spark.x, spark.y, spark.z,
                    tailX, tailY, tailZ, radius, color, (255f * trailFade).toInt(),
                )
            }
        }
    }

    private data class ActivePinch(
        val handLabel: String,
        val pinch: HandPinch,
        val handPose: HandPose?,
        val aim: HandAim?,
    )

    private data class Spark(
        var active: Boolean = false,
        var type: HandheldFireworkType = HandheldFireworkType.FairyWand,
        var x: Float = 0f,
        var y: Float = 0f,
        var z: Float = 0f,
        var velocityX: Float = 0f,
        var velocityY: Float = 0f,
        var velocityZ: Float = 0f,
        var age: Float = 0f,
        var lifetime: Float = 1f,
        var gravity: Float = 1f,
        var drag: Float = 1f,
        var seed: Int = 0,
        var radius: Float = 0.006f,
        var rgb: Int = 0,
    )

    private fun HandheldFireworkType.color(variant: Int): Int = when (this) {
        HandheldFireworkType.FairyWand -> FairyColors[variant]
        HandheldFireworkType.Gatling -> GatlingColors[variant]
        HandheldFireworkType.FlameFan -> FlameColors[variant]
        HandheldFireworkType.LightPainting -> LightColors[variant]
        HandheldFireworkType.StarfallScepter -> StarfallColors[variant]
    }

    private companion object {
        const val Tag = "YanheHandheld"
        const val PinchThreshold = 0.68f
        const val PinchTipForwardOffset = 0.02f
        val FairyColors = intArrayOf(0x36DFFF, 0x55F4FF, 0x36B9FF, 0x8CEBFF)
        val GatlingColors = intArrayOf(0x3EA6FF, 0x56D8FF, 0x2D7CFF, 0x66B8FF)
        val FlameColors = intArrayOf(0xFF7A28, 0xFFAA44, 0x38C8FF, 0x6E7BFF)
        val LightColors = intArrayOf(0xFF58FF, 0xFF8BFF, 0xE85AFF, 0xFFD1FF)
        val StarfallColors = intArrayOf(0xFFDA6A, 0x75E9FF, 0xFF9A60, 0xA4F6FF)
    }
}

internal fun handheldShimmer(type: HandheldFireworkType, progress: Float, age: Float, seed: Int): Float =
    when (type) {
        HandheldFireworkType.FairyWand ->
            1f + sparkEase((progress - .30f) / .13f) * (-.18f + .42f * sin(age * (39f + seed % 8) + seed * 2.1f))
        HandheldFireworkType.StarfallScepter ->
            1f + sparkEase((progress - .40f) / .14f) * (-.26f + .43f * sin(age * 28f + seed * 1.7f))
        else -> 1f
    }

internal data class EmissionFrame(
    val origin: Vector3,
    val forward: Vector3,
    val right: Vector3,
    val up: Vector3,
)

internal fun interpolateEmission(previous: EmissionFrame?, current: EmissionFrame, fraction: Float): EmissionFrame {
    // Never draw a bridge across tracking loss, a hand change or a pose discontinuity.
    if (previous == null || vectorLength(current.origin - previous.origin) > .20f ||
        vectorLength(current.forward - previous.forward) > 1.4f ||
        vectorLength(current.up - previous.up) > 1.4f) return current
    val origin = previous.origin + (current.origin - previous.origin) * fraction
    val forward = normalizeVector(previous.forward + (current.forward - previous.forward) * fraction)
    val right = normalizeVector(crossVector(forward, previous.up + (current.up - previous.up) * fraction))
    return EmissionFrame(origin, forward, right, normalizeVector(crossVector(right, forward)))
}

internal fun computeEmissionFrame(
    pinchPos: Vector3,
    wristPos: Vector3?,
    palmPos: Vector3?,
    fallbackForward: Vector3,
    forwardOffset: Float = 0.02f,
): EmissionFrame {
    val rawForward = when {
        wristPos != null && vectorLength(pinchPos - wristPos) > 0.02f -> pinchPos - wristPos
        palmPos != null && vectorLength(pinchPos - palmPos) > 0.02f -> pinchPos - palmPos
        vectorLength(fallbackForward) > 0.001f -> fallbackForward
        else -> Vector3(0f, 0f, -1f)
    }
    val forward = normalizeVector(rawForward)
    val referenceUp = if (abs(forward.y) > 0.94f) Vector3(0f, 0f, -1f) else Vector3(0f, 1f, 0f)
    val right = normalizeVector(crossVector(forward, referenceUp))
    val up = normalizeVector(crossVector(right, forward))
    return EmissionFrame(
        origin = pinchPos + forward * forwardOffset,
        forward = forward,
        right = right,
        up = up,
    )
}

private fun vectorLength(v: Vector3): Float = sqrt(v.x * v.x + v.y * v.y + v.z * v.z)

private fun normalizeVector(v: Vector3): Vector3 {
    val len = vectorLength(v)
    return if (len > 1e-6f) Vector3(v.x / len, v.y / len, v.z / len) else Vector3(0f, 0f, -1f)
}

private fun crossVector(a: Vector3, b: Vector3): Vector3 = Vector3(
    a.y * b.z - a.z * b.y,
    a.z * b.x - a.x * b.z,
    a.x * b.y - a.y * b.x,
)

@Composable
internal fun HandheldFireworkEffect(enabled: Boolean) {
    if (enabled) {
        DisposableEffect(Unit) {
            registerSystem<HandheldFireworkSystem>()
            onDispose { unregisterSystem<HandheldFireworkSystem>() }
        }
    }
}

private fun rotate(rotation: Quat, vector: Vector3): Vector3 {
    val tx = 2f * (rotation.y * vector.z - rotation.z * vector.y)
    val ty = 2f * (rotation.z * vector.x - rotation.x * vector.z)
    val tz = 2f * (rotation.x * vector.y - rotation.y * vector.x)
    return Vector3(
        vector.x + rotation.w * tx + rotation.y * tz - rotation.z * ty,
        vector.y + rotation.w * ty + rotation.z * tx - rotation.x * tz,
        vector.z + rotation.w * tz + rotation.x * ty - rotation.y * tx,
    )
}

private fun Random.nextFloat(minimum: Float, maximum: Float): Float =
    minimum + nextFloat() * (maximum - minimum)
