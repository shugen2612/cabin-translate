package com.cabintranslate.app.ui

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.cabintranslate.app.R
import com.cabintranslate.app.databinding.ActivityMainBinding
import com.cabintranslate.app.model.CabinConfig
import com.cabintranslate.app.model.CabinHistoryStore
import com.cabintranslate.app.model.CabinLanguage
import com.cabintranslate.app.model.CabinLanguages
import com.cabintranslate.app.model.CabinPrefs
import com.cabintranslate.app.model.CabinStateBus
import com.cabintranslate.app.model.DEFAULT_CLOUD_SERVER
import com.cabintranslate.app.model.SummaryResult
import com.cabintranslate.app.model.TranscriptItem
import com.cabintranslate.app.network.CabinSummaryClient
import com.cabintranslate.app.service.CabinCaptureService
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var lastObservedOverlayVisible: Boolean? = null

    private var currentMode: String = "live_e2e"
    private var currentTargetLang: String = "vi"
    private var currentVoiceCode: String = "live:clone"
    private var showOverlayEnabled: Boolean = true
    private var currentThemeMode: String = "light"
    private var adaptivePacingEnabled: Boolean = true
    private var directEdgeEnabled: Boolean = true
    private var showTelemetry: Boolean = false
    private var currentGlossary: String = ""
    private var currentUserApiKey: String = ""
    private var cachedSummary: SummaryResult? = null

    private val voiceCodes = listOf(
        "live:clone",
        "multi:speakers",
        "gemini:Aoede",
        "gemini:Kore",
        "gemini:Puck",
        "gemini:Charon",
    )
    private val voiceLabels = listOf(
        "Nhân bản giọng & cảm xúc gốc",
        "Phân tách nhiều diễn giả (Multi-Speaker)",
        "Nữ ấm áp (Ổn định 1 giọng)",
        "Nữ truyền cảm (Ổn định 1 giọng)",
        "Nam trẻ trung (Ổn định 1 giọng)",
        "Nam trầm (Ổn định 1 giọng)",
    )

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val audioGranted = results[Manifest.permission.RECORD_AUDIO]
            ?: (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
        if (audioGranted) {
            continueStartFlow()
        } else {
            Toast.makeText(this, "Cần cấp quyền âm thanh để bắt tiếng video.", Toast.LENGTH_LONG).show()
        }
    }

    private val overlayPermLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (Settings.canDrawOverlays(this) || !showOverlayEnabled) {
            continueStartFlow()
        } else {
            Toast.makeText(
                this,
                "Chưa bật quyền phụ đề nổi. Bạn có thể tắt 'Hiển thị phụ đề nổi' trong Cài đặt để dịch ngầm.",
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    private val overlayTogglePermLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (Settings.canDrawOverlays(this)) {
            showOverlayEnabled = true
            saveCurrentConfig()
            pushOverlayVisibilityIfRunning(true)
        } else {
            showOverlayEnabled = false
            saveCurrentConfig()
            Toast.makeText(this, "Chưa cấp quyền hiển thị trên ứng dụng khác.", Toast.LENGTH_SHORT).show()
        }
    }

    private val mediaProjectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            saveCurrentConfig()
            val svcIntent = Intent(this, CabinCaptureService::class.java).apply {
                action = CabinCaptureService.ACTION_START
                putExtra(CabinCaptureService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(CabinCaptureService.EXTRA_RESULT_DATA, result.data)
            }
            ContextCompat.startForegroundService(this, svcIntent)
            val toastMsg = if (showOverlayEnabled) {
                "Đã bật dịch trực tiếp. Mở YouTube hoặc video để nghe."
            } else {
                "Đã bật dịch ngầm. Kéo thanh thông báo để hiện lại phụ đề hoặc dừng."
            }
            Toast.makeText(this, toastMsg, Toast.LENGTH_LONG).show()
            moveTaskToBack(true)
        } else {
            Toast.makeText(this, "Đã hủy bật dịch.", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val savedCfg = CabinPrefs.load(this)
        currentThemeMode = savedCfg.themeMode
        applyNightMode(currentThemeMode)

        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        CabinHistoryStore.loadIfNeeded(this)
        loadSavedConfig()
        bindActions()
        observeServiceState()
        observeHistoryCount()
    }

    override fun onResume() {
        super.onResume()
        loadSavedConfig()
    }

    private fun applyNightMode(themeMode: String) {
        val target = if (themeMode == "light") {
            AppCompatDelegate.MODE_NIGHT_NO
        } else {
            AppCompatDelegate.MODE_NIGHT_YES
        }
        if (AppCompatDelegate.getDefaultNightMode() != target) {
            AppCompatDelegate.setDefaultNightMode(target)
        }
    }

    private fun loadSavedConfig() {
        val cfg = CabinPrefs.load(this)
        currentMode = cfg.mode
        currentTargetLang = CabinLanguages.normalizeCode(cfg.targetLang)
        currentVoiceCode = if (cfg.speakerMode == "multi_speaker") "multi:speakers" else cfg.voice
        showOverlayEnabled = cfg.showOverlay
        currentThemeMode = cfg.themeMode
        adaptivePacingEnabled = cfg.adaptivePacingEnabled
        directEdgeEnabled = cfg.directEdgeEnabled
        showTelemetry = cfg.showTelemetry
        currentGlossary = cfg.glossary
        currentUserApiKey = cfg.userApiKey

        binding.btnToggleTheme.setImageResource(
            if (currentThemeMode == "light") R.drawable.ic_moon else R.drawable.ic_sun
        )
        binding.tvSelectedTargetLang.text = CabinLanguages.findByCode(currentTargetLang).shortName
        binding.tvMetrics.visibility = if (showTelemetry) View.VISIBLE else View.GONE
    }

    private fun readConfigFromUi(): CabinConfig {
        val isMulti = currentVoiceCode == "multi:speakers"
        val resolvedVoice = if (isMulti) "live:clone" else currentVoiceCode
        val resolvedSpeakerMode = when {
            isMulti -> "multi_speaker"
            resolvedVoice.startsWith("gemini:") -> "single_voice"
            else -> "auto"
        }
        val prevPartner = CabinPrefs.load(this).partnerLang
        return CabinConfig(
            serverHost = DEFAULT_CLOUD_SERVER,
            mode = currentMode,
            sourceLang = "auto",
            targetLang = currentTargetLang,
            domain = "general",
            voice = resolvedVoice,
            baseSpeed = 1.15f,
            adaptivePacingEnabled = adaptivePacingEnabled,
            showOverlay = showOverlayEnabled,
            showTelemetry = showTelemetry,
            themeMode = currentThemeMode,
            glossary = currentGlossary,
            directEdgeEnabled = directEdgeEnabled,
            speakerMode = resolvedSpeakerMode,
            partnerLang = prevPartner,
            userApiKey = currentUserApiKey,
        )
    }

    private fun saveCurrentConfig() {
        CabinPrefs.save(this, readConfigFromUi())
    }

    private fun pushLiveConfigIfRunning() {
        if (CabinStateBus.state.value.isRunning) {
            startService(Intent(this, CabinCaptureService::class.java).apply {
                action = CabinCaptureService.ACTION_UPDATE_CONFIG
            })
        }
    }

    private fun pushOverlayVisibilityIfRunning(show: Boolean) {
        if (CabinStateBus.state.value.isRunning) {
            startService(Intent(this, CabinCaptureService::class.java).apply {
                action = CabinCaptureService.ACTION_SET_OVERLAY_VISIBLE
                putExtra(CabinCaptureService.EXTRA_SHOW_OVERLAY, show)
            })
        }
    }

    private fun bindActions() {
        binding.btnOpenTwoWay.setOnClickListener {
            saveCurrentConfig()
            startActivity(Intent(this, MeetingTwoWayActivity::class.java))
        }

        binding.btnToggleTheme.setOnClickListener {
            currentThemeMode = if (currentThemeMode == "light") "dark" else "light"
            saveCurrentConfig()
            if (CabinStateBus.state.value.isRunning) {
                startService(Intent(this, CabinCaptureService::class.java).apply {
                    action = CabinCaptureService.ACTION_REFRESH_THEME
                })
            }
            applyNightMode(currentThemeMode)
        }

        binding.btnOpenSettings.setOnClickListener {
            showSettingsDialog()
        }

        binding.btnSelectTargetLang.setOnClickListener {
            showLanguagePickerDialog()
        }

        binding.btnOpenSummary.setOnClickListener {
            showTranscriptSummaryDialog()
        }

        binding.cardLiveCaption.setOnClickListener {
            showTranscriptSummaryDialog()
        }

        binding.btnToggleCabin.setOnClickListener {
            if (CabinStateBus.state.value.isRunning) {
                startService(Intent(this, CabinCaptureService::class.java).apply {
                    action = CabinCaptureService.ACTION_STOP
                })
            } else {
                saveCurrentConfig()
                ensurePermissionsAndStart()
            }
        }
    }

    private fun showLanguagePickerDialog() {
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_language_picker, null)
        val etSearch = dialogView.findViewById<EditText>(R.id.etLangSearch)
        val lvLanguages = dialogView.findViewById<ListView>(R.id.lvLanguages)

        var filtered: List<CabinLanguage> = CabinLanguages.ALL
        val adapter = ArrayAdapter(
            this,
            android.R.layout.simple_list_item_1,
            filtered.map { it.label }.toMutableList(),
        )
        lvLanguages.adapter = adapter

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("Chọn ngôn ngữ đầu ra (78)")
            .setView(dialogView)
            .setNegativeButton("Đóng", null)
            .create()

        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val q = CabinLanguage.normalizeForSearch(s?.toString().orEmpty().trim())
                filtered = if (q.isEmpty()) {
                    CabinLanguages.ALL
                } else {
                    CabinLanguages.ALL.filter { it.searchKey.contains(q) }
                }
                adapter.clear()
                adapter.addAll(filtered.map { it.label })
                adapter.notifyDataSetChanged()
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        lvLanguages.setOnItemClickListener { _, _, position, _ ->
            val picked = filtered.getOrNull(position) ?: return@setOnItemClickListener
            currentTargetLang = picked.code
            binding.tvSelectedTargetLang.text = picked.shortName
            saveCurrentConfig()
            pushLiveConfigIfRunning()
            dialog.dismiss()
        }

        dialog.show()
    }

    private fun showByokBeginnerGuideDialog() {
        val guideMessage = """
            Bạn chỉ mất khoảng 30 giây để tạo Gemini API Key miễn phí của riêng mình (không cần thẻ ngân hàng):

            Bước 1: Nhấn "Mở Google AI Studio" bên dưới và đăng nhập bằng tài khoản Google (Gmail).

            Bước 2: Bấm nút "Create API key" → chọn dự án có sẵn (hoặc tạo mới) → bấm "Copy" đoạn mã bắt đầu bằng AIza...

            Bước 3: Quay lại Cabin Translate, dán mã vào ô "Gemini API Key cá nhân" trong Cài đặt → bấm "Kiểm tra key" → bấm "Lưu".

            Quyền riêng tư: Khóa của bạn chỉ lưu cục bộ trên điện thoại này và kết nối trực tiếp tới Google AI, không gửi qua máy chủ trung gian.
        """.trimIndent()

        MaterialAlertDialogBuilder(this)
            .setTitle("Hướng dẫn lấy API Key miễn phí")
            .setMessage(guideMessage)
            .setNegativeButton("Đóng", null)
            .setPositiveButton("Mở Google AI Studio") { _, _ ->
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey")))
                } catch (_: Exception) {
                    Toast.makeText(this, "Hãy mở aistudio.google.com/apikey trên trình duyệt.", Toast.LENGTH_LONG).show()
                }
            }
            .show()
    }

    private fun showSettingsDialog() {
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_server_settings, null)
        val tvKeyMode = dialogView.findViewById<TextView>(R.id.tvDialogKeyMode)
        val etApiKey = dialogView.findViewById<EditText>(R.id.etDialogApiKey)
        val btnToggleKey = dialogView.findViewById<MaterialButton>(R.id.btnDialogToggleKey)
        val btnTestKey = dialogView.findViewById<MaterialButton>(R.id.btnDialogTestKey)
        val tvKeyStatus = dialogView.findViewById<TextView>(R.id.tvDialogKeyStatus)
        val btnKeyGuide = dialogView.findViewById<TextView>(R.id.btnDialogKeyGuide)
        val spVoice = dialogView.findViewById<Spinner>(R.id.spDialogVoice)
        val swShowOverlay = dialogView.findViewById<MaterialSwitch>(R.id.swDialogShowOverlay)
        val etGlossary = dialogView.findViewById<EditText>(R.id.etDialogGlossary)
        val swDirectEdge = dialogView.findViewById<MaterialSwitch>(R.id.swDialogDirectEdge)
        val swAdaptive = dialogView.findViewById<MaterialSwitch>(R.id.swDialogAdaptivePacing)
        val swFallbackMode = dialogView.findViewById<MaterialSwitch>(R.id.swDialogFallbackMode)
        val swTelemetry = dialogView.findViewById<MaterialSwitch>(R.id.swDialogTelemetry)
        val btnDialogBrowser = dialogView.findViewById<MaterialButton>(R.id.btnDialogOpenBrowser)
        val btnDialogPrivacy = dialogView.findViewById<TextView>(R.id.btnDialogPrivacy)

        fun refreshKeyModePill(raw: String) {
            val active = raw.trim().isNotEmpty()
            tvKeyMode.text = if (active) "Key cá nhân" else "Mặc định"
            tvKeyMode.setTextColor(
                ContextCompat.getColor(
                    this,
                    if (active) R.color.accent_green else R.color.text_muted,
                )
            )
        }

        etApiKey.setText(currentUserApiKey)
        refreshKeyModePill(currentUserApiKey)
        etApiKey.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                refreshKeyModePill(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        var keyVisible = false
        btnToggleKey.setOnClickListener {
            keyVisible = !keyVisible
            etApiKey.inputType = if (keyVisible) {
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            } else {
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
            etApiKey.setSelection(etApiKey.text?.length ?: 0)
            btnToggleKey.text = if (keyVisible) "Ẩn mã" else "Hiện mã"
        }

        btnTestKey.setOnClickListener {
            val key = etApiKey.text.toString().trim()
            btnTestKey.isEnabled = false
            tvKeyStatus.text = "Đang kiểm tra khóa với Google..."
            lifecycleScope.launch {
                val (ok, msg) = CabinSummaryClient.verifyUserApiKey(key)
                tvKeyStatus.text = msg
                tvKeyStatus.setTextColor(
                    ContextCompat.getColor(
                        this@MainActivity,
                        if (ok && key.isNotEmpty()) R.color.accent_green else R.color.text_muted,
                    )
                )
                btnTestKey.isEnabled = true
            }
        }

        btnKeyGuide.setOnClickListener {
            showByokBeginnerGuideDialog()
        }

        spVoice.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, voiceLabels)
        spVoice.setSelection(voiceCodes.indexOf(currentVoiceCode).coerceAtLeast(0))
        swShowOverlay.isChecked = showOverlayEnabled
        etGlossary.setText(currentGlossary)
        swDirectEdge.isChecked = directEdgeEnabled
        swAdaptive.isChecked = adaptivePacingEnabled
        swFallbackMode.isChecked = (currentMode == "cascaded")
        swTelemetry.isChecked = showTelemetry

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("Cài đặt")
            .setView(dialogView)
            .setNegativeButton("Đóng", null)
            .setPositiveButton("Lưu") { _, _ ->
                val prevOverlay = showOverlayEnabled
                val wantsOverlay = swShowOverlay.isChecked
                currentUserApiKey = etApiKey.text.toString().trim()
                currentVoiceCode = voiceCodes.getOrElse(spVoice.selectedItemPosition) { "live:clone" }
                currentGlossary = etGlossary.text.toString().trim().take(600)
                directEdgeEnabled = swDirectEdge.isChecked
                adaptivePacingEnabled = swAdaptive.isChecked
                currentMode = if (swFallbackMode.isChecked) "cascaded" else "live_e2e"
                showTelemetry = swTelemetry.isChecked
                binding.tvMetrics.visibility = if (showTelemetry) View.VISIBLE else View.GONE

                if (wantsOverlay && CabinStateBus.state.value.isRunning && !Settings.canDrawOverlays(this)) {
                    showOverlayEnabled = false
                    saveCurrentConfig()
                    Toast.makeText(
                        this,
                        "Cần bật quyền 'Hiển thị trên ứng dụng khác' để hiện phụ đề nổi.",
                        Toast.LENGTH_LONG,
                    ).show()
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName"),
                    )
                    overlayTogglePermLauncher.launch(intent)
                } else {
                    showOverlayEnabled = wantsOverlay
                    saveCurrentConfig()
                    if (prevOverlay != wantsOverlay) {
                        pushOverlayVisibilityIfRunning(wantsOverlay)
                    }
                }

                pushLiveConfigIfRunning()
                Toast.makeText(this, "Đã lưu cài đặt.", Toast.LENGTH_SHORT).show()
            }
            .create()

        btnDialogBrowser.setOnClickListener {
            dialog.dismiss()
            saveCurrentConfig()
            startActivity(Intent(this, InAppBrowserActivity::class.java))
        }
        btnDialogPrivacy.setOnClickListener {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(readConfigFromUi().buildPrivacyUrl())))
            } catch (_: Exception) {
            }
        }
        dialog.show()
    }

    private fun observeHistoryCount() {
        lifecycleScope.launch {
            CabinHistoryStore.items.collectLatest { list ->
                binding.btnOpenSummary.text = if (list.isEmpty()) {
                    "Lịch sử ›"
                } else {
                    "Lịch sử (${list.size}) ›"
                }
            }
        }
    }

    private fun formatHistoryText(items: List<TranscriptItem>): String {
        if (items.isEmpty()) {
            return "Chưa có phụ đề nào được ghi lại. Hãy bật dịch rồi mở một video bất kỳ."
        }
        val sb = StringBuilder()
        items.forEachIndexed { idx, item ->
            sb.append("#").append(idx + 1)
            if (item.timeLabel.isNotBlank()) {
                sb.append(" [").append(item.timeLabel).append("]")
            }
            sb.append("\n")
            if (item.targetText.isNotBlank()) {
                sb.append(item.targetText).append("\n")
            }
            if (item.sourceText.isNotBlank() && !item.sourceText.startsWith("(Audio")) {
                sb.append(item.sourceText).append("\n")
            }
            if (idx < items.lastIndex) sb.append("\n")
        }
        return sb.toString()
    }

    private fun formatSummaryBody(summary: SummaryResult): String {
        val sb = StringBuilder()
        sb.append("Ý chính:\n")
        summary.summaryPoints.forEach { pt ->
            sb.append("• ").append(pt).append("\n")
        }
        if (summary.vocabulary.isNotEmpty()) {
            sb.append("\nTừ vựng & thuật ngữ:\n")
            summary.vocabulary.forEach { v ->
                sb.append("• ").append(v.term).append(": ").append(v.meaning)
                if (v.note.isNotBlank()) {
                    sb.append(" (").append(v.note).append(")")
                }
                sb.append("\n")
            }
        }
        return sb.toString().trim()
    }

    private fun buildExportText(summary: SummaryResult?, items: List<TranscriptItem>): String {
        val sb = StringBuilder()
        if (summary != null) {
            sb.append(summary.title).append("\n\n")
            sb.append(formatSummaryBody(summary)).append("\n\n")
            sb.append("---\n\n")
        }
        sb.append("Lịch sử phụ đề (").append(items.size).append(" câu):\n\n")
        sb.append(formatHistoryText(items))
        return sb.toString()
    }

    private fun showTranscriptSummaryDialog() {
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_transcript_summary, null)
        val btnRunSummary = dialogView.findViewById<MaterialButton>(R.id.btnDialogRunSummary)
        val cardAiSummary = dialogView.findViewById<LinearLayout>(R.id.cardDialogAiSummary)
        val tvSummaryTitle = dialogView.findViewById<TextView>(R.id.tvDialogSummaryTitle)
        val tvSummaryBody = dialogView.findViewById<TextView>(R.id.tvDialogSummaryBody)
        val btnCopy = dialogView.findViewById<MaterialButton>(R.id.btnDialogCopyAll)
        val btnShare = dialogView.findViewById<MaterialButton>(R.id.btnDialogShareAll)
        val btnClear = dialogView.findViewById<MaterialButton>(R.id.btnDialogClearHistory)
        val tvHistoryHeader = dialogView.findViewById<TextView>(R.id.tvDialogHistoryHeader)
        val tvHistoryBody = dialogView.findViewById<TextView>(R.id.tvDialogHistoryBody)

        fun renderHistory() {
            val items = CabinHistoryStore.items.value
            tvHistoryHeader.text = "Lịch sử phụ đề (${items.size} câu)"
            tvHistoryBody.text = formatHistoryText(items)
            val existing = cachedSummary
            if (existing != null && items.isNotEmpty()) {
                cardAiSummary.visibility = View.VISIBLE
                tvSummaryTitle.text = "${existing.title} (${existing.segmentCount} đoạn)"
                tvSummaryBody.text = formatSummaryBody(existing)
            } else {
                cardAiSummary.visibility = View.GONE
            }
        }

        renderHistory()

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("Lịch sử & Tóm tắt")
            .setView(dialogView)
            .setPositiveButton("Đóng", null)
            .create()

        btnRunSummary.setOnClickListener {
            val items = CabinHistoryStore.items.value
            if (items.isEmpty()) {
                Toast.makeText(this, "Chưa có câu dịch nào để tóm tắt.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            btnRunSummary.isEnabled = false
            btnRunSummary.text = "Đang tóm tắt nội dung..."
            lifecycleScope.launch {
                try {
                    val result = CabinSummaryClient.summarize(readConfigFromUi(), items)
                    cachedSummary = result
                    cardAiSummary.visibility = View.VISIBLE
                    tvSummaryTitle.text = "${result.title} (${result.segmentCount} đoạn)"
                    tvSummaryBody.text = formatSummaryBody(result)
                } catch (e: Exception) {
                    Toast.makeText(this@MainActivity, "Lỗi tóm tắt: ${e.message}", Toast.LENGTH_LONG).show()
                } finally {
                    btnRunSummary.isEnabled = true
                    btnRunSummary.text = "Tóm tắt ý chính & từ vựng"
                }
            }
        }

        btnCopy.setOnClickListener {
            val items = CabinHistoryStore.items.value
            if (items.isEmpty() && cachedSummary == null) {
                Toast.makeText(this, "Chưa có nội dung để sao chép.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("Cabin Translate Notes", buildExportText(cachedSummary, items)))
            Toast.makeText(this, "Đã sao chép bản ghi.", Toast.LENGTH_SHORT).show()
        }

        btnShare.setOnClickListener {
            val items = CabinHistoryStore.items.value
            if (items.isEmpty() && cachedSummary == null) {
                Toast.makeText(this, "Chưa có nội dung để chia sẻ.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, cachedSummary?.title ?: "Ghi chú Cabin Translate")
                putExtra(Intent.EXTRA_TEXT, buildExportText(cachedSummary, items))
            }
            startActivity(Intent.createChooser(shareIntent, "Chia sẻ bản ghi & tóm tắt"))
        }

        btnClear.setOnClickListener {
            CabinHistoryStore.clear(this)
            cachedSummary = null
            renderHistory()
            Toast.makeText(this, "Đã xóa lịch sử phụ đề.", Toast.LENGTH_SHORT).show()
        }

        dialog.show()
    }

    private fun ensurePermissionsAndStart() {
        val missing = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            missing.add(Manifest.permission.RECORD_AUDIO)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            missing.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (missing.isNotEmpty()) {
            permissionLauncher.launch(missing.toTypedArray())
            return
        }
        continueStartFlow()
    }

    private fun continueStartFlow() {
        if (showOverlayEnabled && !Settings.canDrawOverlays(this)) {
            Toast.makeText(
                this,
                "Vui lòng bật quyền 'Hiển thị trên ứng dụng khác' cho Cabin Translate.",
                Toast.LENGTH_LONG,
            ).show()
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName"),
            )
            overlayPermLauncher.launch(intent)
            return
        }

        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val captureIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            mpm.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
        } else {
            mpm.createScreenCaptureIntent()
        }
        mediaProjectionLauncher.launch(captureIntent)
    }

    private fun observeServiceState() {
        lifecycleScope.launch {
            CabinStateBus.state.collectLatest { st ->
                if (st.isRunning) {
                    binding.btnToggleCabin.setBackgroundResource(R.drawable.bg_circle_stop)
                    binding.ivHeroIcon.setImageResource(R.drawable.ic_stop_large)
                    binding.tvHeroLabel.text = "Dừng dịch"
                    binding.pbAudioVu.visibility = View.VISIBLE
                    if (st.activeMode != currentMode) {
                        currentMode = st.activeMode
                    }
                    val normTgt = CabinLanguages.normalizeCode(st.activeTargetLang)
                    if (normTgt != currentTargetLang) {
                        currentTargetLang = normTgt
                        binding.tvSelectedTargetLang.text = CabinLanguages.findByCode(normTgt).shortName
                    }
                    if (lastObservedOverlayVisible != st.isOverlayVisible) {
                        lastObservedOverlayVisible = st.isOverlayVisible
                        showOverlayEnabled = st.isOverlayVisible
                    }
                } else {
                    lastObservedOverlayVisible = null
                    binding.btnToggleCabin.setBackgroundResource(R.drawable.bg_circle_primary)
                    binding.ivHeroIcon.setImageResource(R.drawable.ic_mic_large)
                    binding.tvHeroLabel.text = "Bắt đầu dịch"
                    binding.pbAudioVu.visibility = View.GONE
                }

                binding.tvStatusPill.text = when {
                    st.isPaused -> "Đang tạm dừng"
                    st.isConnected -> "Đang dịch trực tiếp"
                    st.isRunning -> "Đang kết nối..."
                    else -> "Tự nhận diện hơn 70 ngôn ngữ"
                }
                binding.tvStatusPill.setTextColor(
                    ContextCompat.getColor(
                        this@MainActivity,
                        if (st.isConnected && !st.isPaused) R.color.accent_green else R.color.text_muted,
                    )
                )

                if (st.warningText.isNotBlank()) {
                    binding.tvWarningBanner.visibility = View.VISIBLE
                    binding.tvWarningBanner.text = st.warningText
                } else {
                    binding.tvWarningBanner.visibility = View.GONE
                }

                binding.pbAudioVu.progress = st.vuLevel

                binding.tvMetrics.visibility = if (showTelemetry) View.VISIBLE else View.GONE
                binding.tvMetrics.text = String.format(
                    Locale.US,
                    "ASR: %.0f ms | Dịch: %.0f ms | TTS: %.0f ms | Tổng: %.0f ms\nHàng đợi: %.1fs | Tốc độ: %.2fx (%s) | #%d",
                    st.lastAsrMs,
                    st.lastTranslateMs,
                    st.lastTtsMs,
                    st.lastTotalMs,
                    st.queueDurationSec,
                    st.playbackSpeed,
                    st.pacingMode,
                    st.segmentCount,
                )

                if (st.lastSourceText.isNotBlank() && !st.lastSourceText.startsWith("(Audio")) {
                    binding.tvLastSource.visibility = View.VISIBLE
                    binding.tvLastSource.text = st.lastSourceText
                }
                if (st.lastTargetText.isNotBlank()) {
                    binding.tvLastTarget.text = st.lastTargetText
                    binding.tvLastTarget.setTextColor(
                        ContextCompat.getColor(this@MainActivity, R.color.text_primary)
                    )
                }
            }
        }
    }
}
