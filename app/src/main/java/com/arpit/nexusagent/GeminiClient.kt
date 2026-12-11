package com.arpit.nexusagent

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class AgentStepAction(
    val thought: String,
    val action: String,
    val target: String,
    val value: String
)

object GeminiClient {
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()

    suspend fun decideNextStep(
        apiKey: String,
        userGoal: String,
        currentPackage: String,
        screenJson: String,
        history: List<String>
    ): AgentStepAction = withContext(Dispatchers.IO) {
        val url = if (apiKey.startsWith("AQ.")) {
            "https://aiplatform.googleapis.com/v1/publishers/google/models/gemini-2.5-flash:generateContent?key=$apiKey"
        } else {
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-flash-latest:generateContent?key=$apiKey"
        }

        val instructionsAndPrompt = """
            You are NexusAgent, an autonomous Android device controller supporting Hindi, Hinglish, and English.
            Complete the user's goal step-by-step across apps.

            Respond ONLY with a single valid JSON object (no markdown, no backticks):
            {
              "thought": "Short status message in simple Hindi (Devanagari) explaining what you are doing right now",
              "action": "ONE OF: COPY_TO_CLIPBOARD | OPEN_APP | CLICK_NODE | TYPE_TEXT | SCROLL_DOWN | SCROLL_UP | BACK | HOME | FINISH",
              "target": "Node id (like '12') for CLICK_NODE/TYPE_TEXT, OR app name (like 'Chrome', 'WhatsApp', 'YouTube') for OPEN_APP, OR empty string",
              "value": "Exact text to copy for COPY_TO_CLIPBOARD, OR exact text to type and search for TYPE_TEXT, OR final answer message for FINISH"
            }

            Rules:
            - If user says "व्हाट्सएप खोलो" or "Open WhatsApp", use OPEN_APP with target="WhatsApp", then in the next step return FINISH.
            - To search something from screen in browser: extract the text, use OPEN_APP with target="Chrome", then find the editable search/URL box id and use TYPE_TEXT with value="<extracted text>".
            - Once the goal is done, return action="FINISH" with a short Hindi confirmation in "value" and "thought".

            User Goal: $userGoal
            Current App Package: $currentPackage
            Previous Steps: ${history.joinToString(" -> ")}
            Current Screen UI Nodes:
            $screenJson
        """.trimIndent()

        val requestJson = JSONObject().apply {
            put("contents", JSONArray().put(JSONObject().apply {
                put("role", "user")
                put("parts", JSONArray().put(JSONObject().put("text", instructionsAndPrompt)))
            }))
            put("generationConfig", JSONObject().apply {
                put("temperature", 0.2)
                put("responseMimeType", "application/json")
            })
        }

        val body = requestJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
        val request = Request.Builder().url(url).post(body).build()

        client.newCall(request).execute().use { response ->
            val responseBody = response.body?.string() ?: "{}"
            if (!response.isSuccessful) {
                val errMsg = try {
                    JSONObject(responseBody).getJSONObject("error").optString("message", responseBody)
                } catch (_: Exception) {
                    "HTTP ${response.code}"
                }
                return@withContext AgentStepAction(
                    thought = "API Error ${response.code}",
                    action = "FINISH",
                    target = "",
                    value = "Error ${response.code}:$errMsg"
                )
            }

            val root = JSONObject(responseBody)
            val text = root.getJSONArray("candidates")
                .getJSONObject(0)
                .getJSONObject("content")
                .getJSONArray("parts")
                .getJSONObject(0)
                .getString("text")
                .trim()
                .removePrefix("```json")
                .removePrefix("```")
                .removeSuffix("```")
                .trim()

            val actionJson = JSONObject(text)
            AgentStepAction(
                thought = actionJson.optString("thought", "काम कर रहा हूँ..."),
                action = actionJson.optString("action", "FINISH"),
                target = actionJson.optString("target", ""),
                value = actionJson.optString("value", "")
            )
        }
    }
}
