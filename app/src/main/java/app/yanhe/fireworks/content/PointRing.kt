package app.yanhe.fireworks.content

import android.os.Trace
import android.util.Log
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.math.Vector3
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal enum class RingLayout { Single, Double }

private const val PointCount = 800
private const val LogTag = "YanhePointRing"

internal class PointRing private constructor(
    private val mesh: PointMesh,
    private var currentLayout: RingLayout,
) : AutoCloseable {
    fun show(layout: RingLayout) {
        if (layout != currentLayout) {
            Trace.beginSection("Yanhe: update $PointCount point ring")
            try {
                check(mesh.update { writePoints(it, layout) })
                currentLayout = layout
                Log.i(LogTag, "Updated $PointCount point centers in place: $layout")
            } finally {
                Trace.endSection()
            }
        }
        if (!mesh.entity.enabled) mesh.entity.enabled = true
    }

    fun hide() {
        if (mesh.entity.enabled) mesh.entity.enabled = false
    }

    override fun close() = mesh.close()

    companion object {
        fun attach(parent: Entity, layout: RingLayout): PointRing {
            val mesh = PointMesh.attach(
                parent = parent,
                name = "firework-point-ring",
                pointCount = PointCount,
                bounds = BoundingBox(Vector3(0f, 0.04f, 0f), Vector3(0.31f, 0.31f, 0.065f)),
            ) { writePoints(it, layout) }
            Log.i(LogTag, "Created $PointCount additive points: $layout")
            return PointRing(mesh, layout)
        }
    }
}

private fun writePoints(buffer: ByteBuffer, layout: RingLayout): Boolean {
    for (index in 0 until PointCount) {
        val inner = layout == RingLayout.Double && index % 2 == 1
        val radius = (if (inner) 0.21f else 0.28f) + ((index * 7 % 11) - 5) * 0.0017f
        val angle = index * (2.0 * PI / PointCount)
        val x = radius * cos(angle).toFloat()
        val y = 0.04f + radius * sin(angle).toFloat()
        val halfSize = 0.005f + (index % 5) * 0.00075f
        val rgb = if (inner) 0xFFA037 else 0x219CFF
        writeGlowPoint(buffer, index, x, y, x * 0.15f, halfSize, rgb, alpha = 230)
    }
    return true
}
