package app.yanhe.fireworks.content

import org.json.JSONObject
import kotlin.random.Random

internal data class DirectorDraft(val program: FireworkProgram, val index: Int, val appended: Boolean = false) {
    val shot get() = program.shots[index]
    val description get() = program.shots.mapIndexed { i, s ->
        val name = s.recipe?.let { patterns.keys.elementAt(it.pattern.ordinal) }
            ?: shapes.keys.elementAt(s.shape.ordinal)
        val color = s.recipe?.let { recipe ->
            fun label(rgb: Int) = colors.entries.find { it.value == rgb }?.key
                ?: "#" + rgb.toString(16).padStart(6, '0')
            label(recipe.primaryColor) + "→" + label(recipe.secondaryColor)
        } ?: s.palette.token
        "${i+1} · ${"%.2f".format(java.util.Locale.ROOT, s.launchTime)}s ${"左中右"[s.position.ordinal]} $color$name"
    }.joinToString("\n")

    fun applyCommand(raw: String, previous: DirectorDraft?): DirectorDraft {
        require(raw.startsWith("{") && raw.endsWith("}") && raw.length <= 1024)
        val json = JSONObject(raw)
        // Only flat edits and arrays of flat shots are allowed.
        fun checkKeys(obj: JSONObject, allowed: Set<String>) {
            require(obj.keys().asSequence().all { it in allowed }) { "指令含有未知参数" }
        }
        return when (json.getString("op")) {
            "撤销" -> {
                require(json.length() == 1)
                requireNotNull(previous) { "还没有可撤销的修改" }
            }
            "改" -> {
                checkKeys(json, setOf("op","发","形","色","尾","位","延时","旋转","重力","纵深"))
                require(json.length() > 2)
                val i = (json.get("发") as? Int ?: error("发次无效")) - 1
                require(i in program.shots.indices) { "节目中没有这一发" }
                val shots = program.shots.toMutableList()
                val next = change(shots[i], json)
                // The legacy single-edit protocol has no salvo intent. Never merge by accident.
                require(next.seconds in 0..57 && program.canSchedule(i, next.seconds, next.position) &&
                    shots.indices.none { it != i && shots[it].seconds == next.seconds }) {
                    "请保持至少 3 秒间隔，发射时间限 0–57 秒"
                }
                require(next != shots[i]) { "这一发已经符合要求" }
                shots[i] = next
                DirectorDraft(FireworkProgram(shots), i)
            }
            "新" -> {
                checkKeys(json, setOf("op","节目"))
                val items = json.getJSONArray("节目")
                require(items.length() in 3..MaxDirectorShots)
                val shots = List(items.length()) { i ->
                    val item = items.getJSONObject(i)
                    checkKeys(item, setOf("形","色"))
                    require(item.getString("形") in patterns && item.has("色"))
                    change(ProgramShot(i+1, 1+4*i, BurstShape.Sphere, ShotPalette.Gold,
                        LaunchPosition.entries[i%3], Random.nextInt()), item)
                }
                DirectorDraft(FireworkProgram(shots), 0)
            }
            else -> throw IllegalArgumentException("请指定一发及希望改变的造型、颜色或位置")
        }
    }

    private fun change(base: ProgramShot, obj: JSONObject): ProgramShot {
        fun int(key: String, limit: Int = 1): Int {
            if (!obj.has(key)) return 0
            val n = obj.get(key)
            require(n is Int && n in -limit..limit && n != 0)
            return n
        }
        fun <T> field(key: String, values: Map<String,T>): T? =
            if (!obj.has(key)) null else requireNotNull(values[obj.getString(key)]) { "暂不支持这个$key" }
        val name = if (obj.has("形")) obj.getString("形") else null
        require(name == null || name in shapes || name in patterns)
        val pattern = if (name != null) patterns[name] else base.recipe?.pattern
        val color = field("色", colors)
        val end = field("尾", colors)
        val result = base.copy(
            seconds = base.seconds + int("延时", 57),
            position = field("位", positions) ?: base.position,
        )
        if (pattern == null) {
            require(end == null && !obj.has("旋转") && !obj.has("纵深") && !obj.has("重力")) {
                "请先选星河、双螺旋、皇冠、潮汐、金雨或棱镜，再调整渐变与运动"
            }
            val palette = if (color == null) base.palette else ShotPalette.entries.firstOrNull {
                it.token == obj.getString("色") || (it == ShotPalette.Blue && obj.getString("色") == "冰蓝")
            } ?: throw IllegalArgumentException("这个颜色请搭配星河等渐变造型")
            return result.copy(shape = shapes[name] ?: base.shape, palette = palette, recipe = null)
        }
        val old = base.recipe
        val initial = color ?: old?.primaryColor ?: (base.palette.core and 0xffffff)
        val spin = old?.twist ?: if (pattern == FireworkPattern.SpiralGalaxy) 1.4f else 0.65f
        val twist = when (int("旋转")) {
            -1 -> spin * 0.65f
            1 -> (spin + if (spin < 0) -0.4f else 0.4f).coerceIn(-2.4f, 2.4f)
            else -> spin
        }
        return result.copy(shape = BurstShape.Sphere, recipe = FireworkRecipe(
            pattern, initial, end ?: if (color == null) old?.secondaryColor ?: initial else initial,
            old?.accentColor ?: 0xfff2cc, old?.spread ?: 1f,
            ((old?.depth ?: 0.48f) + int("纵深") * 0.15f).coerceIn(0.08f,0.85f), twist,
            ((old?.gravity ?: if (pattern == FireworkPattern.WillowRain) 0.085f else 0.05f)
                * (1f + int("重力") * 0.35f)).coerceIn(0.008f,0.15f)
        ))
    }

    companion object {
        private val colors = mapOf("铜蓝" to ShotPalette.Copper.spark, "黄" to ShotPalette.Sodium.spark, "金" to 0xffc34e, "蓝" to 0x398cff, "冰蓝" to 0x84eaff,
            "紫" to 0xae69ff, "粉" to 0xff85c1, "红" to 0xff373f, "绿" to 0x52f594,
            "白" to 0xfffaff, "橙" to 0xff782d, "青" to 0x36ffed)
        private val positions = listOf("左","中","右").zip(LaunchPosition.entries).toMap()
        private val shapes = listOf("球","环","心","菊","柳","棕榈","土星","牡丹","分裂","千轮")
            .zip(BurstShape.entries).toMap()
        private val patterns = listOf("星河","双螺旋","皇冠","潮汐","金雨","棱镜")
            .zip(FireworkPattern.entries).toMap()
    }
}
