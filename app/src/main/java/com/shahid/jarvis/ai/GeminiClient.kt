package com.shahid.jarvis.ai

import com.shahid.jarvis.data.AppSettings
import com.shahid.jarvis.data.ChatTurn
import com.shahid.jarvis.data.JarvisAction
import com.shahid.jarvis.data.JarvisResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Singleton Google Gemini REST API client (Google AI Studio API key).
 * - Reuses a single OkHttpClient with keep-alive ConnectionPool for low latency.
 * - Uses gemini-3.5-flash-lite (editable in Settings) with thinkingLevel = MINIMAL.
 * - Uses structured JSON output (responseMimeType + responseSchema) with "reply" ordered first.
 * - Streams responses via SSE (:streamGenerateContent?alt=sse) and fires onSentenceReady immediately.
 * - Uses Google Search grounding tool ({"google_search": {}}) ONLY for live-info queries.
 * - Enforces a strict 10-second timeout with clear Roman Urdu error messages.
 */
class GeminiClient(
    private val client: OkHttpClient = sharedHttpClient
) {

    /**
     * Tests the user's Google AI Studio API key and selected model quickly.
     */
    suspend fun testApiKey(apiKey: String, modelName: String): Result<String> =
        withContext(Dispatchers.IO) {
            val cleanKey = apiKey.trim()
            val cleanModel = modelName.trim().ifBlank { AppSettings.DEFAULT_MODEL }
            if (cleanKey.isEmpty()) {
                return@withContext Result.failure(
                    IllegalArgumentException("Pehle Google AI Studio API Key daalein.")
                )
            }

            val body = buildJsonObject {
                put("contents", buildJsonArray {
                    add(buildJsonObject {
                        put("role", "user")
                        put("parts", buildJsonArray {
                            add(buildJsonObject { put("text", "Reply with only: OK") })
                        })
                    })
                })
                put("generationConfig", buildJsonObject {
                    put("maxOutputTokens", 16)
                    put("thinkingConfig", buildJsonObject {
                        put("thinkingLevel", "MINIMAL")
                    })
                })
            }

            val result = executeGenerateContent(cleanKey, cleanModel, body.toString())
            result.map {
                "Key sahi hai! Model '$cleanModel' se jawab mila."
            }
        }

    /**
     * Streams a structured JSON Jarvis response and triggers [onSentenceReady] as soon as each
     * sentence of the "reply" field finishes streaming.
     */
    suspend fun streamJarvis(
        settings: AppSettings,
        userCommand: String,
        history: List<ChatTurn>,
        onSentenceReady: (String) -> Unit
    ): Result<JarvisResponse> = withContext(Dispatchers.IO) {
        val apiKey = settings.geminiApiKey.trim()
        if (apiKey.isEmpty()) {
            return@withContext Result.failure(
                IllegalStateException("Google AI Studio API key set nahi hai. Settings mein ja kar key paste karein.")
            )
        }
        val model = settings.modelName.trim().ifBlank { AppSettings.DEFAULT_MODEL }

        val contents = buildJsonArray {
            history.forEach { turn ->
                val geminiRole = if (turn.role == "user") "user" else "model"
                add(buildJsonObject {
                    put("role", geminiRole)
                    put("parts", buildJsonArray {
                        add(buildJsonObject { put("text", turn.content) })
                    })
                })
            }
            add(buildJsonObject {
                put("role", "user")
                put("parts", buildJsonArray {
                    add(buildJsonObject { put("text", userCommand) })
                })
            })
        }

        val body = buildJsonObject {
            put("systemInstruction", buildJsonObject {
                put("parts", buildJsonArray {
                    add(buildJsonObject { put("text", PromptBuilder.JARVIS_SYSTEM_PROMPT) })
                })
            })
            put("contents", contents)
            put("generationConfig", buildJsonObject {
                put("maxOutputTokens", 512)
                put("responseMimeType", "application/json")
                put("responseSchema", jarvisResponseSchema())
                put("thinkingConfig", buildJsonObject {
                    put("thinkingLevel", "MINIMAL")
                })
            })
        }

        val extractor = StreamingSentenceExtractor(isJsonMode = true)
        val streamResult = executeStreamSse(
            apiKey = apiKey,
            model = model,
            jsonBody = body.toString(),
            onTextDelta = { delta ->
                val sentences = extractor.feed(delta)
                sentences.forEach(onSentenceReady)
            }
        )

        streamResult.map {
            val remaining = extractor.finish()
            remaining.forEach(onSentenceReady)
            val raw = extractor.fullRaw()
            GeminiJsonParser.parseJarvisResponse(raw).let { parsed ->
                // Prefer streamed reply if non-empty to keep UI/history consistent with what was spoken
                val spoken = extractor.fullReply().ifBlank { parsed.reply }
                parsed.copy(reply = spoken)
            }
        }
    }

    /**
     * Streams a Google-Search-grounded live answer in Roman Urdu.
     * Used ONLY when the user command needs live / up-to-date information.
     */
    suspend fun streamLiveSearchAnswer(
        settings: AppSettings,
        query: String,
        onSentenceReady: (String) -> Unit
    ): Result<String> = withContext(Dispatchers.IO) {
        val apiKey = settings.geminiApiKey.trim()
        if (apiKey.isEmpty()) {
            return@withContext Result.failure(
                IllegalStateException("Google AI Studio API key set nahi hai.")
            )
        }
        val model = settings.modelName.trim().ifBlank { AppSettings.DEFAULT_MODEL }

        val body = buildJsonObject {
            put("systemInstruction", buildJsonObject {
                put("parts", buildJsonArray {
                    add(buildJsonObject { put("text", PromptBuilder.LIVE_SEARCH_SYSTEM_PROMPT) })
                })
            })
            put("contents", buildJsonArray {
                add(buildJsonObject {
                    put("role", "user")
                    put("parts", buildJsonArray {
                        add(buildJsonObject { put("text", query) })
                    })
                })
            })
            put("tools", buildJsonArray {
                add(buildJsonObject {
                    put("google_search", buildJsonObject {})
                })
            })
            put("generationConfig", buildJsonObject {
                put("maxOutputTokens", 300)
                put("thinkingConfig", buildJsonObject {
                    put("thinkingLevel", "MINIMAL")
                })
            })
        }

        val extractor = StreamingSentenceExtractor(isJsonMode = false)
        val res = executeStreamSse(
            apiKey = apiKey,
            model = model,
            jsonBody = body.toString(),
            onTextDelta = { delta ->
                extractor.feed(delta).forEach(onSentenceReady)
            }
        )
        res.map {
            extractor.finish().forEach(onSentenceReady)
            extractor.fullReply().ifBlank { "Live jawab nahi mil saka." }
        }
    }

    /**
     * Answers a question about visible screen text treated strictly as UNTRUSTED data.
     * Never returns actions to prevent prompt injection from screen content.
     */
    suspend fun answerAboutScreen(
        settings: AppSettings,
        screenText: String,
        question: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val apiKey = settings.geminiApiKey.trim()
        if (apiKey.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("Google AI Studio API key set nahi hai."))
        }
        val model = settings.modelName.trim().ifBlank { AppSettings.DEFAULT_MODEL }
        val safeQuestion = question.ifBlank { "Is screen par kya dikh raha hai? Short mein batayein." }
        val payload = "Sawal: $safeQuestion\n<screen>\n${screenText.take(4000)}\n</screen>"

        val body = buildJsonObject {
            put("systemInstruction", buildJsonObject {
                put("parts", buildJsonArray {
                    add(buildJsonObject { put("text", PromptBuilder.SCREEN_QA_SYSTEM_PROMPT) })
                })
            })
            put("contents", buildJsonArray {
                add(buildJsonObject {
                    put("role", "user")
                    put("parts", buildJsonArray {
                        add(buildJsonObject { put("text", payload) })
                    })
                })
            })
            put("generationConfig", buildJsonObject {
                put("maxOutputTokens", 220)
                put("thinkingConfig", buildJsonObject {
                    put("thinkingLevel", "MINIMAL")
                })
            })
        }

        executeGenerateContent(apiKey, model, body.toString())
    }

    private fun executeStreamSse(
        apiKey: String,
        model: String,
        jsonBody: String,
        onTextDelta: (String) -> Unit
    ): Result<Unit> {
        val encodedModel = URLEncoder.encode(model, "UTF-8")
        val url = "$BASE_URL/models/$encodedModel:streamGenerateContent?alt=sse"
        val request = Request.Builder()
            .url(url)
            .addHeader("x-goog-api-key", apiKey)
            .addHeader("Accept", "text/event-stream")
            .addHeader("Content-Type", "application/json")
            .post(jsonBody.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        return try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    val rawErr = response.body?.string().orEmpty()
                    val msg = extractApiError(rawErr) ?: "HTTP ${response.code}"
                    return Result.failure(IOException("Gemini API error: $msg"))
                }
                val body = response.body
                    ?: return Result.failure(IOException("Gemini se khaali stream mili."))

                BufferedReader(InputStreamReader(body.byteStream(), Charsets.UTF_8)).use { reader ->
                    var line: String?
                    while (reader.readLine().also { line = it } != null) {
                        val trimmed = line?.trim().orEmpty()
                        if (!trimmed.startsWith("data:")) continue
                        val data = trimmed.removePrefix("data:").trim()
                        if (data.isEmpty() || data == "[DONE]") continue
                        val textDelta = extractCandidateText(data)
                        if (textDelta.isNotEmpty()) {
                            onTextDelta(textDelta)
                        }
                    }
                }
                Result.success(Unit)
            }
        } catch (_: SocketTimeoutException) {
            Result.failure(
                IOException("10 second timeout: Gemini API se jawab nahi aaya. Internet check karke dobara try karein.")
            )
        } catch (e: IOException) {
            Result.failure(IOException("Network/Gemini error: ${e.message ?: "connection fail"}"))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun executeGenerateContent(
        apiKey: String,
        model: String,
        jsonBody: String
    ): Result<String> {
        val encodedModel = URLEncoder.encode(model, "UTF-8")
        val url = "$BASE_URL/models/$encodedModel:generateContent"
        val request = Request.Builder()
            .url(url)
            .addHeader("x-goog-api-key", apiKey)
            .addHeader("Content-Type", "application/json")
            .post(jsonBody.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        return try {
            client.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val msg = extractApiError(raw) ?: "HTTP ${response.code}"
                    return Result.failure(IOException("Gemini API error: $msg"))
                }
                val text = extractCandidateText(raw).trim()
                if (text.isEmpty()) {
                    Result.failure(IOException("Gemini se khaali jawab aaya."))
                } else {
                    Result.success(text)
                }
            }
        } catch (_: SocketTimeoutException) {
            Result.failure(
                IOException("10 second timeout: Gemini API se jawab nahi aaya. Internet check karke dobara try karein.")
            )
        } catch (e: IOException) {
            Result.failure(IOException("Network/Gemini error: ${e.message ?: "connection fail"}"))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun extractCandidateText(rawJson: String): String {
        return try {
            val root = json.parseToJsonElement(rawJson).jsonObject
            val candidates = root["candidates"]?.jsonArray ?: return ""
            val first = candidates.firstOrNull()?.jsonObject ?: return ""
            val parts = first["content"]?.jsonObject?.get("parts")?.jsonArray ?: return ""
            buildString {
                parts.forEach { elem ->
                    val obj = elem as? JsonObject ?: return@forEach
                    val isThought = obj["thought"]?.jsonPrimitive?.booleanOrNull == true
                    if (!isThought) {
                        obj["text"]?.jsonPrimitive?.contentOrNull?.let { append(it) }
                    }
                }
            }
        } catch (_: Exception) {
            ""
        }
    }

    private fun extractApiError(raw: String): String? {
        return try {
            val obj = json.parseToJsonElement(raw).jsonObject
            obj["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
        } catch (_: Exception) {
            raw.take(220).ifBlank { null }
        }
    }

    private fun jarvisResponseSchema(): JsonObject = buildJsonObject {
        put("type", "OBJECT")
        put("required", buildJsonArray {
            add(JsonPrimitive("reply"))
            add(JsonPrimitive("actions"))
        })
        put("propertyOrdering", buildJsonArray {
            add(JsonPrimitive("reply"))
            add(JsonPrimitive("actions"))
        })
        put("properties", buildJsonObject {
            put("reply", buildJsonObject {
                put("type", "STRING")
                put("description", "Short spoken Roman Urdu reply (1-2 sentences, Latin script).")
            })
            put("actions", buildJsonObject {
                put("type", "ARRAY")
                put("items", buildJsonObject {
                    put("type", "OBJECT")
                    put("required", buildJsonArray { add(JsonPrimitive("type")) })
                    put("properties", buildJsonObject {
                        put("type", buildJsonObject {
                            put("type", "STRING")
                            put("enum", buildJsonArray {
                                listOf(
                                    "open_app", "whatsapp_message", "call_contact",
                                    "youtube_play", "google_search", "set_alarm",
                                    "set_timer", "open_url", "toggle_setting",
                                    "read_screen", "tap_text", "scroll", "back", "home"
                                ).forEach { add(JsonPrimitive(it)) }
                            })
                        })
                        put("app", buildJsonObject { put("type", "STRING") })
                        put("contact_name", buildJsonObject { put("type", "STRING") })
                        put("message", buildJsonObject { put("type", "STRING") })
                        put("query", buildJsonObject { put("type", "STRING") })
                        put("hour", buildJsonObject { put("type", "INTEGER") })
                        put("minute", buildJsonObject { put("type", "INTEGER") })
                        put("seconds", buildJsonObject { put("type", "INTEGER") })
                        put("label", buildJsonObject { put("type", "STRING") })
                        put("url", buildJsonObject { put("type", "STRING") })
                        put("setting", buildJsonObject { put("type", "STRING") })
                        put("enabled", buildJsonObject { put("type", "BOOLEAN") })
                        put("question", buildJsonObject { put("type", "STRING") })
                        put("text", buildJsonObject { put("type", "STRING") })
                        put("direction", buildJsonObject { put("type", "STRING") })
                    })
                })
            })
        })
    }

    companion object {
        const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta"
        const val TIMEOUT_SECONDS = 10L
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

        // Single shared OkHttpClient reusing one persistent keep-alive HTTP connection pool.
        val sharedHttpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectionPool(ConnectionPool(5, 5, TimeUnit.MINUTES))
                .retryOnConnectionFailure(true)
                .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .writeTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .callTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .build()
        }
    }
}

/**
 * Pure Kotlin JSON parser for Gemini's structured Jarvis responses.
 */
object GeminiJsonParser {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun parseJarvisResponse(rawText: String): JarvisResponse {
        val candidate = extractJsonObject(rawText) ?: return JarvisResponse(
            reply = rawText.trim().take(400).ifEmpty { "Maaf kijiye Shahid, samajh nahi aaya." },
            actions = emptyList()
        )

        return try {
            val obj = json.parseToJsonElement(candidate).jsonObject
            val reply = obj["reply"]?.stringOrNull()
                ?: obj["spoken_reply"]?.stringOrNull()
                ?: obj["message"]?.stringOrNull()
                ?: "Ji Shahid, kar raha hoon."

            val actionsArray = obj["actions"] as? JsonArray ?: JsonArray(emptyList())
            val parsedActions = actionsArray.mapNotNull { elem ->
                (elem as? JsonObject)?.let { parseAction(it) }
            }
            JarvisResponse(reply = reply.trim(), actions = parsedActions)
        } catch (_: Exception) {
            JarvisResponse(
                reply = rawText.trim().take(400).ifEmpty { "Jawab parse nahi ho saka." },
                actions = emptyList()
            )
        }
    }

    fun parseAction(obj: JsonObject): JarvisAction? {
        val type = obj["type"]?.stringOrNull()?.trim()?.lowercase() ?: return null
        return when (type) {
            "open_app" -> {
                val target = obj["app"]?.stringOrNull()
                    ?: obj["package_name"]?.stringOrNull()
                    ?: obj["name"]?.stringOrNull()
                    ?: return null
                JarvisAction.OpenApp(target.trim())
            }
            "whatsapp_message" -> {
                val contact = obj["contact_name"]?.stringOrNull()
                    ?: obj["contact"]?.stringOrNull()
                    ?: obj["name"]?.stringOrNull()
                    ?: return null
                val msg = obj["message"]?.stringOrNull()
                    ?: obj["text"]?.stringOrNull()
                    ?: return null
                JarvisAction.WhatsAppMessage(contact.trim(), msg.trim())
            }
            "call_contact" -> {
                val contact = obj["contact_name"]?.stringOrNull()
                    ?: obj["contact"]?.stringOrNull()
                    ?: obj["name"]?.stringOrNull()
                    ?: return null
                JarvisAction.CallContact(contact.trim())
            }
            "youtube_play" -> {
                val query = obj["query"]?.stringOrNull()
                    ?: obj["search"]?.stringOrNull()
                    ?: return null
                JarvisAction.YouTubePlay(query.trim())
            }
            "google_search" -> {
                val query = obj["query"]?.stringOrNull()
                    ?: obj["search"]?.stringOrNull()
                    ?: return null
                JarvisAction.GoogleSearch(query.trim())
            }
            "set_alarm" -> {
                val hour = obj["hour"]?.intOrNullSafe() ?: return null
                val minute = obj["minute"]?.intOrNullSafe() ?: 0
                val label = obj["label"]?.stringOrNull() ?: obj["message"]?.stringOrNull() ?: ""
                val days = (obj["days"] as? JsonArray)?.mapNotNull { it.intOrNullSafe() }.orEmpty()
                JarvisAction.SetAlarm(
                    hour = hour.coerceIn(0, 23),
                    minute = minute.coerceIn(0, 59),
                    label = label.trim(),
                    days = days
                )
            }
            "set_timer" -> {
                val seconds = obj["seconds"]?.intOrNullSafe()
                    ?: obj["length_seconds"]?.intOrNullSafe()
                    ?: obj["duration_seconds"]?.intOrNullSafe()
                    ?: obj["minutes"]?.intOrNullSafe()?.times(60)
                    ?: return null
                val label = obj["label"]?.stringOrNull() ?: obj["message"]?.stringOrNull() ?: ""
                JarvisAction.SetTimer(seconds = seconds.coerceAtLeast(1), label = label.trim())
            }
            "open_url" -> {
                val url = obj["url"]?.stringOrNull() ?: obj["link"]?.stringOrNull() ?: return null
                JarvisAction.OpenUrl(url.trim())
            }
            "toggle_setting" -> {
                val setting = obj["setting"]?.stringOrNull() ?: obj["name"]?.stringOrNull() ?: return null
                val enabled = obj["enabled"]?.booleanOrNullSafe() ?: obj["state"]?.booleanOrNullSafe()
                JarvisAction.ToggleSetting(setting.trim().lowercase(), enabled)
            }
            "read_screen" -> {
                val question = obj["question"]?.stringOrNull() ?: obj["query"]?.stringOrNull() ?: ""
                JarvisAction.ReadScreen(question.trim())
            }
            "tap_text" -> {
                val text = obj["text"]?.stringOrNull() ?: obj["label"]?.stringOrNull() ?: return null
                JarvisAction.TapText(text.trim())
            }
            "scroll" -> {
                val dir = obj["direction"]?.stringOrNull()?.trim()?.lowercase() ?: "down"
                JarvisAction.Scroll(dir)
            }
            "back" -> JarvisAction.Back
            "home" -> JarvisAction.Home
            else -> null
        }
    }

    internal fun extractJsonObject(raw: String): String? {
        val trimmed = raw.trim()
        val unfenced = trimmed
            .replace(Regex("^```(?:json)?\\s*", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s*```$"), "")
            .trim()

        if (unfenced.startsWith("{") && unfenced.endsWith("}")) {
            return unfenced
        }
        val firstBrace = unfenced.indexOf('{')
        val lastBrace = unfenced.lastIndexOf('}')
        if (firstBrace in 0 until lastBrace) {
            return unfenced.substring(firstBrace, lastBrace + 1)
        }
        return null
    }

    private fun JsonElement.stringOrNull(): String? = (this as? JsonPrimitive)?.contentOrNull

    private fun JsonElement.intOrNullSafe(): Int? = (this as? JsonPrimitive)?.let {
        it.intOrNull ?: it.contentOrNull?.toIntOrNull()
    }

    private fun JsonElement.booleanOrNullSafe(): Boolean? = (this as? JsonPrimitive)?.let {
        it.booleanOrNull ?: when (it.contentOrNull?.lowercase()) {
            "true", "on", "enable", "enabled" -> true
            "false", "off", "disable", "disabled" -> false
            else -> null
        }
    }
}
