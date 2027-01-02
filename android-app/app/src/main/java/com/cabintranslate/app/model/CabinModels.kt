package com.cabintranslate.app.model

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

const val DEFAULT_CLOUD_SERVER = "https://cabin-translate.onrender.com"

data class CabinConfig(
    val serverHost: String = DEFAULT_CLOUD_SERVER,
    val mode: String = "live_e2e", // "live_e2e" (Gemini 4 Live Translate expressive) | "cascaded" (3-stage fallback)
    val sourceLang: String = "auto",
    val targetLang: String = "vi",
    val domain: String = "general",
    val voice: String = "live:clone",
    val baseSpeed: Float = 1.15f,
    val adaptivePacingEnabled: Boolean = true,
    val showOverlay: Boolean = true,
    val showTelemetry: Boolean = false,
    val themeMode: String = "light", // "light" | "dark"
    val glossary: String = "",
    val directEdgeEnabled: Boolean = true,
    val speakerMode: String = "auto", // "auto" | "multi_speaker" | "single_voice"
    val partnerLang: String = "en",
    val userApiKey: String = "",
) {
    val hasUserApiKey: Boolean
        get() = userApiKey.trim().isNotEmpty()
    private fun baseHttpUrl(): String {
        val raw = serverHost.trim().trimEnd('/')
        val secure = raw.startsWith("https://", ignoreCase = true) || raw.startsWith("wss://", ignoreCase = true)
        val clean = raw
            .removePrefix("http://")
            .removePrefix("https://")
            .removePrefix("ws://")
            .removePrefix("wss://")
            .removeSuffix("/ws/cabin")
            .trimEnd('/')
        val scheme = if (secure) "https" else "http"
        return "$scheme://$clean"
    }

    fun buildWebSocketUrl(): String {
        val raw = serverHost.trim().trimEnd('/')
        val secure = raw.startsWith("https://", ignoreCase = true) || raw.startsWith("wss://", ignoreCase = true)
        val clean = raw
            .removePrefix("http://")
            .removePrefix("https://")
            .removePrefix("ws://")
            .removePrefix("wss://")
            .removeSuffix("/ws/cabin")
            .trimEnd('/')
        val scheme = if (secure) "wss" else "ws"
        return "$scheme://$clean/ws/cabin"
    }

    fun buildHealthUrl(): String = "${baseHttpUrl()}/health"

    fun buildSummarizeUrl(): String = "${baseHttpUrl()}/api/summarize"

    fun buildEphemeralTokenUrl(): String = "${baseHttpUrl()}/api/ephemeral-token"

    fun buildPrivacyUrl(): String = "${baseHttpUrl()}/privacy"
}

data class TranscriptItem(
    val timeLabel: String,
    val sourceText: String,
    val targetText: String,
)

data class SummaryVocabItem(
    val term: String,
    val meaning: String,
    val note: String = "",
)

data class SummaryResult(
    val title: String,
    val summaryPoints: List<String>,
    val vocabulary: List<SummaryVocabItem>,
    val segmentCount: Int,
    val backend: String,
)

data class CabinSegment(
    val segmentId: Int,
    val sourceLang: String,
    val targetLang: String,
    val sourceText: String,
    val targetText: String,
    val audioB64: String,
    val audioMime: String,
    val pacingModeUsed: String,
    val translatorBackend: String,
    val ttsVoiceUsed: String,
    val asrMs: Double,
    val translateMs: Double,
    val ttsMs: Double,
    val totalMs: Double,
)

data class CabinUiState(
    val isRunning: Boolean = false,
    val isPaused: Boolean = false,
    val isConnected: Boolean = false,
    val isMuted: Boolean = false,
    val isOverlayVisible: Boolean = false,
    val activeMode: String = "live_e2e",
    val activeSourceLang: String = "auto",
    val activeTargetLang: String = "vi",
    val statusText: String = "Sẵn sàng dịch video trực tiếp.",
    val warningText: String = "",
    val vuLevel: Int = 0,
    val queueDurationSec: Float = 0f,
    val playbackSpeed: Float = 1.0f,
    val pacingMode: String = "normal",
    val lastSourceText: String = "",
    val lastTargetText: String = "",
    val lastAsrMs: Double = 0.0,
    val lastTranslateMs: Double = 0.0,
    val lastTtsMs: Double = 0.0,
    val lastTotalMs: Double = 0.0,
    val lastVoiceUsed: String = "",
    val segmentCount: Int = 0,
)

object CabinStateBus {
    private val _state = MutableStateFlow(CabinUiState())
    val state: StateFlow<CabinUiState> = _state.asStateFlow()

    fun update(transform: (CabinUiState) -> CabinUiState) {
        _state.update(transform)
    }

    fun resetSession() {
        _state.value = CabinUiState(statusText = "Đã dừng Dịch Cabin.")
    }
}

object CabinPrefs {
    private const val PREF_NAME = "cabin_translate_prefs"

    fun load(context: Context): CabinConfig {
        val sp = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        return CabinConfig(
            // Always connect to the built-in 24/7 Cloud Backend (zero user configuration required)
            serverHost = DEFAULT_CLOUD_SERVER,
            mode = sp.getString("mode", "live_e2e") ?: "live_e2e",
            sourceLang = "auto",
            targetLang = sp.getString("targetLang", "vi") ?: "vi",
            domain = sp.getString("domain", "general") ?: "general",
            voice = sp.getString("voice", "live:clone") ?: "live:clone",
            baseSpeed = sp.getFloat("baseSpeed", 1.15f).coerceIn(0.90f, 1.50f),
            adaptivePacingEnabled = sp.getBoolean("adaptivePacingEnabled", true),
            showOverlay = sp.getBoolean("showOverlay", true),
            showTelemetry = sp.getBoolean("showTelemetry", false),
            themeMode = sp.getString("themeMode", "light") ?: "light",
            glossary = sp.getString("glossary", "") ?: "",
            directEdgeEnabled = sp.getBoolean("directEdgeEnabled", true),
            speakerMode = sp.getString("speakerMode", "auto") ?: "auto",
            partnerLang = sp.getString("partnerLang", "en") ?: "en",
            userApiKey = sp.getString("userApiKey", "") ?: "",
        )
    }

    fun save(context: Context, config: CabinConfig) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putString("mode", config.mode)
            .putString("sourceLang", config.sourceLang)
            .putString("targetLang", config.targetLang)
            .putString("domain", config.domain)
            .putString("voice", config.voice)
            .putFloat("baseSpeed", config.baseSpeed)
            .putBoolean("adaptivePacingEnabled", config.adaptivePacingEnabled)
            .putBoolean("showOverlay", config.showOverlay)
            .putBoolean("showTelemetry", config.showTelemetry)
            .putString("themeMode", config.themeMode)
            .putString("glossary", config.glossary.trim().take(600))
            .putBoolean("directEdgeEnabled", config.directEdgeEnabled)
            .putString("speakerMode", config.speakerMode)
            .putString("partnerLang", config.partnerLang)
            .putString("userApiKey", config.userApiKey.trim())
            .apply()
    }
}

object CabinHistoryStore {
    private const val FILE_NAME = "cabin_transcript_history.json"
    private const val MAX_ITEMS = 3000

    private val lock = Any()
    private var loaded = false
    private val _items = MutableStateFlow<List<TranscriptItem>>(emptyList())
    val items: StateFlow<List<TranscriptItem>> = _items.asStateFlow()

    fun loadIfNeeded(context: Context) {
        synchronized(lock) {
            if (loaded) return
            loaded = true
            try {
                val file = File(context.applicationContext.filesDir, FILE_NAME)
                if (!file.isFile) return
                val arr = JSONArray(file.readText(Charsets.UTF_8))
                val parsed = ArrayList<TranscriptItem>(arr.length())
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val tgt = obj.optString("target", "").trim()
                    val src = obj.optString("source", "").trim()
                    if (tgt.isNotEmpty() || src.isNotEmpty()) {
                        parsed.add(
                            TranscriptItem(
                                timeLabel = obj.optString("time", ""),
                                sourceText = src,
                                targetText = tgt,
                            )
                        )
                    }
                }
                _items.value = parsed.takeLast(MAX_ITEMS)
            } catch (_: Exception) {
            }
        }
    }

    fun append(context: Context, sourceText: String, targetText: String) {
        val cleanSrc = sourceText.trim()
        val cleanTgt = targetText.trim()
        if (cleanSrc.isEmpty() && cleanTgt.isEmpty()) return
        loadIfNeeded(context)
        val timeStr = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        val entry = TranscriptItem(timeStr, cleanSrc, cleanTgt)
        val updated: List<TranscriptItem>
        synchronized(lock) {
            val cur = _items.value
            val last = cur.lastOrNull()
            if (last != null && last.targetText == cleanTgt && last.sourceText == cleanSrc) {
                return
            }
            updated = (cur + entry).takeLast(MAX_ITEMS)
            _items.value = updated
            persistLocked(context, updated)
        }
    }

    fun clear(context: Context) {
        synchronized(lock) {
            loaded = true
            _items.value = emptyList()
            try {
                File(context.applicationContext.filesDir, FILE_NAME).delete()
            } catch (_: Exception) {
            }
        }
    }

    private fun persistLocked(context: Context, list: List<TranscriptItem>) {
        try {
            val arr = JSONArray()
            for (item in list) {
                arr.put(
                    JSONObject().apply {
                        put("time", item.timeLabel)
                        put("source", item.sourceText)
                        put("target", item.targetText)
                    }
                )
            }
            File(context.applicationContext.filesDir, FILE_NAME)
                .writeText(arr.toString(), Charsets.UTF_8)
        } catch (_: Exception) {
        }
    }
}
