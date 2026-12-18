package app.yanhe.fireworks.content

import android.content.Context
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class Installation(val busy: Boolean = false, val status: String = "", val ready: Boolean = false)

// One offline extraction survives changes between the home, preview and Stage windows.
internal object DirectorInstaller {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var task: Job? = null
    private val current = MutableStateFlow(Installation())
    val state = current.asStateFlow()

    fun start(context: Context) {
        if (task?.isCompleted == false) return
        val app = context.applicationContext
        current.value = Installation(true, "正在准备内置模型…")
        task = scope.launch {
            try {
                R3Package.install(DirectorRuntime.modelDir(app), app.assets) {
                    current.value = Installation(true, it)
                }
                android.util.Log.i("YanheDirector", "Bundled R3 verified and ready")
                current.value = Installation(ready = true)
            } catch (e: CancellationException) {
                current.value = Installation(status = "已取消，可重新解压内置模型")
                throw e
            } catch (e: Exception) {
                val hint = e.message?.takeIf { (it.firstOrNull()?.code ?: 0) > 127 }
                current.value = Installation(status = hint ?: "解压中断，请检查存储空间后重试")
            }
        }
    }

    fun cancel() {
        val active = task?.takeIf { it.isActive } ?: return
        current.value = Installation(true, "正在取消…")
        active.cancel()
    }
}
