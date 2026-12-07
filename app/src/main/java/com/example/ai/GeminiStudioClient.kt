package com.example.ai

import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

class GeminiApiException(
  val httpCode: Int,
  override val message: String,
) : IOException(message)

data class GeminiTurn(
  val role: String,
  val text: String,
)

class GeminiStudioClient {

  private val client = OkHttpClient.Builder()
    .connectTimeout(20, TimeUnit.SECONDS)
    .readTimeout(60, TimeUnit.SECONDS)
    .writeTimeout(20, TimeUnit.SECONDS)
    .build()

  fun streamGenerateContent(
    apiKey: String,
    modelId: String,
    systemInstruction: String,
    turns: List<GeminiTurn>,
  ): Flow<String> = flow {
    val cleanKey = apiKey.trim()
    if (cleanKey.isEmpty()) {
      throw GeminiApiException(401, "No Google AI Studio API key configured.")
    }

    val payload = buildRequestJson(
      modelId = modelId,
      systemInstruction = systemInstruction,
      turns = turns,
    )

    val url =
      "https://generativelanguage.googleapis.com/v1beta/models/${modelId.trim()}:streamGenerateContent?alt=sse"

    val request = Request.Builder()
      .url(url)
      .addHeader("Content-Type", "application/json")
      .addHeader("x-goog-api-key", cleanKey)
      .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
      .build()

    val call = client.newCall(request)
    val response = call.execute()

    response.use { resp ->
      if (!resp.isSuccessful) {
        val rawErr = resp.body?.string().orEmpty()
        val parsedMsg = extractErrorMessage(resp.code, rawErr)
        throw GeminiApiException(resp.code, parsedMsg)
      }

      val body = resp.body ?: throw GeminiApiException(500, "Empty response body from Gemini API.")
      val reader = BufferedReader(InputStreamReader(body.byteStream(), Charsets.UTF_8))

      while (true) {
        currentCoroutineContext().ensureActive()
        val line = reader.readLine() ?: break
        if (!line.startsWith("data:")) continue

        val jsonPart = line.removePrefix("data:").trim()
        if (jsonPart.isEmpty() || jsonPart == "[DONE]") continue

        val chunkText = extractCandidateText(jsonPart)
        if (!chunkText.isNullOrEmpty()) {
          emit(chunkText)
        }
      }
    }
  }.flowOn(Dispatchers.IO)

  private fun buildRequestJson(
    modelId: String,
    systemInstruction: String,
    turns: List<GeminiTurn>,
  ): JSONObject {
    val contentsArray = JSONArray()
    turns.forEach { turn ->
      val partsArray = JSONArray().apply {
        put(JSONObject().put("text", turn.text))
      }
      contentsArray.put(
        JSONObject()
          .put("role", turn.role)
          .put("parts", partsArray)
      )
    }

    val sysParts = JSONArray().apply {
      put(JSONObject().put("text", systemInstruction))
    }

    val thinkingLevel = if (modelId.trim() == "gemini-3.5-flash-lite") "minimal" else "low"
    val generationConfig = JSONObject()
      .put("temperature", 0.85)
      .put("topP", 0.95)
      .put("maxOutputTokens", 2048)
      .put("thinkingConfig", JSONObject().put("thinkingLevel", thinkingLevel))

    return JSONObject()
      .put("system_instruction", JSONObject().put("parts", sysParts))
      .put("contents", contentsArray)
      .put("generationConfig", generationConfig)
  }

  private fun extractCandidateText(jsonString: String): String? {
    return try {
      val root = JSONObject(jsonString)
      val candidates = root.optJSONArray("candidates") ?: return null
      if (candidates.length() == 0) return null
      val content = candidates.getJSONObject(0).optJSONObject("content") ?: return null
      val parts = content.optJSONArray("parts") ?: return null
      val sb = StringBuilder()
      for (i in 0 until parts.length()) {
        val text = parts.getJSONObject(i).optString("text", "")
        if (text.isNotEmpty()) sb.append(text)
      }
      sb.toString()
    } catch (_: Exception) {
      null
    }
  }

  private fun extractErrorMessage(code: Int, rawBody: String): String {
    val apiMessage = try {
      JSONObject(rawBody).optJSONObject("error")?.optString("message").orEmpty()
    } catch (_: Exception) {
      ""
    }
    return when (code) {
      400 -> apiMessage.ifBlank { "Invalid request or API key format. Check your Google AI Studio key." }
      401, 403 -> apiMessage.ifBlank { "API key rejected ($code). Verify your Google AI Studio API key." }
      429 -> "Rate limit reached for this Google AI Studio key (429). Wait a moment, switch to Flash-Lite, or use another account's key."
      else -> apiMessage.ifBlank { "Gemini API error ($code). Please try again." }
    }
  }
}
