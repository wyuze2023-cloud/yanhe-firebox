package app.yanhe.fireworks.content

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

internal class PointMesh private constructor(
    val entity: Entity,
    private val mesh: MeshResource,
    private val material: UnlitMaterial,
) : AutoCloseable {
    fun update(writer: RawMeshBufferWriter): Boolean = mesh.updateRawMeshVertexBuffer(0, writer)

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
                    // SDK 6.2.8 / OS 6.2.1 emulator verified: sparks at 2 render above the backdrop (0) and field (1).
                    components[DrawOrderGroupComponent::class.java] = DrawOrderGroupComponent(drawOrderGroup, 2)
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
) {
    // UBYTE4 RGBA mapped in the native little-endian byte order of Android arm64/x86_64.
    val core = rgb or (alpha.coerceIn(0, 255) shl 24)
    var facingOffset = point * PointStride
    var sideOffset = facingOffset + VerticesPerFan * VertexStride
    for (vertex in 0 until VerticesPerFan) {
        val horizontal = radius * FanX[vertex]
        val vertical = y + radius * FanY[vertex]
        val color = if (vertex == 0) core else rgb
        buffer.putFloat(facingOffset, x + horizontal)
        buffer.putFloat(facingOffset + Float.SIZE_BYTES, vertical)
        buffer.putFloat(facingOffset + 2 * Float.SIZE_BYTES, z)
        buffer.putInt(facingOffset + PositionBytes, color)
        buffer.putFloat(sideOffset, x)
        buffer.putFloat(sideOffset + Float.SIZE_BYTES, vertical)
        buffer.putFloat(sideOffset + 2 * Float.SIZE_BYTES, z + horizontal)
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
    val centerX = (headX + tailX) * 0.5f
    val centerY = (headY + tailY) * 0.5f
    val centerZ = (headZ + tailZ) * 0.5f
    val alongScale = 0.5f + radius / length
    val axisX = dx * alongScale
    val axisY = dy * alongScale
    val axisZ = dz * alongScale
    val core = rgb or (alpha.coerceIn(0, 255) shl 24)
    var offset = point * PointStride
    // Overlapping, crossed ellipses keep a short 3D light streak visible from oblique views.
    for (fan in 0 until FansPerPoint) {
        val widthX = (if (fan == 0) sideX else secondX) * radius
        val widthY = (if (fan == 0) sideY else secondY) * radius
        val widthZ = (if (fan == 0) 0f else secondZ) * radius
        for (vertex in 0 until VerticesPerFan) {
            val along = FanX[vertex]
            val across = FanY[vertex]
            buffer.putFloat(offset, centerX + axisX * along + widthX * across)
            buffer.putFloat(offset + Float.SIZE_BYTES, centerY + axisY * along + widthY * across)
            buffer.putFloat(offset + 2 * Float.SIZE_BYTES, centerZ + axisZ * along + widthZ * across)
            buffer.putInt(offset + PositionBytes, if (vertex == 0) core else rgb)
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
