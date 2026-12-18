package app.yanhe.fireworks.content

import app.yanhe.fireworks.data.OfflineAiFireworkPresets
import kotlin.random.Random

internal object ShowDirector {
    private val tempos = listOf("舒缓", "渐快", "紧凑")
    private val catalog by lazy {
        val basic = listOf("球","环","心","菊","柳","棕榈","土星","牡丹","分裂","千轮")
        val patterns = listOf("星河","双螺旋","皇冠","潮汐","金雨","棱镜")
        val existing = OfflineAiFireworkPresets.all.flatMap { it.program.shots }
        buildMap {
            for ((name, shape) in basic.zip(BurstShape.entries)) {
                for (palette in ShotPalette.entries) {
                    val prefix = palette.token
                    put(prefix + name, ProgramShot(1, 1, shape, palette, LaunchPosition.Center, 0))
                }
            }
            for ((name, pattern) in patterns.zip(FireworkPattern.entries))
                put(name, existing.first { it.recipe?.pattern == pattern })
        }
    }

    // Original 84-second example. One name is centered, two flank the stage.
    val tideShow: FireworkProgram by lazy {
        val cues = mutableListOf<ProgramShot>()
        fun wave(time: Int, vararg names: String) {
            val lanes = when (names.size) {
                1 -> listOf(LaunchPosition.Center)
                2 -> listOf(LaunchPosition.Left, LaunchPosition.Right)
                else -> LaunchPosition.entries
            }
            val mode = when (time) {
                49, 80 -> SalvoFormation.Crown
                19, 37 -> SalvoFormation.Leftward
                31, 54 -> SalvoFormation.Rightward
                7, 63, 68, 72, 76 -> SalvoFormation.Fan
                else -> SalvoFormation.Flat
            }
            names.forEachIndexed { i, name ->
                val id = cues.size + 1
                cues += catalog.getValue(name).copy(id = id, seconds = time,
                    position = lanes[i], formation = mode, seed = 7169 + 1877 * id)
            }
            if (names.size > 1 && !mode.chase) {
                check(names.first() == names.last())
                cues[cues.lastIndex] = cues.last().copy(seed = cues[cues.size - names.size].seed)
            }
        }
        wave(1, "星河")
        wave(7, "铜蓝柳", "铜蓝柳")
        wave(13, "紫土星")
        wave(19, "绿菊", "铜蓝牡丹")
        wave(25, "潮汐")
        wave(31, "蓝环", "双螺旋", "蓝环")
        wave(37, "蓝分裂", "金分裂")
        wave(43, "棱镜")
        wave(49, "蓝环", "红心", "蓝环")
        wave(54, "橙棕榈", "黄菊")
        wave(59, "皇冠")
        wave(63, "红牡丹", "红牡丹")
        wave(68, "绿千轮", "白球", "绿千轮")
        wave(72, "金柳", "金柳")
        wave(76, "金分裂", "金千轮", "金分裂")
        wave(80, "金雨", "皇冠", "金雨")
        FireworkProgram(cues.toList()).also { check(it.valid()) }
    }

    fun validate(text: String) {
        require(text.isNotBlank() && text.length <= 160)
        require(!Regex("撤销|删除|保存|打开|清空|改成|换成|提前|推迟|旋转|重力|纵深|第[一二三四五六0-9]+发.*改").containsMatchIn(text)) {
            "这里只编排整场节目，单发调整请返回编辑器"
        }
        count(text)
    }

    private fun count(text: String): Int? {
        val token = Regex("(?<!第)([0-9]+|[一二两三四五六七八九十]+)\\s*发").find(text)?.groupValues?.get(1) ?: return null
        val n = token.toIntOrNull() ?: listOf("零","一","二","三","四","五","六").indexOf(token)
        require(n in 3..MaxDirectorShots) { "整场节目支持 3 至 6 发" }
        return n
    }

    fun arrange(text: String, raw: String): DirectorDraft {
        validate(text)
        val parts = raw.split('|')
        require(parts.size in 4..MaxDirectorShots+1 && parts.first() in tempos && parts.drop(1).all { it in catalog }) {
            "未能识别节目，请重新编排"
        }
        val tempo = tempos.firstOrNull { it in text } ?: parts.first()
        val n = count(text) ?: parts.size - 1
        val names = MutableList(n) { parts.getOrNull(it+1).orEmpty() }
        val clauses = text.split(Regex("[，,。；、]|然后|(?=最后)"))
        val pinned = mutableSetOf<Int>()
        for (clause in clauses) {
            if (Regex("别|不要|不用|不想").containsMatchIn(clause)) continue
            val i = when {
                Regex("最后|收尾|结束|压轴|结尾").containsMatchIn(clause) -> n-1
                Regex("开头|开场|第一发|首发|先用").containsMatchIn(clause) -> 0
                else -> continue
            }
            val name = catalog.keys.filter { it in clause.replace("色","") }.maxByOrNull { it.length } ?: continue
            names[i] = name
            pinned += i
        }
        val cold = Regex("深海|月夜|冰|蓝|星空").containsMatchIn(text) ||
            names.count { it.startsWith("蓝") || it in listOf("潮汐","星河","双螺旋") } > n/2
        val fill = if (cold) listOf("潮汐","蓝环","星河","双螺旋","蓝土星","蓝柳")
            else listOf("金环","金牡丹","棱镜","皇冠","金千轮","金雨")
        // Reserve requested cues, then retain the model's distinct choices in order.
        fun motif(name: String) = if (catalog.getValue(name).recipe == null) catalog.getValue(name).shape.name else name
        val reserved = pinned.map { motif(names[it]) }.toSet()
        val choices = (parts.drop(1) + fill).distinctBy(::motif)
            .filterNot { motif(it) in reserved }.iterator()
        for (i in names.indices) if (i !in pinned) names[i] = choices.next()
        return compilePlan(tempo, names)
    }

    // R2 puts the finale before the middle cues. Do not feed this format through
    // the old clause parser: it can reinstate a cue the speaker just corrected.
    fun arrangeV2(text: String, raw: String): DirectorDraft {
        require(text.isNotBlank() && text.length <= 160)
        require(!Regex("撤销|删除|保存|打开|清空|提前|推迟|旋转|重力|纵深").containsMatchIn(text))
        val normalized = text.replace(Regex("""第\s+"""), "第")
        val totals = Regex("""(?<![第前后每])([0-9]+|[零一二两三四五六七八九十]+)\s*(发|朵|连发|个烟花|个)""")
            .findAll(normalized)
            .filterNot { it.groupValues[1] in listOf("一", "1") && (it.groupValues[2] == "个" ||
                normalized.take(it.range.first).endsWith("先来")) }
            .map { match ->
                val token = match.groupValues[1]
                token.toIntOrNull() ?: listOf("零","一","二","三","四","五","六").indexOf(token)
            }.toList()
        require(totals.isNotEmpty() || !Regex("换成|改成|说错|替换").containsMatchIn(text)) {
            "请说出整场发数和新的安排"
        }
        val fields = raw.trim().split('|')
        val n = fields.first().takeIf { it in listOf("3","4","5","6") }?.toInt()
        require(n != null && n in 3..MaxDirectorShots && fields.size == n + 2) {
            "节目发数不一致，请重新编排"
        }
        require(totals.isEmpty() || totals.last() == n) { "节目发数与要求不符" }
        val tempo = fields[1]
        val names = listOf(fields[2]) + fields.drop(4) + fields[3]
        require(tempo in tempos && names.all { it in catalog }) { "节目包含未知节奏或造型" }
        require(names.distinctBy { if (catalog.getValue(it).recipe == null) catalog.getValue(it).shape.name else it }.size == n) {
            "节目造型重复，请重新编排"
        }
        return compilePlan(tempo, names)
    }

    private fun compilePlan(tempo: String, names: List<String>): DirectorDraft {
        val n = names.size
        var seconds = 1
        val shots = names.mapIndexed { i, name ->
            if (i > 0) seconds += when (tempo) {
                "舒缓" -> 6
                "紧凑" -> 3
                else -> 6 - 3*i/(n-1)
            }
            val pos = when {
                i == n-1 -> LaunchPosition.Center
                i % 2 == 0 -> LaunchPosition.Left
                else -> LaunchPosition.Right
            }
            catalog.getValue(name).copy(id=i+1, seconds=seconds, position=pos, seed=Random.nextInt())
        }
        val program = FireworkProgram(shots)
        require(shots.indices.all { program.canSchedule(it, shots[it].seconds) })
        return DirectorDraft(program, 0)
    }
}
