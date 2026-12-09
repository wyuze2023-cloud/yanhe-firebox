package app.yanhe.fireworks.content

import android.util.Log
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import app.yanhe.fireworks.R
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.Component
import com.pico.spatial.core.ecs.DrawOrderGroup
import com.pico.spatial.core.ecs.DrawOrderGroupComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.EntityQueryCondition
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.SceneUpdateContext
import com.pico.spatial.core.ecs.System
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.RawMeshBufferWriter
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.hand.HandPinch
import com.pico.spatial.tracking.hand.HandTrackingData
import com.pico.spatial.tracking.hand.HandTrackingProvider
import com.pico.spatial.ui.foundation.dsl.registerSystem
import com.pico.spatial.ui.foundation.dsl.unregisterSystem
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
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
internal const val HandheldSparkCapacity = 256

internal enum class HandheldFireworkType(
    @StringRes val title: Int,
    val effectProfile: HandheldEffectProfile,
) {
    FairyWand(R.string.handheld_fairy_wand, HandheldEffectProfile(0.045f, 3, 0.72f, 1.20f, 0.007f)),
    Gatling(R.string.handheld_gatling, HandheldEffectProfile(0.14f, 9, 0.68f, 0.48f, 0.008f)),
    FlameFan(R.string.handheld_flame_fan, HandheldEffectProfile(0.12f, 8, 0.62f, 1.75f, 0.009f)),
    LightPainting(
        R.string.handheld_light_painting,
        HandheldEffectProfile(0.034f, 2, 1.25f, 0.34f, 0.006f, bridgeSparksPerEmission = 3),
    ),
    StarfallScepter(R.string.handheld_starfall_scepter, HandheldEffectProfile(0.15f, 5, 1.08f, 2.15f, 0.009f)),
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
    private val handle = Entity().apply { setName("handheld-firework-prop") }
    private val propMeshes = mutableListOf<MeshResource>()
    private val propMaterials = mutableListOf<UnlitMaterial>()
    private val propParts = mutableListOf<Entity>()
    private var selectedType: HandheldFireworkType? = null
    private var elapsed = 0f
    private var emitElapsed = 0f
    private var nextSpark = 0
    private var activeSparkCount = 0
    private var meshNeedsClear = false
    private var holding = false
    private var previousEmitter = Vector3.ZERO
    private var hasPreviousEmitter = false
    private var soundEnabled = true
    private val audio = HandheldFireworkAudio(owner)

    init {
        handle.enabled = false
        check(owner.addChild(handle))
    }

    fun setSoundEnabled(enabled: Boolean) {
        soundEnabled = enabled
        if (!enabled) audio.stop()
    }

    fun select(type: HandheldFireworkType?) {
        if (selectedType == type) return
        selectedType = type
        holding = false
        emitElapsed = 0f
        hasPreviousEmitter = false
        handle.enabled = false
        audio.stop()
        clearProp()
        if (type != null) createProp(type)
        Log.i(Tag, "Selected handheld firework=$type")
    }

    fun advance(deltaSeconds: Float) {
        if (selectedType == null && activeSparkCount == 0 && !meshNeedsClear) return
        val delta = deltaSeconds.coerceIn(0f, 0.05f)
        elapsed += delta
        val type = selectedType
        val data = if (type == null) null else provider.latestData
        val grip = activeGrip(data)
        val pose = grip?.pinchPose
        holding = type != null && pose != null
        handle.enabled = holding

        if (holding && pose != null) {
            val transform = handle.components[TransformComponent::class.java]
            transform?.position = owner.convertPositionFrom(pose.position, null)
            val rotation = owner.convertRotationFrom(pose.rotation, null)
            transform?.setQuaternion(rotation)
            val emitter = owner.convertPositionFrom(
                pose.position + rotate(pose.rotation, LocalEmitterOffset),
                null,
            )
            emitElapsed += delta
            val config = type!!.effectProfile
            var emitted = 0
            while (emitElapsed >= config.intervalSeconds && emitted < 3) {
                emitElapsed -= config.intervalSeconds
                emit(type, emitter, rotation)
                emitted++
            }
            previousEmitter = emitter
            hasPreviousEmitter = true
            audio.update(type, emitter, delta, soundEnabled)
        } else {
            emitElapsed = 0f
            hasPreviousEmitter = false
            audio.stop()
        }

        advanceSparks(delta)
        if (activeSparkCount > 0 || meshNeedsClear) {
            check(sparkMesh.update(sparkWriter)) { "Handheld spark mesh update was rejected" }
            meshNeedsClear = activeSparkCount > 0
        }
    }

    override fun close() {
        audio.close()
        clearProp()
        if (handle.valid) handle.destroy()
        sparkMesh.close()
    }

    private fun activeGrip(data: HandTrackingData?): HandPinch? {
        if (data == null) return null
        return sequenceOf(data.rightPinch, data.leftPinch)
            .filterNotNull()
            .firstOrNull { it.isReady && it.pinchValue >= PinchThreshold }
    }

    private fun emit(type: HandheldFireworkType, origin: Vector3, rotation: Quat) {
        val config = type.effectProfile
        repeat(config.batchSize) { index ->
            val localStart = when (type) {
                HandheldFireworkType.FairyWand -> Vector3(random.nextFloat(-0.012f, 0.012f), 0f, random.nextFloat(-0.012f, 0.012f))
                HandheldFireworkType.Gatling -> Vector3(random.nextFloat(-0.018f, 0.018f), 0f, random.nextFloat(-0.018f, 0.018f))
                HandheldFireworkType.FlameFan -> Vector3(0f, 0f, random.nextFloat(-0.018f, 0.018f))
                HandheldFireworkType.LightPainting -> Vector3(
                    random.nextFloat(-0.01f, 0.01f),
                    0f,
                    random.nextFloat(-0.01f, 0.01f),
                )
                HandheldFireworkType.StarfallScepter -> Vector3(random.nextFloat(-0.014f, 0.014f), 0f, random.nextFloat(-0.014f, 0.014f))
            }
            val direction = when (type) {
                HandheldFireworkType.FairyWand -> Vector3(
                    random.nextFloat(-0.62f, 0.62f),
                    random.nextFloat(0.20f, 0.82f),
                    random.nextFloat(-0.62f, 0.62f),
                )
                HandheldFireworkType.Gatling -> Vector3(
                    random.nextFloat(-0.20f, 0.20f),
                    1f,
                    random.nextFloat(-0.20f, 0.20f),
                )
                HandheldFireworkType.FlameFan -> {
                    val angle = PI.toFloat() * (index.toFloat() / (config.batchSize - 1).coerceAtLeast(1) - 0.5f)
                    Vector3(sin(angle) * 1.15f, cos(angle) * 0.92f + 0.35f, random.nextFloat(-0.25f, 0.25f))
                }
                HandheldFireworkType.LightPainting -> {
                    val angle = elapsed * 5.8f + index * 2f * PI.toFloat() / config.batchSize
                    Vector3(cos(angle) * 0.42f, random.nextFloat(0.18f, 0.62f), sin(angle) * 0.42f)
                }
                HandheldFireworkType.StarfallScepter -> Vector3(
                    random.nextFloat(-0.28f, 0.28f),
                    random.nextFloat(0.85f, 1.35f),
                    random.nextFloat(-0.28f, 0.28f),
                )
            }
            val speed = when (type) {
                HandheldFireworkType.FairyWand -> random.nextFloat(0.45f, 1.05f)
                HandheldFireworkType.Gatling -> random.nextFloat(2.0f, 3.2f)
                HandheldFireworkType.FlameFan -> random.nextFloat(1.15f, 2.2f)
                HandheldFireworkType.LightPainting -> random.nextFloat(0.38f, 0.78f)
                HandheldFireworkType.StarfallScepter -> random.nextFloat(1.5f, 2.4f)
            }
            val start = origin + rotate(rotation, localStart)
            val velocity = rotate(rotation, direction * speed)
            spawn(type, start, velocity)
        }

        if (type == HandheldFireworkType.LightPainting && hasPreviousEmitter) {
            val bridgeCount = config.bridgeSparksPerEmission
            for (sample in 0 until bridgeCount) {
                val amount = (sample + 1f) / (bridgeCount + 1f)
                val bridge = previousEmitter + (origin - previousEmitter) * amount
                spawn(type, bridge, rotate(rotation, Vector3(0f, 0.18f, 0f)))
            }
        }
    }

    private fun spawn(type: HandheldFireworkType, position: Vector3, velocity: Vector3) {
        val spark = sparks[nextSpark]
        nextSpark = (nextSpark + 1) % sparks.size
        if (!spark.active) activeSparkCount++
        spark.active = true
        spark.type = type
        spark.x = position.x
        spark.y = position.y
        spark.z = position.z
        spark.previousX = position.x
        spark.previousY = position.y
        spark.previousZ = position.z
        spark.velocityX = velocity.x
        spark.velocityY = velocity.y
        spark.velocityZ = velocity.z
        spark.age = 0f
        spark.lifetime = type.effectProfile.lifetimeSeconds * random.nextFloat(0.78f, MaximumSparkLifetimeScale)
        spark.gravity = type.effectProfile.gravity
        spark.radius = type.effectProfile.radius * random.nextFloat(0.75f, 1.35f)
        spark.rgb = type.color(random.nextInt(4))
        meshNeedsClear = true
    }

    private fun advanceSparks(delta: Float) {
        for (spark in sparks) {
            if (!spark.active) continue
            spark.age += delta
            if (spark.age >= spark.lifetime) {
                spark.active = false
                activeSparkCount--
                continue
            }
            spark.previousX = spark.x
            spark.previousY = spark.y
            spark.previousZ = spark.z
            spark.velocityY -= spark.gravity * delta
            spark.x += spark.velocityX * delta
            spark.y += spark.velocityY * delta
            spark.z += spark.velocityZ * delta
        }
    }

    private fun writeSparks(buffer: ByteBuffer) {
        for ((index, spark) in sparks.withIndex()) {
            if (!spark.active) {
                writeGlowPoint(buffer, index, 0f, 0f, 0f, 0f, 0, 0)
                continue
            }
            val progress = (spark.age / spark.lifetime).coerceIn(0f, 1f)
            val fade = (1f - progress) * (1f - progress)
            val tailScale = when (spark.type) {
                HandheldFireworkType.Gatling, HandheldFireworkType.StarfallScepter -> 0.82f
                HandheldFireworkType.LightPainting -> 0.44f
                else -> 0.62f
            }
            val tailX = spark.x - (spark.x - spark.previousX) * tailScale
            val tailY = spark.y - (spark.y - spark.previousY) * tailScale
            val tailZ = spark.z - (spark.z - spark.previousZ) * tailScale
            val radius = spark.radius * (1f - progress * 0.35f)
            writeGlowStreak(
                buffer,
                index,
                spark.x,
                spark.y,
                spark.z,
                tailX,
                tailY,
                tailZ,
                radius,
                spark.rgb,
                (255f * fade).toInt(),
            )
        }
    }

    private fun createProp(type: HandheldFireworkType) {
        val colors = type.propColors()
        val bodyMaterial = material(colors.first)
        val accentMaterial = material(colors.second)
        val shaft = box(Vector3(0.018f, 0.15f, 0.018f))
        addPart("handle", shaft, bodyMaterial, Vector3(0f, -0.075f, 0f))
        when (type) {
            HandheldFireworkType.FairyWand -> {
                addPart("sparkler-tip", sphere(0.018f), accentMaterial, Vector3(0f, 0.015f, 0f))
                addPart("grip", box(Vector3(0.026f, 0.035f, 0.026f)), bodyMaterial, Vector3(0f, -0.13f, 0f))
            }
            HandheldFireworkType.Gatling -> {
                val tube = box(Vector3(0.014f, 0.12f, 0.014f))
                for (x in listOf(-0.012f, 0.012f)) {
                    for (z in listOf(-0.012f, 0.012f)) {
                        addPart("salvo-tube", tube, accentMaterial, Vector3(x, 0.015f, z))
                    }
                }
                addPart("grip", box(Vector3(0.032f, 0.052f, 0.032f)), bodyMaterial, Vector3(0f, -0.13f, 0f))
            }
            HandheldFireworkType.FlameFan -> {
                addPart("fan-core", sphere(0.022f), accentMaterial, Vector3(0f, 0.01f, 0f))
                for (side in -1..1) {
                    addPart(
                        "fan-fin",
                        box(Vector3(0.008f, 0.07f, 0.008f)),
                        accentMaterial,
                        Vector3(side * 0.025f, 0.035f, 0f),
                    )
                }
            }
            HandheldFireworkType.LightPainting -> {
                addPart("light-painting-tip", sphere(0.014f), accentMaterial, Vector3(0f, 0.015f, 0f))
                addPart("light-painting-ring", box(Vector3(0.04f, 0.012f, 0.04f)), accentMaterial, Vector3(0f, -0.09f, 0f))
            }
            HandheldFireworkType.StarfallScepter -> {
                addPart("star-core", sphere(0.026f), accentMaterial, Vector3(0f, 0.022f, 0f))
                addPart("star-collar", box(Vector3(0.045f, 0.018f, 0.045f)), accentMaterial, Vector3(0f, -0.008f, 0f))
            }
        }
    }

    private fun clearProp() {
        propParts.forEach { if (it.valid) it.destroy() }
        propParts.clear()
        propMeshes.forEach { it.close() }
        propMeshes.clear()
        propMaterials.forEach { it.close() }
        propMaterials.clear()
    }

    private fun addPart(name: String, mesh: MeshResource, material: UnlitMaterial, position: Vector3) {
        val part = Entity().apply {
            setName("handheld-$name")
            components[TransformComponent::class.java]?.position = position
            components[ModelComponent::class.java] = ModelComponent(mesh, material)
        }
        check(handle.addChild(part))
        propParts.add(part)
    }

    private fun box(size: Vector3) = MeshResource.createBox(size).also(propMeshes::add)

    private fun sphere(radius: Float) = MeshResource.createSphere(radius).also(propMeshes::add)

    private fun material(color: Color4) = UnlitMaterial.create(BlendingMode.ADD).apply {
        setBaseColor(color)
        setDepthWrite(false)
        setApplyToneMapping(false)
    }.also(propMaterials::add)

    private data class Spark(
        var active: Boolean = false,
        var type: HandheldFireworkType = HandheldFireworkType.FairyWand,
        var x: Float = 0f,
        var y: Float = 0f,
        var z: Float = 0f,
        var previousX: Float = 0f,
        var previousY: Float = 0f,
        var previousZ: Float = 0f,
        var velocityX: Float = 0f,
        var velocityY: Float = 0f,
        var velocityZ: Float = 0f,
        var age: Float = 0f,
        var lifetime: Float = 1f,
        var gravity: Float = 1f,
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

    private fun HandheldFireworkType.propColors(): Pair<Color4, Color4> = when (this) {
        HandheldFireworkType.FairyWand -> Color4(0.70f, 0.48f, 0.16f, 1f) to Color4(1f, 0.82f, 0.34f, 1f)
        HandheldFireworkType.Gatling -> Color4(0.22f, 0.24f, 0.31f, 1f) to Color4(1f, 0.36f, 0.16f, 1f)
        HandheldFireworkType.FlameFan -> Color4(0.32f, 0.16f, 0.12f, 1f) to Color4(1f, 0.48f, 0.12f, 1f)
        HandheldFireworkType.LightPainting -> Color4(0.12f, 0.28f, 0.34f, 1f) to Color4(0.18f, 0.86f, 1f, 1f)
        HandheldFireworkType.StarfallScepter -> Color4(0.22f, 0.24f, 0.42f, 1f) to Color4(0.64f, 0.72f, 1f, 1f)
    }

    private companion object {
        const val Tag = "YanheHandheld"
        const val PinchThreshold = 0.68f
        val LocalEmitterOffset = Vector3(0f, 0.095f, 0f)
        val FairyColors = intArrayOf(0x36DFFF, 0x55F4FF, 0x36B9FF, 0x8CEBFF)
        val GatlingColors = intArrayOf(0x3EA6FF, 0x56D8FF, 0x2D7CFF, 0x66B8FF)
        val FlameColors = intArrayOf(0x20A7FF, 0x43D6FF, 0x178CFF, 0x4A62FF)
        val LightColors = intArrayOf(0xFF58FF, 0xFF8BFF, 0xE85AFF, 0xFFD1FF)
        val StarfallColors = intArrayOf(0xFFDA6A, 0x75E9FF, 0xFF9A60, 0xA4F6FF)
    }
}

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
