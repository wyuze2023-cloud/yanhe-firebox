package app.yanhe.fireworks.content

import android.content.Context
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class Installation(val busy: Boolean = false, val status: String = "", val ready: Boolean = false)

// Keep one download across the planar, preview and Stage lifecycles. A process restart
// simply rechecks complete segments on the next explicit install action.
internal object DirectorInstaller {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var task: Job? = null
    private val current = MutableStateFlow(Installation())
    val state = current.asStateFlow()

    fun start(context: Context) {
        if (task?.isCompleted == false) return
        val app = context.applicationContext
        current.value = Installation(true, "准备安装…")
        task = scope.launch {
            try {
                val hashes = withContext(Dispatchers.IO) {
                    app.assets.open("director/parts.txt").bufferedReader().useLines { lines ->
                        lines.map { it.substringBefore(' ') }.toList()
                    }
                }
                R3Package.install(DirectorRuntime.modelDir(app), hashes) {
                    current.value = Installation(true, it)
                }
                current.value = Installation(ready = true)
            } catch (e: CancellationException) {
                current.value = Installation(status = "已暂停，已下载的完整分段会保留")
                throw e
            } catch (e: Exception) {
                val hint = e.message?.takeIf { (it.firstOrNull()?.code ?: 0) > 127 }
                current.value = Installation(status = hint ?: "安装中断，请检查网络和空间后重试")
            }
        }
    }

    fun pause() {
        val active = task?.takeIf { it.isActive } ?: return
        current.value = Installation(true, "正在暂停…")
        active.cancel()
    }
}
