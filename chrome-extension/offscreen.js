// Cabin Translate Offscreen Audio Engine
// Supports BOTH Tier 3 Direct-to-Edge (Ephemeral Token -> Google Gemini Live Edge)
// AND automatic seamless fallback to Render Cloud Relay (/ws/cabin).

const DEFAULT_BACKEND = "https://cabin-translate.onrender.com";
const BYOK_WS_BASE =
  "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent";
const PRESET_STUDIO_VOICES = new Set(["Kore", "Aoede", "Puck", "Charon"]);
const TARGET_SAMPLE_RATE = 16000;

function buildClientLiveSetup(config) {
  const targetLang = config.targetLang || "vi";
  const speakerMode = config.speakerMode || "auto";
  const cleanGlossary = (config.glossary || "").trim().slice(0, 600);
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
  if (speakerMode !== "multi_speaker" && String(config.voice || "").startsWith("gemini:")) {
    const voiceName = config.voice.split(":")[1];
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

let ws = null;
let directMode = false;
let mediaStream = null;
let captureCtx = null;
let sourceNode = null;
let scriptNode = null;
let muteGainNode = null;
let duckGainNode = null;
let liveOutCtx = null;
let liveNextPlayTime = 0;
let activeConfig = {};
let duckTimer = null;

// Direct-to-Edge live transcript accumulators
let directInBuf = [];
let directOutBuf = [];
let directFlushTimer = null;
let speechOnsetTs = 0;
let firstAudioLatencyMs = 0;
let activeBackendBase = DEFAULT_BACKEND;
let goAwayHandoffInFlight = false;

function arrayBufferToBase64(buffer) {
  const bytes = new Uint8Array(buffer);
  let binary = "";
  const chunk = 0x8000;
  for (let i = 0; i < bytes.length; i += chunk) {
    binary += String.fromCharCode.apply(null, bytes.subarray(i, i + chunk));
  }
  return btoa(binary);
}

function downsampleToPcm16(float32Buffer, inputSampleRate) {
  const ratio = inputSampleRate / TARGET_SAMPLE_RATE;
  const newLength = Math.round(float32Buffer.length / ratio);
  const result = new Int16Array(newLength);
  let offsetResult = 0;
  let offsetBuffer = 0;
  while (offsetResult < result.length) {
    const nextOffset = Math.round((offsetResult + 1) * ratio);
    let accum = 0;
    let count = 0;
    for (let i = offsetBuffer; i < nextOffset && i < float32Buffer.length; i++) {
      accum += float32Buffer[i];
      count++;
    }
    const sample = count > 0 ? Math.max(-1, Math.min(1, accum / count)) : 0;
    result[offsetResult] = sample < 0 ? sample * 0x8000 : sample * 0x7fff;
    offsetResult++;
    offsetBuffer = nextOffset;
  }
  return result.buffer;
}

function getLiveBufferedSec() {
  if (!liveOutCtx) return 0;
  return Math.max(0, liveNextPlayTime - liveOutCtx.currentTime);
}

function updateDuckingGain() {
  if (!duckGainNode || !captureCtx) return;
  const userRatio = Number(activeConfig.origVol ?? 12) / 100.0;
  const speaking = getLiveBufferedSec() > 0.05;
  const targetGain = speaking ? userRatio : Math.min(1.0, userRatio > 0 ? userRatio * 1.8 : 0);
  duckGainNode.gain.setTargetAtTime(targetGain, captureCtx.currentTime, 0.12);
}

function playPcm24kBase64(pcmB64, sampleRate = 24000) {
  if (!pcmB64) return;
  if (!liveOutCtx) {
    liveOutCtx = new AudioContext({ sampleRate });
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

  // Filter near-silent padding frames so Audio Ducking releases cleanly
  let maxAbs = 0;
  const float32 = new Float32Array(int16.length);
  for (let i = 0; i < int16.length; i++) {
    const a = Math.abs(int16[i]);
    if (a > maxAbs) maxAbs = a;
    float32[i] = int16[i] / 32768.0;
  }
  if (maxAbs < 45) return;

  const audioBuf = liveOutCtx.createBuffer(1, float32.length, sampleRate);
  audioBuf.copyToChannel(float32, 0);

  const src = liveOutCtx.createBufferSource();
  src.buffer = audioBuf;
  const qDur = getLiveBufferedSec();
  let speed = 1.0;
  if (qDur > 4.5) speed = 1.28;
  else if (qDur > 2.8) speed = 1.16;
  else if (qDur > 1.3) speed = 1.08;
  src.playbackRate.value = speed;
  src.connect(liveOutCtx.destination);

  const now = liveOutCtx.currentTime;
  if (liveNextPlayTime < now) liveNextPlayTime = now + 0.03;
  src.start(liveNextPlayTime);
  liveNextPlayTime += audioBuf.duration / speed;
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
  chrome.runtime.sendMessage({
    type: "OFFSCREEN_SUBTITLE",
    source: src,
    target: tgt,
    latencyMs: firstAudioLatencyMs || 1200,
  }).catch(() => {});
  speechOnsetTs = 0;
  firstAudioLatencyMs = 0;
}

async function openDirectEdgeWebSocket(backendBase, config, onGoAway = null) {
  const userKey = (config.userApiKey || "").trim();
  let wsUrl;
  let setupMessage;

  if (userKey) {
    wsUrl = `${BYOK_WS_BASE}?key=${encodeURIComponent(userKey)}`;
    setupMessage = buildClientLiveSetup(config);
  } else {
    const res = await fetch(`${backendBase}/api/ephemeral-token`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        target_lang: config.targetLang || "vi",
        voice: config.voice || "live:clone",
        glossary: config.glossary || "",
        speaker_mode: config.speakerMode || "auto",
      }),
    });
    if (!res.ok) {
      throw new Error(`Ephemeral token HTTP ${res.status}`);
    }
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
        reject(new Error("Direct Edge setup timeout"));
      }
    }, 8000);

    socket.onopen = () => {
      socket.send(JSON.stringify(setupMessage));
    };

    socket.onmessage = async (event) => {
      const text = event.data instanceof Blob ? await event.data.text() : event.data;
      let data;
      try { data = JSON.parse(text); } catch { return; }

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
            if (!firstAudioLatencyMs && speechOnsetTs) {
              firstAudioLatencyMs = Math.min(8000, Math.round(performance.now() - speechOnsetTs));
            }
            playPcm24kBase64(part.inlineData.data, 24000);
          }
        }
      }
      if (sc.inputTranscription && sc.inputTranscription.text) {
        directInBuf.push(sc.inputTranscription.text);
      }
      if (sc.outputTranscription && sc.outputTranscription.text) {
        directOutBuf.push(sc.outputTranscription.text);
        const cur = directOutBuf.join("").trim();
        if (/[.!?。！？]$/.test(cur) && cur.length >= 12) {
          flushDirectTranscript();
        } else {
          if (directFlushTimer) clearTimeout(directFlushTimer);
          directFlushTimer = setTimeout(flushDirectTranscript, 900);
        }
      }
      if (sc.turnComplete) {
        flushDirectTranscript();
      }
    };

    socket.onerror = () => {
      if (!settled) {
        settled = true;
        clearTimeout(timer);
        reject(new Error("Direct Edge WebSocket error"));
      }
    };

    socket.onclose = () => {
      if (!settled) {
        settled = true;
        clearTimeout(timer);
        reject(new Error("Direct Edge WebSocket closed before setup"));
      } else if (!socket.__handedOff && ws === socket) {
        stopEverything("Kết nối Google Edge đã đóng.");
      }
    };
  });
}

async function handleExtensionGoAway(oldSocket) {
  if (goAwayHandoffInFlight || ws !== oldSocket || !mediaStream) return;
  goAwayHandoffInFlight = true;
  flushDirectTranscript();
  try {
    const nextSocket = await openDirectEdgeWebSocket(
      activeBackendBase,
      activeConfig,
      (s) => handleExtensionGoAway(s),
    );
    if (ws === oldSocket && mediaStream) {
      oldSocket.__handedOff = true;
      ws = nextSocket;
      try { oldSocket.close(1000, "GoAway handoff"); } catch {}
    } else {
      nextSocket.__handedOff = true;
      try { nextSocket.close(); } catch {}
    }
  } catch (err) {
    console.warn("Extension GoAway handoff failed:", err.message);
  } finally {
    goAwayHandoffInFlight = false;
  }
}

function openRelayWebSocket(backendBase, config) {
  return new Promise((resolve, reject) => {
    const wsBase = backendBase.replace(/^https:\/\//i, "wss://").replace(/^http:\/\//i, "ws://");
    const socket = new WebSocket(`${wsBase}/ws/cabin`);
    let opened = false;

    socket.onopen = () => {
      opened = true;
      socket.send(JSON.stringify({
        type: "config",
        mode: "live_e2e",
        source_lang: "auto",
        target_lang: config.targetLang || "vi",
        voice: config.voice || "live:clone",
        glossary: config.glossary || "",
        speaker_mode: config.speakerMode || "auto",
        adaptive_pacing_enabled: true,
      }));
      resolve(socket);
    };

    socket.onmessage = (event) => {
      let data;
      try { data = JSON.parse(event.data); } catch { return; }
      if (data.type === "live_audio" && data.pcm_b64) {
        playPcm24kBase64(data.pcm_b64, data.sample_rate || 24000);
      } else if (data.type === "live_transcript" || data.type === "segment") {
        chrome.runtime.sendMessage({
          type: "OFFSCREEN_SUBTITLE",
          source: data.source_en || "",
          target: data.target_vi || "",
          latencyMs: Math.round(data.metrics?.total_ms || 0),
        }).catch(() => {});
      }
    };

    socket.onerror = () => {
      if (!opened) reject(new Error("Relay WebSocket error"));
    };

    socket.onclose = () => {
      if (ws === socket) {
        stopEverything("Đã ngắt kết nối Backend Relay.");
      }
    };
  });
}

async function startCapture(streamId, config) {
  stopEverything();
  activeConfig = config || {};
  const backendBase = (activeConfig.backendUrl || DEFAULT_BACKEND).replace(/\/+$/, "");
  activeBackendBase = backendBase;
  goAwayHandoffInFlight = false;

  mediaStream = await navigator.mediaDevices.getUserMedia({
    audio: {
      mandatory: {
        chromeMediaSource: "tab",
        chromeMediaSourceId: streamId,
      },
    },
    video: false,
  });

  // Priority: 1) User BYOK Direct Google (zero server load) -> 2) Ephemeral Direct Edge -> 3) Cloud Relay
  directMode = false;
  const hasUserKey = Boolean((activeConfig.userApiKey || "").trim());
  if (hasUserKey) {
    try {
      ws = await openDirectEdgeWebSocket(backendBase, activeConfig, (s) => handleExtensionGoAway(s));
      directMode = true;
      chrome.runtime.sendMessage({
        type: "OFFSCREEN_STATUS",
        transport: "byok",
        statusText: "Đang dịch trực tiếp bằng Key cá nhân",
      }).catch(() => {});
    } catch (err) {
      stopEverything("API Key cá nhân không hợp lệ hoặc đã hết hạn mức. Kiểm tra lại trong mục API Key cá nhân.");
      return;
    }
  } else if (activeConfig.directEdge !== false) {
    try {
      ws = await openDirectEdgeWebSocket(backendBase, activeConfig, (s) => handleExtensionGoAway(s));
      directMode = true;
      chrome.runtime.sendMessage({
        type: "OFFSCREEN_STATUS",
        transport: "direct-edge",
        statusText: "Đang dịch trực tiếp qua Google Edge",
      }).catch(() => {});
    } catch (err) {
      console.warn("Direct Edge unavailable, falling back to Cloud Relay:", err.message);
      ws = await openRelayWebSocket(backendBase, activeConfig);
      directMode = false;
      chrome.runtime.sendMessage({
        type: "OFFSCREEN_STATUS",
        transport: "relay",
        statusText: "Đang dịch qua máy chủ dự phòng",
      }).catch(() => {});
    }
  } else {
    ws = await openRelayWebSocket(backendBase, activeConfig);
    directMode = false;
    chrome.runtime.sendMessage({
      type: "OFFSCREEN_STATUS",
      transport: "relay",
      statusText: "Đang dịch qua máy chủ",
    }).catch(() => {});
  }

  captureCtx = new AudioContext();
  await captureCtx.resume().catch(() => {});
  sourceNode = captureCtx.createMediaStreamSource(mediaStream);

  const sendPcmChunk = (pcmBuf, rms) => {
    if (!ws || ws.readyState !== WebSocket.OPEN) return;
    if (rms > 0.01 && !speechOnsetTs) speechOnsetTs = performance.now();
    if (directMode) {
      ws.send(JSON.stringify({
        realtimeInput: {
          audio: {
            mimeType: "audio/pcm;rate=16000",
            data: arrayBufferToBase64(pcmBuf),
          },
        },
      }));
    } else {
      ws.send(pcmBuf);
    }
  };

  if (captureCtx.audioWorklet && typeof AudioWorkletNode !== "undefined") {
    try {
      await captureCtx.audioWorklet.addModule(chrome.runtime.getURL("pcm-worklet.js"));
      scriptNode = new AudioWorkletNode(captureCtx, "cabin-pcm-processor", {
        numberOfInputs: 1,
        numberOfOutputs: 1,
        channelCount: 2,
      });
      scriptNode.port.onmessage = (e) => {
        if (e.data && e.data.pcm) sendPcmChunk(e.data.pcm, e.data.rms || 0);
      };
    } catch (err) {
      console.warn("Extension AudioWorklet fallback to ScriptProcessor:", err.message);
      scriptNode = null;
    }
  }

  if (!scriptNode) {
    scriptNode = captureCtx.createScriptProcessor(4096, 1, 1);
    scriptNode.onaudioprocess = (event) => {
      const input = event.inputBuffer.getChannelData(0);
      let sum = 0;
      for (let i = 0; i < input.length; i++) sum += input[i] * input[i];
      const rms = Math.sqrt(sum / input.length);
      sendPcmChunk(downsampleToPcm16(input, captureCtx.sampleRate), rms);
    };
  }

  if (!captureCtx || !sourceNode) return;

  // Branch A: 100% full volume signal -> AI processor
  muteGainNode = captureCtx.createGain();
  muteGainNode.gain.value = 0;
  sourceNode.connect(scriptNode);
  scriptNode.connect(muteGainNode);
  muteGainNode.connect(captureCtx.destination);

  // Branch B: Auto-Ducking original tab audio -> speakers
  duckGainNode = captureCtx.createGain();
  duckGainNode.gain.value = Number(activeConfig.origVol ?? 12) / 100.0;
  sourceNode.connect(duckGainNode);
  duckGainNode.connect(captureCtx.destination);

  duckTimer = setInterval(updateDuckingGain, 180);

  mediaStream.getAudioTracks()[0].onended = () => {
    stopEverything("Tab âm thanh đã dừng.");
  };
}

function stopEverything(statusText = "") {
  goAwayHandoffInFlight = false;
  if (duckTimer) { clearInterval(duckTimer); duckTimer = null; }
  if (directFlushTimer) { clearTimeout(directFlushTimer); directFlushTimer = null; }
  directInBuf = [];
  directOutBuf = [];
  speechOnsetTs = 0;
  firstAudioLatencyMs = 0;

  if (scriptNode) {
    try { if (scriptNode.port) scriptNode.port.onmessage = null; } catch {}
    try { scriptNode.disconnect(); } catch {}
    scriptNode = null;
  }
  if (sourceNode) { try { sourceNode.disconnect(); } catch {} sourceNode = null; }
  if (muteGainNode) { try { muteGainNode.disconnect(); } catch {} muteGainNode = null; }
  if (duckGainNode) { try { duckGainNode.disconnect(); } catch {} duckGainNode = null; }
  if (captureCtx) { captureCtx.close().catch(() => {}); captureCtx = null; }
  if (liveOutCtx) { liveOutCtx.close().catch(() => {}); liveOutCtx = null; liveNextPlayTime = 0; }
  if (mediaStream) { mediaStream.getTracks().forEach((t) => t.stop()); mediaStream = null; }

  const oldWs = ws;
  ws = null;
  if (oldWs) {
    try {
      if (!directMode && oldWs.readyState === WebSocket.OPEN) {
        oldWs.send(JSON.stringify({ type: "flush" }));
      }
      oldWs.close();
    } catch {}
  }

  if (statusText) {
    chrome.runtime.sendMessage({
      type: "OFFSCREEN_STATUS",
      statusText,
      stopped: true,
    }).catch(() => {});
  }
}

chrome.runtime.onMessage.addListener((msg) => {
  if (msg.type === "OFFSCREEN_START") {
    startCapture(msg.streamId, msg.config).catch((err) => {
      stopEverything(`Lỗi bắt âm thanh: ${err.message}`);
    });
  } else if (msg.type === "OFFSCREEN_STOP") {
    stopEverything();
  } else if (msg.type === "OFFSCREEN_UPDATE_OPTIONS") {
    activeConfig = { ...activeConfig, ...(msg.options || {}) };
    updateDuckingGain();
  }
});
