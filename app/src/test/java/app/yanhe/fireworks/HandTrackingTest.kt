package app.yanhe.fireworks

import app.yanhe.fireworks.content.*
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.DataProvider
import com.pico.spatial.tracking.DataProvider.*
import com.pico.spatial.tracking.hand.*
import com.pico.spatial.tracking.hand.HandJoint.Index
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.Assert.*
import org.junit.Test

class HandTrackingTest {
    private val rotation = Quat(0f, 0f, 0f, 1f)
    private fun pose(gap: Float, length: Float = .09f) = HandPose(listOf(
        HandJoint(Vector3(.1f, 1f, -.25f), rotation, Index.WRIST),
        HandJoint(Vector3(.1f, 1f, -.25f - length), rotation, Index.MIDDLE_PROXIMAL),
        HandJoint(Vector3(.1f, 1f, -.38f), rotation, Index.THUMB_TIP),
        HandJoint(Vector3(.1f + gap, 1f, -.38f), rotation, Index.INDEX_TIP),
    ))
    private fun native(value: Float, ready: Boolean = true) =
        HandPinch(PinchPose(Vector3(.11f, 1f, -.39f), rotation), value, ready)
    private fun hands(left: HandPose? = null, right: HandPose? = null, pinch: HandPinch? = null) =
        HandTrackingData(left, right, 0L, null, pinch, null, null)

    @Test fun selectionRequiresReleaseThenFiresOnFirstValidFrame() {
        val input = HandPinchInput()
        val press = hands(pinch = native(.75f))
        assertNull(input.update(press))
        assertTrue(input.needsRelease)
        repeat(50) {
            assertNull(input.update(hands(pinch = native(.35f))))
            assertFalse(input.needsRelease)
            assertEquals("right", input.update(press)?.handLabel)
            assertNotNull(input.update(hands(pinch = native(.55f))))
        }
        input.reset()
        assertNull(input.update(press))
    }

    @Test fun fallbackUsesMidpointAndHysteresisWhenPinchNotReady() {
        val input = HandPinchInput()
        assertNull(input.update(hands(right = pose(.04f))))
        val grip = input.update(hands(right = pose(.016f), pinch = native(0f, false)))!!
        assertTrue(grip.input.fromJoints)
        assertEquals(.108f, grip.input.position.x, .00001f)
        assertNotNull(input.update(hands(right = pose(.026f))))
        assertNull(input.update(hands(right = pose(.032f))))
        assertNull(input.update(hands(right = pose(.026f))))
    }

    @Test fun readyNativeWinsAndInvalidOrMissingJointsCannotFire() {
        assertFalse(fingerInput(pose(.01f), native(.1f), null)!!.pressed)
        assertTrue(fingerInput(pose(.05f), native(.9f), null)!!.pressed)
        assertNull(fingerInput(HandPose(emptyList()), null, null))
        assertNull(fingerInput(pose(.50f), null, null))
        assertNull(fingerInput(HandPose(pose(.01f).handJoints.filter { it.index != Index.WRIST }), null, null))
        assertNotNull(fingerInput(HandPose(emptyList()), native(.9f), null))
        assertFalse(fingerInput(pose(.021f, .065f), null, null)!!.pressed)
        assertTrue(fingerInput(pose(.021f, .12f), null, null)!!.pressed)
    }

    @Test fun handsArmSeparatelyAndOcclusionStopsWithoutSwitchingAnActiveHand() {
        val input = HandPinchInput()
        val open = pose(.042f)
        val closed = pose(.015f)
        assertNull(input.update(hands(open, closed)))
        assertEquals("left", input.update(hands(closed, open))?.handLabel)
        assertEquals("left", input.update(hands(closed, closed))?.handLabel)
        assertEquals("right", input.update(hands(null, closed))?.handLabel)
        assertNull(input.update(null))
        assertNull(input.update(hands(null, pose(.024f))))
        assertEquals("left", input.update(hands(closed))?.handLabel)
    }

    private class FakeProvider : DataProvider<HandTrackingData> {
        override var state = State.CREATED
        override var supportState = SupportState.SUPPORTED
        override val latestData: HandTrackingData get() = error("Do not replay cached poses")
        override val dataFlow = MutableSharedFlow<HandTrackingData>()
        var listener: DataListener<HandTrackingData>? = null
        var starts = 0
        var stops = 0
        var pending = false
        var failStart = false
        override fun addListener(listener: DataListener<HandTrackingData>) {
            check(this.listener == null)
            this.listener = listener
        }
        override fun removeListener(listener: DataListener<HandTrackingData>) {
            check(this.listener === listener)
            this.listener = null
        }
        override fun start(): StartResult {
            starts++
            if (failStart) throw IllegalStateException("Simulated transient startup failure")
            state = if (pending) State.PENDING else State.STARTED
            return if (pending) StartResult.PENDING else StartResult.SUCCESS
        }
        override fun stop() {
            stops++
            state = State.STOPPED
        }
    }
    private val provider = FakeProvider()
    private var now = 0L
    private val session = HandTrackingSession(provider, { now }, {})

    @Test fun prewarmOnlyWithPermissionAndNoRestartWhenSelecting() {
        assertEquals(HandStatus.Permission, session.poll(false, false))
        assertEquals(0, provider.starts)
        assertEquals(HandStatus.Starting, session.poll(true, false))
        val frame = hands(right = pose(.04f))
        provider.listener!!.onProvideData(frame)
        assertSame(frame, session.latest())
        repeat(5) {
            assertEquals(HandStatus.Ready, session.poll(true, true))
            session.poll(true, false)
        }
        assertEquals(1, provider.starts)
        session.poll(false, true)
        assertNull(session.latest())
        session.stop()
        assertEquals(1, provider.stops)
        assertNull(provider.listener)
    }

    @Test fun pendingCanRecoverWithoutRestartAndEmptyFramesKeepProviderAlive() {
        provider.pending = true
        session.poll(true, true)
        now = 1900
        session.poll(true, true)
        provider.state = State.STARTED
        session.poll(true, true)
        repeat(80) {
            now += 100
            provider.listener!!.onProvideData(hands())
            assertEquals(HandStatus.NoHands, session.poll(true, true))
        }
        provider.listener!!.onProvideData(hands(left = pose(.04f)))
        assertEquals(HandStatus.Ready, session.poll(true, true))
        assertEquals(1, provider.starts)
    }

    @Test fun delayedStageReadinessDoesNotRestartNewlyRecoveredProvider() {
        provider.pending = true
        provider.supportState = SupportState.NOT_IN_FULL_SPACE
        session.poll(true, false)
        now = 10000
        provider.supportState = SupportState.SUPPORTED
        provider.state = State.STARTED
        assertEquals(HandStatus.Starting, session.poll(true, true))
        provider.listener!!.onProvideData(hands(left = pose(.040f)))
        assertEquals(HandStatus.Ready, session.poll(true, true))
        assertEquals(1, provider.starts)
    }

    @Test fun staleFramesExpireAndRetiredCallbacksCannotResurrectThem() {
        session.poll(true, true)
        val previous = provider.listener!!
        val frame = hands(right = pose(.01f))
        previous.onProvideData(frame)
        now = 121
        assertNull(session.latest())
        now = 2200
        assertEquals(HandStatus.Recovering, session.poll(true, true))
        assertEquals(2, provider.starts)
        previous.onProvideData(frame)
        assertNull(session.latest())
        provider.listener!!.onProvideData(frame)
        assertSame(frame, session.latest())
        session.stop()
        session.poll(true, true)
        assertNull(session.latest())
    }

    @Test fun abnormalStopRecoversAndBlockedStatesDoNotSpin() {
        session.poll(true, true)
        provider.state = State.STOPPED
        now = 300
        session.poll(true, true)
        assertEquals(2, provider.starts)
        now = 10000
        provider.supportState = SupportState.NOT_IN_FULL_SPACE
        assertEquals(HandStatus.OutsideStage, session.poll(true, true))
        provider.supportState = SupportState.DEVICE_NOT_SUPPORTED
        assertEquals(HandStatus.Unsupported, session.poll(true, true))
        provider.supportState = SupportState.WITHOUT_PERMISSION
        assertEquals(HandStatus.Permission, session.poll(true, true))
        assertEquals(2, provider.starts)
    }

    @Test fun missingStreamRetriesAreBoundedAndReselectionAllowsRetry() {
        provider.pending = true
        session.poll(true, true)
        repeat(12) {
            now += 20000
            session.poll(true, true)
        }
        assertEquals(4, provider.starts)
        assertEquals(HandStatus.Retry, session.poll(true, true))
        session.poll(true, false)
        session.poll(true, true)
        assertEquals(5, provider.starts)
    }

    @Test fun failedStartupAndFocusLossDoNotLeakAStalePinch() {
        provider.failStart = true
        assertEquals(HandStatus.Recovering, session.poll(true, true))
        provider.failStart = false
        now = 300
        session.poll(true, true)
        val frame = hands(left = pose(.016f))
        provider.listener!!.onProvideData(frame)
        assertSame(frame, session.latest())
        provider.supportState = SupportState.NOT_IN_FULL_SPACE
        session.poll(true, true)
        assertNull(session.latest())
        provider.listener!!.onProvideData(frame)
        provider.supportState = SupportState.SUPPORTED
        session.poll(true, true)
        assertNull(session.latest())
        provider.listener!!.onProvideData(frame)
        assertSame(frame, session.latest())
        assertEquals(2, provider.starts)
    }
}
