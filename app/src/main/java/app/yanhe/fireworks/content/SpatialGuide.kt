package app.yanhe.fireworks.content

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

/** The three surfaces can open in any order and the editor can remain alive beside the case. */
internal enum class GuideStop(val bit: Int) { Home(1), Case(2), Sky(4), Draft(8) }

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

internal data class GuideTip(val title: String, val detail: String)

internal object GuideTips {
    // A player can start with a preset while the model is being prepared.
    fun home(panel: String, draft: Boolean, ready: Boolean, typed: Boolean, generating: Boolean,
             preparing: Boolean, supported: Boolean): GuideTip = when {
        panel == "library" -> GuideTip("我的节目  ·  点名称切换",
            "「管理」可新建、改名或复制。「逐发调整」能单独改时间和造型。")
        panel == "tune" && draft -> GuideTip("微调  ·  看封面预览变化",
            "横滑下方选项换色或调整收尾。点「另存节目」保留这一版。")
        panel == "tune" -> GuideTip("微调  ·  试试换一种焰色",
            "点下方颜色生成草稿。可以反复试，原节目会保留。")
        generating -> GuideTip("正在头显上编排", "完成后，右侧会自动打开预演盒。点「取消」可保留当前节目。")
        ready && typed -> GuideTip("让 AI 排一场烟花",
            "点「AI 编排并预演」。也可以先改主题、颜色或收尾，再生成。")
        draft -> GuideTip("这是临时草稿  ·  原节目还在",
            "点「桌上预演」看效果，点「微调」换色。满意后记得「另存节目」。")
        ready -> GuideTip("第一场  ·  说出你想看的画面",
            "点下方输入框，用键盘听写，或点「试填示例」。也可直接选「星河入室」。")
        preparing -> GuideTip("模型正在离线解压",
            "不用等。先点下方「星河入室」，再点「桌上预演」看右侧的烟花盒。")
        supported -> GuideTip("先选一场烟花",
            "点下方精选节目，再点「桌上预演」。要听写可先启用 AI 编排。")
        else -> GuideTip("先选一场烟花",
            "点下方「星河入室」，再点「桌上预演」。用「微调」试试不同焰色。")
    }

    fun caseTip(visible: Boolean, phase: PlaybackPhase, changed: Boolean): GuideTip = when {
        changed -> GuideTip("主窗的节目已改变", "盒里仍是上一版。点「放映最新节目」进入新版本的现场。")
        !visible -> GuideTip("外壳已隐藏  ·  看清火星轨迹", "再点「亚克力盒」恢复外壳。点「沉浸放映」到现场看。")
        phase == PlaybackPhase.Paused -> GuideTip("火星已定格  ·  试着侧身看",
            "从侧面看前后层次，点「继续节目」恢复播放。")
        phase == PlaybackPhase.Finished -> GuideTip("看完了  ·  带到夜空中",
            "点下方「沉浸放映」看大场面。想换色，回主窗点「微调」。")
        phase == PlaybackPhase.Playing -> GuideTip("亚克力盒  ·  定格一朵烟花",
            "花开时点下方「暂停节目」，左右侧身观察。点「亚克力盒」可隐藏外壳。")
        else -> GuideTip("亚克力盒  ·  侧身看纵深",
            "点「亚克力盒」隐藏外壳。点「播放节目」预演整场。")
    }

    val sky = listOf(
        GuideTip("抬头看烟花", "在下方切换房间和夜空。面板收起后点「展开」，就能继续操作。"),
        GuideTip("点亮指尖", "点「指尖」选一种，先松开手指，再捏合拇指和食指。松开就熄灭。"),
        GuideTip("换一场节目", "点「节目」横滑切换，再点「播放节目」。点「固定」可保留面板。"),
        GuideTip("把烟花放在桌上", "点「场地」收回场地，再识别桌面。点「恢复前方场地」可取消放置。"),
    )
}
