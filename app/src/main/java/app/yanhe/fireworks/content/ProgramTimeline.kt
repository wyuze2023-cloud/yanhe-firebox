package app.yanhe.fireworks.content

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.yanhe.fireworks.R
import com.pico.spatial.ui.design.*

internal class RoundIndex(program: FireworkProgram) {
    val rounds = program.shots.indices.groupBy { program.shots[it].seconds }.values.toList()
    val sections = rounds.indices.chunked(6)
    fun roundOf(index: Int) = rounds.indexOfFirst { index in it }
}

@Composable
internal fun ProgramTimeline(state: FireworkProgramState) {
    val program = state.program
    val selected = state.selected
    val shot = program.shots[selected]
    val map = remember(program) { RoundIndex(program) }
    val round = map.roundOf(selected)
    val section = round / 6
    val gold = colorResource(R.color.firework_gold)
    val blue = colorResource(R.color.firework_blue)
    val ink = colorResource(R.color.firework_night)
    val paper = colorResource(R.color.firework_ember)
    val colors = ToggleButtonDefaults.toggleButtonColors(
        checkedContainerColor = gold, checkedContentColor = ink,
        uncheckedContainerColor = Color.White.copy(alpha = .10f), uncheckedContentColor = Color.White,
    )
    fun select(index: Int) {
        state.selected = index
        state.editorOpen = true
    }
    Column(Modifier.fillMaxWidth().background(ink.copy(alpha = .76f), RoundedCornerShape(22.dp))
        .padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("第 ${round + 1} / ${map.rounds.size} 轮", color = paper, style = PicoTheme.typography.titleMedium)
            Text("${program.shots.size} 发 · ${program.durationSeconds} 秒", color = Color.White)
            Spacer(Modifier.weight(1f))
            Button(enabled = state.canUndo, onClick = state::undo) { Text("撤销") }
            Button(enabled = state.canRedo, onClick = state::redo) { Text("重做") }
        }
        val cursor = key(state.library.activeId) {
            animateFloatAsState(shot.launchTime / program.durationSeconds, tween(145), label = "shot time")
        }
        val description = "左中右三轨，选中第 ${selected + 1} 发，${stringResource(shot.position.title)}"
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column {
                for (label in listOf("左", "中", "右")) Text(label, color = paper, style = PicoTheme.typography.bodyMedium)
            }
            Canvas(Modifier.weight(1f).height(66.dp).padding(horizontal = 9.dp)
                .semantics { contentDescription = description }) {
                val lane = size.height / 3
                fun y(i: Int) = lane * (i + .5f)
                for (i in 0..2) drawLine(Color.White.copy(.18f), Offset(0f,y(i)), Offset(size.width,y(i)), 1.dp.toPx())
                for (second in 0..program.durationSeconds step 5) {
                    val x = size.width * second / program.durationSeconds
                    drawLine(Color.White.copy(.09f), Offset(x,0f), Offset(x,size.height), 1.dp.toPx())
                }
                val x = cursor.value * size.width
                drawLine(paper.copy(.62f), Offset(x,0f), Offset(x,size.height), 1.5.dp.toPx())
                program.shots.forEachIndexed { i, item ->
                    val center = Offset(size.width * item.launchTime / program.durationSeconds, y(item.position.ordinal))
                    val tint = item.recipe?.let { Color(0xff000000.toInt() or it.primaryColor) }
                        ?: if (item.palette == ShotPalette.Gold) gold else blue
                    if (i == selected) {
                        drawCircle(Color.White, 8.dp.toPx(), center)
                        drawCircle(ink, 6.5.dp.toPx(), center)
                    }
                    drawCircle(tint, if (i == selected) 5.dp.toPx() else 4.dp.toPx(), center)
                }
            }
        }
        if (map.sections.size > 1) {
            Row(Modifier.horizontalScroll(rememberScrollState()).selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("跳至轮次", color = paper)
                map.sections.forEachIndexed { i, block ->
                    ToggleButton(checked = i == section, onCheckedChange = { if (it) select(map.rounds[block.first()].first()) }) {
                        Text("${block.first()+1}–${block.last()+1}")
                    }
                }
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (r in map.sections[section]) {
                    val indices = map.rounds[r]
                    val count = if (indices.size == 1) "" else " ×${indices.size}"
                    ToggleButton(checked = round == r && state.editorOpen, colors = colors,
                        onCheckedChange = { if (it) select(if (round == r) selected else indices.first()) }) {
                        Text("${program.shots[indices.first()].seconds}s$count")
                    }
                }
            }
            if (map.rounds[round].size > 1) {
                Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (i in map.rounds[round].sortedBy { program.shots[it].position.ordinal }) {
                        ToggleButton(checked = selected == i && state.editorOpen,
                            onCheckedChange = { if (it) select(i) }) {
                            Text(stringResource(program.shots[i].position.title))
                        }
                    }
                }
            }
        }
    }
}
