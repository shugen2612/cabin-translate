// Cabin Translate — Minimalist Web Studio (Light/Dark + Direct Edge + 2-Way + Summary)

const TARGET_SAMPLE_RATE = 16000;

const el = {
  badgeConn: document.getElementById("badge-conn"),
  badgeAsr: document.getElementById("badge-asr"),
  badgeMt: document.getElementById("badge-mt"),
  banner: document.getElementById("banner-warning"),
  btnTab: document.getElementById("btn-tab"),
  btnMic: document.getElementById("btn-mic"),
  btnStop: document.getElementById("btn-stop"),
  btnReset: document.getElementById("btn-reset"),
  btnSummarize: document.getElementById("btn-summarize"),
  btnSummarizeFooter: document.getElementById("btn-summarize-footer"),
  btnCopyTranscript: document.getElementById("btn-copy-transcript"),
  btnExport: document.getElementById("btn-export"),
  btnTheme: document.getElementById("btn-theme"),
  iconMoon: document.getElementById("icon-moon"),
  iconSun: document.getElementById("icon-sun"),
  btnSettings: document.getElementById("btn-settings"),
  btnCloseSettings: document.getElementById("btn-close-settings"),
  btnDoneSettings: document.getElementById("btn-done-settings"),
  modalSettings: document.getElementById("modal-settings"),
  btnTwoWayToggle: document.getElementById("btn-twoway-toggle"),
  btnCloseTwoWay: document.getElementById("btn-close-twoway"),
  twoWayDrawer: document.getElementById("twoway-drawer"),
  chkTelemetry: document.getElementById("chk-telemetry"),
  metricsStrip: document.getElementById("metrics-strip"),
  selTgtLang: document.getElementById("sel-tgt-lang"),
  selMode: document.getElementById("sel-mode"),
  selVoice: document.getElementById("sel-voice"),
  txtGlossary: document.getElementById("txt-glossary"),
  txtApiKey: document.getElementById("txt-api-key"),
  btnToggleKey: document.getElementById("btn-toggle-key"),
  btnTestKey: document.getElementById("btn-test-key"),
  lblKeyStatus: document.getElementById("lbl-key-status"),
  badgeKeyMode: document.getElementById("badge-key-mode"),
  summaryPanel: document.getElementById("summary-panel"),
  summaryTitle: document.getElementById("summary-title"),
  summaryBody: document.getElementById("summary-body"),
  btnCopySummary: document.getElementById("btn-copy-summary"),
  btnCloseSummary: document.getElementById("btn-close-summary"),
  rngOrigVol: document.getElementById("rng-orig-vol"),
  lblOrigVol: document.getElementById("lbl-orig-vol"),
  chkPacing: document.getElementById("chk-pacing"),
  chkDirectEdge: document.getElementById("chk-direct-edge"),
  selPartnerLang: document.getElementById("sel-partner-lang"),
  btnReverseMic: document.getElementById("btn-reverse-mic"),
  badgeReverse: document.getElementById("badge-reverse"),
  vuBar: document.getElementById("vu-bar"),
  mAsr: document.getElementById("m-asr"),
  mMt: document.getElementById("m-mt"),
  mTts: document.getElementById("m-tts"),
  mTotal: document.getElementById("m-total"),
  mQueue: document.getElementById("m-queue"),
  mSpeed: document.getElementById("m-speed"),
  txtQuick: document.getElementById("txt-quick"),
  btnQuick: document.getElementById("btn-quick"),
  logList: document.getElementById("log-list"),
  segCount: document.getElementById("seg-count"),
};

// === Light / Matte Dark Theme ===
function applyTheme(theme) {
  const mode = theme === "dark" ? "dark" : "light";
  document.documentElement.setAttribute("data-theme", mode);
  localStorage.setItem("cabin_theme", mode);
  el.iconMoon?.classList.toggle("hidden", mode === "dark");
  el.iconSun?.classList.toggle("hidden", mode !== "dark");
}

applyTheme(localStorage.getItem("cabin_theme") || "light");

el.btnTheme?.addEventListener("click", () => {
  const cur = document.documentElement.getAttribute("data-theme") || "light";
  applyTheme(cur === "dark" ? "light" : "dark");
});

// === Settings Modal & Drawers ===
function setSettingsOpen(open) {
  el.modalSettings?.classList.toggle("hidden", !open);
}

el.btnSettings?.addEventListener("click", () => setSettingsOpen(true));
el.btnCloseSettings?.addEventListener("click", () => setSettingsOpen(false));
el.btnDoneSettings?.addEventListener("click", () => setSettingsOpen(false));
el.modalSettings?.addEventListener("click", (e) => {
  if (e.target === el.modalSettings) setSettingsOpen(false);
});
document.addEventListener("keydown", (e) => {
  if (e.key === "Escape") setSettingsOpen(false);
});

el.btnTwoWayToggle?.addEventListener("click", () => {
  const willShow = el.twoWayDrawer?.classList.contains("hidden");
  el.twoWayDrawer?.classList.toggle("hidden", !willShow);
  el.btnTwoWayToggle.classList.toggle("active", Boolean(willShow));
});

el.btnCloseTwoWay?.addEventListener("click", () => {
  el.twoWayDrawer?.classList.add("hidden");
  el.btnTwoWayToggle?.classList.remove("active");
});

function applyTelemetryPref(enabled) {
  document.body.classList.toggle("show-telemetry", Boolean(enabled));
  el.metricsStrip?.classList.toggle("hidden", !enabled);
  if (el.chkTelemetry) el.chkTelemetry.checked = Boolean(enabled);
  localStorage.setItem("cabin_show_telemetry", enabled ? "1" : "0");
}

applyTelemetryPref(localStorage.getItem("cabin_show_telemetry") === "1");
el.chkTelemetry?.addEventListener("change", () => {
  applyTelemetryPref(el.chkTelemetry.checked);
});

// === Hybrid BYOK (Bring Your Own Gemini API Key — Stored Locally Only) ===
const BYOK_WS_BASE =
  "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent";
const PRESET_STUDIO_VOICES = new Set(["Kore", "Aoede", "Puck", "Charon"]);

function getUserApiKey() {
  return (el.txtApiKey?.value || localStorage.getItem("cabin_user_api_key") || "").trim();
}

function updateKeyModeBadge() {
  const hasKey = Boolean(getUserApiKey());
  if (el.badgeKeyMode) {
    el.badgeKeyMode.textContent = hasKey ? "Đang dùng Key cá nhân" : "Dùng máy chủ mặc định";
    el.badgeKeyMode.classList.toggle("active", hasKey);
  }
}

if (el.txtApiKey) {
  el.txtApiKey.value = localStorage.getItem("cabin_user_api_key") || "";
  updateKeyModeBadge();
  el.txtApiKey.addEventListener("input", () => {
    const val = el.txtApiKey.value.trim();
    if (val) localStorage.setItem("cabin_user_api_key", val);
    else localStorage.removeItem("cabin_user_api_key");
    updateKeyModeBadge();
  });
}

el.btnToggleKey?.addEventListener("click", () => {
  if (!el.txtApiKey) return;
  const hidden = el.txtApiKey.type === "password";
  el.txtApiKey.type = hidden ? "text" : "password";
  el.btnToggleKey.textContent = hidden ? "Ẩn" : "Hiện";
});

el.btnTestKey?.addEventListener("click", async () => {
  const key = getUserApiKey();
  if (!key) {
    if (el.lblKeyStatus) el.lblKeyStatus.textContent = "Đang để trống — ứng dụng sẽ dùng máy chủ mặc định.";
    return;
  }
  el.btnTestKey.disabled = true;
  if (el.lblKeyStatus) el.lblKeyStatus.textContent = "Đang kiểm tra khóa với Google...";
  try {
    const res = await fetch(
      `https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite?key=${encodeURIComponent(key)}`
    );
    if (res.ok) {
      if (el.lblKeyStatus) el.lblKeyStatus.textContent = "Key hợp lệ — sẵn sàng kết nối thẳng Google (miễn phí, không qua máy chủ trung gian).";
    } else {
      if (el.lblKeyStatus) el.lblKeyStatus.textContent = `Key không hợp lệ hoặc bị hạn chế (HTTP ${res.status}). Hãy kiểm tra lại mã AIza...`;
    }
  } catch (err) {
    if (el.lblKeyStatus) el.lblKeyStatus.textContent = `Không kết nối được tới Google: ${err.message}`;
  } finally {
    el.btnTestKey.disabled = false;
  }
});

function buildClientLiveSetup(targetLang, voice, speakerMode, glossary) {
  const cleanGlossary = (glossary || "").trim().slice(0, 600);
  const glossaryPart = cleanGlossary
    ? ` Từ điển thuật ngữ & tên riêng bắt buộc tuân thủ: ${cleanGlossary}.`
    : "";
  const speakerPart = speakerMode === "multi_speaker"
    ? " Video có nhiều diễn giả khác nhau: bám sát và phân biệt rõ ngữ điệu, sắc thái, giới tính giọng nói của từng người đang phát biểu."
    : "";
  const sysInst =
    `Bạn là phiên dịch viên lồng tiếng cabin trực tiếp sang ngôn ngữ mã ${targetLang}. ` +
    `Dịch tự nhiên, truyền cảm, bám sát cảm xúc, nhịp nói và ngữ điệu của diễn giả gốc.` +
    `${speakerPart}${glossaryPart}`;

  const genCfg = {
    responseModalities: ["AUDIO"],
    translationConfig: {
      targetLanguageCode: targetLang,
      echoTargetLanguage: false,
    },
  };
  if (speakerMode !== "multi_speaker" && String(voice || "").startsWith("gemini:")) {
    const voiceName = voice.split(":")[1];
    if (PRESET_STUDIO_VOICES.has(voiceName)) {
      genCfg.speechConfig = {
        voiceConfig: { prebuiltVoiceConfig: { voiceName } },
      };
    }
  }
  return {
    setup: {
      model: "models/gemini-4-live-translate",
      systemInstruction: { parts: [{ text: sysInst }] },
      inputAudioTranscription: {},
      outputAudioTranscription: {},
      contextWindowCompression: { slidingWindow: {} },
      generationConfig: genCfg,
    },
  };
}

// === Audio & WebSocket State ===
let ws = null;
let directEdgeActive = false;
let directInBuf = [];
let directOutBuf = [];
let directFlushTimer = null;
let directSpeechOnsetTs = 0;
let directFirstAudioMs = 0;
let directSegId = 0;

let revWs = null;
let revDirectEdge = false;
let revStream = null;
let revCtx = null;
let revSource = null;
let revScript = null;
let revMute = null;
let revInBuf = [];
let revOutBuf = [];
let revFlushTimer = null;

let mediaStream = null;
let audioCtx = null;
let sourceNode = null;
let muteGainNode = null;
let duckGainNode = null;
let scriptNode = null;
let lastPacingModeSent = "normal";
let activeCaptureMode = null;
const experimentRows = [];

// === Adaptive Pacing TTS Audio Queue (Cascaded) + Zero-Gap 24kHz PCM Streamer (Live E2E) ===
const ttsQueue = [];
let isPlayingAudio = false;
let currentAudio = null;
let currentRemainingSec = 0;

let liveOutCtx = null;
let liveNextPlayTime = 0;

function getLiveBufferedSec() {
  if (!liveOutCtx) return 0;
  return Math.max(0, liveNextPlayTime - liveOutCtx.currentTime);
}

function enqueueLivePcmChunk(pcmB64, sampleRate = 24000, latencyMs = 0) {
  if (!liveOutCtx) {
    liveOutCtx = new (window.AudioContext || window.webkitAudioContext)({ sampleRate });
    liveNextPlayTime = liveOutCtx.currentTime;
  }
  if (liveOutCtx.state === "suspended") {
    liveOutCtx.resume().catch(() => {});
  }

  const binary = atob(pcmB64);
  const byteLen = binary.length - (binary.length % 2);
  if (byteLen <= 0) return;

  const bytes = new Uint8Array(byteLen);
  for (let i = 0; i < byteLen; i++) bytes[i] = binary.charCodeAt(i);
  const int16 = new Int16Array(bytes.buffer);
  const float32 = new Float32Array(int16.length);
  for (let i = 0; i < int16.length; i++) float32[i] = int16[i] / 32768.0;

  const audioBuf = liveOutCtx.createBuffer(1, float32.length, sampleRate);
  audioBuf.copyToChannel(float32, 0);

  const src = liveOutCtx.createBufferSource();
  src.buffer = audioBuf;
  const qDur = getLiveBufferedSec();
  const { speed } = computeAdaptivePacing(qDur);
  src.playbackRate.value = speed;
  src.connect(liveOutCtx.destination);

  const now = liveOutCtx.currentTime;
  if (liveNextPlayTime < now) liveNextPlayTime = now + 0.02;
  src.start(liveNextPlayTime);
  liveNextPlayTime += audioBuf.duration / speed;

  if (latencyMs > 0) {
    el.mTotal.textContent = `${Math.round(latencyMs)} ms`;
  }
}

function getQueuedDurationSec() {
  let total = currentRemainingSec + getLiveBufferedSec();
  for (const item of ttsQueue) {
    total += item.durationSec;
  }
  return total;
}

function computeAdaptivePacing(qDurSec) {
  if (!el.chkPacing.checked) {
    return { speed: 1.0, mode: "normal" };
  }
  if (qDurSec <= 1.5) return { speed: 1.0, mode: "normal" };
  if (qDurSec <= 3.5) return { speed: 1.12, mode: "normal" };
  if (qDurSec <= 6.0) return { speed: 1.25, mode: "concise" };
  return { speed: 1.35, mode: "summary" };
}

function updatePacingHUD() {
  const qDur = getQueuedDurationSec();
  const { speed, mode } = computeAdaptivePacing(qDur);
  el.mQueue.textContent = `${qDur.toFixed(1)}s`;
  el.mSpeed.textContent = `${speed.toFixed(2)}x (${mode})`;

  if (currentAudio) {
    currentAudio.playbackRate = speed;
  }
  if (ws && ws.readyState === WebSocket.OPEN && !directEdgeActive && mode !== lastPacingModeSent) {
    lastPacingModeSent = mode;
    ws.send(JSON.stringify({ type: "pacing", pacing_mode: mode, queue_duration_sec: qDur }));
  }
}

function updateDuckingGain() {
  if (!duckGainNode || !audioCtx || activeCaptureMode !== "tab") return;
  const userRatio = Number(el.rngOrigVol.value) / 100.0;
  const ttsActive = isPlayingAudio || getLiveBufferedSec() > 0.05;
  const targetGain = ttsActive
    ? userRatio
    : Math.min(1.0, userRatio > 0 ? userRatio * 1.8 : 0);
  duckGainNode.gain.setTargetAtTime(targetGain, audioCtx.currentTime, 0.12);
}

setInterval(() => {
  if (currentAudio && !currentAudio.paused && isFinite(currentAudio.duration)) {
    currentRemainingSec = Math.max(0, (currentAudio.duration - currentAudio.currentTime) / (currentAudio.playbackRate || 1));
  } else {
    currentRemainingSec = 0;
  }
  updateDuckingGain();
  updatePacingHUD();
}, 200);

async function enqueueTtsAudio(base64Audio, segmentId, audioMime = "audio/wav") {
  const binary = atob(base64Audio);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i);
  const blob = new Blob([bytes], { type: audioMime });
  const url = URL.createObjectURL(blob);

  const bytesPerSec = audioMime.includes("wav") ? 44100 : 6000;
  const estDuration = Math.max(0.6, bytes.length / bytesPerSec);
  ttsQueue.push({ url, durationSec: estDuration, segmentId });

  if (el.chkPacing.checked) {
    while (getQueuedDurationSec() > 10.0 && ttsQueue.length > 2) {
      const dropped = ttsQueue.shift();
      URL.revokeObjectURL(dropped.url);
    }
  }

  updatePacingHUD();
  if (!isPlayingAudio) {
    playNextInQueue();
  }
}

function playNextInQueue() {
  if (ttsQueue.length === 0) {
    isPlayingAudio = false;
    currentAudio = null;
    currentRemainingSec = 0;
    updatePacingHUD();
    return;
  }
  isPlayingAudio = true;
  const item = ttsQueue.shift();
  const audio = new Audio(item.url);
  audio.preservesPitch = true;
  const { speed } = computeAdaptivePacing(getQueuedDurationSec() + item.durationSec);
  audio.playbackRate = speed;
  currentAudio = audio;

  audio.onended = () => {
    URL.revokeObjectURL(item.url);
    playNextInQueue();
  };
  audio.onerror = () => {
    URL.revokeObjectURL(item.url);
    playNextInQueue();
  };
  audio.play().catch((err) => {
    console.warn("Autoplay blocked:", err);
    URL.revokeObjectURL(item.url);
    playNextInQueue();
  });
}

// === Audio Downsampler (Browser SampleRate -> 16kHz Int16 PCM) ===
function downsampleToPcm16(float32Buffer, inputSampleRate) {
  if (inputSampleRate === TARGET_SAMPLE_RATE) {
    const out = new Int16Array(float32Buffer.length);
    for (let i = 0; i < float32Buffer.length; i++) {
      const s = Math.max(-1, Math.min(1, float32Buffer[i]));
      out[i] = s < 0 ? s * 0x8000 : s * 0x7fff;
    }
    return out.buffer;
  }
  const ratio = inputSampleRate / TARGET_SAMPLE_RATE;
  const newLength = Math.round(float32Buffer.length / ratio);
  const result = new Int16Array(newLength);
  let offsetResult = 0;
  let offsetBuffer = 0;
  while (offsetResult < result.length) {
    const nextOffsetBuffer = Math.round((offsetResult + 1) * ratio);
    let accum = 0;
    let count = 0;
    for (let i = offsetBuffer; i < nextOffsetBuffer && i < float32Buffer.length; i++) {
      accum += float32Buffer[i];
      count++;
    }
    const sample = count > 0 ? Math.max(-1, Math.min(1, accum / count)) : 0;
    result[offsetResult] = sample < 0 ? sample * 0x8000 : sample * 0x7fff;
    offsetResult++;
    offsetBuffer = nextOffsetBuffer;
  }
  return result.buffer;
}

function showBanner(msg) {
  if (!msg) {
    el.banner.classList.add("hidden");
    el.banner.textContent = "";
    return;
  }
  el.banner.textContent = msg;
  el.banner.classList.remove("hidden");
}

function syncVoiceOptionsForTargetLang() {
  const isVi = el.selTgtLang.value === "vi";
  for (const opt of el.selVoice.options) {
    if (opt.dataset.viOnly === "true") {
      opt.disabled = !isVi;
    }
  }
  if (!isVi && el.selVoice.value.startsWith("piper:")) {
    el.selVoice.value = "gtts:auto";
  } else if (el.selVoice.selectedOptions[0]?.disabled) {
    el.selVoice.value = "gtts:auto";
  }
}

function appendSegmentLog(evt) {
  const empty = el.logList.querySelector(".empty-state");
  if (empty) empty.remove();

  const qDur = getQueuedDurationSec();
  const { speed } = computeAdaptivePacing(qDur);

  const m = evt.metrics || {};
  el.mAsr.textContent = `${Math.round(m.asr_ms || 0)} ms`;
  el.mMt.textContent = `${Math.round(m.translate_ms || 0)} ms`;
  el.mTts.textContent = `${Math.round(m.tts_ms || 0)} ms`;
  el.mTotal.textContent = `${Math.round(m.total_ms || 0)} ms`;

  experimentRows.push({
    timestamp: new Date().toISOString(),
    segment_id: evt.segment_id,
    asr_ms: m.asr_ms || 0,
    translate_ms: m.translate_ms || 0,
    tts_ms: m.tts_ms || 0,
    total_ms: m.total_ms || 0,
    queue_dur_sec: Number(qDur.toFixed(2)),
    playback_speed: speed,
    pacing_mode: evt.pacing_mode_used,
    adaptive_pacing: el.chkPacing.checked,
    source_en: evt.source_en,
    target_vi: evt.target_vi,
  });
  el.segCount.textContent = `${experimentRows.length} đoạn`;

  const card = document.createElement("article");
  card.className = "seg-item";
  const srcLine = evt.source_en && !String(evt.source_en).startsWith("(Audio")
    ? `<div class="seg-en">${escapeHtml(evt.source_en)}</div>`
    : "";
  card.innerHTML = `
    <div class="seg-vi">${escapeHtml(evt.target_vi)}</div>
    ${srcLine}
    <div class="seg-meta">
      <span>#${evt.segment_id} · ${escapeHtml(evt.translator_backend || "live")} · ${escapeHtml(evt.pacing_mode_used || "normal")}</span>
      <span>ASR ${Math.round(m.asr_ms || 0)}ms · Dịch ${Math.round(m.translate_ms || 0)}ms · TTS ${Math.round(m.tts_ms || 0)}ms · Tổng ${Math.round(m.total_ms || 0)}ms</span>
    </div>
  `;
  el.logList.prepend(card);
}

function escapeHtml(str) {
  return String(str)
    .replaceAll("&", "&amp;")
    .replaceAll("<", "&lt;")
    .replaceAll(">", "&gt;");
}

function resolveVoiceAndSpeaker() {
  const v = el.selVoice.value;
  if (v === "multi:speakers") {
    return { voice: "live:clone", speakerMode: "multi_speaker" };
  }
  return {
    voice: v,
    speakerMode: v.startsWith("gemini:") ? "single_voice" : "auto",
  };
}

function arrayBufferToBase64(buffer) {
  const bytes = new Uint8Array(buffer);
  let binary = "";
  const chunk = 0x8000;
  for (let i = 0; i < bytes.length; i += chunk) {
    binary += String.fromCharCode.apply(null, bytes.subarray(i, i + chunk));
  }
  return binary ? btoa(binary) : "";
}

function sendConfig() {
  if (ws && ws.readyState === WebSocket.OPEN && !directEdgeActive) {
    const { voice, speakerMode } = resolveVoiceAndSpeaker();
    ws.send(JSON.stringify({
      type: "config",
      mode: el.selMode.value,
      source_lang: "auto",
      target_lang: el.selTgtLang.value,
      voice,
      speaker_mode: speakerMode,
      adaptive_pacing_enabled: el.chkPacing.checked,
      glossary: (el.txtGlossary?.value || "").trim(),
    }));
  }
}

function flushDirectTranscript() {
  if (directFlushTimer) {
    clearTimeout(directFlushTimer);
    directFlushTimer = null;
  }
  const src = directInBuf.join("").trim();
  const tgt = directOutBuf.join("").trim();
  if (!src && !tgt) return;
  directInBuf = [];
  directOutBuf = [];
  directSegId += 1;
  const lat = directFirstAudioMs || 1200;
  appendSegmentLog({
    segment_id: directSegId,
    source_lang: "auto",
    target_lang: el.selTgtLang.value,
    source_en: src || "(Audio trực tiếp)",
    target_vi: tgt || "(Đang phát thuyết minh)",
    translator_backend: "google-edge",
    tts_voice_used: el.selVoice.value,
    pacing_mode_used: "direct_edge",
    metrics: { asr_ms: 0, translate_ms: lat, tts_ms: 0, total_ms: lat },
  });
  directSpeechOnsetTs = 0;
  directFirstAudioMs = 0;
}

async function openDirectEdgeSocket(targetLang, voice, speakerMode, glossary, onAudio, onTranscript, onClosed, onGoAway = null) {
  const userKey = getUserApiKey();
  let wsUrl;
  let setupMessage;

  if (userKey) {
    wsUrl = `${BYOK_WS_BASE}?key=${encodeURIComponent(userKey)}`;
    setupMessage = buildClientLiveSetup(targetLang, voice, speakerMode, glossary);
  } else {
    const res = await fetch("/api/ephemeral-token", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        target_lang: targetLang,
        voice,
        speaker_mode: speakerMode,
        glossary,
      }),
    });
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    const tok = await res.json();
    wsUrl = tok.ws_url;
    setupMessage = tok.setup_message;
  }

  return await new Promise((resolve, reject) => {
    const socket = new WebSocket(wsUrl);
    socket.__handedOff = false;
    let settled = false;
    const timer = setTimeout(() => {
      if (!settled) {
        settled = true;
        try { socket.close(); } catch {}
        reject(new Error("Direct Edge timeout"));
      }
    }, 8000);

    socket.onopen = () => {
      socket.send(JSON.stringify(setupMessage));
    };

    socket.onmessage = async (event) => {
      const txt = event.data instanceof Blob ? await event.data.text() : event.data;
      let data;
      try { data = JSON.parse(txt); } catch { return; }

      if (data.setupComplete && !settled) {
        settled = true;
        clearTimeout(timer);
        resolve(socket);
        return;
      }

      if (data.goAway) {
        if (!socket.__handedOff && typeof onGoAway === "function") {
          onGoAway(socket);
        }
        return;
      }

      if (socket.__handedOff) return;

      const sc = data.serverContent;
      if (!sc) return;
      if (sc.modelTurn && Array.isArray(sc.modelTurn.parts)) {
        for (const part of sc.modelTurn.parts) {
          if (part.inlineData && part.inlineData.data) {
            onAudio(part.inlineData.data);
          }
        }
      }
      if (sc.inputTranscription && sc.inputTranscription.text) {
        onTranscript("in", sc.inputTranscription.text, false);
      }
      if (sc.outputTranscription && sc.outputTranscription.text) {
        onTranscript("out", sc.outputTranscription.text, false);
      }
      if (sc.turnComplete) {
        onTranscript("done", "", true);
      }
    };

    socket.onerror = () => {
      if (!settled) {
        settled = true;
        clearTimeout(timer);
        reject(new Error("Direct Edge WS error"));
      }
    };
    socket.onclose = () => {
      if (!settled) {
        settled = true;
        clearTimeout(timer);
        reject(new Error("Direct Edge closed before setup"));
      } else if (!socket.__handedOff) {
        onClosed();
      }
    };
  });
}

let goAwayHandoffInFlight = false;

async function handleMainGoAway(oldSocket) {
  if (goAwayHandoffInFlight || ws !== oldSocket || !activeCaptureMode) return;
  goAwayHandoffInFlight = true;
  flushDirectTranscript();
  try {
    const { voice, speakerMode } = resolveVoiceAndSpeaker();
    const nextSocket = await openDirectEdgeSocket(
      el.selTgtLang.value,
      voice,
      speakerMode,
      (el.txtGlossary?.value || "").trim(),
      (pcmB64) => {
        if (!directFirstAudioMs && directSpeechOnsetTs) {
          directFirstAudioMs = Math.min(8000, Math.round(performance.now() - directSpeechOnsetTs));
        }
        enqueueLivePcmChunk(pcmB64, 24000, directFirstAudioMs || 0);
      },
      (kind, text, done) => {
        if (kind === "in") directInBuf.push(text);
        else if (kind === "out") {
          directOutBuf.push(text);
          const cur = directOutBuf.join("").trim();
          if (/[.!?。！？]$/.test(cur) && cur.length >= 12) flushDirectTranscript();
          else {
            if (directFlushTimer) clearTimeout(directFlushTimer);
            directFlushTimer = setTimeout(flushDirectTranscript, 900);
          }
        } else if (done) {
          flushDirectTranscript();
        }
      },
      () => stopCapture(),
      (s) => handleMainGoAway(s),
    );
    if (ws === oldSocket && activeCaptureMode) {
      oldSocket.__handedOff = true;
      ws = nextSocket;
      try { oldSocket.close(1000, "GoAway handoff"); } catch {}
    } else {
      nextSocket.__handedOff = true;
      try { nextSocket.close(); } catch {}
    }
  } catch (err) {
    console.warn("GoAway seamless handoff failed:", err.message);
  } finally {
    goAwayHandoffInFlight = false;
  }
}

function setRunningUi(running, statusLabel) {
  el.btnTab.disabled = running;
  el.btnMic.disabled = running;
  el.btnTab.classList.toggle("hidden", running);
  el.btnMic.classList.toggle("hidden", running);
  el.btnStop.disabled = !running;
  el.btnStop.classList.toggle("hidden", !running);
  el.badgeConn.textContent = statusLabel;
  el.badgeConn.className = running ? "status-pill badge-on" : "status-pill badge-off";
}

function dispatchCapturedPcm(pcm16Buffer, rms) {
  el.vuBar.style.width = `${Math.min(100, Math.round(rms * 450))}%`;
  if (rms > 0.01 && !directSpeechOnsetTs) directSpeechOnsetTs = performance.now();

  if (ws && ws.readyState === WebSocket.OPEN) {
    if (directEdgeActive) {
      ws.send(JSON.stringify({
        realtimeInput: {
          audio: {
            mimeType: "audio/pcm;rate=16000",
            data: arrayBufferToBase64(pcm16Buffer),
          },
        },
      }));
    } else {
      ws.send(pcm16Buffer);
    }
  }
}

async function createPcmCaptureNode(ctx, onChunk) {
  if (ctx.audioWorklet && typeof AudioWorkletNode !== "undefined") {
    try {
      await ctx.audioWorklet.addModule("/static/pcm-worklet.js");
      const worklet = new AudioWorkletNode(ctx, "cabin-pcm-processor", {
        numberOfInputs: 1,
        numberOfOutputs: 1,
        channelCount: 2,
      });
      worklet.port.onmessage = (e) => {
        if (e.data && e.data.pcm) onChunk(e.data.pcm, e.data.rms || 0);
      };
      return worklet;
    } catch (err) {
      console.warn("AudioWorklet unavailable, using ScriptProcessor fallback:", err.message);
    }
  }
  const proc = ctx.createScriptProcessor(4096, 1, 1);
  proc.onaudioprocess = (event) => {
    const input = event.inputBuffer.getChannelData(0);
    let sum = 0;
    for (let i = 0; i < input.length; i++) sum += input[i] * input[i];
    const rms = Math.sqrt(sum / input.length);
    onChunk(downsampleToPcm16(input, ctx.sampleRate), rms);
  };
  return proc;
}

async function startAudioPipeline(mode) {
  audioCtx = new (window.AudioContext || window.webkitAudioContext)();
  await audioCtx.resume().catch(() => {});
  sourceNode = audioCtx.createMediaStreamSource(mediaStream);
  scriptNode = await createPcmCaptureNode(audioCtx, dispatchCapturedPcm);
  if (!audioCtx || !sourceNode) return; // stopped while worklet was loading

  muteGainNode = audioCtx.createGain();
  muteGainNode.gain.value = 0;
  sourceNode.connect(scriptNode);
  scriptNode.connect(muteGainNode);
  muteGainNode.connect(audioCtx.destination);

  if (mode === "tab") {
    duckGainNode = audioCtx.createGain();
    duckGainNode.gain.value = Number(el.rngOrigVol.value) / 100.0;
    sourceNode.connect(duckGainNode);
    duckGainNode.connect(audioCtx.destination);
  }
}

async function startCapture(mode) {
  showBanner("");
  activeCaptureMode = mode;
  directEdgeActive = false;
  try {
    if (mode === "tab") {
      mediaStream = await navigator.mediaDevices.getDisplayMedia({
        video: true,
        audio: {
          echoCancellation: false,
          noiseSuppression: false,
          autoGainControl: false,
          suppressLocalAudioPlayback: true,
        },
      });
      mediaStream.getVideoTracks().forEach((t) => t.stop());
      if (mediaStream.getAudioTracks().length === 0) {
        stopCapture();
        showBanner("Bạn chưa bật tùy chọn 'Chia sẻ âm thanh của tab' (Share tab audio). Hãy thử lại và bật tùy chọn đó.");
        return;
      }
    } else {
      mediaStream = await navigator.mediaDevices.getUserMedia({ audio: true });
    }
  } catch (err) {
    showBanner(`Không thể bắt âm thanh: ${err.message}`);
    return;
  }

  mediaStream.getAudioTracks()[0].onended = () => stopCapture();

  const hasUserKey = Boolean(getUserApiKey());
  const wantDirect = hasUserKey || (el.selMode.value === "live_e2e" && el.chkDirectEdge?.checked);
  if (wantDirect) {
    try {
      el.badgeConn.textContent = "Đang kết nối...";
      const { voice, speakerMode } = resolveVoiceAndSpeaker();
      ws = await openDirectEdgeSocket(
        el.selTgtLang.value,
        voice,
        speakerMode,
        (el.txtGlossary?.value || "").trim(),
        (pcmB64) => {
          if (!directFirstAudioMs && directSpeechOnsetTs) {
            directFirstAudioMs = Math.min(8000, Math.round(performance.now() - directSpeechOnsetTs));
          }
          enqueueLivePcmChunk(pcmB64, 24000, directFirstAudioMs || 0);
        },
        (kind, text, done) => {
          if (kind === "in") directInBuf.push(text);
          else if (kind === "out") {
            directOutBuf.push(text);
            const cur = directOutBuf.join("").trim();
            if (/[.!?。！？]$/.test(cur) && cur.length >= 12) flushDirectTranscript();
            else {
              if (directFlushTimer) clearTimeout(directFlushTimer);
              directFlushTimer = setTimeout(flushDirectTranscript, 900);
            }
          } else if (done) {
            flushDirectTranscript();
          }
        },
        () => stopCapture(),
        (s) => handleMainGoAway(s),
      );
      directEdgeActive = true;
      setRunningUi(true, mode === "tab" ? "Đang dịch Tab" : "Đang dịch Micro");
      el.badgeMt.textContent = hasUserKey ? "MT: Key cá nhân (Google)" : "MT: Google Edge";
      await startAudioPipeline(mode);
      return;
    } catch (err) {
      if (hasUserKey) {
        stopCapture();
        showBanner("API Key cá nhân không hợp lệ hoặc đã hết hạn mức. Mở Cài đặt (⚙️) để kiểm tra lại hoặc xóa trống để dùng máy chủ mặc định.");
        return;
      }
      console.warn("Direct Edge fallback to Relay:", err.message);
    }
  }

  const wsProto = location.protocol === "https:" ? "wss" : "ws";
  ws = new WebSocket(`${wsProto}://${location.host}/ws/cabin`);

  ws.onopen = () => {
    setRunningUi(true, mode === "tab" ? "Đang dịch Tab" : "Đang dịch Micro");
    sendConfig();
    startAudioPipeline(mode);
  };

  ws.onmessage = (event) => {
    const data = JSON.parse(event.data);
    if (data.type === "segment") {
      showBanner("");
      appendSegmentLog(data);
      enqueueTtsAudio(data.audio_b64, data.segment_id, data.audio_mime || "audio/wav");
    } else if (data.type === "live_audio") {
      showBanner("");
      enqueueLivePcmChunk(data.pcm_b64, data.sample_rate || 24000, data.latency_ms || 0);
    } else if (data.type === "live_transcript") {
      appendSegmentLog(data);
    } else if (data.type === "status" && data.code === "LIVE_E2E_READY") {
      el.badgeMt.textContent = "MT: gemini-4-live-translate";
      showBanner("");
    } else if (data.type === "warning" || data.type === "error") {
      showBanner(data.message || "Có sự cố kết nối âm thanh.");
    }
  };

  ws.onclose = () => {
    stopCapture();
  };
}

function stopCapture() {
  goAwayHandoffInFlight = false;
  if (directFlushTimer) { clearTimeout(directFlushTimer); directFlushTimer = null; }
  directInBuf = [];
  directOutBuf = [];
  directSpeechOnsetTs = 0;
  directFirstAudioMs = 0;
  if (scriptNode) {
    try { if (scriptNode.port) scriptNode.port.onmessage = null; } catch {}
    try { scriptNode.disconnect(); } catch {}
    scriptNode = null;
  }
  if (sourceNode) { sourceNode.disconnect(); sourceNode = null; }
  if (muteGainNode) { muteGainNode.disconnect(); muteGainNode = null; }
  if (duckGainNode) { duckGainNode.disconnect(); duckGainNode = null; }
  if (liveOutCtx) {
    liveOutCtx.close().catch(() => {});
    liveOutCtx = null;
    liveNextPlayTime = 0;
  }
  activeCaptureMode = null;
  if (audioCtx) { audioCtx.close().catch(() => {}); audioCtx = null; }
  if (mediaStream) {
    mediaStream.getTracks().forEach((t) => t.stop());
    mediaStream = null;
  }
  if (ws) {
    if (ws.readyState === WebSocket.OPEN) {
      if (!directEdgeActive) {
        ws.send(JSON.stringify({ type: "flush" }));
      }
      ws.close();
    }
    ws = null;
  }
  directEdgeActive = false;
  el.vuBar.style.width = "0%";
  setRunningUi(false, "Sẵn sàng");
}

// === Event Bindings ===
el.btnTab.addEventListener("click", () => startCapture("tab"));
el.btnMic.addEventListener("click", () => startCapture("mic"));
el.btnStop.addEventListener("click", () => stopCapture());

el.selTgtLang.addEventListener("change", () => {
  localStorage.setItem("cabin_target_lang", el.selTgtLang.value);
  syncVoiceOptionsForTargetLang();
  sendConfig();
});

el.selMode.addEventListener("change", () => {
  if (el.selMode.value === "live_e2e") {
    el.selVoice.value = "live:clone";
  } else if (el.selVoice.value === "live:clone") {
    el.selVoice.value = "gtts:auto";
  }
  sendConfig();
});

el.selVoice.addEventListener("change", sendConfig);

if (el.txtGlossary) {
  el.txtGlossary.value = localStorage.getItem("cabin_glossary") || "";
  el.txtGlossary.addEventListener("change", () => {
    localStorage.setItem("cabin_glossary", el.txtGlossary.value.trim());
    sendConfig();
  });
}

el.rngOrigVol.addEventListener("input", () => {
  el.lblOrigVol.textContent = `${el.rngOrigVol.value}%`;
  updateDuckingGain();
});

el.chkPacing.addEventListener("change", () => {
  sendConfig();
  updatePacingHUD();
});

// === Tier 2: Bi-Directional Reverse Mic ===
function flushReverseTranscript() {
  if (revFlushTimer) { clearTimeout(revFlushTimer); revFlushTimer = null; }
  const src = revInBuf.join("").trim();
  const tgt = revOutBuf.join("").trim();
  if (!src && !tgt) return;
  revInBuf = [];
  revOutBuf = [];
  directSegId += 1;
  appendSegmentLog({
    segment_id: directSegId,
    source_lang: "auto",
    target_lang: el.selPartnerLang.value,
    source_en: `Bạn: ${src || "(Micro)"}`,
    target_vi: `→ Đối phương: ${tgt || "(Đang phát giọng dịch ngược)"}`,
    translator_backend: revDirectEdge ? "2-way-edge" : "2-way-relay",
    tts_voice_used: "live:clone",
    pacing_mode_used: "2way",
    metrics: { asr_ms: 0, translate_ms: 1200, tts_ms: 0, total_ms: 1200 },
  });
}

function stopReverseMic() {
  if (revFlushTimer) { clearTimeout(revFlushTimer); revFlushTimer = null; }
  revInBuf = [];
  revOutBuf = [];
  if (revScript) { try { revScript.disconnect(); } catch {} revScript = null; }
  if (revSource) { try { revSource.disconnect(); } catch {} revSource = null; }
  if (revMute) { try { revMute.disconnect(); } catch {} revMute = null; }
  if (revCtx) { revCtx.close().catch(() => {}); revCtx = null; }
  if (revStream) { revStream.getTracks().forEach((t) => t.stop()); revStream = null; }
  if (revWs) { try { revWs.close(); } catch {} revWs = null; }
  revDirectEdge = false;
  if (el.btnReverseMic) {
    el.btnReverseMic.classList.remove("active");
    el.btnReverseMic.textContent = "Nói dịch ngược cho đối phương";
  }
  if (el.badgeReverse) {
    el.badgeReverse.textContent = "Chiều ngược: Tắt";
    el.badgeReverse.className = "status-pill badge-off";
  }
}

async function toggleReverseMic() {
  if (revWs || revStream) {
    stopReverseMic();
    return;
  }
  showBanner("");
  const partnerLang = el.selPartnerLang.value || "en";
  try {
    revStream = await navigator.mediaDevices.getUserMedia({
      audio: { echoCancellation: true, noiseSuppression: true, autoGainControl: true },
    });
  } catch (err) {
    showBanner(`Không mở được Micro 2 chiều: ${err.message}`);
    return;
  }

  const startRevAudio = async () => {
    revCtx = new (window.AudioContext || window.webkitAudioContext)();
    await revCtx.resume().catch(() => {});
    revSource = revCtx.createMediaStreamSource(revStream);
    revScript = await createPcmCaptureNode(revCtx, (pcm) => {
      if (!revWs || revWs.readyState !== WebSocket.OPEN) return;
      if (revDirectEdge) {
        revWs.send(JSON.stringify({
          realtimeInput: { audio: { mimeType: "audio/pcm;rate=16000", data: arrayBufferToBase64(pcm) } },
        }));
      } else {
        revWs.send(pcm);
      }
    });
    if (!revCtx || !revSource) return;
    revMute = revCtx.createGain();
    revMute.gain.value = 0;
    revSource.connect(revScript);
    revScript.connect(revMute);
    revMute.connect(revCtx.destination);
  };

  try {
    const hasUserKey = Boolean(getUserApiKey());
    if (hasUserKey || el.chkDirectEdge?.checked) {
      revWs = await openDirectEdgeSocket(
        partnerLang,
        "live:clone",
        "auto",
        (el.txtGlossary?.value || "").trim(),
        (pcmB64) => enqueueLivePcmChunk(pcmB64, 24000, 0),
        (kind, txt, done) => {
          if (kind === "in") revInBuf.push(txt);
          else if (kind === "out") {
            revOutBuf.push(txt);
            if (revFlushTimer) clearTimeout(revFlushTimer);
            revFlushTimer = setTimeout(flushReverseTranscript, 900);
          } else if (done) flushReverseTranscript();
        },
        () => stopReverseMic(),
      );
      revDirectEdge = true;
      startRevAudio();
    } else {
      throw new Error("Use relay");
    }
  } catch (err) {
    if (getUserApiKey()) {
      stopReverseMic();
      showBanner("API Key cá nhân không hợp lệ hoặc đã hết hạn mức. Kiểm tra lại trong Cài đặt (⚙️).");
      return;
    }
    const wsProto = location.protocol === "https:" ? "wss" : "ws";
    revWs = new WebSocket(`${wsProto}://${location.host}/ws/cabin`);
    revDirectEdge = false;
    revWs.onopen = () => {
      revWs.send(JSON.stringify({
        type: "config",
        mode: "live_e2e",
        source_lang: "auto",
        target_lang: partnerLang,
        voice: "live:clone",
        glossary: (el.txtGlossary?.value || "").trim(),
      }));
      startRevAudio();
    };
    revWs.onmessage = (ev) => {
      const data = JSON.parse(ev.data);
      if (data.type === "live_audio") enqueueLivePcmChunk(data.pcm_b64, data.sample_rate || 24000, 0);
      else if (data.type === "live_transcript") {
        appendSegmentLog({
          ...data,
          source_en: `Bạn: ${data.source_en}`,
          target_vi: `→ Đối phương: ${data.target_vi}`,
        });
      }
    };
    revWs.onclose = () => stopReverseMic();
  }

  el.btnReverseMic.classList.add("active");
  el.btnReverseMic.textContent = "Dừng nói dịch ngược";
  el.badgeReverse.textContent = `Đang dịch → ${partnerLang.toUpperCase()}`;
  el.badgeReverse.className = "status-pill badge-on";
}

el.btnReverseMic?.addEventListener("click", toggleReverseMic);

el.btnReset?.addEventListener("click", () => {
  if (ws && ws.readyState === WebSocket.OPEN && !directEdgeActive) {
    ws.send(JSON.stringify({ type: "reset" }));
  }
  setSettingsOpen(false);
});

// === Quick Text Translate (inline footer input + Enter) ===
async function runQuickTranslate() {
  const text = el.txtQuick.value.trim();
  if (!text) return;
  el.btnQuick.disabled = true;
  try {
    const res = await fetch("/api/test-text", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        text,
        source_lang: "auto",
        target_lang: el.selTgtLang.value,
        voice: el.selVoice.value,
        pacing_mode: "normal",
        glossary: (el.txtGlossary?.value || "").trim(),
      }),
    });
    const data = await res.json();
    if (!res.ok) throw new Error(data.detail || `HTTP ${res.status}`);
    appendSegmentLog(data);
    enqueueTtsAudio(data.audio_b64, data.segment_id, data.audio_mime || "audio/wav");
    el.txtQuick.value = "";
  } catch (err) {
    showBanner(`Lỗi dịch thử: ${err.message}`);
  } finally {
    el.btnQuick.disabled = false;
  }
}

el.btnQuick?.addEventListener("click", runQuickTranslate);
el.txtQuick?.addEventListener("keydown", (e) => {
  if (e.key === "Enter") {
    e.preventDefault();
    runQuickTranslate();
  }
});

// === Copy Transcript & Summarize ===
el.btnCopyTranscript?.addEventListener("click", async () => {
  if (experimentRows.length === 0) {
    showBanner("Chưa có phụ đề nào để sao chép.");
    return;
  }
  const text = experimentRows
    .map((r) => (r.source_en && !String(r.source_en).startsWith("(Audio") ? `${r.target_vi}\n${r.source_en}` : r.target_vi))
    .join("\n\n");
  try {
    await navigator.clipboard.writeText(text);
    el.btnCopyTranscript.textContent = "Đã sao chép";
    setTimeout(() => (el.btnCopyTranscript.textContent = "Sao chép"), 1600);
  } catch {
    showBanner("Không thể tự động sao chép vào clipboard.");
  }
});

let lastSummaryPlainText = "";

async function runSummarize() {
  if (experimentRows.length === 0) {
    showBanner("Chưa có phụ đề nào trong phiên này để tóm tắt. Hãy dịch vài câu trước.");
    return;
  }
  showBanner("");
  if (el.btnSummarize) {
    el.btnSummarize.disabled = true;
    el.btnSummarize.textContent = "Đang tóm tắt...";
  }
  try {
    const res = await fetch("/api/summarize", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        entries: experimentRows.map((r) => ({
          source: r.source_en || "",
          target: r.target_vi || "",
        })),
        source_lang: "auto",
        target_lang: el.selTgtLang.value,
      }),
    });
    if (!res.ok) {
      const err = await res.json().catch(() => ({}));
      throw new Error(err.detail || `HTTP ${res.status}`);
    }
    const data = await res.json();
    el.summaryTitle.textContent = `${data.title} (${data.segment_count} đoạn)`;
    const pointsHtml = (data.summary_points || [])
      .map((p) => `<li>${escapeHtml(p)}</li>`)
      .join("");
    const vocabHtml = (data.vocabulary || []).length
      ? `<div><strong>Từ vựng &amp; thuật ngữ chính</strong></div>
         <div class="vocab-grid">
           ${data.vocabulary
             .map(
               (v) => `<div class="vocab-chip">
                 <strong>${escapeHtml(v.term)}</strong>: ${escapeHtml(v.meaning)}
                 ${v.note ? `<div class="vocab-note">${escapeHtml(v.note)}</div>` : ""}
               </div>`
             )
             .join("")}
         </div>`
      : "";
    el.summaryBody.innerHTML = `<div><strong>Ý chính</strong></div><ul>${pointsHtml}</ul>${vocabHtml}`;
    el.summaryPanel.classList.remove("hidden");

    const lines = [
      data.title,
      "",
      "Ý chính:",
      ...(data.summary_points || []).map((p) => `- ${p}`),
    ];
    if ((data.vocabulary || []).length) {
      lines.push("", "Từ vựng & thuật ngữ:");
      data.vocabulary.forEach((v) =>
        lines.push(`- ${v.term}: ${v.meaning}${v.note ? ` (${v.note})` : ""}`)
      );
    }
    lastSummaryPlainText = lines.join("\n");
  } catch (err) {
    showBanner(`Lỗi tóm tắt: ${err.message}`);
  } finally {
    if (el.btnSummarize) {
      el.btnSummarize.disabled = false;
      el.btnSummarize.textContent = "Tóm tắt";
    }
  }
}

el.btnSummarize?.addEventListener("click", runSummarize);
el.btnSummarizeFooter?.addEventListener("click", runSummarize);

el.btnCopySummary?.addEventListener("click", async () => {
  if (!lastSummaryPlainText) return;
  try {
    await navigator.clipboard.writeText(lastSummaryPlainText);
    el.btnCopySummary.textContent = "Đã chép";
    setTimeout(() => (el.btnCopySummary.textContent = "Sao chép"), 1600);
  } catch {
    showBanner("Không thể tự động sao chép vào clipboard.");
  }
});

el.btnCloseSummary?.addEventListener("click", () => {
  el.summaryPanel.classList.add("hidden");
});

el.btnExport?.addEventListener("click", () => {
  if (experimentRows.length === 0) {
    showBanner("Chưa có dữ liệu đoạn dịch nào để xuất CSV.");
    return;
  }
  const headers = Object.keys(experimentRows[0]);
  const csv = [
    headers.join(","),
    ...experimentRows.map((row) =>
      headers.map((h) => `"${String(row[h]).replaceAll('"', '""')}"`).join(",")
    ),
  ].join("\n");
  const blob = new Blob(["\uFEFF" + csv], { type: "text/csv;charset=utf-8;" });
  const a = document.createElement("a");
  a.href = URL.createObjectURL(blob);
  a.download = `cabin_metrics_${Date.now()}.csv`;
  a.click();
});

// === Load Server Info & All 78 Official Output Languages ===
function populateTargetLanguages(langMap) {
  if (!langMap || typeof langMap !== "object") return;
  const entries = Object.entries(langMap);
  if (entries.length === 0) return;

  const saved = localStorage.getItem("cabin_target_lang") || el.selTgtLang.value || "vi";
  el.selTgtLang.innerHTML = "";

  const popularCount = 17;
  const popGroup = document.createElement("optgroup");
  popGroup.label = "Phổ biến";
  const allGroup = document.createElement("optgroup");
  allGroup.label = `Tất cả (${entries.length} ngôn ngữ)`;

  entries.forEach(([code, name], idx) => {
    const opt = document.createElement("option");
    opt.value = code;
    opt.textContent = name;
    if (idx < popularCount) {
      popGroup.appendChild(opt);
    } else {
      allGroup.appendChild(opt);
    }
  });

  el.selTgtLang.appendChild(popGroup);
  if (allGroup.children.length > 0) {
    el.selTgtLang.appendChild(allGroup);
  }
  el.selTgtLang.value = langMap[saved] ? saved : "vi";
  syncVoiceOptionsForTargetLang();

  if (el.selPartnerLang) {
    const savedPartner = localStorage.getItem("cabin_partner_lang") || "en";
    el.selPartnerLang.innerHTML = el.selTgtLang.innerHTML;
    el.selPartnerLang.value = langMap[savedPartner] ? savedPartner : "en";
  }
}

el.selPartnerLang?.addEventListener("change", () => {
  localStorage.setItem("cabin_partner_lang", el.selPartnerLang.value);
});

async function initServerInfo() {
  try {
    const res = await fetch("/api/info");
    const info = await res.json();
    if (info.target_languages) {
      populateTargetLanguages(info.target_languages);
    }
    el.badgeAsr.textContent = `ASR: ${info.asr_model} (${info.asr_device})`;
    el.badgeMt.textContent = `MT: ${info.translator_backend}`;
  } catch {
    el.badgeConn.textContent = "Offline";
  }
}

initServerInfo();
