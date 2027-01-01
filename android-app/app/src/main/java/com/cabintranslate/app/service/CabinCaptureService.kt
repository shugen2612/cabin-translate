package com.cabintranslate.app.service

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.cabintranslate.app.R
import com.cabintranslate.app.audio.AdaptivePacingPlayer
import com.cabintranslate.app.audio.PcmStreamPlayer
import com.cabintranslate.app.audio.PlaybackAudioCapturer
import com.cabintranslate.app.model.CabinConfig
import com.cabintranslate.app.model.CabinHistoryStore
import com.cabintranslate.app.model.CabinLanguages
import com.cabintranslate.app.model.CabinPrefs
import com.cabintranslate.app.model.CabinStateBus
import com.cabintranslate.app.network.CabinWebSocketClient
import com.cabintranslate.app.network.DirectGeminiLiveClient
import com.cabintranslate.app.overlay.FloatingOverlayController
import com.cabintranslate.app.ui.MainActivity

class CabinCaptureService : Service() {

    companion object {
        private const val TAG = "CabinCaptureService"
        private const val CHANNEL_ID = "cabin_translate_channel"
        private const val NOTIF_ID = 1001

        const val ACTION_START = "com.cabintranslate.app.ACTION_START"
        const val ACTION_STOP = "com.cabintranslate.app.ACTION_STOP"
        const val ACTION_UPDATE_CONFIG = "com.cabintranslate.app.ACTION_UPDATE_CONFIG"
        const val ACTION_REFRESH_THEME = "com.cabintranslate.app.ACTION_REFRESH_THEME"
        const val ACTION_TOGGLE_OVERLAY = "com.cabintranslate.app.ACTION_TOGGLE_OVERLAY"
        const val ACTION_SET_OVERLAY_VISIBLE = "com.cabintranslate.app.ACTION_SET_OVERLAY_VISIBLE"
        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"
        const val EXTRA_CAPTURE_IN_APP = "extra_capture_in_app"
        const val EXTRA_SHOW_OVERLAY = "extra_show_overlay"
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var mediaProjection: MediaProjection? = null
    private var capturer: PlaybackAudioCapturer? = null
    private var wsClient: CabinWebSocketClient? = null
    private var directClient: DirectGeminiLiveClient? = null
    private var useDirectEdgeNow = false
    private var captureInAppFlag = false
    private var pacingPlayer: AdaptivePacingPlayer? = null
    private var pcmStreamPlayer: PcmStreamPlayer? = null
    private var overlayController: FloatingOverlayController? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var lastPacingModeSent = "normal"
    private var lastVuUpdateMs = 0L
    private var lastVuSent = -1

    @Volatile
    private var isPaused = false

    @Volatile
    private var isOverlayShown = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopEverything()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_UPDATE_CONFIG -> {
                val cfg = CabinPrefs.load(this)
                pacingPlayer?.adaptivePacingEnabled = cfg.adaptivePacingEnabled
                pacingPlayer?.baseSpeed = cfg.baseSpeed
                pcmStreamPlayer?.adaptivePacingEnabled = cfg.adaptivePacingEnabled
                pcmStreamPlayer?.playbackSpeed = if (cfg.mode == "live_e2e") 1.0f else cfg.baseSpeed
                overlayController?.refreshPrefs()
                CabinStateBus.update {
                    it.copy(
                        activeMode = cfg.mode,
                        activeSourceLang = cfg.sourceLang,
                        activeTargetLang = cfg.targetLang,
                    )
                }
                if (CabinStateBus.state.value.isRunning && mediaProjection != null) {
                    val wantDirect = cfg.hasUserApiKey || (cfg.mode == "live_e2e" && cfg.directEdgeEnabled)
                    if (wantDirect) {
                        // Direct Edge / BYOK locks translationConfig/glossary at setup time -> reconnect fresh
                        pcmStreamPlayer?.clearQueue()
                        connectStreamingTransport(cfg)
                    } else if (useDirectEdgeNow) {
                        // Switched from Direct Edge -> Cloud Relay
                        pcmStreamPlayer?.clearQueue()
                        connectStreamingTransport(cfg)
                    } else {
                        wsClient?.sendConfig(cfg)
                    }
                }
                return START_STICKY
            }
            ACTION_REFRESH_THEME -> {
                overlayController?.refreshTheme()
                return START_STICKY
            }
            ACTION_TOGGLE_OVERLAY -> {
                if (CabinStateBus.state.value.isRunning) {
                    setOverlayVisible(!isOverlayShown, fromOverlayButton = false)
                }
                return START_STICKY
            }
            ACTION_SET_OVERLAY_VISIBLE -> {
                if (CabinStateBus.state.value.isRunning) {
                    val show = intent.getBooleanExtra(EXTRA_SHOW_OVERLAY, true)
                    setOverlayVisible(show, fromOverlayButton = false)
                }
                return START_STICKY
            }
            ACTION_START -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val captureInApp = intent.getBooleanExtra(EXTRA_CAPTURE_IN_APP, false)
                @Suppress("DEPRECATION")
                val resultData: Intent? = intent.getParcelableExtra(EXTRA_RESULT_DATA)
                if (resultCode != Activity.RESULT_OK || resultData == null) {
                    CabinStateBus.update {
                        it.copy(isRunning = false, warningText = "Chưa được cấp quyền ghi âm hệ thống (MediaProjection).")
                    }
                    stopSelf()
                    return START_NOT_STICKY
                }
                startForegroundWithProjection(resultCode, resultData, captureInApp)
            }
        }
        return START_STICKY
    }

    private fun startForegroundWithProjection(
        resultCode: Int,
        resultData: Intent,
        captureInApp: Boolean,
    ) {
        val config = CabinPrefs.load(this)
        isOverlayShown = config.showOverlay && Settings.canDrawOverlays(this)

        createNotificationChannel()
        val notif = buildNotification()

        // Android 10-14+ requires startForeground with MEDIA_PROJECTION type BEFORE getMediaProjection()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIF_ID, notif)
        }

        acquireLowLatencyWifiLock()
        CabinStateBus.update {
            it.copy(
                isRunning = true,
                isConnected = false,
                isOverlayVisible = isOverlayShown,
                activeMode = config.mode,
                activeSourceLang = config.sourceLang,
                activeTargetLang = config.targetLang,
                statusText = "Đang kết nối...",
                warningText = "",
                segmentCount = 0,
            )
        }

        // 1. Setup Adaptive Pacing TTS Player + Auto Audio Ducking
        val player = AdaptivePacingPlayer(this) { speed, mode, queueSec ->
            CabinStateBus.update {
                it.copy(playbackSpeed = speed, pacingMode = mode, queueDurationSec = queueSec)
            }
            if (mode != lastPacingModeSent) {
                lastPacingModeSent = mode
                wsClient?.sendPacing(mode, queueSec)
            }
        }
        player.adaptivePacingEnabled = config.adaptivePacingEnabled
        player.baseSpeed = config.baseSpeed
        pacingPlayer = player

        // 1b. Setup 24kHz PCM Stream Player for End-to-End Gemini 4 Live Translate mode
        val livePcm = PcmStreamPlayer(this) { speed, mode, queueSec ->
            if (CabinStateBus.state.value.activeMode == "live_e2e") {
                CabinStateBus.update {
                    it.copy(playbackSpeed = speed, pacingMode = mode, queueDurationSec = queueSec)
                }
            }
        }
        livePcm.adaptivePacingEnabled = config.adaptivePacingEnabled
        livePcm.playbackSpeed = if (config.mode == "live_e2e") 1.0f else config.baseSpeed
        pcmStreamPlayer = livePcm

        // 2. Setup Floating Overlay Widget only if enabled by user AND SYSTEM_ALERT_WINDOW is granted
        if (isOverlayShown) {
            ensureOverlayController().show()
        }

        // 3. Obtain MediaProjection
        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = mpm.getMediaProjection(resultCode, resultData)
        if (projection == null) {
            CabinStateBus.update {
                it.copy(isRunning = false, warningText = "Không lấy được MediaProjection.")
            }
            stopEverything()
            stopSelf()
            return
        }
        mediaProjection = projection
        captureInAppFlag = captureInApp
        projection.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                Log.i(TAG, "MediaProjection stopped by OS")
                stopEverything()
                stopSelf()
            }
        }, null)

        // 4. Connect Tier 3 Direct-to-Edge (Ephemeral Token) or Cloud Relay WebSocket
        connectStreamingTransport(config)
    }

    private fun ensureCapturerRunning() {
        val projection = mediaProjection ?: return
        if (capturer != null) return
        val audioCap = PlaybackAudioCapturer(
            mediaProjection = projection,
            captureOwnAppMedia = captureInAppFlag,
            onPcmChunk = { bytes, len, vu ->
                if (!isPaused) {
                    if (useDirectEdgeNow) {
                        directClient?.sendAudioChunk(bytes, len)
                    } else {
                        wsClient?.sendAudioChunk(bytes, len)
                    }
                    val now = System.currentTimeMillis()
                    if (vu != lastVuSent && (now - lastVuUpdateMs) >= 180L) {
                        lastVuUpdateMs = now
                        lastVuSent = vu
                        CabinStateBus.update { it.copy(vuLevel = vu) }
                    }
                }
            },
            onError = { err ->
                CabinStateBus.update { it.copy(warningText = err) }
            },
        )
        capturer = audioCap
        audioCap.start()
    }

    private fun connectStreamingTransport(config: CabinConfig) {
        directClient?.disconnect()
        directClient = null
        wsClient?.disconnect()
        wsClient = null

        val player = pacingPlayer ?: return
        val livePcm = pcmStreamPlayer ?: return

        if (config.hasUserApiKey || (config.mode == "live_e2e" && config.directEdgeEnabled)) {
            useDirectEdgeNow = true
            val isByok = config.hasUserApiKey
            val dc = DirectGeminiLiveClient(
                onConnected = {
                    CabinStateBus.update {
                        it.copy(
                            isConnected = true,
                            statusText = if (isByok) {
                                "Đang dịch bằng Key cá nhân (→ ${CabinLanguages.shortBadge(config.targetLang)})"
                            } else {
                                "Đang dịch trực tiếp (→ ${CabinLanguages.shortBadge(config.targetLang)})"
                            },
                            warningText = "",
                        )
                    }
                    ensureCapturerRunning()
                },
                onLiveAudio = { pcmB64, _, latencyMs ->
                    if (!isPaused) {
                        livePcm.enqueuePcmBase64(pcmB64)
                        if (latencyMs > 0) {
                            CabinStateBus.update { it.copy(warningText = "", lastTotalMs = latencyMs) }
                        }
                    }
                },
                onLiveTranscript = { seg ->
                    CabinHistoryStore.append(this, seg.sourceText, seg.targetText)
                    CabinStateBus.update {
                        it.copy(
                            warningText = "",
                            lastSourceText = seg.sourceText,
                            lastTargetText = seg.targetText,
                            lastAsrMs = 0.0,
                            lastTranslateMs = seg.translateMs,
                            lastTtsMs = 0.0,
                            lastTotalMs = seg.totalMs,
                            lastVoiceUsed = seg.ttsVoiceUsed,
                            segmentCount = it.segmentCount + 1,
                        )
                    }
                },
                onFallbackToRelay = {
                    if (CabinStateBus.state.value.isRunning) {
                        Log.i(TAG, "Falling back smoothly from Direct Edge to Cloud Relay.")
                        connectRelayTransport(config, player, livePcm)
                    }
                },
                onDisconnected = { reason ->
                    CabinStateBus.update {
                        it.copy(
                            isConnected = false,
                            statusText = reason,
                            warningText = if (isByok) reason else it.warningText,
                        )
                    }
                },
            )
            directClient = dc
            dc.connect(config)
        } else {
            connectRelayTransport(config, player, livePcm)
        }
    }

    private fun connectRelayTransport(
        config: CabinConfig,
        player: AdaptivePacingPlayer,
        livePcm: PcmStreamPlayer,
    ) {
        directClient?.disconnect()
        directClient = null
        wsClient?.disconnect()
        wsClient = null
        useDirectEdgeNow = false

        val ws = CabinWebSocketClient(
            onConnected = {
                CabinStateBus.update {
                    it.copy(
                        isConnected = true,
                        statusText = "🟢 Đang dịch cabin trực tiếp (→ ${CabinLanguages.shortBadge(config.targetLang)})",
                        warningText = "",
                    )
                }
                ensureCapturerRunning()
            },
            onSegment = { seg ->
                CabinHistoryStore.append(this, seg.sourceText, seg.targetText)
                CabinStateBus.update {
                    it.copy(
                        warningText = "",
                        lastSourceText = seg.sourceText,
                        lastTargetText = seg.targetText,
                        lastAsrMs = seg.asrMs,
                        lastTranslateMs = seg.translateMs,
                        lastTtsMs = seg.ttsMs,
                        lastTotalMs = seg.totalMs,
                        lastVoiceUsed = seg.ttsVoiceUsed,
                        segmentCount = it.segmentCount + 1,
                    )
                }
                player.enqueueBase64(seg.audioB64, seg.audioMime, seg.segmentId)
            },
            onLiveAudio = { pcmB64, _, latencyMs ->
                if (!isPaused) {
                    livePcm.enqueuePcmBase64(pcmB64)
                    if (latencyMs > 0) {
                        CabinStateBus.update { it.copy(warningText = "", lastTotalMs = latencyMs) }
                    }
                }
            },
            onLiveTranscript = { seg ->
                CabinHistoryStore.append(this, seg.sourceText, seg.targetText)
                CabinStateBus.update {
                    it.copy(
                        warningText = "",
                        lastSourceText = seg.sourceText,
                        lastTargetText = seg.targetText,
                        lastAsrMs = 0.0,
                        lastTranslateMs = seg.translateMs,
                        lastTtsMs = 0.0,
                        lastTotalMs = seg.totalMs,
                        lastVoiceUsed = seg.ttsVoiceUsed,
                        segmentCount = it.segmentCount + 1,
                    )
                }
            },
            onWarning = { code, msg ->
                CabinStateBus.update { it.copy(warningText = "⚠️ [$code] $msg") }
            },
            onDisconnected = { reason ->
                CabinStateBus.update {
                    it.copy(isConnected = false, statusText = reason)
                }
            },
        )
        wsClient = ws
        ws.connect(config)
    }

    private fun ensureOverlayController(): FloatingOverlayController {
        overlayController?.let { return it }
        val ctrl = FloatingOverlayController(
            context = this,
            onTogglePause = {
                isPaused = !isPaused
                if (isPaused) {
                    pcmStreamPlayer?.clearQueue()
                }
                CabinStateBus.update {
                    it.copy(
                        isPaused = isPaused,
                        vuLevel = if (isPaused) 0 else it.vuLevel,
                        statusText = if (isPaused) {
                            "⏸️ Đã tạm dừng (chạm ▶ trên bong bóng nổi để dịch tiếp)"
                        } else {
                            "🟢 Đang dịch cabin trực tiếp"
                        },
                    )
                }
                updateNotification()
                isPaused
            },
            onToggleMute = {
                val player = pacingPlayer
                val livePcm = pcmStreamPlayer
                val muted = !(player?.isMuted ?: livePcm?.isMuted ?: false)
                player?.isMuted = muted
                livePcm?.isMuted = muted
                CabinStateBus.update { it.copy(isMuted = muted) }
                muted
            },
            onCycleTargetLang = {
                pcmStreamPlayer?.clearQueue()
                val langs = CabinLanguages.QUICK_CYCLE_CODES
                val cur = CabinPrefs.load(this)
                val curNorm = CabinLanguages.normalizeCode(cur.targetLang)
                val nextIdx = (langs.indexOf(curNorm) + 1) % langs.size
                val nextTgt = langs[nextIdx]
                val updated = cur.copy(sourceLang = "auto", targetLang = nextTgt)
                CabinPrefs.save(this, updated)
                CabinStateBus.update {
                    it.copy(
                        activeSourceLang = "auto",
                        activeTargetLang = updated.targetLang,
                        lastTargetText = "🌐 Đã đổi ngôn ngữ dịch sang ${CabinLanguages.findByCode(nextTgt).label}...",
                    )
                }
                if (useDirectEdgeNow) {
                    connectStreamingTransport(updated)
                } else {
                    wsClient?.sendConfig(updated)
                }
            },
            onHideRequested = {
                setOverlayVisible(false, fromOverlayButton = true)
            },
            onStopRequested = {
                stopEverything()
                stopSelf()
            },
        )
        overlayController = ctrl
        return ctrl
    }

    private fun setOverlayVisible(visible: Boolean, fromOverlayButton: Boolean) {
        if (visible) {
            if (!Settings.canDrawOverlays(this)) {
                isOverlayShown = false
                CabinStateBus.update { it.copy(isOverlayVisible = false) }
                mainHandler.post {
                    Toast.makeText(
                        this,
                        "Chạm vào thông báo để mở app và cấp quyền bong bóng nổi.",
                        Toast.LENGTH_LONG,
                    ).show()
                }
                updateNotification()
                return
            }
            ensureOverlayController().show()
            isOverlayShown = true
        } else {
            overlayController?.hide()
            isOverlayShown = false
            if (fromOverlayButton) {
                mainHandler.post {
                    Toast.makeText(
                        this,
                        "Đã ẩn bong bóng nổi — kéo thanh thông báo để hiện lại hoặc dừng dịch.",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
        val curCfg = CabinPrefs.load(this)
        if (curCfg.showOverlay != isOverlayShown) {
            CabinPrefs.save(this, curCfg.copy(showOverlay = isOverlayShown))
        }
        CabinStateBus.update { it.copy(isOverlayVisible = isOverlayShown) }
        updateNotification()
    }

    private fun stopEverything() {
        isPaused = false
        isOverlayShown = false
        capturer?.stop()
        capturer = null

        directClient?.disconnect()
        directClient = null
        useDirectEdgeNow = false

        wsClient?.disconnect()
        wsClient = null

        pacingPlayer?.release()
        pacingPlayer = null

        pcmStreamPlayer?.release()
        pcmStreamPlayer = null

        overlayController?.hide()
        overlayController = null

        try {
            mediaProjection?.stop()
        } catch (_: Exception) {
        }
        mediaProjection = null

        releaseWifiLock()
        CabinStateBus.resetSession()
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    private fun acquireLowLatencyWifiLock() {
        try {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val lock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "CabinTranslate:LowLatency")
            lock.setReferenceCounted(false)
            lock.acquire()
            wifiLock = lock
            Log.i(TAG, "Acquired WIFI_MODE_FULL_LOW_LATENCY lock")
        } catch (e: Exception) {
            Log.w(TAG, "Could not acquire low-latency Wi-Fi lock: ${e.message}")
        }
    }

    private fun releaseWifiLock() {
        try {
            wifiLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) {
        }
        wifiLock = null
    }

    override fun onDestroy() {
        stopEverything()
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        )
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(channel)
    }

    private fun updateNotification() {
        if (!CabinStateBus.state.value.isRunning) return
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIF_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, CabinCaptureService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val toggleOverlayIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, CabinCaptureService::class.java).apply { action = ACTION_TOGGLE_OVERLAY },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val overlayActionLabel = if (isOverlayShown) "Ẩn bong bóng" else "Hiện bong bóng"
        val contentText = when {
            isPaused -> "Đang tạm dừng dịch cabin"
            !isOverlayShown -> "Đang dịch ngầm (đã ẩn bong bóng) — chạm Hiện bong bóng để mở lại"
            else -> getString(R.string.notif_running_text)
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(getString(R.string.notif_running_title))
            .setContentText(contentText)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_menu_view, overlayActionLabel, toggleOverlayIntent)
            .addAction(android.R.drawable.ic_media_pause, "Dừng", stopIntent)
            .build()
    }
}
