package app.yanhe.fireworks.data

import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import app.yanhe.fireworks.R
import app.yanhe.fireworks.content.FireworkProgram
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal fun exportProgram(context: Context, program: FireworkProgram): String {
    val name = context.getString(R.string.app_name)
    val timestamp = SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.ROOT).format(Date())
    val filename = "${name}节目单-$timestamp.txt"
    val text = buildString {
        appendLine("${name}节目单")
        appendLine("总时长：${program.durationSeconds} 秒")
        appendLine("发数：${program.shots.size}")
        appendLine()
        appendLine("轮次：${program.shots.distinctBy { it.seconds }.size}，时间已包含追逐延迟")
        program.shots.forEachIndexed { index, shot ->
            val shapeTitle = shot.recipe?.pattern?.let { context.getString(it.title) }
                ?: context.getString(shot.shape.title)
            appendLine("第 ${index + 1} 发 · ${"%.2f".format(java.util.Locale.ROOT, shot.launchTime)} 秒 · ${shot.formation.label} · $shapeTitle · " +
                "${context.getString(shot.palette.title)} · ${context.getString(shot.position.title)}")
            appendLine("  ID：${shot.id}　随机种子：${shot.seed}")
            shot.recipe?.let { recipe ->
                appendLine("  原创配方：${recipe.pattern.apiId} · #${recipe.primaryColor.toString(16)} / " +
                    "#${recipe.secondaryColor.toString(16)} / #${recipe.accentColor.toString(16)}")
            }
        }
    }
    val values = ContentValues().apply {
        put(MediaStore.Downloads.DISPLAY_NAME, filename)
        put(MediaStore.Downloads.MIME_TYPE, "text/plain")
        put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$name")
        put(MediaStore.Downloads.IS_PENDING, 1)
    }
    val resolver = context.contentResolver
    val uri = checkNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)) {
        "Unable to create export"
    }
    try {
        checkNotNull(resolver.openOutputStream(uri)) { "Unable to open export" }.use { output ->
            output.write(text.toByteArray(Charsets.UTF_8))
        }
        val published = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
        check(resolver.update(uri, published, null, null) == 1) { "Unable to publish export" }
    } catch (error: Exception) {
        resolver.delete(uri, null, null)
        throw error
    }
    return filename
}
