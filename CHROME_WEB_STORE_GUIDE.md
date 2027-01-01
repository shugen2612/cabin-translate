# Hướng dẫn đăng Cabin Translate lên Chrome Web Store

## 1. File đã đóng gói sẵn
- File nộp lên Chrome Web Store: `cabin-translate-chrome-store.zip` (nằm ở thư mục gốc dự án, đã chuẩn cấu trúc `manifest.json` ở root và loại bỏ các file hướng dẫn `.md`).
- Trang Chính sách bảo mật (Privacy Policy URL): `https://cabin-translate.onrender.com/privacy`
- Icon 128×128: `chrome-extension/icons/icon128.png`

## 2. Các bước nộp lên Chrome Web Store Developer Console
1. Mở [https://chrome.google.com/webstore/devconsole](https://chrome.google.com/webstore/devconsole) bằng tài khoản Google và thanh toán phí đăng ký một lần **\$5** (nếu chưa đăng ký).
2. Bấm **New Item** → tải lên file **`cabin-translate-chrome-store.zip`**.
3. Điền mục **Store Listing**:
   - **Title:** `Cabin Translate — Dịch Cabin Trực Tiếp`
   - **Category:** `Accessibility` hoặc `Productivity`
   - **Language:** `Vietnamese` (có thể thêm mô tả song ngữ Việt – Anh)
   - **Screenshots:** Chụp 1–2 ảnh màn hình kích thước **`1280x800`** (khi đang dịch video YouTube có phụ đề nổi và mở popup tiện ích).
4. Điền mục **Privacy Practices** (Copy-paste trực tiếp bản tiếng Anh chuẩn dưới đây):

### Single Purpose Description
> Real-time simultaneous speech-to-speech translation and live bilingual captions for the currently active browser tab (YouTube, Coursera, TED, online courses) with support for 78 output languages and user-supplied Gemini API Keys (BYOK).

### Permission Justifications (Copy từng dòng tương ứng)
- **`tabCapture`:** Required solely to capture the audio stream of the user's active browser tab when the user explicitly clicks "Start" in the popup, so it can be translated into live dubbed speech and captions.
- **`offscreen`:** Required in Manifest V3 to run Web Audio API capture, downsampling (16 kHz PCM), auto-ducking of the original tab volume, and real-time audio playback of translated speech without a visible page.
- **`activeTab`:** Required to identify the currently focused browser tab that the user wants to translate and attach the floating caption bar only to that tab.
- **`scripting`:** Required to inject the lightweight draggable floating subtitle bar (`content.js` and `content.css`) onto the active video tab while translation is running.
- **`storage`:** Required to store user preferences locally (`chrome.storage.local`), including selected output language, voice, original volume ducking level, theme, glossary, and optional personal Gemini API Key.
- **Host permissions (`https://cabin-translate.onrender.com/*`, `https://generativelanguage.googleapis.com/*`):** Required to fetch supported language metadata, optionally mint short-lived ephemeral tokens for default mode, or connect directly to Google's official Gemini API when the user provides their own personal API key (BYOK).
- **Remote code:** Chọn **No, I am not using remote code** (toàn bộ mã JS được đóng gói sẵn bên trong file `.zip`).

### Privacy Policy URL
```text
https://cabin-translate.onrender.com/privacy
```

### Data Usage Disclosures
- Tick **Website content** / **User activity** chỉ nếu Google hỏi về luồng âm thanh xử lý thời gian thực, và cam kết:
  - Không bán dữ liệu cho bên thứ ba.
  - Không dùng dữ liệu ngoài mục đích cốt lõi là dịch trực tiếp.
  - Khóa API cá nhân (BYOK) chỉ lưu cục bộ trên trình duyệt người dùng.

## 3. Khuyến nghị khi phát hành
- Khi nộp lần đầu, bạn có thể chọn **Public** (nhờ đã tích hợp sẵn BYOK cho người dùng tự dán key miễn phí) hoặc **Unlisted** (chỉ ai có link mới cài được trong lúc bảo vệ đồ án).
- Sau khi Google duyệt và cấp **Extension ID cố định** (dạng 32 chữ cái thường), bạn có thể cập nhật lại `allow_origin_regex` trong `backend/app/main.py` để chỉ nhận đúng ID đó nếu muốn siết bảo mật tối đa cho chế độ mặc định.
