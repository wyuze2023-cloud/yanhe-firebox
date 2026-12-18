package app.yanhe.fireworks.content

import android.os.SystemClock
import android.util.Log
import com.pico.spatial.tracking.DataProvider
import com.pico.spatial.tracking.DataProvider.State
import com.pico.spatial.tracking.DataProvider.SupportState
import com.pico.spatial.tracking.hand.HandTrackingData
import com.pico.spatial.tracking.hand.HandTrackingProvider

internal enum class HandStatus { Permission, Unsupported, OutsideStage, Starting, Recovering, NoHands, Ready, Retry }

/**
 * Stage owns one subscription. Control calls are serialized on the UI thread.
 * The renderer reads the latest callback directly, independently of UI polling.
 */
internal class HandTrackingSession(
    private val provider: DataProvider<HandTrackingData> = HandTrackingProvider(),
    private val clock: () -> Long = SystemClock::elapsedRealtime,
    private val log: (String) -> Unit = { Log.i("YanheHandheld", it) },
) {
    private data class Sample(val data: HandTrackingData, val arrival: Long)

    // A late callback after stop writes only into its retired subscription.
    private inner class Feed(val started: Long) : DataProvider.DataListener<HandTrackingData> {
        var waitSince = started
        @Volatile var sample: Sample? = null
        @Volatile var blocked = false
        override fun onProvideData(data: HandTrackingData) {
            if (blocked) return
            val now = clock()
            val first = sample == null
            sample = Sample(data, now)
            if (first) log("First tracking frame after ${now - started} ms")
        }
    }

    @Volatile private var feed: Feed? = null
    @Volatile var needsRelease = false
    private var retries = 0
    private var wasSelected = false
    private var status: HandStatus? = null
    private var failedStart = false
    private var healthySince: Long? = null

    fun latest(): HandTrackingData? {
        val current = feed ?: return null
        val frame = current.sample ?: return null
        return if (!current.blocked && clock() - frame.arrival in 0..FreshMs) frame.data else null
    }

    private fun start(now: Long) {
        val next = Feed(now)
        feed = next
        failedStart = false
        try {
            provider.addListener(next)
            val result = provider.start()
            log("Tracking start=$result attempt=${retries + 1}")
        } catch (error: RuntimeException) {
            failedStart = true
            log("Tracking start failed: ${error.javaClass.simpleName}")
        }
    }

    private fun detach() {
        val old = feed ?: return
        feed = null
        healthySince = null
        needsRelease = false
        try {
            provider.stop()
        } catch (error: RuntimeException) {
            log("Tracking stop failed: ${error.javaClass.simpleName}")
        } finally {
            provider.removeListener(old)
        }
    }

    fun stop() {
        detach()
        retries = 0
        wasSelected = false
        status = null
    }

    fun poll(permitted: Boolean, selected: Boolean): HandStatus {
        if (!permitted) {
            stop()
            return HandStatus.Permission
        }
        val now = clock()
        if (selected && !wasSelected) retries = 0
        wasSelected = selected
        if (feed == null) start(now)
        val support: SupportState
        val state: State
        try {
            support = provider.supportState
            state = provider.state
        } catch (error: RuntimeException) {
            if (!failedStart) log("Tracking state unavailable: ${error.javaClass.simpleName}")
            failedStart = true
            feed?.blocked = true
            return checkStream(now, selected, State.STOPPED)
        }
        val blocked = support == SupportState.WITHOUT_PERMISSION ||
            support == SupportState.DEVICE_NOT_SUPPORTED || support == SupportState.NOT_IN_FULL_SPACE ||
            state != State.STARTED || failedStart
        feed?.let {
            // The first STARTED frame may follow PENDING by several seconds.
            // Give it a fresh window instead of tearing down a recovered stream.
            if (it.blocked && !blocked) it.waitSince = now
            if (blocked || it.blocked) it.sample = null
            it.blocked = blocked
        }
        if (blocked) healthySince = null
        val next = when (support) {
            SupportState.WITHOUT_PERMISSION -> HandStatus.Permission
            SupportState.DEVICE_NOT_SUPPORTED -> HandStatus.Unsupported
            SupportState.NOT_IN_FULL_SPACE -> HandStatus.OutsideStage
            else -> checkStream(now, selected, state)
        }
        if (status != next) {
            log("Tracking status=$next state=$state support=$support retries=$retries")
            status = next
        }
        return next
    }

    private fun checkStream(now: Long, selected: Boolean, state: State): HandStatus {
        val active = checkNotNull(feed)
        val frame = active.sample
        val silence = (now - (frame?.arrival ?: active.waitSince)).coerceAtLeast(0L)
        if (!failedStart && state == State.STARTED && frame != null && silence <= FreshMs) {
            if (healthySince == null) healthySince = now
            if (now - checkNotNull(healthySince) >= 1000L) retries = 0
            val data = frame.data
            // Empty frames mean the service is alive. Do not restart it when hands leave view.
            return if (fingerInput(data.right, data.rightPinch, data.rightAim) != null ||
                fingerInput(data.left, data.leftPinch, data.leftAim) != null
            ) HandStatus.Ready else HandStatus.NoHands
        }
        healthySince = null
        val stopped = failedStart || state == State.STOPPED || state == State.CREATED
        // PENDING normally recovers by itself. Back off on sustained silence only.
        val timeout = (if (stopped) 250L else 2000L) shl retries
        if (selected && silence >= timeout) {
            if (retries >= 3) return HandStatus.Retry
            retries++
            log("Tracking recovery state=$state silenceMs=$silence retry=$retries")
            detach()
            start(now)
            return HandStatus.Recovering
        }
        return if (retries == 0 && frame == null && !stopped) HandStatus.Starting else HandStatus.Recovering
    }

    private companion object {
        const val FreshMs = 120L
    }
}
