package app.yanhe.fireworks.content

import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.MeshVertexAttribute
import com.pico.spatial.core.ecs.resource.MeshVertexAttributeType
import com.pico.spatial.core.ecs.resource.RawMesh
import com.pico.spatial.core.ecs.resource.RawMeshDescriptorBuilder
import com.pico.spatial.core.ecs.resource.RawMeshStreamAttribute
import com.pico.spatial.core.ecs.resource.RawMeshStreamLayout
import com.pico.spatial.core.math.Vector3

internal fun createSmokeMesh(): MeshResource {
    val descriptor = RawMeshDescriptorBuilder().use { builder ->
        builder.streamLayout(RawMeshStreamLayout(bufferSlot = 0, stride = SmokeGeometry.Stride))
            .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.POSITION, MeshVertexAttributeType.FLOAT3))
            .streamAttribute(RawMeshStreamAttribute(
                attribute = MeshVertexAttribute.UV0, valueType = MeshVertexAttributeType.FLOAT2,
                recordByteOffset = 12,
            ))
            .streamAttribute(RawMeshStreamAttribute(
                attribute = MeshVertexAttribute.COLOR, valueType = MeshVertexAttributeType.UBYTE4,
                isNormalized = true, recordByteOffset = 20,
            ))
            .vertexCount(SmokeGeometry.VertexCount)
            .indexCount(SmokeGeometry.IndexCount)
            .isDynamic(true)
            .boundingBox(BoundingBox(Vector3(0f, .4f, 0f), Vector3(1.6f, 1.1f, 1f)))
            .addSubMesh(0, SmokeGeometry.IndexCount, 0, "plumes")
            .build()
    }
    return descriptor.use {
        RawMesh.create(it).use { raw ->
            check(raw.populateVertexBuffer(0) { buffer ->
                for (i in 0 until SmokeGeometry.VertexCount * SmokeGeometry.Stride step 8) buffer.putLong(i, 0L)
                true
            })
            check(raw.populateIndicesBuffer { buffer -> SmokeGeometry.indices(buffer); true })
            MeshResource.createWithRawMesh(raw, "yanhe-drifting-smoke")
        }
    }
}
