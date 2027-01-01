package com.cabintranslate.app.network

import com.cabintranslate.app.model.CabinConfig
import com.cabintranslate.app.model.CabinLanguages
import com.cabintranslate.app.model.SummaryResult
import com.cabintranslate.app.model.SummaryVocabItem
import com.cabintranslate.app.model.TranscriptItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

object CabinSummaryClient {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private const val GEMINI_MODEL = "gemini-3.5-flash-lite"

    /**
     * Validates a user's personal Gemini API Key directly against Google's v1beta API.
     * Never sends the key to Cabin Translate servers.
     */
    suspend fun verifyUserApiKey(apiKey: String): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        val clean = apiKey.trim()
        if (clean.isEmpty()) {
            return@withContext true to "Đang để trống — app sẽ dùng máy chủ mặc định."
        }
        try {
            val req = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/models/$GEMINI_MODEL")
                .addHeader("x-goog-api-key", clean)
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    true to "Key hợp lệ — sẵn sàng nối thẳng tới Google (không qua máy chủ trung gian)."
                } else {
                    false to "Key không hợp lệ hoặc bị hạn chế (HTTP ${resp.code}). Hãy kiểm tra lại mã AIza..."
                }
            }
        } catch (e: Exception) {
            false to "Không kết nối được tới Google: ${e.message ?: "network"}"
        }
    }

    suspend fun summarize(
        config: CabinConfig,
        entries: List<TranscriptItem>,
    ): SummaryResult = withContext(Dispatchers.IO) {
        if (config.hasUserApiKey) {
            return@withContext summarizeDirectlyWithByok(config, entries)
        }

        val entriesJson = JSONArray()
        for (item in entries.takeLast(300)) {
            entriesJson.put(
                JSONObject().apply {
                    put("source", item.sourceText)
                    put("target", item.targetText)
                }
            )
        }

        val payload = JSONObject().apply {
            put("entries", entriesJson)
            put("source_lang", config.sourceLang)
            put("target_lang", config.targetLang)
        }

        val request = Request.Builder()
            .url(config.buildSummarizeUrl())
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()

        httpClient.newCall(request).execute().use { resp ->
            val bodyStr = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val detail = try {
                    JSONObject(bodyStr).optString("detail", "")
                } catch (_: Exception) {
                    ""
                }
                throw RuntimeException(detail.ifBlank { "Lỗi máy chủ (${resp.code})" })
            }
            parseSummaryJson(JSONObject(bodyStr), entries.size, "backend")
        }
    }

    private fun summarizeDirectlyWithByok(
        config: CabinConfig,
        entries: List<TranscriptItem>,
    ): SummaryResult {
        val tgtName = CabinLanguages.findByCode(config.targetLang).shortName
        val transcript = entries.takeLast(200).joinToString("\n") { item ->
            val s = item.sourceText.trim().takeUnless { it.startsWith("(Audio") }.orEmpty()
            val t = item.targetText.trim()
            if (s.isNotEmpty() && t.isNotEmpty()) "- [$s] -> $t" else "- ${t.ifEmpty { s }}"
        }.take(12000)

        val prompt = """
            Hãy tóm tắt nội dung phụ đề video sau bằng $tgtName và trích xuất 3-6 từ vựng/thuật ngữ đáng chú ý.
            Trả về DUY NHẤT một JSON hợp lệ theo đúng mẫu:
            {"title":"Tiêu đề ngắn gọn","summary_points":["Ý chính 1","Ý chính 2","Ý chính 3"],"vocabulary":[{"term":"thuật ngữ","meaning":"nghĩa ngắn","note":"ghi chú ngữ cảnh"}]}

            Phụ đề:
            $transcript
        """.trimIndent()

        val reqJson = JSONObject().apply {
            put(
                "contents",
                JSONArray().put(
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", prompt))
                    )
                )
            )
            put(
                "generationConfig",
                JSONObject().apply {
                    put("responseMimeType", "application/json")
                    put("temperature", 0.2)
                }
            )
        }

        val request = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/$GEMINI_MODEL:generateContent")
            .addHeader("x-goog-api-key", config.userApiKey.trim())
            .post(reqJson.toString().toRequestBody(jsonMediaType))
            .build()

        httpClient.newCall(request).execute().use { resp ->
            val bodyStr = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw RuntimeException("API Key cá nhân không tóm tắt được (HTTP ${resp.code}).")
            }
            val root = JSONObject(bodyStr)
            val rawText = root
                .optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
                ?.optJSONObject(0)
                ?.optString("text", "")
                .orEmpty()
                .trim()
                .removePrefix("```json")
                .removePrefix("```")
                .removeSuffix("```")
                .trim()

            return parseSummaryJson(JSONObject(rawText), entries.size, "byok-google")
        }
    }

    private fun parseSummaryJson(obj: JSONObject, count: Int, defaultBackend: String): SummaryResult {
        val pointsArr = obj.optJSONArray("summary_points") ?: JSONArray()
        val points = ArrayList<String>(pointsArr.length())
        for (i in 0 until pointsArr.length()) {
            val p = pointsArr.optString(i, "").trim()
            if (p.isNotEmpty()) points.add(p)
        }

        val vocabArr = obj.optJSONArray("vocabulary") ?: JSONArray()
        val vocab = ArrayList<SummaryVocabItem>(vocabArr.length())
        for (i in 0 until vocabArr.length()) {
            val v = vocabArr.optJSONObject(i) ?: continue
            val term = v.optString("term", "").trim()
            val meaning = v.optString("meaning", "").trim()
            val note = v.optString("note", "").trim()
            if (term.isNotEmpty() && meaning.isNotEmpty()) {
                vocab.add(SummaryVocabItem(term, meaning, note))
            }
        }

        return SummaryResult(
            title = obj.optString("title", "Tóm tắt nội dung video"),
            summaryPoints = points,
            vocabulary = vocab,
            segmentCount = obj.optInt("segment_count", count),
            backend = obj.optString("backend", defaultBackend),
        )
    }
}
