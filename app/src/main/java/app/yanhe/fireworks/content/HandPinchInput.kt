package app.yanhe.fireworks.content

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.hand.HandAim
import com.pico.spatial.tracking.hand.HandJoint.Index
import com.pico.spatial.tracking.hand.HandPinch
import com.pico.spatial.tracking.hand.HandPose
import com.pico.spatial.tracking.hand.HandTrackingData
import kotlin.math.sqrt

internal data class FingerInput(
    val position: Vector3,
    val rotation: Quat?,
    val hand: HandPose?,
    val pressed: Boolean,
    val released: Boolean,
    val fromJoints: Boolean,
)

private fun Vector3.validPoint() =
    x.isFinite() && y.isFinite() && z.isFinite() && (x != 0f || y != 0f || z != 0f)

// SDK 6.2.8 joint(index) throws if a partially tracked pose omits that joint.
internal fun HandPose.point(index: Index) =
    handJoints.firstOrNull { it.index == index }?.position?.takeIf { it.validPoint() }

private fun Vector3.distance(other: Vector3): Float {
    val delta = this - other
    return sqrt(delta.x * delta.x + delta.y * delta.y + delta.z * delta.z)
}

internal fun fingerInput(hand: HandPose?, pinch: HandPinch?, aim: HandAim?): FingerInput? {
    val rotation = aim?.takeIf { it.isReady }?.aimPose?.rotation
    if (pinch != null && pinch.isReady && pinch.pinchValue in 0f..1f && pinch.pinchPose.position.validPoint()) {
        return FingerInput(pinch.pinchPose.position, rotation ?: pinch.pinchPose.rotation, hand,
            pinch.pinchValue >= .68f, pinch.pinchValue <= .45f, fromJoints = false)
    }

    // The SDK can supply joints before the high-level pinch pose is ready.
    val thumb = hand?.point(Index.THUMB_TIP) ?: return null
    val index = hand.point(Index.INDEX_TIP) ?: return null
    val wrist = hand.point(Index.WRIST) ?: return null
    if (wrist.distance(index) !in 0.035f..0.30f || wrist.distance(thumb) !in 0.025f..0.25f) return null
    val palmLength = hand.point(Index.MIDDLE_PROXIMAL)?.distance(wrist)
        ?.takeIf { it in 0.045f..0.15f } ?: .09f
    val scale = (palmLength / .09f).coerceIn(.8f, 1.2f)
    val distance = thumb.distance(index)
    return FingerInput((thumb + index) * .5f, rotation, hand,
        distance <= .020f * scale, distance >= .030f * scale, fromJoints = true)
}

internal data class ActivePinch(val handLabel: String, val input: FingerInput)

/** The press used to choose a tool must end before that hand can ignite it. */
internal class HandPinchInput {
    private class Gate {
        var armed = false
        var holding = false

        fun update(input: FingerInput?): Boolean {
            if (input?.released == true) armed = true
            holding = input != null && armed && !input.released && (holding || input.pressed)
            return holding
        }

        fun reset() {
            armed = false
            holding = false
        }
    }

    private val right = Gate()
    private val left = Gate()
    private var preferLeft = false
    var needsRelease = false
        private set

    fun reset() {
        right.reset()
        left.reset()
        preferLeft = false
        needsRelease = false
    }

    fun update(data: HandTrackingData?): ActivePinch? {
        val r = data?.let { fingerInput(it.right, it.rightPinch, it.rightAim) }
        val l = data?.let { fingerInput(it.left, it.leftPinch, it.leftAim) }
        val rightActive = right.update(r)
        val leftActive = left.update(l)
        needsRelease = !rightActive && !leftActive &&
            ((!right.armed && r?.pressed == true) || (!left.armed && l?.pressed == true))
        preferLeft = leftActive && (preferLeft || !rightActive)
        return when {
            preferLeft -> ActivePinch("left", checkNotNull(l))
            rightActive -> ActivePinch("right", checkNotNull(r))
            else -> null
        }
    }
}
