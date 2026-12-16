package app.yanhe.fireworks.content

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

/** The three surfaces can open in any order and the editor can remain alive beside the case. */
internal enum class GuideStop(val bit: Int) { Home(1), Case(2), Sky(4) }

internal class SpatialGuide {
    private var pending by mutableIntStateOf(0)
    private var save: ((Int) -> Unit)? = null

    fun connect(context: Context) {
        if (save != null) return
        val prefs = context.applicationContext.getSharedPreferences("spatial_guide", Context.MODE_PRIVATE)
        pending = prefs.getInt("remaining_v1", All)
        save = { value -> prefs.edit().putInt("remaining_v1", value).apply() }
    }

    fun wants(stop: GuideStop) = pending and stop.bit != 0
    fun restart() = update(All)
    fun skip() = update(0)
    fun finish(stop: GuideStop) = update(pending and stop.bit.inv())

    private fun update(value: Int) {
        if (pending == value) return
        pending = value
        save?.invoke(value)
    }

    private companion object {
        val All = GuideStop.entries.fold(0) { bits, stop -> bits or stop.bit }
    }
}
