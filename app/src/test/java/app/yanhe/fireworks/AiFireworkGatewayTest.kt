package app.yanhe.fireworks

import app.yanhe.fireworks.data.AiFireworkGateway
import app.yanhe.fireworks.data.AiFireworkRequestException
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL

class AiFireworkGatewayTest {
    @Test
    fun postsOpenAiCompatibleRequestAndParsesGeneratedProgram() = runBlocking {
        val connection = MockHttpURLConnection(
            url = URL("https://api.example.test/v1/chat/completions"),
            responseStatus = HttpURLConnection.HTTP_OK,
            responseBody = completionResponse(validGeneratedPlan),
        )
        var requestedUrl: URL? = null
        val gateway = AiFireworkGateway { url ->
            requestedUrl = url
            connection
        }

        val result = gateway.generate(
            endpoint = "https://api.example.test/v1/",
            model = "fireworks-model",
            prompt = "生成一场蓝紫星云烟花",
            apiKey = "test-key",
        )

        assertEquals("https://api.example.test/v1/chat/completions", requestedUrl.toString())
        assertEquals("POST", connection.requestMethod)
        assertEquals("Bearer test-key", connection.getRequestProperty("Authorization"))
        assertEquals("application/json; charset=utf-8", connection.getRequestProperty("Content-Type"))
        assertTrue(connection.disconnected)

        val request = JSONObject(connection.requestBody.toString(Charsets.UTF_8.name()))
        assertEquals("fireworks-model", request.getString("model"))
        val messages = request.getJSONArray("messages")
        assertEquals("system", messages.getJSONObject(0).getString("role"))
        assertEquals("user", messages.getJSONObject(1).getString("role"))
        assertEquals("生成一场蓝紫星云烟花", messages.getJSONObject(1).getString("content"))
        assertEquals("星涡破晓", result.title)
        assertEquals(3, result.program.shots.size)
    }

    @Test
    fun acceptsEndpointAlreadyEndingInChatCompletions() = runBlocking {
        val connection = successfulConnection()
        var requestedUrl: URL? = null
        val gateway = AiFireworkGateway { url ->
            requestedUrl = url
            connection
        }

        gateway.generate(
            endpoint = "https://api.example.test/custom/chat/completions",
            model = "model",
            prompt = "prompt",
            apiKey = "key",
        )

        assertEquals("https://api.example.test/custom/chat/completions", requestedUrl.toString())
    }

    @Test
    fun rejectsNonHttpsEndpointBeforeOpeningConnection() {
        var openedConnection = false
        val gateway = AiFireworkGateway {
            openedConnection = true
            successfulConnection()
        }

        val error = assertThrows(AiFireworkRequestException::class.java) {
            runBlocking {
                gateway.generate(
                    endpoint = "http://api.example.test/v1",
                    model = "model",
                    prompt = "prompt",
                    apiKey = "key",
                )
            }
        }

        assertFalse(openedConnection)
        assertTrue(error.userMessage.contains("HTTPS"))
    }

    @Test
    fun reportsAuthenticationFailureWithoutParsingResponseBody() {
        val connection = MockHttpURLConnection(
            url = URL("https://api.example.test/v1/chat/completions"),
            responseStatus = HttpURLConnection.HTTP_UNAUTHORIZED,
            responseBody = "not-json",
        )
        val gateway = AiFireworkGateway { connection }

        val error = assertThrows(AiFireworkRequestException::class.java) {
            runBlocking {
                gateway.generate(
                    endpoint = "https://api.example.test/v1",
                    model = "model",
                    prompt = "prompt",
                    apiKey = "bad-key",
                )
            }
        }

        assertTrue(error.userMessage.contains("HTTP 401"))
        assertTrue(connection.disconnected)
    }

    private fun successfulConnection() = MockHttpURLConnection(
        url = URL("https://api.example.test/v1/chat/completions"),
        responseStatus = HttpURLConnection.HTTP_OK,
        responseBody = completionResponse(validGeneratedPlan),
    )

    private fun completionResponse(content: String) = JSONObject()
        .put("choices", JSONArray().put(
            JSONObject().put("message", JSONObject().put("content", content)),
        ))
        .toString()

    private class MockHttpURLConnection(
        url: URL,
        private val responseStatus: Int,
        private val responseBody: String,
    ) : HttpURLConnection(url) {
        val requestBody = ByteArrayOutputStream()
        var disconnected = false
            private set

        override fun connect() = Unit

        override fun disconnect() {
            disconnected = true
        }

        override fun usingProxy() = false

        override fun getOutputStream(): OutputStream = requestBody

        override fun getResponseCode(): Int = responseStatus

        override fun getInputStream() = ByteArrayInputStream(responseBody.toByteArray(Charsets.UTF_8))
    }

    private companion object {
        val validGeneratedPlan = """
            {
              "title":"星涡破晓",
              "description":"螺旋星云、双螺旋与冠焰依次展开。",
              "shots":[
                {"seconds":1,"position":"LEFT","pattern":"SPIRAL_GALAXY","primaryColor":"#2563EB","secondaryColor":"#7C3AED","accentColor":"#FDE68A","spread":0.9,"depth":0.42,"twist":1.2,"gravity":0.04,"seed":12345},
                {"seconds":4,"position":"CENTER","pattern":"DOUBLE_HELIX","primaryColor":"#0EA5E9","secondaryColor":"#22D3EE","accentColor":"#F8FAFC","spread":0.88,"depth":0.56,"twist":-0.8,"gravity":0.03,"seed":45678},
                {"seconds":8,"position":"RIGHT","pattern":"CROWN","primaryColor":"#F97316","secondaryColor":"#FACC15","accentColor":"#FFF7ED","spread":0.96,"depth":0.35,"twist":0.4,"gravity":0.05,"seed":78901}
              ]
            }
        """.trimIndent()
    }
}
