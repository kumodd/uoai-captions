package com.uoai.captions.core.uoai

import com.uoai.captions.core.model.AppError
import com.uoai.captions.core.model.AsrRequestConfig
import com.uoai.captions.core.model.AudioChunkDescriptor
import com.uoai.captions.core.model.TimestampGranularity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.InetAddress

class OkHttpAsrDataSourceLoopbackTest {

    private lateinit var server: MockWebServer
    private lateinit var credStore: InMemoryCredentialStore
    private lateinit var dataSource: OkHttpAsrDataSource

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start(InetAddress.getByName("127.0.0.1"), 0)
        credStore = InMemoryCredentialStore(token = "uoai_secret_test_token_12345", clientId = "client-uuid-1")
        val baseUrl = "http://127.0.0.1:${server.port}/v1"
        dataSource = OkHttpAsrDataSource(credentialStore = credStore, baseUrl = baseUrl)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `transcribeChunk sends Bearer auth, parses verbose_json segments, Hinglish fields, and X-Request-Id`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("X-Request-Id", "asr-req-999")
                .setBody(
                    """
                    {
                      "id": "asr-req-999",
                      "task": "transcribe",
                      "model": "gemma-4-e2b",
                      "language": "en,hi",
                      "duration": 4.2,
                      "text": "Bhai kal meeting hai.",
                      "provider": "gemma4",
                      "roman_hinglish": "Bhai kal meeting hai.",
                      "devanagari_hinglish": "भाई कल meeting है।",
                      "segments": [
                        {"id": 0, "start": 0.0, "end": 4.2, "text": "Bhai kal meeting hai."}
                      ]
                    }
                    """.trimIndent(),
                ),
        )

        val tempWav = File.createTempFile("chunk_test", ".wav").apply {
            writeBytes(ByteArray(128) { 1 })
            deleteOnExit()
        }
        var capturedRequestId: String? = null
        val result = dataSource.transcribeChunk(
            chunk = AudioChunkDescriptor(0, tempWav.absolutePath, 0L, 4_200L),
            config = AsrRequestConfig(providerId = "gemma4", modelId = "gemma-4", language = "en,hi", script = "roman"),
            onRequestIdAssigned = { capturedRequestId = it },
        )

        val recorded = server.takeRequest()
        assertEquals("/v1/audio/transcriptions", recorded.requestUrl?.encodedPath)
        assertEquals("gemma4", recorded.requestUrl?.queryParameter("provider"))
        assertEquals("gemma-4", recorded.requestUrl?.queryParameter("model"))
        assertEquals("en,hi", recorded.requestUrl?.queryParameter("language"))
        assertEquals("roman", recorded.requestUrl?.queryParameter("script"))
        assertEquals("verbose_json", recorded.requestUrl?.queryParameter("response_format"))
        assertEquals("audio/wav", recorded.getHeader("Content-Type"))
        assertEquals("Bearer uoai_secret_test_token_12345", recorded.getHeader("Authorization"))
        assertEquals("asr-req-999", capturedRequestId)
        assertEquals("gemma4", result.provider)
        assertEquals("Bhai kal meeting hai.", result.romanHinglish)
        assertEquals(TimestampGranularity.SEGMENT, result.granularity)
        assertEquals(1, result.segments.size)
        assertEquals(0L, result.segments[0].startMs)
        assertEquals(4_200L, result.segments[0].endMs)
    }

    @Test
    fun `transcribeChunk parses SSE stream from v1 audio stream`() = runTest {
        val ssePayload = buildString {
            appendLine("""data: {"id":"asr-stream-1","object":"audio.transcription.start","model":"gemma-4-e2b","language":"en","provider":"gemma4"}""")
            appendLine()
            appendLine("""data: {"id":"asr-stream-1","object":"audio.transcription.segment","index":0,"start":0.0,"end":2.5,"text":"Hello streaming world","language":"en","is_final":true}""")
            appendLine()
            appendLine("""data: {"id":"asr-stream-1","object":"audio.transcription.done","model":"gemma-4-e2b","language":"en","duration":2.5,"text":"Hello streaming world","finish_reason":"stop","provider":"gemma4"}""")
            appendLine()
            appendLine("data: [DONE]")
            appendLine()
        }
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "text/event-stream")
                .addHeader("X-Request-Id", "asr-stream-1")
                .setBody(ssePayload),
        )

        val tempWav = File.createTempFile("chunk_sse", ".wav").apply {
            writeBytes(ByteArray(128) { 2 })
            deleteOnExit()
        }
        var capturedReqId: String? = null
        val result = dataSource.transcribeChunk(
            chunk = AudioChunkDescriptor(0, tempWav.absolutePath, 0L, 2_500L),
            config = AsrRequestConfig(useStreaming = true),
            onRequestIdAssigned = { capturedReqId = it },
        )

        assertEquals("asr-stream-1", capturedReqId)
        assertEquals("Hello streaming world", result.text)
        assertEquals(1, result.segments.size)
        assertEquals(2_500L, result.segments[0].endMs)
    }

    @Test
    fun `parses audio status, providers, and load-unload endpoints`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "state": "READY",
                  "model_loaded": false,
                  "active_model_id": "gemma-4-e2b",
                  "active_profile": "gemma4",
                  "gemma4_audio_ready": true,
                  "preferred_provider": "gemma4",
                  "max_upload_bytes": 26214400,
                  "max_audio_duration_sec": 600,
                  "external_providers_count": 1
                }
                """.trimIndent(),
            ),
        )
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "object": "list",
                  "data": [
                    {"id":"gemma4","name":"Gemma 4 Direct","kind":"local_multimodal_llm","builtin":true,"enabled":true,"ready":true},
                    {"id":"remote-ext","name":"Remote Server","kind":"openai_compatible_audio","builtin":false,"enabled":true,"ready":true}
                  ]
                }
                """.trimIndent(),
            ),
        )
        server.enqueue(MockResponse().setBody("""{"loaded":true,"model_id":"whisper-base-q5","profile":"balanced","state":"READY","load_time_ms":340}"""))
        server.enqueue(MockResponse().setBody("""{"unloaded":true,"state":"UNLOADED"}"""))

        val status = dataSource.getAudioStatus()
        assertTrue(status.gemma4AudioReady)
        assertTrue(status.isLocalAudioReady)
        assertEquals(26_214_400L, status.maxUploadBytes)

        val providers = dataSource.getAudioProviders()
        assertEquals(2, providers.size)
        assertFalse(providers[0].isExternal)
        assertTrue(providers[1].isExternal)

        val loadRes = dataSource.loadAudioModel("balanced")
        assertTrue(loadRes.success)
        assertEquals("whisper-base-q5", loadRes.modelId)

        val unloadRes = dataSource.unloadAudioModel()
        assertTrue(unloadRes.success)
    }

    @Test
    fun `LoopbackOnlyInterceptor blocks any non-loopback external network host`() {
        val client = OkHttpAsrDataSource.buildLoopbackClient(credStore)
        try {
            client.newCall(Request.Builder().url("https://api.openai.com/v1/audio/transcriptions").build()).execute()
            fail("Expected SecurityException for non-loopback host")
        } catch (e: SecurityException) {
            assertTrue(e.message!!.contains("External network request blocked"))
        }
    }

    @Test
    fun `TokenRedactor strips Bearer and uoai tokens and CentralErrorMapper maps all documented HTTP errors`() {
        val redacted = TokenRedactor.redact("Failed request with Authorization: Bearer uoai_abc123_XYZ token")
        assertFalse(redacted.contains("uoai_abc123_XYZ"))
        assertTrue(redacted.contains("[REDACTED_UOAI_TOKEN]"))

        assertTrue(CentralErrorMapper.mapHttpStatus(401, "invalid_token", "bad") is AppError.RegistrationRequired)
        assertTrue(CentralErrorMapper.mapHttpStatus(403, "permission_denied", "missing speech_to_text") is AppError.PermissionDenied)
        assertTrue(CentralErrorMapper.mapHttpStatus(404, "model_not_found", "not found") is AppError.ModelNotFound)
        assertTrue(CentralErrorMapper.mapHttpStatus(409, "request_cancelled", "cancelled").isUserCancellation)
        assertTrue(CentralErrorMapper.mapHttpStatus(413, "audio_too_large", "too big") is AppError.PayloadTooLarge)
        assertTrue(CentralErrorMapper.mapHttpStatus(429, "queue_full", "busy") is AppError.ProviderQueueFull)
        assertTrue(CentralErrorMapper.mapHttpStatus(503, "model_not_ready", "loading") is AppError.ModelNotLoaded)
        assertTrue(CentralErrorMapper.mapHttpStatus(504, "request_timeout", "timed out") is AppError.ProviderTimeout)
    }

    @Test
    fun `OkHttpLlmChatClient streams SSE deltas with immediate X-Request-Id and supports cancelRequest`() = runTest {
        val chatClient = OkHttpLlmChatClient(
            credentialStore = credStore,
            baseUrl = "http://127.0.0.1:${server.port}/v1",
        )
        val sse = buildString {
            appendLine("""data: {"id":"chatcmpl-stream-7","object":"chat.completion.chunk","choices":[{"index":0,"delta":{"role":"assistant"}}]}""")
            appendLine()
            appendLine("""data: {"id":"chatcmpl-stream-7","object":"chat.completion.chunk","choices":[{"index":0,"delta":{"content":"[{\"id\":0,"}}]}""")
            appendLine()
            appendLine("""data: {"id":"chatcmpl-stream-7","object":"chat.completion.chunk","choices":[{"index":0,"delta":{"content":"\"text\":\"Hola\"}]"}}]}""")
            appendLine()
            appendLine("""data: {"id":"chatcmpl-stream-7","object":"chat.completion.chunk","choices":[{"index":0,"delta":{},"finish_reason":"stop"}]}""")
            appendLine()
            appendLine("data: [DONE]")
            appendLine()
        }
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "text/event-stream")
                .addHeader("X-Request-Id", "chatcmpl-stream-7")
                .setBody(sse),
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"request_id":"chatcmpl-stream-7","cancelled":true}"""),
        )

        var assignedId: String? = null
        val output = chatClient.chatCompletion(
            model = "auto",
            systemPrompt = "Translate cleanly.",
            userPrompt = "[{\"id\":0,\"text\":\"Hello\"}]",
            temperature = 0.2f,
            maxTokens = 256,
            onRequestIdAssigned = { assignedId = it },
        )

        assertEquals("chatcmpl-stream-7", assignedId)
        assertEquals("chatcmpl-stream-7", output.requestId)
        assertEquals("""[{"id":0,"text":"Hola"}]""", output.content)

        val chatReq = server.takeRequest()
        assertEquals("/v1/chat/completions", chatReq.requestUrl?.encodedPath)
        assertEquals("Bearer uoai_secret_test_token_12345", chatReq.getHeader("Authorization"))
        assertTrue(chatReq.body.readUtf8().contains("\"stream\":true"))

        assertTrue(chatClient.cancelRequest("chatcmpl-stream-7"))
        val cancelReq = server.takeRequest()
        assertEquals("/v1/cancel", cancelReq.requestUrl?.encodedPath)
        assertTrue(cancelReq.body.readUtf8().contains("chatcmpl-stream-7"))
    }

    @Test
    fun `OkHttpLlmChatClient falls back to non-streaming when streaming permission is denied`() = runTest {
        val chatClient = OkHttpLlmChatClient(
            credentialStore = credStore,
            baseUrl = "http://127.0.0.1:${server.port}/v1",
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(403)
                .setBody("""{"error":{"code":"permission_denied","message":"Client lacks streaming permission"}}"""),
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("X-Request-Id", "chatcmpl-nonstream-1")
                .setBody("""{"id":"chatcmpl-nonstream-1","choices":[{"index":0,"message":{"role":"assistant","content":"Done"}}]}"""),
        )

        val output = chatClient.chatCompletion(
            model = "gemma-4",
            systemPrompt = "",
            userPrompt = "Hi",
            temperature = 0.1f,
            maxTokens = 128,
        )
        assertEquals("Done", output.content)
        assertEquals("chatcmpl-nonstream-1", output.requestId)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `OkHttpLlmChatClient TransportCancelRegistrar aborts blocked request cleanly`() = runBlocking {
        val chatClient = OkHttpLlmChatClient(
            credentialStore = credStore,
            baseUrl = "http://127.0.0.1:${server.port}/v1",
            readTimeoutSec = 30L,
            callTimeoutSec = 30L,
        )
        server.enqueue(
            MockResponse()
                .setSocketPolicy(SocketPolicy.NO_RESPONSE),
        )

        val cancelRegistered = CompletableDeferred<Runnable>()
        val registrar = TransportCancelRegistrar { action ->
            if (action != null) {
                cancelRegistered.complete(action)
            }
        }
        val job = async {
            chatClient.chatCompletion(
                model = "auto",
                systemPrompt = "",
                userPrompt = "Wait",
                temperature = 0.2f,
                maxTokens = 64,
                cancelRegistrar = registrar,
            )
        }
        val action = cancelRegistered.await()
        delay(80L)
        action.run()
        try {
            job.await()
            fail("Expected CancellationException when transport cancel ran")
        } catch (_: CancellationException) {
            // expected
        }
    }
}

class InMemoryCredentialStore(
    private var token: String? = null,
    private var clientId: String? = null,
) : CredentialStore {
    override fun save(token: String, clientId: String?) {
        this.token = token
        if (clientId != null) this.clientId = clientId
    }

    override fun loadToken(): String? = token
    override fun loadClientId(): String? = clientId
    override fun clear() {
        token = null
        clientId = null
    }
}
