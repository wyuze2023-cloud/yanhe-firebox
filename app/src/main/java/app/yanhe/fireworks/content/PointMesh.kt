package app.yanhe.fireworks.content

import android.util.Log
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.DrawOrderGroup
import com.pico.spatial.core.ecs.DrawOrderGroupComponent
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.MeshVertexAttribute
import com.pico.spatial.core.ecs.resource.MeshVertexAttributeType
import com.pico.spatial.core.ecs.resource.RawMesh
import com.pico.spatial.core.ecs.resource.RawMeshBufferWriter
import com.pico.spatial.core.ecs.resource.RawMeshDescriptorBuilder
import com.pico.spatial.core.ecs.resource.RawMeshStreamAttribute
import com.pico.spatial.core.ecs.resource.RawMeshStreamLayout
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

private const val FansPerPoint = 2
private const val TrianglesPerFan = 8
private const val VerticesPerFan = TrianglesPerFan + 1
private const val PositionBytes = 3 * Float.SIZE_BYTES
private const val VertexStride = PositionBytes + Int.SIZE_BYTES
private const val PointStride = FansPerPoint * VerticesPerFan * VertexStride
private val FanX = FloatArray(VerticesPerFan) { vertex ->
    if (vertex == 0) 0f else cos((vertex - 1) * 2.0 * PI / TrianglesPerFan).toFloat()
}
private val FanY = FloatArray(VerticesPerFan) { vertex ->
    if (vertex == 0) 0f else sin((vertex - 1) * 2.0 * PI / TrianglesPerFan).toFloat()
}

internal enum class MeshWrite { Updated, Deferred, Failed }

internal class MeshWriteGuard {
    private var missed = false

    fun record(written: Boolean): MeshWrite {
        val result = when {
            written -> MeshWrite.Updated
            missed -> MeshWrite.Failed
            else -> MeshWrite.Deferred
        }
        missed = !written
        return result
    }
}

internal class PointMesh private constructor(
    val entity: Entity,
    private val mesh: MeshResource,
    private val material: UnlitMaterial,
) : AutoCloseable {
    fun update(writer: RawMeshBufferWriter): Boolean = mesh.updateRawMeshVertexBuffer(0, writer)

    private val guard = MeshWriteGuard()

    // A busy buffer can time out. Keep the previous geometry until the next scene update.
    // Never block on a second write in the same callback or suppress a writer exception.
    fun updateAnimation(writer: RawMeshBufferWriter): MeshWrite {
        val result = guard.record(update(writer))
        if (result == MeshWrite.Deferred) Log.w("YanheMesh", "Buffer unavailable, deferring one update")
        return result
    }

    override fun close() {
        if (entity.valid) entity.destroy()
        mesh.close()
        material.close()
    }

    companion object {
        fun attach(
            parent: Entity,
            name: String,
            pointCount: Int,
            bounds: BoundingBox,
            drawOrderGroup: DrawOrderGroup? = null,
            writer: RawMeshBufferWriter,
        ): PointMesh {
            val fanCount = pointCount * FansPerPoint
            val vertexCount = fanCount * VerticesPerFan
            val indexCount = fanCount * TrianglesPerFan * 3
            check(vertexCount <= 0x10000) { "Point mesh exceeds its 16-bit index range" }
            val descriptor = RawMeshDescriptorBuilder().use { builder ->
                builder
                    .streamLayout(RawMeshStreamLayout(bufferSlot = 0, stride = VertexStride))
                    .streamAttribute(
                        RawMeshStreamAttribute(MeshVertexAttribute.POSITION, MeshVertexAttributeType.FLOAT3),
                    )
                    .streamAttribute(
                        RawMeshStreamAttribute(
                            attribute = MeshVertexAttribute.COLOR,
                            valueType = MeshVertexAttributeType.UBYTE4,
                            isNormalized = true,
                            recordByteOffset = PositionBytes,
                        ),
                    )
                    .vertexCount(vertexCount)
                    .indexCount(indexCount)
                    .isDynamic(true)
                    .boundingBox(bounds)
                    .addSubMesh(0, indexCount, 0, "points")
                    .build()
            }
            val mesh = descriptor.use {
                RawMesh.create(it).use { rawMesh ->
                    check(rawMesh.populateVertexBuffer(0, writer))
                    check(rawMesh.populateIndicesBuffer { indices -> writeIndices(indices, fanCount) })
                    MeshResource.createWithRawMesh(rawMesh, name)
                }
            }
            val material = UnlitMaterial.create(BlendingMode.ADD).apply {
                setCullingMode(MaterialCullingMode.NONE)
                setDepthWrite(false)
                setOpacity(1f)
                setBaseColor(Color4.WHITE)
                setApplyToneMapping(false)
            }
            val entity = Entity().apply {
                setName(name)
                components[ModelComponent::class.java] = ModelComponent(mesh, material)
                if (drawOrderGroup != null) {
                    // SDK 6.2.8 / OS 6.2.1 emulator verified: sparks above the backdrop, acrylic and launch markers.
                    components[DrawOrderGroupComponent::class.java] = DrawOrderGroupComponent(drawOrderGroup, 3)
                }
            }
            return PointMesh(entity, mesh, material).also {
                if (!parent.addChild(entity)) {
                    it.close()
                    error("Could not attach point mesh: $name")
                }
            }
        }
    }
}

internal fun writeGlowPoint(
    buffer: ByteBuffer,
    point: Int,
    x: Float,
    y: Float,
    z: Float,
    radius: Float,
    rgb: Int,
    alpha: Int,
    travelX: Float = 0f,
    travelY: Float = 0f,
    travelZ: Float = 0f,
) {
    writeStarGlint(buffer, point, x, y, z, radius, rgb, alpha,
        strength = 0f, travelX = travelX, travelY = travelY, travelZ = travelZ)
}

internal fun writeStarGlint(
    buffer: ByteBuffer,
    point: Int,
    x: Float,
    y: Float,
    z: Float,
    radius: Float,
    rgb: Int,
    alpha: Int,
    spikeScale: Float = 3.0f,
    angleOffset: Float = 0f,
    strength: Float = 1f,
    travelX: Float = 0f,
    travelY: Float = 0f,
    travelZ: Float = 0f,
) {
    // UBYTE4 RGBA mapped in the native little-endian byte order of Android arm64/x86_64.
    val core = rgb or (alpha.coerceIn(0, 255) shl 24)
    val edge = (rgb and 0xF8F8F8) ushr 3
    var facingOffset = point * PointStride
    var sideOffset = facingOffset + VerticesPerFan * VertexStride
    // Only the trailing rim stretches. The bright centre stays at the exact sample.
    val cosA = if (strength == 0f) 1f else cos(angleOffset)
    val sinA = if (strength == 0f) 0f else sin(angleOffset)
    val distance2 = travelX * travelX + travelY * travelY + travelZ * travelZ
    val stretch = if (distance2 > radius * radius && radius > 0f) {
        val distance = sqrt(distance2)
        (distance - radius).coerceAtMost(1.6f * radius) / distance2
    } else 0f
    for (vertex in 0 until VerticesPerFan) {
        val u = FanX[vertex] * cosA - FanY[vertex] * sinA
        val v = FanX[vertex] * sinA + FanY[vertex] * cosA
        val r = radius * (if (vertex % 2 == 1) 1f + (spikeScale - 1f) * strength else 1f - .8f * strength)
        val horizontal = r * u
        val vertical = y + r * v
        val color = if (vertex == 0) core else edge
        val back = (u * travelX + v * travelY).coerceAtMost(0f) * stretch
        val side = (u * travelZ + v * travelY).coerceAtMost(0f) * stretch
        buffer.putFloat(facingOffset, x + horizontal + travelX * back)
        buffer.putFloat(facingOffset + Float.SIZE_BYTES, vertical + travelY * back)
        buffer.putFloat(facingOffset + 2 * Float.SIZE_BYTES, z + travelZ * back)
        buffer.putInt(facingOffset + PositionBytes, color)
        buffer.putFloat(sideOffset, x + travelX * side)
        buffer.putFloat(sideOffset + Float.SIZE_BYTES, vertical + travelY * side)
        buffer.putFloat(sideOffset + 2 * Float.SIZE_BYTES, z + horizontal + travelZ * side)
        buffer.putInt(sideOffset + PositionBytes, color)
        facingOffset += VertexStride
        sideOffset += VertexStride
    }
}

internal fun writeGlowStreak(
    buffer: ByteBuffer,
    point: Int,
    headX: Float,
    headY: Float,
    headZ: Float,
    tailX: Float,
    tailY: Float,
    tailZ: Float,
    radius: Float,
    rgb: Int,
    alpha: Int,
) {
    val dx = headX - tailX
    val dy = headY - tailY
    val dz = headZ - tailZ
    val length = sqrt(dx * dx + dy * dy + dz * dz)
    if (length < 0.000001f) {
        writeGlowPoint(buffer, point, headX, headY, headZ, radius, rgb, alpha)
        return
    }
    val planarLength = sqrt(dx * dx + dy * dy)
    val sideX = if (planarLength > 0.000001f) -dy / planarLength else 1f
    val sideY = if (planarLength > 0.000001f) dx / planarLength else 0f
    val secondX = -dz * sideY / length
    val secondY = dz * sideX / length
    val secondZ = (dx * sideY - dy * sideX) / length
    val core = rgb or (alpha.coerceIn(0, 255) shl 24)
    val edge = (rgb and 0xF8F8F8) ushr 3
    var offset = point * PointStride
    // Crossed tapered fans retain depth while the tail fades to a narrow point.
    for (fan in 0 until FansPerPoint) {
        val widthX = (if (fan == 0) sideX else secondX) * radius
        val widthY = (if (fan == 0) sideY else secondY) * radius
        val widthZ = (if (fan == 0) 0f else secondZ) * radius
        for (vertex in 0 until VerticesPerFan) {
            val along = if (vertex == 0) 0.75f else (FanX[vertex] + 1f) * 0.5f
            val across = FanY[vertex]
            buffer.putFloat(offset, tailX + dx * along + widthX * across * along)
            buffer.putFloat(offset + Float.SIZE_BYTES, tailY + dy * along + widthY * across * along)
            buffer.putFloat(offset + 2 * Float.SIZE_BYTES, tailZ + dz * along + widthZ * across * along)
            buffer.putInt(offset + PositionBytes, if (vertex == 0) core else edge)
            offset += VertexStride
        }
    }
}

private fun writeIndices(buffer: ByteBuffer, fanCount: Int): Boolean {
    var offset = 0
    for (fan in 0 until fanCount) {
        val center = fan * VerticesPerFan
        for (triangle in 0 until TrianglesPerFan) {
            buffer.putShort(offset, center.toShort())
            buffer.putShort(offset + Short.SIZE_BYTES, (center + triangle + 1).toShort())
            buffer.putShort(offset + 2 * Short.SIZE_BYTES, (center + 1 + (triangle + 1) % TrianglesPerFan).toShort())
            offset += 3 * Short.SIZE_BYTES
        }
    }
    return true
}

/** Upload the stationary shell once. The field owns the resulting resource. */
internal fun createDisplayCaseMesh(lane: LaunchPosition? = null): MeshResource {
    val shell = lane?.let(DisplayCase::rimGeometry) ?: DisplayCase.geometry()
    check(shell.vertices.size <= 65536)
    val descriptor = RawMeshDescriptorBuilder().use { builder ->
        builder.streamLayout(RawMeshStreamLayout(bufferSlot = 0, stride = VertexStride))
            .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.POSITION, MeshVertexAttributeType.FLOAT3))
            .streamAttribute(RawMeshStreamAttribute(
                attribute = MeshVertexAttribute.COLOR, valueType = MeshVertexAttributeType.UBYTE4,
                isNormalized = true, recordByteOffset = PositionBytes,
            ))
            .vertexCount(shell.vertices.size)
            .indexCount(shell.indices.size)
            .isDynamic(false)
            .boundingBox(BoundingBox(Vector3(0f, .36f, 0f), Vector3(.78f, .60f, .54f)))
            .addSubMesh(0, shell.indices.size, 0, "acrylic")
            .build()
    }
    return descriptor.use {
        RawMesh.create(it).use { raw ->
            check(raw.populateVertexBuffer(0) { buffer ->
                shell.vertices.forEachIndexed { i, vertex ->
                    val offset = i * VertexStride
                    buffer.putFloat(offset, vertex.x)
                    buffer.putFloat(offset + 4, vertex.y)
                    buffer.putFloat(offset + 8, vertex.z)
                    buffer.putInt(offset + PositionBytes, vertex.rgba)
                }
                true
            })
            check(raw.populateIndicesBuffer { buffer ->
                shell.indices.forEachIndexed { i, index -> buffer.putShort(i * 2, index.toShort()) }
                true
            })
            MeshResource.createWithRawMesh(raw, "yanhe-acrylic-${lane?.name ?: "case"}")
        }
    }
}

// One complete equirectangular image, with the seam behind the viewer (-Z is forward).
internal fun createNightDome(reflection: Boolean = false): MeshResource {
    // Crop to the exact same triangles as the panorama, keeping the silhouettes aligned.
    val columns = if (reflection) 80 else 160
    val rows = if (reflection) 40 else 80
    val stride = 24
    val count = columns * rows * 6
    val radius = 24f
    val descriptor = RawMeshDescriptorBuilder().use { builder ->
        builder.streamLayout(RawMeshStreamLayout(bufferSlot = 0, stride = stride))
            .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.POSITION, MeshVertexAttributeType.FLOAT3))
            .streamAttribute(RawMeshStreamAttribute(
                attribute = MeshVertexAttribute.UV0, valueType = MeshVertexAttributeType.FLOAT2,
                recordByteOffset = 12,
            ))
            .streamAttribute(RawMeshStreamAttribute(
                attribute = MeshVertexAttribute.COLOR, valueType = MeshVertexAttributeType.UBYTE4,
                isNormalized = true, recordByteOffset = 20,
            ))
            .vertexCount((columns + 1) * (rows + 1))
            .indexCount(count)
            .isDynamic(false)
            .boundingBox(BoundingBox(Vector3(0f, 0f, 0f), Vector3(radius, radius, radius)))
            .addSubMesh(0, count, 0, "night")
            .build()
    }
    return descriptor.use {
        RawMesh.create(it).use { raw ->
            check(raw.populateVertexBuffer(0) { buffer ->
                for (row in 0..rows) {
                    val v = row.toFloat() / rows
                    val elevation = (.5f - (if (reflection) .3125f + v * .5f else v)) * PI.toFloat()
                    val ring = radius * cos(elevation)
                    for (col in 0..columns) {
                        val u = col.toFloat() / columns
                        val yaw = (u - .5f) * (if (reflection) 1f else 2f) * PI.toFloat()
                        val pos = (row * (columns + 1) + col) * stride
                        buffer.putFloat(pos, ring * sin(yaw))
                        buffer.putFloat(pos + 4, radius * sin(elevation))
                        buffer.putFloat(pos + 8, -ring * cos(yaw))
                        buffer.putFloat(pos + 12, u)
                        buffer.putFloat(pos + 16, 1f - v)
                        buffer.putInt(pos + 20, -1)
                    }
                }
                true
            })
            check(raw.populateIndicesBuffer { buffer ->
                var offset = 0
                fun index(i: Int) { buffer.putShort(offset, i.toShort()); offset += 2 }
                for (row in 0 until rows) for (col in 0 until columns) {
                    val a = row * (columns + 1) + col
                    val b = a + columns + 1
                    index(a); index(b); index(a + 1)
                    index(a + 1); index(b); index(b + 1)
                }
                true
            })
            MeshResource.createWithRawMesh(raw, "yanhe-night-dome")
        }
    }
}
