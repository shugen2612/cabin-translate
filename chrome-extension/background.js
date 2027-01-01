// Cabin Translate Chrome Extension (Manifest V3) — Service Worker
const OFFSCREEN_PATH = "offscreen.html";

let activeState = {
  running: false,
  tabId: null,
  transport: "idle",
  statusText: "Sẵn sàng dịch tab hiện tại",
  lastSource: "",
  lastTarget: "",
  latencyMs: 0,
};

async function ensureOffscreenDocument() {
  const existing = await chrome.runtime.getContexts({
    contextTypes: ["OFFSCREEN_DOCUMENT"],
    documentUrls: [chrome.runtime.getURL(OFFSCREEN_PATH)],
  });
  if (existing.length > 0) return;

  await chrome.offscreen.createDocument({
    url: OFFSCREEN_PATH,
    reasons: ["USER_MEDIA", "AUDIO_PLAYBACK"],
    justification: "Capture tab audio for real-time speech-to-speech cabin translation and playback.",
  });
}

async function injectSubtitleOverlay(tabId) {
  try {
    await chrome.scripting.insertCSS({
      target: { tabId },
      files: ["content.css"],
    });
    await chrome.scripting.executeScript({
      target: { tabId },
      files: ["content.js"],
    });
  } catch (err) {
    console.warn("Could not inject subtitle overlay (restricted page):", err.message);
  }
}

async function sendToTabSafe(tabId, payload) {
  if (!tabId) return;
  try {
    await chrome.tabs.sendMessage(tabId, payload);
  } catch {
    // Tab navigated or doesn't allow content script
  }
}

async function stopActiveSession() {
  const oldTab = activeState.tabId;
  activeState = {
    running: false,
    tabId: null,
    transport: "idle",
    statusText: "Đã dừng dịch cabin",
    lastSource: activeState.lastSource,
    lastTarget: activeState.lastTarget,
    latencyMs: 0,
  };
  try {
    await chrome.runtime.sendMessage({ type: "OFFSCREEN_STOP" });
  } catch {
    // Offscreen not open
  }
  await sendToTabSafe(oldTab, { type: "CABIN_OVERLAY_REMOVE" });
  chrome.action.setBadgeText({ text: "" });
}

chrome.tabs.onRemoved.addListener((tabId) => {
  if (activeState.running && activeState.tabId === tabId) {
    stopActiveSession();
  }
});

chrome.runtime.onMessage.addListener((msg, _sender, sendResponse) => {
  if (msg.type === "GET_STATE") {
    sendResponse(activeState);
    return false;
  }

  if (msg.type === "START_TAB_DUB") {
    (async () => {
      try {
        if (activeState.running) {
          await stopActiveSession();
        }
        const tabId = msg.tabId;
        const config = msg.config || {};

        const streamId = await chrome.tabCapture.getMediaStreamId({
          targetTabId: tabId,
        });
        await ensureOffscreenDocument();

        if (config.showOverlay !== false) {
          await injectSubtitleOverlay(tabId);
        }

        activeState = {
          running: true,
          tabId,
          transport: config.userApiKey ? "byok" : (config.directEdge ? "direct-edge" : "relay"),
          statusText: "Đang kết nối...",
          lastSource: "",
          lastTarget: "",
          latencyMs: 0,
        };
        chrome.action.setBadgeBackgroundColor({ color: "#1A73E8" });
        chrome.action.setBadgeText({ text: "ON" });

        await chrome.runtime.sendMessage({
          type: "OFFSCREEN_START",
          streamId,
          config,
          tabId,
        });
        sendResponse({ ok: true, state: activeState });
      } catch (err) {
        activeState.running = false;
        activeState.statusText = `Lỗi: ${err.message}`;
        chrome.action.setBadgeText({ text: "" });
        sendResponse({ ok: false, error: err.message });
      }
    })();
    return true;
  }

  if (msg.type === "STOP_TAB_DUB") {
    stopActiveSession().then(() => sendResponse({ ok: true, state: activeState }));
    return true;
  }

  if (msg.type === "UPDATE_LIVE_OPTIONS") {
    chrome.runtime.sendMessage({
      type: "OFFSCREEN_UPDATE_OPTIONS",
      options: msg.options || {},
    }).catch(() => {});
    if (msg.options && typeof msg.options.showOverlay === "boolean" && activeState.tabId) {
      if (msg.options.showOverlay) {
        injectSubtitleOverlay(activeState.tabId);
      } else {
        sendToTabSafe(activeState.tabId, { type: "CABIN_OVERLAY_REMOVE" });
      }
    }
    sendResponse({ ok: true });
    return false;
  }

  if (msg.type === "OFFSCREEN_STATUS") {
    activeState.statusText = msg.statusText || activeState.statusText;
    if (msg.transport) activeState.transport = msg.transport;
    if (msg.stopped) {
      activeState.running = false;
      chrome.action.setBadgeText({ text: "" });
      sendToTabSafe(activeState.tabId, { type: "CABIN_OVERLAY_REMOVE" });
      activeState.tabId = null;
    }
    return false;
  }

  if (msg.type === "OFFSCREEN_SUBTITLE") {
    activeState.lastSource = msg.source || "";
    activeState.lastTarget = msg.target || "";
    if (msg.latencyMs) activeState.latencyMs = msg.latencyMs;
    if (activeState.tabId) {
      sendToTabSafe(activeState.tabId, {
        type: "CABIN_SUBTITLE",
        source: activeState.lastSource,
        target: activeState.lastTarget,
        transport: activeState.transport,
      });
    }
    return false;
  }

  return false;
});
