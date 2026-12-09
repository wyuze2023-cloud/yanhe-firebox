package app.yanhe.fireworks

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.yanhe.fireworks.content.FireworkProgramState
import app.yanhe.fireworks.content.FireworkPattern
import app.yanhe.fireworks.data.AiFireworkGateway
import app.yanhe.fireworks.data.AiFireworkStudio
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL

@RunWith(AndroidJUnit4::class)
class AiFireworkStudioTest {
    @Test
    fun storesApiKeyEncryptedAndReloadsItForRequests() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val preferences = context.getSharedPreferences("ai_firework_settings", Context.MODE_PRIVATE)
        preferences.edit().clear().commit()

        try {
            val studio = AiFireworkStudio(context)
            studio.endpoint = "http://api.example.test/v1"
            studio.model = "test-model"
            studio.prompt = "生成一场蓝紫色原创烟花"
            studio.apiKeyInput = "test-api-key"

            studio.saveSettings()

            val encryptedKey = preferences.getString("encrypted_key", null)
            assertTrue(studio.hasSavedKey)
            assertEquals("", studio.apiKeyInput)
            assertTrue(!encryptedKey.isNullOrBlank())
            assertFalse(encryptedKey!!.contains("test-api-key"))

            val reloaded = AiFireworkStudio(context)
            reloaded.load()
            assertEquals("http://api.example.test/v1", reloaded.endpoint)
            assertEquals("test-model", reloaded.model)
            assertTrue(reloaded.hasSavedKey)

            reloaded.clearSavedKey()
            assertFalse(reloaded.hasSavedKey)
            assertNull(preferences.getString("encrypted_key", null))
        } finally {
            preferences.edit().clear().commit()
        }
    }

    @Test
    fun generatedMockResponseBecomesAnEditableProgram() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val preferences = context.getSharedPreferences("ai_firework_settings", Context.MODE_PRIVATE)
        preferences.edit().clear().commit()
        val connection = MockHttpURLConnection(
            URL("https://api.example.test/v1/chat/completions"),
            completionResponse,
        )
        val studio = AiFireworkStudio(context, AiFireworkGateway { connection })

        try {
            studio.endpoint = "https://api.example.test/v1"
            studio.model = "test-model"
            studio.prompt = "以黎明前逐级攀升的光阶、云层破晓与星瀑为灵感，创作原创空间烟花。不要复刻任何现存作品的具体造型或燃放序列。"
            studio.apiKeyInput = "encrypted-test-key"
            studio.saveSettings()
            studio.load()

            val plan = studio.generate()
            assertTrue("${studio.status}", plan != null)
            assertEquals("云阶初明", plan?.title)
            assertEquals(6, plan?.program?.shots?.size)
            assertEquals(listOf(1, 6, 11, 16, 21, 26), plan?.program?.shots?.map { it.seconds })
            assertEquals(
                listOf(
                    FireworkPattern.SpiralGalaxy,
                    FireworkPattern.DoubleHelix,
                    FireworkPattern.PrismOrbit,
                    FireworkPattern.Crown,
                    FireworkPattern.TidalWave,
                    FireworkPattern.WillowRain,
                ),
                plan?.program?.shots?.map { it.recipe?.pattern },
            )
            assertEquals("云阶初明", studio.generatedTitle)
            assertEquals("已生成并载入节目，可在下方调整发射时间与位置。", studio.status)
            val request = JSONObject(connection.requestBody.toString(Charsets.UTF_8.name()))
            assertEquals("test-model", request.getString("model"))
            assertTrue(
                request.getJSONArray("messages").getJSONObject(1).getString("content")
                    .contains("逐级攀升的光阶"),
            )
            assertEquals("Bearer encrypted-test-key", connection.getRequestProperty("Authorization"))

            val editor = FireworkProgramState()
            editor.replaceWithGenerated(plan!!.program)
            assertEquals(plan.program, editor.program)
            assertTrue(editor.editorOpen)
            assertEquals(0, editor.selected)
        } finally {
            preferences.edit().clear().commit()
        }
    }

    @Test
    fun generationRethrowsCoroutineCancellation() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cancellation = CancellationException("generation cancelled")
        val studio = AiFireworkStudio(
            context,
            AiFireworkGateway { throw cancellation },
        )
        studio.endpoint = "https://api.example.test/v1"
        studio.model = "test-model"
        studio.prompt = "生成一场原创烟花"
        studio.apiKeyInput = "test-api-key"

        val observed = runCatching { studio.generate() }.exceptionOrNull()

        assertSame(cancellation, observed)
        assertFalse(studio.generating)
    }

    private class MockHttpURLConnection(
        url: URL,
        private val response: String,
    ) : HttpURLConnection(url) {
        val requestBody = ByteArrayOutputStream()

        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy() = false
        override fun getOutputStream(): OutputStream = requestBody
        override fun getResponseCode(): Int = HTTP_OK
        override fun getInputStream() = ByteArrayInputStream(response.toByteArray(Charsets.UTF_8))
    }

    private companion object {
        private val generatedPlan = """
                    {
                      "title":"云阶初明",
                      "description":"六段原创光阶由幽蓝升至日金，终以星雨收束夜幕。",
                      "shots":[
                        {"seconds":1,"position":"LEFT","pattern":"SPIRAL_GALAXY","primaryColor":"#243B78","secondaryColor":"#62B8E8","accentColor":"#D7F5FF","spread":0.72,"depth":0.26,"twist":0.35,"gravity":0.018,"seed":18421},
                        {"seconds":6,"position":"CENTER","pattern":"DOUBLE_HELIX","primaryColor":"#64BCEB","secondaryColor":"#F4D889","accentColor":"#FFF4D2","spread":0.82,"depth":0.58,"twist":1.25,"gravity":0.024,"seed":27653},
                        {"seconds":11,"position":"RIGHT","pattern":"PRISM_ORBIT","primaryColor":"#E18E55","secondaryColor":"#F7D27A","accentColor":"#FFF4D8","spread":0.9,"depth":0.72,"twist":-0.72,"gravity":0.032,"seed":36587},
                        {"seconds":16,"position":"CENTER","pattern":"CROWN","primaryColor":"#F2C96D","secondaryColor":"#FFF1C4","accentColor":"#FFFFFF","spread":0.94,"depth":0.66,"twist":0.48,"gravity":0.028,"seed":45817},
                        {"seconds":21,"position":"LEFT","pattern":"TIDAL_WAVE","primaryColor":"#62B8E8","secondaryColor":"#C5E9F7","accentColor":"#FFF2CD","spread":1.02,"depth":0.78,"twist":0.92,"gravity":0.038,"seed":54731},
                        {"seconds":26,"position":"RIGHT","pattern":"WILLOW_RAIN","primaryColor":"#F3D27D","secondaryColor":"#FFAA66","accentColor":"#FFF5D9","spread":1.12,"depth":0.82,"twist":-0.4,"gravity":0.052,"seed":63829}
                      ]
                    }
                """.trimIndent()
        val completionResponse = JSONObject()
            .put(
                "choices",
                JSONArray().put(
                    JSONObject().put(
                        "message",
                        JSONObject().put("content", generatedPlan),
                    ),
                ),
            )
            .toString()
    }
}
