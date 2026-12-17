package app.yanhe.fireworks.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import app.yanhe.fireworks.content.FireworkPattern
import app.yanhe.fireworks.content.FireworkProgram
import app.yanhe.fireworks.content.FireworkRecipe
import app.yanhe.fireworks.content.LaunchPosition
import app.yanhe.fireworks.content.ProgramShot
import app.yanhe.fireworks.content.ShotPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URI
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal const val DefaultAiFireworkPrompt =
    "创作一套原创、绚丽且具有强烈空间纵深的烟花节目。请安排由柔和蓄势到多层爆发再到余辉收束的节奏，结合不同颜色、空间轨迹和垂落火星。每一发都要有清楚可辨的独特轮廓，整体适合在沉浸式空间中观看。避免复刻任何已知作品、品牌、角色或具体现成烟花编排。"

internal data class AiFireworkSettings(
    val endpoint: String,
    val model: String,
    val prompt: String,
    val hasSavedKey: Boolean,
)

internal data class GeneratedFireworkPlan(
    val title: String,
    val description: String,
    val program: FireworkProgram,
)

internal object OfflineAiFireworkPresets {
    val all: List<GeneratedFireworkPlan> by lazy {
        listOf(
            GeneratedFireworkParser.parse(
                """
                {
                  "title":"云阶初明",
                  "description":"六段原创光阶由幽蓝升至日金，终以星雨收束夜幕。",
                  "shots":[
                    {"seconds":1,"position":"LEFT","pattern":"SPIRAL_GALAXY","primaryColor":"#243B78","secondaryColor":"#62B8E8","accentColor":"#D7F5FF","spread":0.72,"depth":0.26,"twist":0.35,"gravity":0.018,"seed":18421},
                    {"seconds":6,"position":"CENTER","pattern":"DOUBLE_HELIX","primaryColor":"#64BCEB","secondaryColor":"#F4D889","accentColor":"#FFF4D2","spread":0.82,"depth":0.58,"twist":1.25,"gravity":0.024,"seed":27653},
                    {"seconds":11,"position":"RIGHT","pattern":"PRISM_ORBIT","primaryColor":"#E18E55","secondaryColor":"#F7D27A","accentColor":"#FFF4D8","spread":0.90,"depth":0.72,"twist":-0.72,"gravity":0.032,"seed":36587},
                    {"seconds":16,"position":"CENTER","pattern":"CROWN","primaryColor":"#F2C96D","secondaryColor":"#FFF1C4","accentColor":"#FFFFFF","spread":0.94,"depth":0.66,"twist":0.48,"gravity":0.028,"seed":45817},
                    {"seconds":21,"position":"LEFT","pattern":"TIDAL_WAVE","primaryColor":"#62B8E8","secondaryColor":"#C5E9F7","accentColor":"#FFF2CD","spread":1.02,"depth":0.78,"twist":0.92,"gravity":0.038,"seed":54731},
                    {"seconds":26,"position":"RIGHT","pattern":"WILLOW_RAIN","primaryColor":"#F3D27D","secondaryColor":"#FFAA66","accentColor":"#FFF5D9","spread":1.12,"depth":0.82,"twist":-0.40,"gravity":0.052,"seed":63829}
                  ]
                }
                """.trimIndent(),
            ),
            GeneratedFireworkParser.parse(
                """
                {
                  "title":"星涡破晓",
                  "description":"螺旋星云、双螺旋与日冕冠焰依次在空间展开。",
                  "shots":[
                    {"seconds":1,"position":"LEFT","pattern":"SPIRAL_GALAXY","primaryColor":"#2563EB","secondaryColor":"#7C3AED","accentColor":"#FDE68A","spread":0.90,"depth":0.42,"twist":1.20,"gravity":0.040,"seed":12345},
                    {"seconds":5,"position":"CENTER","pattern":"DOUBLE_HELIX","primaryColor":"#0EA5E9","secondaryColor":"#22D3EE","accentColor":"#F8FAFC","spread":0.88,"depth":0.56,"twist":-0.80,"gravity":0.030,"seed":45678},
                    {"seconds":9,"position":"RIGHT","pattern":"CROWN","primaryColor":"#F97316","secondaryColor":"#FACC15","accentColor":"#FFF7ED","spread":0.96,"depth":0.35,"twist":0.40,"gravity":0.050,"seed":78901}
                  ]
                }
                """.trimIndent(),
            ),
            GeneratedFireworkParser.parse(
                """
                {
                  "title":"沧海流萤",
                  "description":"碧蓝潮汐托起棱镜星轨，终幕以金柳星雨轻落。",
                  "shots":[
                    {"seconds":1,"position":"LEFT","pattern":"TIDAL_WAVE","primaryColor":"#0284C7","secondaryColor":"#38BDF8","accentColor":"#E0F2FE","spread":0.92,"depth":0.62,"twist":0.85,"gravity":0.036,"seed":31415},
                    {"seconds":5,"position":"RIGHT","pattern":"PRISM_ORBIT","primaryColor":"#38BDF8","secondaryColor":"#818CF8","accentColor":"#FDF4FF","spread":0.88,"depth":0.68,"twist":-1.05,"gravity":0.026,"seed":27182},
                    {"seconds":9,"position":"CENTER","pattern":"CROWN","primaryColor":"#F59E0B","secondaryColor":"#FDE68A","accentColor":"#FFFFFF","spread":0.95,"depth":0.52,"twist":0.30,"gravity":0.034,"seed":16180},
                    {"seconds":13,"position":"CENTER","pattern":"WILLOW_RAIN","primaryColor":"#FBBF24","secondaryColor":"#FB923C","accentColor":"#FFFBEB","spread":1.10,"depth":0.76,"twist":-0.25,"gravity":0.048,"seed":14142}
                  ]
                }
                """.trimIndent(),
            ),
        )
    }
}

internal object GeneratedFireworkParser {
    fun parse(responseContent: String): GeneratedFireworkPlan {
        val json = responseContent.trim().removeSurrounding("```json", "```").removeSurrounding("```", "```").trim()
        val root = JSONObject(json)
        val title = root.string("title").trim()
        val description = root.string("description").trim()
        require(title.length in 1..32) { "Generated title is invalid" }
        require(description.length in 1..180) { "Generated description is invalid" }
        val entries = root.getJSONArray("shots")
        require(entries.length() in 3..6) { "Generated shot count is invalid" }
        val shots = List(entries.length()) { index ->
            val entry = entries.getJSONObject(index)
            val seconds = entry.integer("seconds")
            require(seconds in 0..57) { "Generated shot time is invalid" }
            val position = LaunchPosition.entries.firstOrNull { it.name.equals(entry.string("position"), ignoreCase = true) }
                ?: throw IllegalArgumentException("Generated launch position is invalid")
            val patternId = entry.string("pattern")
            val pattern = FireworkPattern.entries.firstOrNull { it.apiId == patternId }
                ?: throw IllegalArgumentException("Generated pattern is invalid")
            val recipe = FireworkRecipe(
                pattern = pattern,
                primaryColor = entry.color("primaryColor"),
                secondaryColor = entry.color("secondaryColor"),
                accentColor = entry.color("accentColor"),
                spread = entry.number("spread"),
                depth = entry.number("depth"),
                twist = entry.number("twist"),
                gravity = entry.number("gravity"),
            )
            ProgramShot(
                id = index + 1,
                seconds = seconds,
                shape = app.yanhe.fireworks.content.BurstShape.Sphere,
                palette = ShotPalette.Gold,
                position = position,
                seed = entry.integer("seed"),
                recipe = recipe,
            )
        }
        val program = FireworkProgram(shots)
        require(shots.zipWithNext().all { (previous, next) ->
            next.seconds - previous.seconds >= 3
        }) { "Generated shot timing is invalid" }
        require(shots.indices.all { program.canSchedule(it, shots[it].seconds) }) {
            "Generated shot timing is invalid"
        }
        return GeneratedFireworkPlan(title, description, program)
    }

    private fun JSONObject.string(key: String): String {
        val value = get(key)
        require(value is String) { "$key must be text" }
        return value
    }

    private fun JSONObject.integer(key: String): Int {
        val value = get(key)
        require(value is Int || value is Long) { "$key must be an integer" }
        val number = (value as Number).toLong()
        require(number in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()) { "$key is out of range" }
        return number.toInt()
    }

    private fun JSONObject.number(key: String): Float {
        val value = get(key)
        require(value is Number) { "$key must be a number" }
        val number = value.toFloat()
        require(number.isFinite()) { "$key must be finite" }
        return number
    }

    private fun JSONObject.color(key: String): Int {
        val value = string(key)
        require(Regex("^#[0-9A-Fa-f]{6}$").matches(value)) { "$key must be an RGB hex color" }
        return value.substring(1).toInt(16)
    }
}

internal class AiFireworkStudio(
    context: Context,
    private val gateway: AiFireworkGateway = AiFireworkGateway(),
) {
    private val store = AiFireworkSettingsStore(context.applicationContext)

    var endpoint by androidx.compose.runtime.mutableStateOf("")
    var model by androidx.compose.runtime.mutableStateOf("")
    var prompt by androidx.compose.runtime.mutableStateOf(DefaultAiFireworkPrompt)
    var apiKeyInput by androidx.compose.runtime.mutableStateOf("")
    var loaded by androidx.compose.runtime.mutableStateOf(false)
        private set
    var hasSavedKey by androidx.compose.runtime.mutableStateOf(false)
        private set
    var status by androidx.compose.runtime.mutableStateOf<String?>(null)
        private set
    var generating by androidx.compose.runtime.mutableStateOf(false)
        private set
    var generatedTitle by androidx.compose.runtime.mutableStateOf<String?>(null)
        private set
    var generatedDescription by androidx.compose.runtime.mutableStateOf<String?>(null)
        private set

    suspend fun load() {
        val settings = withContext(Dispatchers.IO) { store.load() }
        endpoint = settings.endpoint
        model = settings.model
        prompt = settings.prompt
        hasSavedKey = settings.hasSavedKey
        loaded = true
    }

    suspend fun saveSettings() {
        val key = apiKeyInput.trim()
        try {
            withContext(Dispatchers.IO) {
                store.save(endpoint.trim(), model.trim(), prompt.trim(), key)
            }
            if (key.isNotEmpty()) {
                apiKeyInput = ""
                hasSavedKey = true
            }
            status = "AI 服务配置已保存。"
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            status = "配置保存失败，请检查设备安全存储后重试。"
        }
    }

    suspend fun clearSavedKey() {
        try {
            withContext(Dispatchers.IO) { store.clearKey() }
            apiKeyInput = ""
            hasSavedKey = false
            status = "已清除本机保存的 API Key。"
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            status = "API Key 清除失败，请重试。"
        }
    }

    fun applyPreset(preset: GeneratedFireworkPlan): GeneratedFireworkPlan {
        generatedTitle = preset.title
        generatedDescription = preset.description
        status = "已载入离线灵感示例，可直接预演、调整或填写自有 Key 实时生成。"
        return preset
    }

    suspend fun generate(): GeneratedFireworkPlan? {
        if (generating) return null
        if (endpoint.isBlank() || model.isBlank() || prompt.isBlank()) {
            status = "请填写服务地址、模型和创作提示词。"
            return null
        }
        generating = true
        status = "正在请求模型并校验烟花配方…"
        return try {
            val apiKey = apiKeyInput.trim().ifEmpty {
                withContext(Dispatchers.IO) { store.readKey() }
            }
            if (apiKey.isBlank()) {
                status = "请先填写并保存 API Key。"
                null
            } else {
                val generated = gateway.generate(endpoint.trim(), model.trim(), prompt.trim(), apiKey)
                generatedTitle = generated.title
                generatedDescription = generated.description
                status = "已生成并载入节目，可在下方调整发射时间与位置。"
                generated
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: AiFireworkRequestException) {
            status = error.userMessage
            null
        } catch (error: Exception) {
            status = "生成失败，请检查网络、服务地址和模型配置后重试。"
            null
        } finally {
            generating = false
        }
    }

    private class AiFireworkSettingsStore(context: Context) {
        private val preferences = context.getSharedPreferences("ai_firework_settings", Context.MODE_PRIVATE)

        fun load() = AiFireworkSettings(
            endpoint = preferences.getString("endpoint", "").orEmpty(),
            model = preferences.getString("model", "").orEmpty(),
            prompt = preferences.getString("prompt", DefaultAiFireworkPrompt).orEmpty(),
            hasSavedKey = !preferences.getString("encrypted_key", null).isNullOrEmpty(),
        )

        fun save(endpoint: String, model: String, prompt: String, apiKey: String) {
            val editor = preferences.edit()
                .putString("endpoint", endpoint)
                .putString("model", model)
                .putString("prompt", prompt.ifBlank { DefaultAiFireworkPrompt })
            if (apiKey.isNotEmpty()) editor.putString("encrypted_key", AndroidKeyCipher.encrypt(apiKey))
            check(editor.commit()) { "AI settings could not be persisted" }
        }

        fun readKey(): String {
            val encrypted = preferences.getString("encrypted_key", null)
                ?: throw AiFireworkRequestException("请先填写并保存 API Key。")
            return try {
                AndroidKeyCipher.decrypt(encrypted)
            } catch (error: Exception) {
                throw AiFireworkRequestException("本机加密密钥不可用，请重新输入并保存 API Key。")
            }
        }

        fun clearKey() {
            check(preferences.edit().remove("encrypted_key").commit()) { "Saved API key could not be cleared" }
        }
    }
}

internal class AiFireworkGateway(
    private val openConnection: (java.net.URL) -> HttpURLConnection = {
        it.openConnection() as HttpURLConnection
    },
) {
    suspend fun generate(endpoint: String, model: String, prompt: String, apiKey: String): GeneratedFireworkPlan =
        withContext(Dispatchers.IO) {
            require(model.length <= 128 && prompt.length <= 2000 && apiKey.length <= 512) {
                "AI request fields exceed supported limits"
            }
            val response = request(endpoint, model, prompt, apiKey)
            val content = try {
                JSONObject(response).getJSONArray("choices")
                    .getJSONObject(0).getJSONObject("message").getString("content")
            } catch (error: Exception) {
                throw AiFireworkRequestException("模型返回格式无法识别，请更换模型或检查兼容性。")
            }
            try {
                GeneratedFireworkParser.parse(content)
            } catch (error: Exception) {
                throw AiFireworkRequestException("模型结果未通过安全校验，请重试或修改提示词。")
            }
        }

    private fun request(endpoint: String, model: String, prompt: String, apiKey: String): String {
        val url = try {
            val uri = URI(endpoint.trim())
            require(uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank())
            require(uri.userInfo == null && uri.query == null && uri.fragment == null)
            val basePath = uri.path.orEmpty().trimEnd('/')
            val requestPath = if (basePath.endsWith("/chat/completions")) basePath else "$basePath/chat/completions"
            URI("https", null, uri.host, uri.port, requestPath, null, null).toURL()
        } catch (error: Exception) {
            throw AiFireworkRequestException("服务地址必须是有效的 HTTPS API Base URL。")
        }
        val body = JSONObject()
            .put("model", model)
            .put("temperature", 0.9)
            .put("max_tokens", 1400)
            .put("messages", JSONArray()
                .put(JSONObject().put("role", "system").put("content", SystemPrompt))
                .put(JSONObject().put("role", "user").put("content", prompt)))
            .toString()
        val connection = openConnection(url)
        connection.connectTimeout = TimeUnit.SECONDS.toMillis(20).toInt()
        connection.readTimeout = TimeUnit.SECONDS.toMillis(40).toInt()
        connection.instanceFollowRedirects = false
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.setRequestProperty("Authorization", "Bearer $apiKey")
        connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        connection.setRequestProperty("Accept", "application/json")
        try {
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val statusCode = connection.responseCode
            if (statusCode !in 200..299) {
                throw AiFireworkRequestException(when (statusCode) {
                    401, 403 -> "API 鉴权失败（HTTP $statusCode），请检查 Key 和服务权限。"
                    429 -> "模型服务限流（HTTP 429），请稍后重试。"
                    else -> "模型服务请求失败（HTTP $statusCode）。"
                })
            }
            return connection.inputStream.bufferedReader(Charsets.UTF_8).use(::readLimited)
        } catch (error: AiFireworkRequestException) {
            throw error
        } catch (error: Exception) {
            throw AiFireworkRequestException("网络请求失败，请检查连接和服务地址。")
        } finally {
            connection.disconnect()
        }
    }

    private fun readLimited(reader: BufferedReader): String {
        val output = StringBuilder()
        val buffer = CharArray(8192)
        while (true) {
            val count = reader.read(buffer)
            if (count < 0) break
            require(output.length + count <= MaxResponseCharacters) { "AI response is too large" }
            output.append(buffer, 0, count)
        }
        return output.toString()
    }

    private companion object {
        const val MaxResponseCharacters = 1_000_000
        val SystemPrompt = """
            你是烟火造梦师原创烟花节目编排器。根据用户描述生成 3 到 6 发烟花，时间从 0 到 57 秒递增，相邻至少间隔 3 秒。只输出一个 JSON 对象，不要 Markdown 或额外文字。
            JSON 格式为 {"title":"不超过32字","description":"不超过180字","shots":[{"seconds":1,"position":"LEFT|CENTER|RIGHT","pattern":"SPIRAL_GALAXY|DOUBLE_HELIX|CROWN|TIDAL_WAVE|WILLOW_RAIN|PRISM_ORBIT","primaryColor":"#RRGGBB","secondaryColor":"#RRGGBB","accentColor":"#RRGGBB","spread":0.9,"depth":0.4,"twist":0.8,"gravity":0.04,"seed":12345}]}。
            每发必须使用不同且适合主题的配色与空间轨迹。spread 范围 0.65 到 1.25，depth 范围 0.08 到 0.85，twist 范围 -2.4 到 2.4，gravity 范围 0.008 到 0.15。seed 必须是 32 位有符号整数。保持原创，不复刻具体现存作品、角色、品牌或其可识别的编排。
        """.trimIndent()
    }
}

internal class AiFireworkRequestException(val userMessage: String) : Exception()

private object AndroidKeyCipher {
    private const val Alias = "yanhe_ai_api_key_v1"
    private const val TagLengthBits = 128

    fun encrypt(value: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        val payload = cipher.iv + encrypted
        return Base64.encodeToString(payload, Base64.NO_WRAP)
    }

    fun decrypt(value: String): String {
        val payload = Base64.decode(value, Base64.NO_WRAP)
        require(payload.size > 12) { "Encrypted API key is malformed" }
        val iv = payload.copyOfRange(0, 12)
        val encrypted = payload.copyOfRange(12, payload.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(TagLengthBits, iv))
        return cipher.doFinal(encrypted).toString(Charsets.UTF_8)
    }

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(Alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                Alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }
}
