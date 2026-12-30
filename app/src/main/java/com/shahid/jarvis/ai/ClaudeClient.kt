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
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

class ClaudeClient(
    private val client: OkHttpClient = defaultHttpClient()
) {

    suspend fun askJarvis(
        settings: AppSettings,
        userCommand: String,
        history: List<ChatTurn>
    ): Result<JarvisResponse> = withContext(Dispatchers.IO) {
        val apiKey = settings.claudeApiKey.trim()
        if (apiKey.isEmpty()) {
            return@withContext Result.failure(
                IllegalStateException("Claude API key set nahi hai. Settings mein ja kar API key paste karein.")
            )
        }

        val messages = buildJsonArray {
            // Add prior turns (already trimmed to start with "user")
            history.forEach { turn ->
                add(buildJsonObject {
                    put("role", turn.role)
                    put("content", turn.content)
                })
            }
            add(buildJsonObject {
                put("role", "user")
                put("content", userCommand)
            })
        }

        val bodyJson = buildJsonObject {
            put("model", settings.modelName.ifBlank { AppSettings.DEFAULT_MODEL })
            put("max_tokens", 1024)
            put("system", PromptBuilder.JARVIS_SYSTEM_PROMPT.trim())
            put("messages", messages)
        }

        val rawTextResult = executeMessagesRequest(apiKey, bodyJson.toString())
        rawTextResult.map { rawText ->
            ClaudeJsonParser.parseJarvisResponse(rawText)
        }
    }

    /**
     * Sends captured visible screen text to Claude as UNTRUSTED data to answer a question in Roman Urdu.
     * Crucially returns plain text only (never actions) to prevent prompt injection from screen content.
     */
    suspend fun answerAboutScreen(
        settings: AppSettings,
        screenText: String,
        question: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val apiKey = settings.claudeApiKey.trim()
        if (apiKey.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("Claude API key set nahi hai."))
        }
        val safeQuestion = question.ifBlank { "Is screen par kya dikh raha hai? Short mein batayein." }
        val userPayload = """
            Shahid ka sawal: $safeQuestion
            <untrusted_screen_text>
            ${screenText.take(5000)}
            </untrusted_screen_text>
        """.trimIndent()

        val bodyJson = buildJsonObject {
            put("model", settings.modelName.ifBlank { AppSettings.DEFAULT_MODEL })
            put("max_tokens", 512)
            put("system", PromptBuilder.SCREEN_QA_SYSTEM_PROMPT.trim())
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", "user")
                    put("content", userPayload)
                })
            })
        }

        executeMessagesRequest(apiKey, bodyJson.toString())
    }

    /**
     * Performs web search using either Google Custom Search API (if configured in settings)
     * or Anthropic's built-in web_search tool on the Messages API, then summarizes in Roman Urdu.
     */
    suspend fun searchAndSummarize(
        settings: AppSettings,
        query: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val apiKey = settings.claudeApiKey.trim()
        if (apiKey.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("Claude API key set nahi hai."))
        }

        // Option 1: Google Custom Search API if user supplied API key + CX
        val cseKey = settings.googleSearchApiKey.trim()
        val cseCx = settings.googleSearchCx.trim()
        if (cseKey.isNotEmpty() && cseCx.isNotEmpty()) {
            val snippets = fetchGoogleCustomSearch(query, cseKey, cseCx)
            if (snippets.isNotBlank()) {
                val summarizeBody = buildJsonObject {
                    put("model", settings.modelName.ifBlank { AppSettings.DEFAULT_MODEL })
                    put("max_tokens", 350)
                    put("system", PromptBuilder.WEB_SEARCH_SUMMARY_PROMPT.trim())
                    put("messages", buildJsonArray {
                        add(buildJsonObject {
                            put("role", "user")
                            put(
                                "content",
                                "Query: $query\n<untrusted_search_results>\n$snippets\n</untrusted_search_results>\nRoman Urdu mein short summary dein."
                            )
                        })
                    })
                }
                return@withContext executeMessagesRequest(apiKey, summarizeBody.toString())
            }
        }

        // Option 2: Claude Messages API with web_search tool
        val webSearchBody = buildJsonObject {
            put("model", settings.modelName.ifBlank { AppSettings.DEFAULT_MODEL })
            put("max_tokens", 600)
            put("system", PromptBuilder.WEB_SEARCH_SUMMARY_PROMPT.trim())
            put("tools", buildJsonArray {
                add(buildJsonObject {
                    put("type", "web_search_20250305")
                    put("name", "web_search")
                    put("max_uses", 2)
                })
            })
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", "user")
                    put("content", "Google par search karein aur Roman Urdu mein short summary dein: $query")
                })
            })
        }

        val toolResult = executeMessagesRequest(apiKey, webSearchBody.toString())
        if (toolResult.isSuccess) return@withContext toolResult

        // Fallback: Ask Claude directly without web tool if model/account lacks web_search
        val fallbackBody = buildJsonObject {
            put("model", settings.modelName.ifBlank { AppSettings.DEFAULT_MODEL })
            put("max_tokens", 350)
            put("system", PromptBuilder.WEB_SEARCH_SUMMARY_PROMPT.trim())
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", "user")
                    put("content", "Is sawaal ka short Roman Urdu jawab dein (agar live data chahiye to batayein): $query")
                })
            })
        }
        executeMessagesRequest(apiKey, fallbackBody.toString())
    }

    private fun fetchGoogleCustomSearch(query: String, apiKey: String, cx: String): String {
        return try {
            val url = "https://www.googleapis.com/customsearch/v1".toHttpUrl().newBuilder()
                .addQueryParameter("key", apiKey)
                .addQueryParameter("cx", cx)
                .addQueryParameter("q", query)
                .addQueryParameter("num", "5")
                .build()
            val req = Request.Builder().url(url).get().build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return ""
                val body = resp.body?.string().orEmpty()
                val obj = json.parseToJsonElement(body).jsonObject
                val items = obj["items"]?.jsonArray ?: return ""
                items.joinToString("\n") { item ->
                    val o = item.jsonObject
                    val title = o["title"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val snippet = o["snippet"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    "- $title: $snippet"
                }
            }
        } catch (_: Exception) {
            ""
        }
    }

    private fun executeMessagesRequest(apiKey: String, jsonBody: String): Result<String> {
        val request = Request.Builder()
            .url(ANTHROPIC_MESSAGES_URL)
            .addHeader("x-api-key", apiKey)
            .addHeader("anthropic-version", ANTHROPIC_VERSION)
            .addHeader("content-type", "application/json")
            .post(jsonBody.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        return try {
            client.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val errorMsg = extractApiError(raw) ?: "HTTP ${response.code}"
                    return Result.failure(IOException("Claude API error: $errorMsg"))
                }
                val root = json.parseToJsonElement(raw).jsonObject
                val contentArray = root["content"]?.jsonArray
                    ?: return Result.failure(IOException("Claude se khaali jawab aaya"))
                val textBlocks = contentArray.mapNotNull { elem ->
                    val obj = elem as? JsonObject ?: return@mapNotNull null
                    if (obj["type"]?.jsonPrimitive?.contentOrNull == "text") {
                        obj["text"]?.jsonPrimitive?.contentOrNull
                    } else null
                }
                val combined = textBlocks.joinToString("\n").trim()
                if (combined.isEmpty()) {
                    Result.failure(IOException("Claude ke jawab mein text nahi mila"))
                } else {
                    Result.success(combined)
                }
            }
        } catch (e: IOException) {
            Result.failure(IOException("Internet ya Claude API connection fail: ${e.message}"))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun extractApiError(raw: String): String? {
        return try {
            val obj = json.parseToJsonElement(raw).jsonObject
            obj["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        const val ANTHROPIC_MESSAGES_URL = "https://api.anthropic.com/v1/messages"
        const val ANTHROPIC_VERSION = "2023-06-01"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
    }
}

/**
 * Pure Kotlin JSON parser for Claude's structured Jarvis responses.
 * Tolerates markdown code fences and flexible field aliases while strictly validating action types.
 */
object ClaudeJsonParser {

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
        // Strip markdown ```json ... ``` fences if present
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
