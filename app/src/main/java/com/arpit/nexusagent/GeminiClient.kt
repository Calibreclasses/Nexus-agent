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
        val url = "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=$apiKey"

        val systemInstruction = """
            You are NexusAgent, an autonomous Android device controller supporting Hindi, Hinglish, and English.
            Your job is to complete the user's goal step-by-step across apps.
            You will receive:
            1. User Goal (e.g. "स्क्रीन पर जो लिखा है कॉपी करके Chrome में सर्च करो")
            2. Current Foreground App Package
            3. History of previous actions taken
            4. Current Screen UI Elements JSON (each item has id, text, desc, clickable, editable, bounds)

            Respond ONLY with a single valid JSON object (no markdown, no backticks) in this exact schema:
            {
              "thought": "Short status message in simple Hindi (Devanagari) explaining what you are doing right now",
              "action": "ONE OF: COPY_TO_CLIPBOARD | OPEN_APP | CLICK_NODE | TYPE_TEXT | SCROLL_DOWN | SCROLL_UP | BACK | HOME | FINISH",
              "target": "Node id (as string like '12') for CLICK_NODE/TYPE_TEXT, OR app name (like 'Chrome', 'WhatsApp', 'YouTube') for OPEN_APP, OR empty string",
              "value": "Exact text to copy for COPY_TO_CLIPBOARD, OR exact text to type and search for TYPE_TEXT, OR final answer message for FINISH"
            }

            Rules:
            - To search something from screen in browser: First extract the relevant text and use COPY_TO_CLIPBOARD (or directly remember it), then use OPEN_APP with target="Chrome", then in next step find the editable search/URL box id on Chrome and use TYPE_TEXT with value="<extracted text>" (TYPE_TEXT automatically submits search).
            - Never repeat the exact same failed step twice.
            - Once the goal is done (or if user just asked a question about screen text), return action="FINISH" with the answer in "value" and "thought".
        """.trimIndent()

        val promptText = """
            User Goal: $userGoal
            Current App Package: $currentPackage
            Previous Steps: ${history.joinToString(" -> ")}
            Current Screen UI Nodes:
            $screenJson
        """.trimIndent()

        val requestJson = JSONObject().apply {
            put("systemInstruction", JSONObject().apply {
                put("parts", JSONArray().put(JSONObject().put("text", systemInstruction)))
            })
            put("contents", JSONArray().put(JSONObject().apply {
                put("parts", JSONArray().put(JSONObject().put("text", promptText)))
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
                return@withContext AgentStepAction(
                    thought = "API त्रुटि: ${response.code}",
                    action = "FINISH",
                    target = "",
                    value = "API Error ${response.code}: Check your Gemini API Key."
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
