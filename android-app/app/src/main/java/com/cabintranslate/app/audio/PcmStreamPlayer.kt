package com.cabintranslate.app.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import kotlin.math.abs

/**
 * Smooth Real-Time 24kHz PCM16 Streaming AudioTrack Player for End-to-End
 * Gemini 4 Live Translate mode:
 * - ~240ms Jitter Pre-Buffer absorbs mobile Wi-Fi/4G delivery bursts without AudioTrack underruns.
 * - Pitch-preserving Adaptive Pacing gently speeds up (1.08x -> 1.28x) ONLY when backlog grows,
 *   keeping 1.00x playback untouched (zero software resampler artifacts during normal flow).
 * - Hard 7s backlog cap trims stale chunks after network stalls to preserve real-time sync.
 * - Uses USAGE_ASSISTANCE_ACCESSIBILITY (excluded from AudioPlaybackCapture USAGE_MEDIA)
 *   + smooth AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK hold (2.4s) to avoid volume pumping.
 */
class PcmStreamPlayer(
    private val context: Context,
    private val onPacingChanged: ((speed: Float, mode: String, queueSec: Float) -> Unit)? = null,
) {
    companion object {
        private const val TAG = "PcmStreamPlayer"
        private const val SAMPLE_RATE = 24000
        private const val BYTES_PER_SEC = 48000f // 24kHz * 2 bytes/sample (PCM16 mono)

        // ~240ms jitter buffer before speaking each turn (eliminates mobile network stutters)
        private const val PREBUFFER_BYTES = 11520L
        private const val MAX_PREBUFFER_WAIT_MS = 280L
        private const val TURN_IDLE_RESET_MS = 450L

        // Anti-backlog protection if mobile network stalls then bursts
        private const val MAX_QUEUED_BYTES = 336000L // 7.0s
        private const val TRIM_TARGET_BYTES = 144000L // 3.0s

        // Hold AudioFocus ducking smoothly across short inter-sentence breaths
        private const val DUCK_RELEASE_DELAY_MS = 2400L
    }

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private val queueLock = Object()
    private val pcmQueue = ArrayDeque<ByteArray>()
    private var queuedBytes = 0L
    private var flushRequested = false
    private var feederThread: Thread? = null

    @Volatile
    private var running = true

    @Volatile
    private var audioTrack: AudioTrack? = null

    private var hasAudioFocus = false
    private var appliedTrackSpeed = 1.0f
    private var lastHudReportMs = 0L

    @Volatile
    var adaptivePacingEnabled: Boolean = true

    @Volatile
    var isMuted: Boolean = false
        set(value) {
            field = value
            try {
                audioTrack?.setVolume(if (value) 0f else 1f)
            } catch (_: Exception) {
            }
        }

    @Volatile
    var playbackSpeed: Float = 1.0f
        set(value) {
            field = value.coerceIn(0.90f, 1.50f)
        }

    private val audioAttributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private val audioFocusRequest: AudioFocusRequest =
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(audioAttributes)
            .setWillPauseWhenDucked(false)
            .setOnAudioFocusChangeListener { /* Keep streaming live voice */ }
            .build()

    private val abandonFocusRunnable = Runnable {
        if (hasAudioFocus) {
            audioManager.abandonAudioFocusRequest(audioFocusRequest)
            hasAudioFocus = false
        }
    }

    private fun ensureFeederStarted() {
        synchronized(queueLock) {
            if (!running || feederThread != null) return
            val t = Thread(::feedLoop, "cabin-pcm-player").apply {
                isDaemon = true
                priority = Thread.MAX_PRIORITY - 1
            }
            feederThread = t
            t.start()
        }
    }

    fun enqueuePcmBase64(pcmB64: String) {
        if (!running || pcmB64.isBlank()) return
        val pcmBytes = try {
            Base64.decode(pcmB64, Base64.DEFAULT)
        } catch (e: Exception) {
            Log.w(TAG, "Base64 decode error: ${e.message}")
            return
        }
        if (pcmBytes.isEmpty()) return

        ensureFeederStarted()
        synchronized(queueLock) {
            if (!running) return
            pcmQueue.addLast(pcmBytes)
            queuedBytes += pcmBytes.size

            if (adaptivePacingEnabled && queuedBytes > MAX_QUEUED_BYTES) {
                var dropped = 0
                while (queuedBytes > TRIM_TARGET_BYTES && pcmQueue.size > 2) {
                    val old = pcmQueue.removeFirst()
                    queuedBytes -= old.size
                    dropped++
                }
                if (dropped > 0) {
                    Log.w(TAG, "Trimmed $dropped stale live PCM chunks to stay in real-time sync")
                }
            }
            queueLock.notifyAll()
        }
    }

    fun clearQueue() {
        synchronized(queueLock) {
            pcmQueue.clear()
            queuedBytes = 0L
            flushRequested = true
            queueLock.notifyAll()
        }
    }

    private fun computeLivePacing(qDurSec: Float): Pair<Float, String> {
        val base = playbackSpeed.coerceIn(0.90f, 1.50f)
        if (!adaptivePacingEnabled) return base to "normal"
        return when {
            qDurSec <= 1.2f -> base to "normal"
            qDurSec <= 2.8f -> (base + 0.08f).coerceAtMost(1.40f) to "normal"
            qDurSec <= 4.5f -> (base + 0.18f).coerceAtMost(1.45f) to "concise"
            else -> (base + 0.28f).coerceAtMost(1.50f) to "summary"
        }
    }

    private fun ensureTrack(): AudioTrack? {
        audioTrack?.let {
            if (it.state == AudioTrack.STATE_INITIALIZED) return it
        }
        return try {
            val minBuf = AudioTrack.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            ).coerceAtLeast(8192)

            val track = AudioTrack.Builder()
                .setAudioAttributes(audioAttributes)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes((minBuf * 3).coerceAtLeast(32768))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()

            track.setVolume(if (isMuted) 0f else 1f)
            track.play()
            appliedTrackSpeed = 1.0f
            audioTrack = track
            track
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize 24kHz AudioTrack: ${e.message}")
            null
        }
    }

    private fun updateTrackSpeedIfNeeded(track: AudioTrack, targetSpeed: Float) {
        // Skip touching PlaybackParams at 1.00x to avoid unnecessary resampler artifacts
        if (abs(targetSpeed - appliedTrackSpeed) < 0.05f) return
        try {
            val params = track.playbackParams
            params.speed = targetSpeed
            params.pitch = 1.0f
            track.playbackParams = params
            appliedTrackSpeed = targetSpeed
        } catch (_: Exception) {
        }
    }

    private fun requestDuckingFocus() {
        mainHandler.post {
            mainHandler.removeCallbacks(abandonFocusRunnable)
            if (!hasAudioFocus) {
                val res = audioManager.requestAudioFocus(audioFocusRequest)
                hasAudioFocus = (res == AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
            }
        }
    }

    private fun scheduleDuckRelease() {
        mainHandler.post {
            mainHandler.removeCallbacks(abandonFocusRunnable)
            mainHandler.postDelayed(abandonFocusRunnable, DUCK_RELEASE_DELAY_MS)
        }
    }

    private fun reportPacingThrottled(speed: Float, mode: String, qSec: Float, force: Boolean = false) {
        val cb = onPacingChanged ?: return
        val now = System.currentTimeMillis()
        if (!force && (now - lastHudReportMs) < 250L) return
        lastHudReportMs = now
        cb(speed, mode, qSec)
    }

    private fun feedLoop() {
        var isPriming = true
        try {
            while (running) {
                val toWrite = ArrayList<ByteArray>(6)
                var remainingBytesSnapshot = 0L

                synchronized(queueLock) {
                    if (flushRequested) {
                        flushRequested = false
                        isPriming = true
                        try {
                            audioTrack?.pause()
                            audioTrack?.flush()
                            audioTrack?.play()
                        } catch (_: Exception) {
                        }
                    }

                    if (pcmQueue.isEmpty()) {
                        try {
                            queueLock.wait(TURN_IDLE_RESET_MS)
                        } catch (_: InterruptedException) {
                            return
                        }
                        if (!running) return
                        if (pcmQueue.isEmpty()) {
                            // Idle gap between turns -> re-arm jitter pre-buffer for next sentence
                            if (!isPriming) {
                                isPriming = true
                                reportPacingThrottled(playbackSpeed, "normal", 0f, force = true)
                            }
                            return@synchronized
                        }
                    }

                    if (isPriming) {
                        val primeStart = System.currentTimeMillis()
                        while (running && !flushRequested && queuedBytes < PREBUFFER_BYTES) {
                            val elapsed = System.currentTimeMillis() - primeStart
                            val remain = MAX_PREBUFFER_WAIT_MS - elapsed
                            if (remain <= 0L) break
                            try {
                                queueLock.wait(remain.coerceAtMost(40L))
                            } catch (_: InterruptedException) {
                                return
                            }
                        }
                        if (!running) return
                        if (flushRequested) return@synchronized
                        // Drain primed jitter burst into initial contiguous write
                        while (pcmQueue.isNotEmpty() && toWrite.size < 6) {
                            val c = pcmQueue.removeFirst()
                            queuedBytes = (queuedBytes - c.size).coerceAtLeast(0L)
                            toWrite.add(c)
                        }
                        isPriming = false
                    } else if (pcmQueue.isNotEmpty()) {
                        val c = pcmQueue.removeFirst()
                        queuedBytes = (queuedBytes - c.size).coerceAtLeast(0L)
                        toWrite.add(c)
                    }
                    remainingBytesSnapshot = queuedBytes
                }

                if (toWrite.isEmpty()) continue
                val track = ensureTrack() ?: continue
                requestDuckingFocus()

                var batchLeftBytes = toWrite.sumOf { it.size.toLong() }
                for (chunk in toWrite) {
                    if (!running || flushRequested) break
                    val qSec = (remainingBytesSnapshot + batchLeftBytes) / BYTES_PER_SEC
                    val (targetSpeed, mode) = computeLivePacing(qSec)
                    updateTrackSpeedIfNeeded(track, targetSpeed)
                    reportPacingThrottled(targetSpeed, mode, qSec)
                    try {
                        track.write(chunk, 0, chunk.size)
                    } catch (e: Exception) {
                        Log.w(TAG, "PCM write error: ${e.message}")
                    }
                    batchLeftBytes -= chunk.size
                }
                scheduleDuckRelease()
            }
        } finally {
            releaseTrackInternal()
        }
    }

    private fun releaseTrackInternal() {
        try {
            audioTrack?.pause()
            audioTrack?.flush()
            audioTrack?.release()
        } catch (_: Exception) {
        }
        audioTrack = null
    }

    fun release() {
        running = false
        mainHandler.removeCallbacks(abandonFocusRunnable)
        synchronized(queueLock) {
            pcmQueue.clear()
            queuedBytes = 0L
            flushRequested = true
            queueLock.notifyAll()
        }
        // If feeder thread was never started, ensure cleanup runs safely
        if (feederThread == null) {
            releaseTrackInternal()
        }
        mainHandler.post {
            if (hasAudioFocus) {
                audioManager.abandonAudioFocusRequest(audioFocusRequest)
                hasAudioFocus = false
            }
        }
    }
}
