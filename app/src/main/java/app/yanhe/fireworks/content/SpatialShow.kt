package app.yanhe.fireworks.content

/** The model selects motifs. Only the scheduler may change positions or timestamps. */
internal data class SpatialShow(
    val prompt: String,
    val opening: Group? = null,
    val finale: Group? = null,
    val count: Int? = null,
) {
    data class Group(val mode: SalvoFormation, val palette: ShotPalette?, val size: Int)

    private fun ProgramShot.tinted(color: ShotPalette): ProgramShot {
        val tinted = recipe?.copy(primaryColor = color.spark, secondaryColor = color.core,
            accentColor = if (color == ShotPalette.Blue) 0xD7F5FF else 0xFFF4D2)
        return copy(palette = color, recipe = tinted)
    }

    private fun applyDawnPalette(shots: List<ProgramShot>): List<ProgramShot> {
        // Keep explicit colors and named recipes intact. Recolor ordinary motifs only.
        if (!Regex("日出|黎明|破晓|太阳升起|晨光").containsMatchIn(prompt) ||
            Regex("金|蓝|红|绿|黄|橙|紫|白|冷色|暖色|不要|别用|不用|全程|纯色").containsMatchIn(prompt)) return shots
        val pivot = opening?.size?.takeIf { it < shots.size } ?: (shots.size + 1) / 2
        return shots.mapIndexed { i, shot ->
            val color = if (i < pivot) ShotPalette.Blue else ShotPalette.Gold
            if (shot.recipe == null) shot.tinted(color) else shot
        }
    }

    fun arrange(raw: String, trained: Boolean): DirectorDraft {
        val draft = if (trained) ShowDirector.arrangeV2(prompt, raw) else ShowDirector.arrange(prompt, raw)
        val input = applyDawnPalette(draft.program.shots)
        if (opening == null && finale == null) return draft.copy(program = FireworkProgram(input))
        require(input.size == count) { "模型发数与构图不一致，请重新编排" }
        val output = input.toMutableList()
        fun place(group: Group, start: Int) {
            val lanes = when {
                group.size == 2 -> listOf(LaunchPosition.Left, LaunchPosition.Right)
                group.mode.chase -> LaunchPosition.entries
                else -> listOf(LaunchPosition.Left, LaunchPosition.Right, LaunchPosition.Center)
            }
            for (offset in 0 until group.size) {
                val index = start + offset
                val lane = if (group.mode == SalvoFormation.Leftward) lanes.reversed()[offset] else lanes[offset]
                val shot = group.palette?.let { input[index].tinted(it) } ?: input[index]
                output[index] = shot.copy(position = lane, formation = group.mode, seconds = input[start].seconds)
            }
        }
        opening?.let { place(it,0) }
        finale?.let { place(it,input.size-it.size) }
        // Rebuild gaps between rounds, avoiding a long silence after an opening sweep.
        val groups = output.groupBy { it.seconds }.values
        var time = input.first().seconds
        var previous = 0
        val sequence = groups.flatMapIndexed { i,round ->
            if (i > 0) {
                val tempoGap = input[input.size - groups.size + i].seconds -
                    input[input.size - groups.size + i - 1].seconds
                time += maxOf(previous, tempoGap)
            }
            previous = round.first().interval
            round.map { it.copy(seconds = time) }
        }
        var show = FireworkProgram(sequence)
        if (opening != null) show = show.balanceRound(0)
        if (finale != null) show = show.balanceRound(sequence.size - finale.size)
        require(show.valid()) { "场次间隔不够，请调整编排" }
        return DirectorDraft(show,0)
    }

    val description: String get() = listOfNotNull(
        opening?.let { "开场 ${it.size} 发 · ${it.mode.label}" },
        finale?.let { "收尾 ${it.size} 发 · ${it.mode.label}" }
    ).joinToString("　")

    companion object {
        private val movement = Regex(
            """(开场|开头|开始|先|前|最后|结尾|收尾|压轴|末尾)?(?:用|来|放)?(?:([两二三23])(?:发|朵))?(?:的)?(铜蓝|金|蓝|红|绿|黄|橙|紫|白)?色?(?:烟花)?(?:一起|同时)?(从左到右|从右到左|自左向右|自右向左|向左追逐|向右追逐|扇形|中高两低|平排|齐射|同时发射|同时放|同时压轴|一起放|同时绽放|同时点燃)(?:依次|逐个|依次点燃|依次绽放|依次放|展开|追逐|齐射|发射|绽放|放|点燃)*(?:压轴|收尾|开场)?"""
        )
        private val total = Regex("""(?<![第前后每])([0-9]+|[零一二两三四五六七八九十]+)(?:发|朵|连发|个烟花|个)""")

        fun parse(text: String): SpatialShow {
            require(text.isNotBlank() && text.length <= 160 && "<|" !in text && '\u0000' !in text)
            require(!Regex("撤销|删除|保存|打开|清空|提前|推迟|旋转|重力|纵深").containsMatchIn(text)) {
                "这里只编排整场节目"
            }
            val compact = text.replace(Regex("""\s+"""), "")
                .replace("锶红", "红").replace("钡绿", "绿").replace("钠黄", "黄")
                .replace("钙橙", "橙").replace("银白", "白").replace("紫罗兰", "紫")
                .replace("冰蓝", "蓝").replace("暖金", "金")
            require(!Regex("""(?:最后|前|开头|开场|末尾)?[四五六七八九十4-9]发(?:(?:铜蓝|金|蓝|红|绿|黄|橙|紫|白)色?)?(?:烟花)?(?:齐射|同时放|同时发射)""").containsMatchIn(compact)) {
                "同一轮最多三发，请分成两轮"
            }
            val matches = movement.findAll(compact).toList()
            if (matches.isEmpty()) return SpatialShow(text)
            var start: Group? = null
            var end: Group? = null
            val rest = movement.replace(compact) { m ->
                val prefix = compact.take(m.range.first)
                require(!Regex("不要|不用|别|不想|禁止").containsMatchIn(prefix.takeLast(3))) {
                    "请直接说想要的构图，例如最后三发扇形齐射"
                }
                val (where, amount, tint, style) = m.destructured
                val mode = when (style) {
                    "从左到右","自左向右","向右追逐" -> SalvoFormation.Rightward
                    "从右到左","自右向左","向左追逐" -> SalvoFormation.Leftward
                    "扇形" -> SalvoFormation.Fan
                    "中高两低" -> SalvoFormation.Crown
                    else -> SalvoFormation.Flat
                }
                val color = ShotPalette.entries.firstOrNull { it.token == tint }
                val group = Group(mode,color,if (amount in listOf("两","二","2")) 2 else 3)
                val first = where in listOf("开头","开始","先","前","开场") || m.value.endsWith("开场") ||
                    (where.isEmpty() && mode.chase && !m.value.endsWith("压轴") && !m.value.endsWith("收尾"))
                if (first) {
                    require(start == null) { "开场请选择一种构图" }
                    start = group
                } else {
                    require(end == null) { "收尾请选择一种构图" }
                    end = group
                }
                "，"
            }.replace(Regex("[，,。]+"), "，").trim('，')
            val required = (start?.size ?: 0) + (end?.size ?: 0)
            val stated = total.findAll(rest).lastOrNull()?.groupValues?.get(1)
            val n = if (stated == null) {
                if (matches.size == 1 && matches.first().groupValues[1].isEmpty() &&
                    matches.first().groupValues[2].isNotEmpty() && rest.isBlank()) required else 6
            } else stated.toIntOrNull() ?: "零一二三四五六".indexOf(stated)
            require(n in 3..MaxDirectorShots && n >= required) { "每段支持 3–6 发，开场和收尾不能重叠" }
            val prompt = if (stated == null) "${rest.ifBlank { "庆典" }}，一共${n}发" else rest
            return SpatialShow(prompt,start,end,n)
        }
    }
}
