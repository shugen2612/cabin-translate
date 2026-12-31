const BACKEND_URL = "https://cabin-translate-backend.onrender.com";

const el = {
  statusLine: document.getElementById("status-line"),
  transportPill: document.getElementById("transport-pill"),
  btnTheme: document.getElementById("btn-theme"),
  iconMoon: document.getElementById("icon-moon"),
  iconSun: document.getElementById("icon-sun"),
  langSearch: document.getElementById("lang-search"),
  selTargetLang: document.getElementById("sel-target-lang"),
  selVoice: document.getElementById("sel-voice"),
  rngVol: document.getElementById("rng-vol"),
  lblVol: document.getElementById("lbl-vol"),
  txtGlossary: document.getElementById("txt-glossary"),
  chkOverlay: document.getElementById("chk-overlay"),
  chkDirectEdge: document.getElementById("chk-direct-edge"),
  btnToggle: document.getElementById("btn-toggle"),
  previewTarget: document.getElementById("preview-target"),
};

let allLanguages = [
  ["vi", "Tiếng Việt (Vietnamese)"],
  ["en", "Tiếng Anh (English)"],
  ["zh-Hans", "Tiếng Trung Giản thể (Chinese Simplified)"],
  ["zh-Hant", "Tiếng Trung Phồn thể (Chinese Traditional)"],
  ["ja", "Tiếng Nhật (Japanese)"],
  ["ko", "Tiếng Hàn (Korean)"],
];
let isRunning = false;
let currentTheme = "light";

function applyTheme(theme) {
  currentTheme = theme === "dark" ? "dark" : "light";
  document.documentElement.setAttribute("data-theme", currentTheme);
  el.iconMoon?.classList.toggle("hidden", currentTheme === "dark");
  el.iconSun?.classList.toggle("hidden", currentTheme !== "dark");
}

function normalizeText(s) {
  return String(s || "")
    .toLowerCase()
    .normalize("NFD")
    .replace(/[\u0300-\u036f]/g, "")
    .replace(/đ/g, "d");
}

function renderLangOptions(filterText = "", selectedCode = "") {
  const curVal = selectedCode || el.selTargetLang.value || "vi";
  const q = normalizeText(filterText.trim());
  const matches = q
    ? allLanguages.filter(([code, label]) => normalizeText(`${label} ${code}`).includes(q))
    : allLanguages;

  el.selTargetLang.innerHTML = "";
  matches.forEach(([code, label]) => {
    const opt = document.createElement("option");
    opt.value = code;
    opt.textContent = label;
    el.selTargetLang.appendChild(opt);
  });
  if (matches.some(([code]) => code === curVal)) {
    el.selTargetLang.value = curVal;
  }
}

function renderState(st) {
  if (!st) return;
  isRunning = Boolean(st.running);
  el.statusLine.textContent = st.statusText || (isRunning ? "Đang dịch tab này" : "Sẵn sàng dịch tab hiện tại");
  el.statusLine.classList.toggle("active", isRunning);

  if (isRunning) {
    el.transportPill.classList.remove("hidden");
    el.transportPill.textContent = st.transport === "direct-edge" ? "Trực tiếp" : "Máy chủ";
  } else {
    el.transportPill.classList.add("hidden");
  }

  el.btnToggle.textContent = isRunning ? "Dừng dịch tab này" : "Bắt đầu dịch tab này";
  el.btnToggle.classList.toggle("running", isRunning);
  if (st.lastTarget) {
    el.previewTarget.textContent = st.lastTarget;
  }
}

function readConfig() {
  const voiceRaw = el.selVoice.value;
  const isMulti = voiceRaw === "multi:speakers";
  return {
    backendUrl: BACKEND_URL,
    targetLang: el.selTargetLang.value || "vi",
    voice: isMulti ? "live:clone" : voiceRaw,
    speakerMode: isMulti ? "multi_speaker" : (voiceRaw.startsWith("gemini:") ? "single_voice" : "auto"),
    origVol: Number(el.rngVol.value),
    glossary: el.txtGlossary.value.trim(),
    showOverlay: el.chkOverlay.checked,
    directEdge: el.chkDirectEdge.checked,
  };
}

function savePrefs() {
  chrome.storage.local.set({
    cabin_ext_prefs: {
      theme: currentTheme,
      targetLang: el.selTargetLang.value,
      voice: el.selVoice.value,
      origVol: Number(el.rngVol.value),
      glossary: el.txtGlossary.value.trim(),
      showOverlay: el.chkOverlay.checked,
      directEdge: el.chkDirectEdge.checked,
    },
  });
}

async function init() {
  const stored = await chrome.storage.local.get("cabin_ext_prefs");
  const p = stored.cabin_ext_prefs || {};
  applyTheme(p.theme || "light");

  if (p.voice) el.selVoice.value = p.voice;
  if (typeof p.origVol === "number") {
    el.rngVol.value = String(p.origVol);
    el.lblVol.textContent = `${p.origVol}%`;
  }
  if (p.glossary) el.txtGlossary.value = p.glossary;
  if (typeof p.showOverlay === "boolean") el.chkOverlay.checked = p.showOverlay;
  if (typeof p.directEdge === "boolean") el.chkDirectEdge.checked = p.directEdge;

  try {
    const res = await fetch(`${BACKEND_URL}/api/info`);
    const info = await res.json();
    if (info.target_languages) {
      allLanguages = Object.entries(info.target_languages);
    }
  } catch {
    // Fallback to built-in popular languages if offline
  }
  renderLangOptions("", p.targetLang || "vi");

  chrome.runtime.sendMessage({ type: "GET_STATE" }, (st) => {
    renderState(st);
  });
}

el.btnTheme?.addEventListener("click", () => {
  applyTheme(currentTheme === "dark" ? "light" : "dark");
  savePrefs();
});

el.langSearch.addEventListener("input", () => {
  renderLangOptions(el.langSearch.value);
});

el.rngVol.addEventListener("input", () => {
  el.lblVol.textContent = `${el.rngVol.value}%`;
  savePrefs();
  if (isRunning) {
    chrome.runtime.sendMessage({
      type: "UPDATE_LIVE_OPTIONS",
      options: { origVol: Number(el.rngVol.value) },
    });
  }
});

el.chkOverlay.addEventListener("change", () => {
  savePrefs();
  if (isRunning) {
    chrome.runtime.sendMessage({
      type: "UPDATE_LIVE_OPTIONS",
      options: { showOverlay: el.chkOverlay.checked },
    });
  }
});

[el.selTargetLang, el.selVoice, el.txtGlossary, el.chkDirectEdge].forEach((node) => {
  node.addEventListener("change", savePrefs);
});

el.btnToggle.addEventListener("click", async () => {
  savePrefs();
  el.btnToggle.disabled = true;
  try {
    if (isRunning) {
      const resp = await chrome.runtime.sendMessage({ type: "STOP_TAB_DUB" });
      renderState(resp?.state);
    } else {
      const [tab] = await chrome.tabs.query({ active: true, currentWindow: true });
      if (!tab || !tab.id) throw new Error("Không tìm thấy tab đang mở.");
      const resp = await chrome.runtime.sendMessage({
        type: "START_TAB_DUB",
        tabId: tab.id,
        config: readConfig(),
      });
      if (!resp?.ok) {
        el.statusLine.textContent = resp?.error || "Không thể bắt âm thanh tab này.";
      } else {
        renderState(resp.state);
      }
    }
  } catch (err) {
    el.statusLine.textContent = err.message;
  } finally {
    el.btnToggle.disabled = false;
  }
});

init();
