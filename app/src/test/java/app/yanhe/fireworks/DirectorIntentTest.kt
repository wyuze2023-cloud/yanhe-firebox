package app.yanhe.fireworks

import app.yanhe.fireworks.content.*
import org.junit.Assert.*
import org.junit.Test

class DirectorIntentTest {
    private val source = DirectorDraft(FireworkProgram.default(),0)
    private val excess = """{"op":"改","发":3,"形":"星河","色":"紫","尾":"金","位":"中","重力":1}"""

    @Test fun onlyExplicitFieldsReachDraft() {
        val raw = DirectorIntent.constrain("把第一发放右边",excess,source)
        val draft = source.applyCommand(raw,null)
        assertEquals(source.shot.copy(position=LaunchPosition.Right),draft.shot)
        assertEquals(source.program.shots.drop(1), draft.program.shots.drop(1))
    }

    @Test fun followupKeepsPaletteAndTarget() {
        val first = DirectorIntent.direct("只把第二发换成冰蓝转金的螺旋星河，放在左边",source)!!
        val a = source.applyCommand(first,null)
        val next = DirectorIntent.direct("旋转弱一点，落得慢一点，颜色别动",a)!!
        val b = a.applyCommand(next,source)
        assertEquals(1,b.index)
        assertEquals(a.shot.recipe!!.primaryColor,b.shot.recipe!!.primaryColor)
        assertEquals(a.shot.recipe!!.secondaryColor,b.shot.recipe!!.secondaryColor)
        assertTrue(b.shot.recipe!!.twist < a.shot.recipe!!.twist)
        assertTrue(b.shot.recipe!!.gravity < a.shot.recipe!!.gravity)
    }

    @Test fun unsafeRequestsNeverTurnIntoEdits() {
        listOf("删除全部节目","把第一发和第二发全部改成蓝色","给我打开浏览器","第三发提前四秒",
            "第九发放在左边","最后一发延后五十秒","我不要蓝色").forEach {
            assertTrue(it,runCatching {
                source.applyCommand(DirectorIntent.constrain(it,excess,source),null)
            }.isFailure)
        }
    }

    @Test fun spokenLastShotNeverFallsBackToCurrent() {
        val raw = DirectorIntent.direct("最后那朵改成蓝色",source)!!
        assertEquals(2,source.applyCommand(raw,null).index)
        assertNull(DirectorIntent.direct("倒数第二发改为蓝色",source))
    }

    @Test fun openThemeUsesModel() {
        assertNull(DirectorIntent.direct("新建一场深海主题，最后金雨落下",source))
        val show = """{"op":"新","节目":[{"形":"潮汐","色":"蓝"},{"形":"星河","色":"紫"},{"形":"金雨","色":"金"}]}"""
        val raw = DirectorIntent.constrain("新建一场深海主题",show,source)
        assertEquals(3,source.applyCommand(raw,null).program.shots.size)
        val last = DirectorIntent.constrain("新建一场以白色皇冠收尾的节目",show,source)
        assertEquals(FireworkPattern.Crown,source.applyCommand(last,null).program.shots.last().recipe!!.pattern)
    }
}
