// Injects a sleek, draggable floating bilingual subtitle bar right over YouTube / Coursera / any video
(() => {
  if (window.__cabinSubtitleInjected) return;
  window.__cabinSubtitleInjected = true;

  let container = null;

  function ensureOverlay() {
    if (container && document.body.contains(container)) return container;
    container = document.createElement("div");
    container.id = "cabin-ext-subtitle-bar";
    container.innerHTML = `
      <div class="cabin-ext-head" id="cabin-ext-drag">
        <span class="cabin-ext-badge" id="cabin-ext-badge">🎙️ Cabin Translate</span>
        <button class="cabin-ext-hide" id="cabin-ext-hide" title="Ẩn phụ đề nổi">✕</button>
      </div>
      <div class="cabin-ext-target" id="cabin-ext-target">Đang lắng nghe âm thanh video...</div>
      <div class="cabin-ext-source" id="cabin-ext-source"></div>
    `;
    document.body.appendChild(container);

    // Drag to reposition anywhere over video
    const dragHandle = container.querySelector("#cabin-ext-drag");
    let dragging = false;
    let startX = 0;
    let startY = 0;
    let origLeft = 0;
    let origTop = 0;

    dragHandle.addEventListener("mousedown", (e) => {
      if (e.target.id === "cabin-ext-hide") return;
      dragging = true;
      const rect = container.getBoundingClientRect();
      container.style.left = `${rect.left}px`;
      container.style.top = `${rect.top}px`;
      container.style.bottom = "auto";
      container.style.transform = "none";
      startX = e.clientX;
      startY = e.clientY;
      origLeft = rect.left;
      origTop = rect.top;
      e.preventDefault();
    });

    window.addEventListener("mousemove", (e) => {
      if (!dragging || !container) return;
      container.style.left = `${origLeft + (e.clientX - startX)}px`;
      container.style.top = `${origTop + (e.clientY - startY)}px`;
    });

    window.addEventListener("mouseup", () => {
      dragging = false;
    });

    container.querySelector("#cabin-ext-hide").addEventListener("click", () => {
      removeOverlay();
    });

    return container;
  }

  function removeOverlay() {
    if (container && container.parentNode) {
      container.parentNode.removeChild(container);
    }
    container = null;
  }

  chrome.runtime.onMessage.addListener((msg) => {
    if (msg.type === "CABIN_SUBTITLE") {
      const el = ensureOverlay();
      const badge = el.querySelector("#cabin-ext-badge");
      const tgt = el.querySelector("#cabin-ext-target");
      const src = el.querySelector("#cabin-ext-source");
      badge.textContent = msg.transport === "direct-edge"
        ? "⚡ Cabin Translate (Google Edge)"
        : "🎙️ Cabin Translate";
      if (msg.target) tgt.textContent = msg.target;
      if (msg.source && !msg.source.startsWith("(Audio")) {
        src.textContent = msg.source;
        src.style.display = "block";
      } else {
        src.style.display = "none";
      }
    } else if (msg.type === "CABIN_OVERLAY_REMOVE") {
      removeOverlay();
    }
  });
})();
