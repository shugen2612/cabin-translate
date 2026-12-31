package com.cabintranslate.app.network

import com.cabintranslate.app.model.CabinConfig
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

    suspend fun summarize(
        config: CabinConfig,
        entries: List<TranscriptItem>,
    ): SummaryResult = withContext(Dispatchers.IO) {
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

            val obj = JSONObject(bodyStr)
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

            SummaryResult(
                title = obj.optString("title", "Tóm tắt nội dung video"),
                summaryPoints = points,
                vocabulary = vocab,
                segmentCount = obj.optInt("segment_count", entries.size),
                backend = obj.optString("backend", "gemini"),
            )
        }
    }
}
