package com.cabintranslate.app.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.ListView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import com.cabintranslate.app.R
import com.cabintranslate.app.audio.PcmStreamPlayer
import com.cabintranslate.app.databinding.ActivityMeetingTwoWayBinding
import com.cabintranslate.app.model.CabinConfig
import com.cabintranslate.app.model.CabinHistoryStore
import com.cabintranslate.app.model.CabinLanguage
import com.cabintranslate.app.model.CabinLanguages
import com.cabintranslate.app.model.CabinPrefs
import com.cabintranslate.app.network.CabinWebSocketClient
import com.cabintranslate.app.network.DirectGeminiLiveClient
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlin.concurrent.thread
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Tier 2 Bi-Directional 2-Way Live Interpreter Screen (Meetings / Interviews / Travel):
 * - Turn 1 ("Nghe đối phương"): captures partner's voice via mic -> speaks your native language.
 * - Turn 2 ("Bạn nói"): captures your voice -> speaks partner's language aloud (78 languages).
 * - Uses Tier 3 Direct-to-Edge Ephemeral Token first, with seamless Cloud Relay fallback.
 */
class MeetingTwoWayActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMeetingTwoWayBinding

    private var myLang: String = "vi"
    private var partnerLang: String = "en"
    private var activeDirection: String? = null // null | "listen" | "speak"
    private var pendingDirection: String? = null

    private var pcmPlayer: PcmStreamPlayer? = null
    private var directClient: DirectGeminiLiveClient? = null
    private var relayClient: CabinWebSocketClient? = null

    @Volatile
    private var micRunning = false
    private var micRecord: AudioRecord? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var micThread: Thread? = null

    private val conversationLines = ArrayList<String>()

    private val micPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            pendingDirection?.let { startTurn(it) }
        } else {
            Toast.makeText(this, "Cần quyền Micro để dùng Dịch giao tiếp 2 chiều!", Toast.LENGTH_LONG).show()
        }
        pendingDirection = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val cfg = CabinPrefs.load(this)
        AppCompatDelegate.setDefaultNightMode(
            if (cfg.themeMode == "light") AppCompatDelegate.MODE_NIGHT_NO else AppCompatDelegate.MODE_NIGHT_YES
        )
        super.onCreate(savedInstanceState)
        binding = ActivityMeetingTwoWayBinding.inflate(layoutInflater)
        setContentView(binding.root)

        myLang = CabinLanguages.normalizeCode(cfg.targetLang)
        partnerLang = CabinLanguages.normalizeCode(cfg.partnerLang)
        refreshLangLabels()

        binding.btnTwoWayBack.setOnClickListener { finish() }

        binding.btnTwoWayMyLang.setOnClickListener {
            openLangPicker("Ngôn ngữ của bạn") { code ->
                myLang = code
                val cur = CabinPrefs.load(this)
                CabinPrefs.save(this, cur.copy(targetLang = code))
                refreshLangLabels()
                if (activeDirection == "listen") startTurn("listen")
            }
        }

        binding.btnTwoWayPartnerLang.setOnClickListener {
            openLangPicker("Ngôn ngữ đối phương") { code ->
                partnerLang = code
                val cur = CabinPrefs.load(this)
                CabinPrefs.save(this, cur.copy(partnerLang = code))
                refreshLangLabels()
                if (activeDirection == "speak") startTurn("speak")
            }
        }

        binding.btnListenPartner.setOnClickListener {
            if (activeDirection == "listen") stopTurn() else ensureMicAndStart("listen")
        }

        binding.btnSpeakToPartner.setOnClickListener {
            if (activeDirection == "speak") stopTurn() else ensureMicAndStart("speak")
        }
    }

    private fun refreshLangLabels() {
        val myObj = CabinLanguages.findByCode(myLang)
        val partnerObj = CabinLanguages.findByCode(partnerLang)
        binding.tvTwoWayMyLang.text = myObj.label
        binding.tvTwoWayPartnerLang.text = partnerObj.label
        updateButtonsUi()
    }

    private fun updateButtonsUi() {
        val myShort = CabinLanguages.shortBadge(myLang)
        val partnerShort = CabinLanguages.shortBadge(partnerLang)
        val red = ColorStateList.valueOf(ContextCompat.getColor(this, R.color.accent_red))
        val blue = ColorStateList.valueOf(ContextCompat.getColor(this, R.color.accent_blue))
        val green = ColorStateList.valueOf(ContextCompat.getColor(this, R.color.accent_green))

        if (activeDirection == "listen") {
            binding.btnListenPartner.text = "⏹ Dừng nghe đối phương"
            binding.btnListenPartner.backgroundTintList = red
        } else {
            binding.btnListenPartner.text = "👂 Nghe đối phương → dịch sang $myShort"
            binding.btnListenPartner.backgroundTintList = blue
        }

        if (activeDirection == "speak") {
            binding.btnSpeakToPartner.text = "⏹ Dừng nói"
            binding.btnSpeakToPartner.backgroundTintList = red
        } else {
            binding.btnSpeakToPartner.text = "🗣️ Bạn nói → dịch sang $partnerShort"
            binding.btnSpeakToPartner.backgroundTintList = green
        }
    }

    private fun openLangPicker(title: String, onPicked: (String) -> Unit) {
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_language_picker, null)
        val etSearch = view.findViewById<EditText>(R.id.etLangSearch)
        val lv = view.findViewById<ListView>(R.id.lvLanguages)

        var filtered: List<CabinLanguage> = CabinLanguages.ALL
        val adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, filtered.map { it.label }.toMutableList())
        lv.adapter = adapter

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("🌐 $title (78 ngôn ngữ)")
            .setView(view)
            .setNegativeButton("Đóng", null)
            .create()

        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val q = CabinLanguage.normalizeForSearch(s?.toString().orEmpty().trim())
                filtered = if (q.isEmpty()) CabinLanguages.ALL else CabinLanguages.ALL.filter { it.searchKey.contains(q) }
                adapter.clear()
                adapter.addAll(filtered.map { it.label })
                adapter.notifyDataSetChanged()
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        lv.setOnItemClickListener { _, _, pos, _ ->
            filtered.getOrNull(pos)?.let {
                onPicked(it.code)
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun ensureMicAndStart(direction: String) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            pendingDirection = direction
            micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        startTurn(direction)
    }

    private fun appendTurnLog(prefix: String, src: String, tgt: String) {
        val line = buildString {
            append(prefix).append("\n")
            if (src.isNotBlank() && !src.startsWith("(Audio")) {
                append("  Gốc: ").append(src).append("\n")
            }
            append("  Dịch: ").append(tgt)
        }
        conversationLines.add(line)
        runOnUiThread {
            binding.tvTwoWayLog.text = conversationLines.joinToString("\n\n")
            binding.svTwoWayLog.post { binding.svTwoWayLog.fullScroll(android.view.View.FOCUS_DOWN) }
        }
    }

    private fun startTurn(direction: String) {
        stopTurn()
        activeDirection = direction
        updateButtonsUi()

        val saved = CabinPrefs.load(this)
        val outLang = if (direction == "listen") myLang else partnerLang
        val turnCfg: CabinConfig = saved.copy(
            mode = "live_e2e",
            sourceLang = "auto",
            targetLang = outLang,
        )
        val prefix = if (direction == "listen") "👤 Đối phương → Bạn" else "🗣️ Bạn → Đối phương"
        binding.tvTwoWayStatus.text = "● Đang kết nối (${if (turnCfg.directEdgeEnabled) "Google Edge" else "Cloud Relay"})..."

        val player = PcmStreamPlayer(this)
        player.adaptivePacingEnabled = saved.adaptivePacingEnabled
        pcmPlayer = player

        if (turnCfg.directEdgeEnabled) {
            val dc = DirectGeminiLiveClient(
                onConnected = {
                    runOnUiThread {
                        binding.tvTwoWayStatus.text = "⚡ Đang dịch 2 chiều qua Google Edge → ${CabinLanguages.shortBadge(outLang)}"
                    }
                    startMicCapture(useDirect = true)
                },
                onLiveAudio = { b64, _, _ -> player.enqueuePcmBase64(b64) },
                onLiveTranscript = { seg ->
                    CabinHistoryStore.append(this, seg.sourceText, seg.targetText)
                    appendTurnLog(prefix, seg.sourceText, seg.targetText)
                },
                onFallbackToRelay = {
                    if (activeDirection == direction) {
                        connectViaRelay(turnCfg, player, prefix, outLang)
                    }
                },
                onDisconnected = { reason ->
                    runOnUiThread { binding.tvTwoWayStatus.text = "● $reason" }
                },
            )
            directClient = dc
            dc.connect(turnCfg)
        } else {
            connectViaRelay(turnCfg, player, prefix, outLang)
        }
    }

    private fun connectViaRelay(cfg: CabinConfig, player: PcmStreamPlayer, prefix: String, outLang: String) {
        directClient?.disconnect()
        directClient = null
        val rc = CabinWebSocketClient(
            onConnected = {
                runOnUiThread {
                    binding.tvTwoWayStatus.text = "🟢 Đang dịch 2 chiều qua Cloud Relay → ${CabinLanguages.shortBadge(outLang)}"
                }
                startMicCapture(useDirect = false)
            },
            onSegment = { seg ->
                CabinHistoryStore.append(this, seg.sourceText, seg.targetText)
                appendTurnLog(prefix, seg.sourceText, seg.targetText)
            },
            onLiveAudio = { b64, _, _ -> player.enqueuePcmBase64(b64) },
            onLiveTranscript = { seg ->
                CabinHistoryStore.append(this, seg.sourceText, seg.targetText)
                appendTurnLog(prefix, seg.sourceText, seg.targetText)
            },
            onWarning = { _, msg ->
                runOnUiThread { binding.tvTwoWayStatus.text = "⚠️ $msg" }
            },
            onDisconnected = { reason ->
                runOnUiThread { binding.tvTwoWayStatus.text = "● $reason" }
            },
        )
        relayClient = rc
        rc.connect(cfg)
    }

    @SuppressLint("MissingPermission")
    private fun startMicCapture(useDirect: Boolean) {
        stopMicCapture()
        val sampleRate = 16000
        val chunkBytes = 3200 // 100ms PCM16 mono
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(chunkBytes * 2)

        val record = AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuf * 2,
        )
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            runOnUiThread {
                Toast.makeText(this, "Không thể mở Micro trên thiết bị này.", Toast.LENGTH_SHORT).show()
                stopTurn()
            }
            return
        }

        try {
            if (AcousticEchoCanceler.isAvailable()) {
                echoCanceler = AcousticEchoCanceler.create(record.audioSessionId)?.apply { enabled = true }
            }
        } catch (_: Exception) {
        }

        micRecord = record
        micRunning = true
        record.startRecording()

        micThread = thread(name = "cabin-2way-mic", isDaemon = true) {
            val buf = ByteArray(chunkBytes)
            var lastVuMs = 0L
            while (micRunning) {
                val read = record.read(buf, 0, buf.size)
                if (read > 0) {
                    if (useDirect) {
                        directClient?.sendAudioChunk(buf, read)
                    } else {
                        relayClient?.sendAudioChunk(buf, read)
                    }
                    val now = System.currentTimeMillis()
                    if (now - lastVuMs >= 160L) {
                        lastVuMs = now
                        val vu = computeVu(buf, read)
                        runOnUiThread { binding.pbTwoWayVu.progress = vu }
                    }
                } else if (read < 0) {
                    break
                }
            }
        }
    }

    private fun computeVu(pcm: ByteArray, len: Int): Int {
        val n = len / 2
        if (n <= 0) return 0
        var sumSq = 0.0
        var i = 0
        while (i + 1 < len) {
            val lo = pcm[i].toInt() and 0xFF
            val hi = pcm[i + 1].toInt()
            val s = ((hi shl 8) or lo).toShort().toDouble() / 32768.0
            sumSq += s * s
            i += 2
        }
        return min(100, (sqrt(sumSq / n) * 450.0).toInt())
    }

    private fun stopMicCapture() {
        micRunning = false
        try { echoCanceler?.release() } catch (_: Exception) {}
        echoCanceler = null
        try { micRecord?.stop() } catch (_: Exception) {}
        try { micRecord?.release() } catch (_: Exception) {}
        micRecord = null
        micThread = null
    }

    private fun stopTurn() {
        activeDirection = null
        stopMicCapture()
        directClient?.disconnect()
        directClient = null
        relayClient?.disconnect()
        relayClient = null
        pcmPlayer?.release()
        pcmPlayer = null
        binding.pbTwoWayVu.progress = 0
        binding.tvTwoWayStatus.text = "● Sẵn sàng cho họp / phỏng vấn song ngữ"
        updateButtonsUi()
    }

    override fun onDestroy() {
        stopTurn()
        super.onDestroy()
    }
}
