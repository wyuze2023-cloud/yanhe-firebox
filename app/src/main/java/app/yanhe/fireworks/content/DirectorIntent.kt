package app.yanhe.fireworks.content

import org.json.JSONObject

// A direct edit may only change fields named by the player. Free-form shows stay generative.
internal object DirectorIntent {
    // Exact parameter edits don't need to load 1.21 GB of weights.
    fun direct(text: String, current: DirectorDraft): String? {
        if (Regex("像|风格|主题|感觉|新建|整场|编排|一场|节目|烟花秀").containsMatchIn(text)) return null
        val result = constrain(text, """{"op":"询问"}""", current)
        return result.takeUnless { JSONObject(it).getString("op") == "询问" }
    }
    private val numerals = "零一二三四五六七八九"
    private val ordinal = Regex("第([零一二三四五六七八九十两\\d]+)(?:个|发|朵)?|首发|末发|最后(?:的|那)?一?(?:发|朵|个)")
    private val colors = Regex("铜蓝|冰蓝|金(?!雨)|黄|蓝|紫|粉|红|绿|白|橙|青")
    private val shapes = mapOf(
        "双螺旋" to "双螺旋", "星河" to "星河", "银河" to "星河", "潮汐" to "潮汐",
        "皇冠" to "皇冠", "金雨" to "金雨", "棱镜" to "棱镜", "土星" to "土星",
        "棕榈" to "棕榈", "牡丹" to "牡丹", "千轮" to "千轮", "分裂" to "分裂",
        "柳" to "柳", "菊" to "菊", "球" to "球", "环" to "环", "心" to "心"
    )
    private val timing = Regex("(提前|早|延后|推迟|晚|往后推)([零一二两三四五六七八九十\\d]+)秒")
    private fun number(s: String): Int {
        val digits = s.replace("两","二")
        digits.toIntOrNull()?.let { return it }
        if (digits.length == 1 && digits[0] in numerals) return numerals.indexOf(digits[0])
        require(digits.matches(Regex("[一二三四五六七八九]?十[一二三四五六七八九]?"))) { "请使用数字说明发次或秒数" }
        val tens = digits.substringBefore('十').ifBlank { "一" }
        val ones = digits.substringAfter('十').ifBlank { "零" }
        return number(tens)*10 + number(ones)
    }

    fun constrain(text: String, raw: String, current: DirectorDraft): String {
        val msg = text.replace(" ","")
        val ask = """{"op":"询问"}"""
        if (Regex("删除|删掉|清空|全部|所有|打开|保存|播放").containsMatchIn(msg)) return ask
        if (Regex("^(撤销|回退|还原)(上一步|上一次修改|刚才的操作|刚才的修改)?[。！]?$").matches(msg))
            return """{"op":"撤销"}"""
        val model = JSONObject(raw)
        val op = model.getString("op")
        val refs = ordinal.findAll(msg).toList()
        if (Regex("新建|整场|编排|一场|烟花秀").containsMatchIn(msg)) {
            if (op != "新") return ask
            val shots = model.getJSONArray("节目")
            require(shots.length() in 3..MaxDirectorShots)
            // Preserve explicit opening and finale directions even when the model repeats a motif.
            val clauses = msg.split(Regex("[，,。；]|再用|然后|(?=最后)"))
            for (clause in clauses) {
                val i = when {
                    Regex("最后|收尾|结束|压轴|结尾").containsMatchIn(clause) -> shots.length()-1
                    Regex("开头|开场|第一发|首发|先用").containsMatchIn(clause) -> 0
                    else -> continue
                }
                val shape = shapes.entries.firstOrNull { it.key in clause }?.value ?: continue
                if (shape !in listOf("星河","双螺旋","皇冠","潮汐","金雨","棱镜")) continue
                val shot = shots.getJSONObject(i)
                shot.put("形",shape)
                val color = colors.find(clause)?.value ?: if (shape == "金雨") "金" else null
                if (color != null) shot.put("色",color)
            }
            return model.toString()
        }
        if (refs.size > 1) return ask
        val ref = refs.firstOrNull()
        if (ref == null && Regex("第|最后|倒数|末尾").containsMatchIn(msg)) return ask
        if ("倒数" in msg) return ask
        val target = when {
            ref == null -> current.index+1
            ref.value == "首发" -> 1
            ref.value.startsWith("最后") || ref.value == "末发" -> current.program.shots.size
            else -> number(ref.groupValues[1])
        }
        require(target in 1..current.program.shots.size) { "节目中没有这一发" }
        val edit = JSONObject().put("op","改").put("发",target)
        val positive = msg.replace(Regex("(别动|保持|不要改|不改)(颜色|形状|位置|造型|时间|旋转|重力|纵深)(不变)?"),"")
        if (Regex("不要|不想|别改|不动|除了|取消|不是").containsMatchIn(positive)) return ask
        val shape = shapes.entries.firstOrNull { it.key in positive }?.value
        if (shape != null) edit.put("形",shape)
        else if (op == "改" && model.has("形") && Regex("像|风格|主题|感觉").containsMatchIn(msg))
            edit.put("形",model.get("形"))
        val palette = colors.findAll(positive).map { it.value }.toList()
        if (palette.size > 2) return ask
        if (palette.isNotEmpty()) edit.put("色",palette.first())
        if (palette.size == 2) edit.put("尾",palette.last())
        val pos = Regex("左|右|居中|中间|中央").find(positive)?.value
        if (pos != null) edit.put("位",if (pos.length > 1) "中" else pos)
        val time = timing.find(positive)
        if (time != null) {
            val sign = if (time.groupValues[1] in listOf("提前","早")) -1 else 1
            edit.put("延时",number(time.groupValues[2])*sign)
        }
        fun motion(field: String, pattern: String, reduce: String, boost: String) {
            val part = Regex(pattern).find(positive)?.value ?: return
            when {
                Regex(reduce).containsMatchIn(part) -> edit.put(field,-1)
                Regex(boost).containsMatchIn(part) -> edit.put(field,1)
                op == "改" && model.has(field) -> edit.put(field,model.getInt(field))
            }
        }
        motion("旋转","(?:旋转|转得|转慢|转快)[^，。落]{0,5}","慢|弱|减","快|强|加")
        motion("重力","(?:缓慢下落|下?落|重力)[^，。]{0,5}","慢|弱|减","快|强|加")
        motion("纵深","(?:更平|平一些|纵深|立体)[^，。]{0,4}","平|弱|减","强|大|立体")
        if ("增加纵深" in positive || "更有纵深" in positive) edit.put("纵深",1)
        return if (edit.length() > 2) edit.toString() else ask
    }
}
