package app.yanhe.fireworks.content

import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.Entity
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
            }
            val entity = Entity().apply {
                setName(name)
                components[ModelComponent::class.java] = ModelComponent(mesh, material)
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
    val core = rgb or (alpha shl 24)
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
