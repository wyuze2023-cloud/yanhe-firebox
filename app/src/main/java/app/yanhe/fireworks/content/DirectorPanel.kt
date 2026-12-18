package app.yanhe.fireworks.content

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.yanhe.fireworks.data.OfflineAiFireworkPresets
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.ToggleButtonDefaults
import androidx.compose.ui.text.style.TextOverflow
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.TextField
import kotlinx.coroutines.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.sp
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import app.yanhe.fireworks.R
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.ToggleButton

@Composable
internal fun DirectorPanel(state: FireworkProgramState, preview: () -> Unit, watch: () -> Unit,
    edit: () -> Unit, opening: Boolean, stageError: Boolean, volumeError: Boolean) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val base = state.library.active
    val installation by DirectorInstaller.state.collectAsState()
    val trained = remember(installation.ready) { DirectorRuntime.hasR3(context) }
    // The emulator's native bridge loads ARM libraries but cannot exec the ARM64 director process.
    val translated = remember { android.os.Build.SUPPORTED_ABIS.any { it == "x86_64" || it == "x86" } }
    val supported = remember { !translated && DirectorRuntime.installed(context) }
    var repair by remember { mutableStateOf(false) }
    val installed = supported && !repair && trained
    LaunchedEffect(supported) {
        if (supported && !trained && installation == Installation()) DirectorInstaller.start(context)
    }
    LaunchedEffect(installation.ready) { if (installation.ready) repair = false }
    var job by remember { mutableStateOf<Job?>(null) }
    var message by remember { mutableStateOf("") }
    var panel by remember { mutableStateOf("") }
    var htp by remember { mutableStateOf(false) }
    val draft = state.draftPreview
    val program = state.viewingProgram
    val name = if (draft == null) base.name else state.draftTitle
    val available = state.ready && !opening && job == null
    val guide = state.guide
    val returningDraft = draft != null && !guide.wants(GuideStop.Home) && guide.wants(GuideStop.Draft)
    val guiding = guide.wants(GuideStop.Home) || returningDraft
    fun finishDraftHint() {
        if (draft != null) guide.finish(GuideStop.Draft)
    }
    val gold = colorResource(R.color.firework_gold)
    val ink = Color(0xFF10192D)
    val pearl = Color(0xFFFFE5AB)
    val glass = Color(0xFF34415C)
    fun choose(title: String, show: FireworkProgram) {
        state.offerShow(title, DirectorDraft(show, 0))
        message = ""
        panel = ""
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.app_name), style = PicoTheme.typography.titleMedium)
            Spacer(Modifier.weight(1f))
            Button(enabled = available, colors = ButtonDefaults.buttonColors(
                containerColor = glass.copy(alpha = .12f), contentColor = PicoTheme.colorScheme.labelPrimary
            ), onClick = {
                if (guiding) guide.skip() else {
                    panel = ""
                    guide.restart()
                }
            }) { Text(if (guiding) "跳过引导" else "空间指引") }
            if (draft == null) {
                ToggleButton(size = ButtonDefaults.Regular, checked = panel == "library", enabled = available,
                    onCheckedChange = { panel = if (it) "library" else "" }) { Text("我的节目") }
            } else {
                Button(enabled = available, onClick = { finishDraftHint(); state.dismissShow(); panel = ""; message = "" }) { Text("回到原节目") }
                Button(enabled = available && state.storageStatus != ProgramStorageStatus.ReadFailed,
                    onClick = { finishDraftHint(); state.keepShow(); panel = ""; message = "" }) { Text("另存节目") }
            }
        }
        StorageNotice(state)
        if (!state.ready) return@Column
        Box(Modifier.fillMaxWidth().height(if (installed) 326.dp else 362.dp)) {
            Crossfade(program, modifier = Modifier.fillMaxSize(), animationSpec = tween(StageEntrance.CoverFadeMs), label = "show cover") {
                ShowCover(it)
            }
            Column(Modifier.align(Alignment.CenterStart).padding(start = 32.dp).fillMaxWidth(.52f),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("${if (draft == null) "当前节目" else "未保存"}    ·    ${program.durationSeconds} 秒", color = gold)
                Text(name.take(14), style = PicoTheme.typography.titleMedium.copy(fontSize = 30.sp, lineHeight = 36.sp),
                    color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(enabled = available, colors = ButtonDefaults.buttonColors(containerColor = pearl, contentColor = ink), onClick = watch) { Text("沉浸放映") }
                    Button(enabled = available, colors = ButtonDefaults.buttonColors(containerColor = glass, contentColor = Color.White), onClick = preview) { Text("桌上预演") }
                    ToggleButton(size = ButtonDefaults.Regular, checked = panel == "tune", enabled = available,
                        colors = ToggleButtonDefaults.toggleButtonColors(
                            uncheckedContainerColor = glass, uncheckedContentColor = Color.White,
                            checkedContainerColor = Color(0xFFC2E1FF), checkedContentColor = ink),
                        onCheckedChange = { panel = if (it) "tune" else "" }) { Text("微调") }
                }
                if (guiding) {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        val tip = GuideTips.home(panel, draft != null, installed,
                            state.wish.isNotBlank() && draft == null,
                            job != null, installation.busy, supported)
                        Text(tip.title, color = pearl, style = PicoTheme.typography.titleSmall)
                        Text(tip.detail, color = Color.White, style = PicoTheme.typography.bodyMedium)
                    }
                } else Text("在放映面板选择现实房间或两片夜空", color = Color.White.copy(alpha = .82f),
                    style = PicoTheme.typography.bodyMedium)
            }
        }
        if (stageError) Text(stringResource(R.string.stage_open_failed))
        if (volumeError) Text(stringResource(R.string.volume_open_failed))
        Column(Modifier.fillMaxWidth().animateContentSize(tween(StageEntrance.PanelMs)), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (panel == "library" && draft == null) {
                ProgramLibraryEditor(state, available, watch)
                Button(enabled = available, onClick = edit) { Text("逐发调整") }
            } else if (panel == "tune") {
                val finale = remember(program) { program.withFinalSalvo() }
                val extended = remember(base, draft) {
                    if (draft != null && !draft.appended) base.program.followedBy(program) else null
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (palette in ShotPalette.entries) {
                        val tinted = remember(program, palette) { program.inPalette(palette) }
                        ToggleButton(size = ButtonDefaults.Regular, checked = tinted == program, enabled = available, onCheckedChange = {
                            if (it) state.offerShow(name, DirectorDraft(tinted, draft?.index ?: 0, draft?.appended == true))
                        }) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Canvas(Modifier.size(12.dp)) { drawCircle(Color(0xff000000.toInt() or palette.spark)) }
                                Text(stringResource(palette.title))
                            }
                        }
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (program.shots.any { it.position != LaunchPosition.Center }) Button(enabled = available, onClick = {
                        val mirrored = program.mirrored()
                        state.offerShow(name, DirectorDraft(mirrored, draft?.index ?: 0, draft?.appended == true))
                    }) { Text("左右对调") }
                    if (finale != null) Button(enabled = available, onClick = {
                        state.offerShow(name, DirectorDraft(finale, finale.shots.lastIndex, draft?.appended == true))
                    }) { Text("齐射收尾") }
                    if (extended != null) Button(enabled = available, onClick = {
                        state.offerShow(name, DirectorDraft(extended, base.program.shots.size, true))
                    }) { Text("接在原节目后") }
                    if (state.hasPreviousDraft) Button(enabled = available, onClick = state::previousShow) { Text("上一版") }
                }
            } else {
                if (installed) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TextField(value = state.wish, onValueChange = { if (job == null) state.wish = it.take(160) },
                            placeholder = { Text(if (guiding) "试说「海上日出，最后三发金色齐射」"
                                else "用键盘听写或输入，例如：海上日出，最后三发金色齐射") },
                            singleLine = true, modifier = Modifier.weight(1f))
                        if (guiding && job == null && state.wish.isBlank()) {
                            Button(enabled = available, onClick = { state.wish = "海上日出，最后三发金色齐射" }) {
                                Text("试填示例")
                            }
                        }
                        if (job == null) Button(enabled = available && state.wish.isNotBlank(), onClick = {
                            val request = state.wish.trim()
                            message = "正在本机处理，首次使用会校验模型…"
                            job = scope.launch(start = CoroutineStart.LAZY) {
                                try {
                                    val plan = SpatialShow.parse(request)
                                    if (!trained) ShowDirector.validate(plan.prompt)
                                    val raw = DirectorRuntime.generate(context,plan.prompt,htp,trained)
                                    ensureActive()
                                    if (state.library.active != base) return@launch
                                    val next = plan.arrange(raw,trained)
                                    state.offerShow(request.take(14), next)
                                    message = ""
                                    preview()
                                } catch (_: TimeoutCancellationException) {
                                    message = "推理超时，草稿没有改变"
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    if (e.message == "模型文件校验失败") repair = true
                                    message = e.message?.takeIf { it.firstOrNull()?.code ?: 0 > 127 }
                                        ?: "未能生成有效节目，请换一种说法"
                                } finally {
                                    if (job == coroutineContext[Job]) job = null
                                }
                            }
                            job?.start()
                        }) { Text("AI 编排并预演") }
                        else Button(onClick = { job?.cancel(); message = "" }) { Text("取消") }
                    }
                } else if (supported) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (installation.busy) {
                            Button(onClick = DirectorInstaller::cancel) { Text("取消解压") }
                        } else {
                            Button(onClick = {
                                message = ""
                                DirectorInstaller.start(context)
                            }) { Text(if (repair) "修复 AI 编排" else "启用 AI 编排") }
                        }
                        Text(installation.status.ifEmpty { "内置模型 · 离线解压需 1.3 GB 空间" },
                            style = PicoTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    }
                } else Text(if (guiding) "预演盒会在主窗右侧打开。也可以直接点「沉浸放映」。"
                    else "选一场烟花，在桌上预演或直接进入夜空")
                if (message.isNotEmpty()) Text(message)
                Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("精选")
                    val featured = remember {
                        listOf("星河入室" to FireworkProgram.showcase(), "潮生万象" to ShowDirector.tideShow) +
                            OfflineAiFireworkPresets.all.map { it.title to it.program }
                    }
                    for ((title, show) in featured) {
                        ToggleButton(size = ButtonDefaults.Regular, checked = program == show, enabled = available,
                            colors = ToggleButtonDefaults.toggleButtonColors(
                                checkedContainerColor = ink, checkedContentColor = pearl),
                            onCheckedChange = { if (it) choose(title, show) }) { Text(title) }
                    }
                }
            }
        }
        if (panel == "library" && installed &&
            context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0 &&
            DirectorRuntime.hasHtp(context)) {
            ToggleButton(size = ButtonDefaults.Regular, checked = htp, onCheckedChange = { htp = it }) { Text("试用 HTP 加速") }
        }
    }
}
