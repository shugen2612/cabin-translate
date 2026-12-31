# Mổ Sẻ Toàn Diện Hệ Thống **Cabin Translate**

> Tài liệu này "giải phẫu" toàn bộ hệ thống **Cabin Translate** (Android App + Backend Streaming + Web Tester + Cloud 24/7) từ góc nhìn kỹ sư hệ thống, kèm **lộ trình kiến thức cần học** và **bộ câu hỏi bảo vệ đồ án tốt nghiệp**. Mọi file, tên lớp (class) và thông số bên dưới đều đối chiếu trực tiếp từ mã nguồn thực tế trong dự án.

---

## 1. Bức Tranh Tổng Thể (Hiểu Hệ Thống Trong 60 Giây)

### 1.1. Bản chất hệ thống là gì?
**Cabin Translate** là một hệ thống **dịch nói sang nói thời gian thực (Real-Time Simultaneous Speech-to-Speech Translation)** theo kiến trúc **Client – Cloud Streaming Server**:
- **Client (Điện thoại Android / Web Tester):** Không chạy AI nặng trên điện thoại. Nhiệm vụ của Client là **bắt âm thanh nội bộ của video đang phát**, cắt thành từng mảnh nhỏ 64 mili-giây, bắn liên tục lên Server qua đường ống WebSocket, rồi **nhận lại âm thanh tiếng Việt đã dịch** để phát đè lên video (đồng thời tự hạ nhỏ tiếng gốc).
- **Cloud Backend (Python FastAPI trên Render.com):** Đóng vai trò "bộ não điều phối", nhận luồng âm thanh thô (PCM16), làm sạch/khuếch đại tiếng, đẩy qua **1 trong 2 động cơ AI** (Chế độ **End-to-End Cảm xúc** hoặc Chế độ **Pipeline 3 tầng**), rồi trả ngược âm thanh + phụ đề về cho Client.

### 1.2. Sơ đồ kiến trúc tổng thể

```mermaid
flowchart TD
    YT["Trình phát video (YouTube / Chrome / Coursera)"] --> CAP["Android AudioPlaybackCapture (PCM16 16kHz Mono 64ms)"]
    CAP --> WS_C["Android OkHttp WebSocket Client (Full-Duplex WSS)"]
    WEB["Web Tester (Tab Audio Capture + Auto-Ducking)"] --> WS_C

    WS_C <-->|"Binary PCM16 lên / JSON Audio + Phụ đề xuống"| FAST["Cloud Backend FastAPI (Render.com 24/7)"]
    UPTIME["UptimeRobot (Ping /health mỗi 5 phút)"] -->|"Giữ server thức 24/7"| FAST

    FAST --> ROUTER{"Bộ định tuyến chế độ (/ws/cabin)"}

    ROUTER -->|"Chế độ 1: live_e2e (Mặc định)"| E2E["Gemini 4 Live Translate (Speech-to-Speech + Nhân bản giọng gốc)"]
    E2E -->|"24kHz PCM16 Stream + Phụ đề"| PCM_OUT["Android PcmStreamPlayer (AudioTrack MODE_STREAM)"]

    ROUTER -->|"Chế độ 2: cascaded (3 tầng)"| VAD["Tầng 0: Stateful Silero VAD + AGC + Chống DRM"]
    VAD --> Q1["Hàng đợi ASR (Latest-Wins max=5)"]
    Q1 --> ASR["Tầng 1: ASR (Faster-Whisper CUDA hoặc Gemini Cloud ASR)"]
    ASR --> Q2["Hàng đợi MT (Smart Coalescing)"]
    Q2 --> MT["Tầng 2: Dịch Cabin (Gemini 3.5 Flash-Lite + Fallback)"]
    MT --> Q3["Hàng đợi TTS (TTL max=9s)"]
    Q3 --> TTS["Tầng 3: MultiEngineTTS (Google Fast / Gemini Studio / Piper)"]
    TTS -->|"MP3/WAV + Telemetry"| MP_OUT["Android AdaptivePacingPlayer (Double-Buffer MediaPlayer)"]

    PCM_OUT --> DUCK["AudioFocus Ducking (Tự hạ tiếng video gốc)"]
    MP_OUT --> DUCK
    DUCK --> EAR["Tai người dùng (Loa / Tai nghe)"]
```

### 1.3. Hành trình của 1 câu nói từ YouTube đến tai người nghe

```mermaid
sequenceDiagram
    participant Video as YouTube trên Android
    participant Cap as PlaybackAudioCapturer
    participant WS as FastAPI /ws/cabin
    participant AI as Gemini 4 Live Translate
    participant Play as PcmStreamPlayer + AudioFocus

    Video->>Cap: Phát âm thanh gốc (USAGE_MEDIA)
    loop Mỗi 64ms (2048 bytes PCM16 16kHz)
        Cap->>WS: Gửi khung nhị phân (WebSocket Binary Frame)
        WS->>WS: Kiểm tra im lặng DRM + Khuếch đại AGC
        WS->>AI: Gửi luồng âm thanh 16kHz (send_realtime_input)
    end
    Note over AI: Hiểu ngữ cảnh + Dịch + Nhân bản cảm xúc/ngữ điệu (~1.4s - 1.6s)
    loop Từng gói 160ms (7680 bytes PCM16 24kHz)
        AI->>WS: Trả về PCM16 24kHz + Chữ gốc/Chữ dịch
        WS->>WS: Lọc khung im lặng (max < 45)
        WS->>Play: Gửi JSON live_audio + live_transcript
        Play->>Video: Xin AudioFocus MAY_DUCK (hạ nhỏ tiếng gốc)
        Play->>Play: Ghi trực tiếp vào AudioTrack (kênh ACCESSIBILITY)
    end
```

---

## 2. Bản Đồ Cấu Trúc Mã Nguồn (File Nào Làm Nhiệm Vụ Gì?)

### 2.1. Ứng dụng Android (`android-app/`)
| Thành phần | File mã nguồn | Vai trò chính |
| :--- | :--- | :--- |
| **Cấu hình & Quyền hệ thống** | `android-app/app/src/main/AndroidManifest.xml` | Khai báo quyền ghi âm hệ thống, Foreground Service (`mediaProjection`), bong bóng nổi (`SYSTEM_ALERT_WINDOW`), và Share Intent. |
| **Thư viện & Build Gradle** | `android-app/app/build.gradle.kts` | Cấu hình `minSdk = 29` (Android 10+), ViewBinding, Material 3, Coroutines, OkHttp3. |
| **Mô hình dữ liệu & Trạng thái** | `android-app/app/src/main/java/com/cabintranslate/app/model/CabinModels.kt` | Gắn cứng link Cloud Backend, định nghĩa `CabinConfig`, `CabinUiState`, `CabinStateBus` (`StateFlow`), lưu cấu hình `SharedPreferences`. |
| **Màn hình chính** | `MainActivity.kt` & `res/layout/activity_main.xml` | Giao diện chọn ngôn ngữ, nút đảo nhanh, đổi chế độ E2E / 3 tầng, Light/Dark mode, bật/tắt bong bóng nổi, xin quyền hệ thống. |
| **Trình duyệt chống DRM** | `InAppBrowserActivity.kt` | WebView tích hợp nhận link chia sẻ (`ACTION_SEND`) từ YouTube/TikTok/Web + thanh kéo chỉnh volume thẻ `<video>` bằng JavaScript. |
| **Dịch vụ chạy nền (Trái tim App)** | `service/CabinCaptureService.kt` | Foreground Service giữ app sống khi thoát ra YouTube; kết nối Bộ thu âm ↔ WebSocket ↔ Bộ phát âm ↔ Bong bóng nổi ↔ Thông báo. |
| **Thu âm hệ thống** | `audio/PlaybackAudioCapturer.kt` | Dùng `AudioPlaybackCaptureConfiguration` bắt tiếng 16kHz PCM16 từ app khác, chặn thu ngược giọng mình. |
| **Phát tiếng E2E (Zero-Gap)** | `audio/PcmStreamPlayer.kt` | Dùng `AudioTrack (MODE_STREAM)` phát thẳng PCM16 24kHz từ RAM, không ghi file tạm, có Audio Ducking. |
| **Phát tiếng 3 tầng (Điều tốc)** | `audio/AdaptivePacingPlayer.kt` | Double-Buffered `MediaPlayer` chuẩn bị sẵn câu tiếp theo + tự tăng tốc đọc (1.15x–1.75x) chống trượt nhịp. |
| **Giao tiếp mạng** | `network/CabinWebSocketClient.kt` | OkHttp3 WebSocket 2 chiều, gửi Binary PCM lên và giải mã JSON sự kiện từ server trả về. |
| **Bong bóng nổi** | `overlay/FloatingOverlayController.kt` & `res/layout/overlay_cabin_widget.xml` | Cửa sổ nổi kéo thả đè lên mọi app, hỗ trợ Tạm dừng, Tắt tiếng, Thu gọn, Ẩn nhanh, Đổi chế độ, Đảo ngôn ngữ. |

### 2.2. Backend Streaming Server (`backend/`) & Web Tester (`web_tester/`)
| Thành phần | File mã nguồn | Vai trò chính |
| :--- | :--- | :--- |
| **Cổng vào Server** | `backend/app/main.py` | Khởi tạo FastAPI, các API `/health`, `/api/info`, `/api/test-text` và đường ống `/ws/cabin` hỗ trợ đổi nóng giữa `live_e2e` và `cascaded`. |
| **Nhánh AI End-to-End** | `backend/app/pipeline/live_e2e.py` | Kết nối WebSocket song công tới `gemini-4-live-translate` (`v1beta`), nhân bản giọng gốc, gom gói PCM 160ms, lọc khoảng lặng. |
| **Nhánh AI 3 tầng (Điều phối)** | `backend/app/pipeline/orchestrator.py` | Chạy song song 3 worker bất đồng bộ (`asr`, `mt`, `tts`) kèm hàng đợi Latest-Wins, TTL 9 giây, Smart Coalescing, lọc câu lặp. |
| **Tầng 0: VAD + AGC + DRM** | `backend/app/pipeline/vad.py` | Cắt câu thông minh bằng Silero VAD ONNX có trạng thái (LSTM `h, c, ctx`), tự kích âm lượng nhỏ (AGC) và phát hiện chặn DRM. |
| **Tầng 1: Nhận diện giọng nói** | `backend/app/pipeline/asr.py` | Adapter Pattern: `FasterWhisperASR` (GPU RTX 3050 Ti / CPU) hoặc `GeminiCloudASR` (Cloud CPU không cần GPU). |
| **Tầng 2: Dịch thuật Cabin** | `backend/app/pipeline/translator.py` | Dịch theo ngữ cảnh trượt bằng `gemini-3.5-flash-lite` (Interactions API) + dự phòng tự động Google Translate / MyMemory khi gặp lỗi 429. |
| **Tầng 3: Tổng hợp giọng nói** | `backend/app/pipeline/tts.py` | `MultiEngineTTS` chọn giữa Google Fast TTS (~250ms), Gemini 3.8 Studio TTS, và Piper ONNX Offline (~60ms). |
| **Giao diện Test trên PC** | `web_tester/app.js` | Dùng Web Audio API (`getDisplayMedia`, `AudioContext`, `GainNode`) để bắt tiếng tab Chrome, trộn âm lượng gốc và đo thông số CSV. |
| **Đóng gói Cloud 24/7** | `Dockerfile`, `render.yaml`, `backend/requirements-cloud.txt` | Đóng gói container gọn nhẹ (<100MB RAM) chạy trên Render.com mà không mang theo 2.5GB thư viện CUDA. |

---

## 3. Mổ Sẻ Chuyên Sâu 4 Tầng Kỹ Thuật Cốt Lõi

### 3.1. Tầng 1: Bắt, Tách & Phát Âm Thanh Trên Android (Kỹ thuật khó nhất phía Client)

1. **Làm sao app "nghe lén" được tiếng YouTube mà không cần dùng micro ngoài?**
   - Từ Android 10 (API 29), Google cung cấp **`AudioPlaybackCapture API`** gắn liền với quyền **`MediaProjection`** (quyền chia sẻ màn hình/âm thanh).
   - Ở `PlaybackAudioCapturer.kt`, app mở một đối tượng `AudioRecord` đặc biệt móc thẳng vào bộ trộn âm thanh nhân Android (*AudioFlinger*) để lấy luồng **PCM 16-bit, 16.000 Hz, 1 kênh (Mono)**.
   - Mỗi lần đọc lấy đúng **2.048 byte**, tương ứng độ trễ gom mẫu cực nhỏ:
     $$\Delta t = \frac{2048\text{ bytes}}{16000\text{ mẫu/giây} \times 2\text{ byte/mẫu}} = 0.064\text{ giây} = 64\text{ ms}$$

2. **Kỹ thuật chống lặp tiếng / dội âm (Acoustic Loopback Prevention):**
   - *Vấn đề:* Nếu app bắt toàn bộ âm thanh phát ra loa, khi app tự đọc giọng tiếng Việt, nó sẽ tự thu lại giọng tiếng Việt đó → gửi lên server dịch lại → tạo thành vòng lặp hú/nhại vô tận!
   - *Giải pháp 2 lớp đã áp dụng:*
     - **Lớp 1 (Lọc theo kênh Usage):** Bộ thu chỉ bắt luồng có nhãn `USAGE_MEDIA` (nhạc, YouTube, trình duyệt). Trong khi đó, cả 2 bộ phát giọng dịch (`PcmStreamPlayer.kt` và `AdaptivePacingPlayer.kt`) đều phát qua nhãn **`USAGE_ASSISTANCE_ACCESSIBILITY`** (kênh trợ năng đọc màn hình).
     - **Lớp 2 (Lọc theo UID tiến trình):** Gọi `.excludeUid(Process.myUid())` để Android loại bỏ hoàn toàn mọi âm thanh xuất phát từ chính ứng dụng Cabin Translate.
     - *(Lưu ý kỹ thuật Android)*: Android cấm gọi đồng thời `addMatchingUsage()` và `excludeUsage()` trong cùng 1 builder (sẽ văng `IllegalStateException`). Vì `addMatchingUsage(USAGE_MEDIA)` bản chất đã là danh sách trắng (whitelist), nên nó tự động loại `USAGE_ASSISTANCE_ACCESSIBILITY` rồi.

3. **Tự động hạ tiếng video gốc (Auto Audio Ducking):**
   - Thay vì để tiếng Anh và tiếng Việt đè nhau hỗn loạn, khi bắt đầu phát câu dịch, app gửi yêu cầu **`AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`** lên `AudioManager`.
   - Hệ điều hành Android tự ra lệnh cho YouTube/Chrome giảm nhỏ âm lượng nền xuống (~20–30%) trong lúc giọng dịch đang nói; khi im lặng quá 1.2–1.6 giây, app gọi `abandonAudioFocusRequest()` để tiếng gốc tự tăng lại bình thường.

4. **Kỹ thuật phát giọng dịch siêu mượt (Zero-Gap Playback):**
   - **Với chế độ End-to-End (`PcmStreamPlayer`):** Dùng **`AudioTrack (MODE_STREAM)`** chạy trên luồng nền riêng (`SingleThreadExecutor`), đổ thẳng byte PCM16 24kHz vào bộ đệm phần cứng. Không giải nén MP3, không ghi file tạm ra ổ nhớ, khoảng nghỉ giữa các đoạn = **0 ms**.
   - **Với chế độ 3 tầng (`AdaptivePacingPlayer`):** File trả về là từng câu MP3/WAV rời rạc. Nếu đợi câu trước đọc xong mới khởi tạo `MediaPlayer` cho câu sau thì sẽ bị khựng 200–350ms mỗi câu. App giải quyết bằng kỹ thuật **Double-Buffering (Đệm đôi)**: trong lúc `activePlayer` đang đọc câu $N$, `standbyPlayer` đã giải mã Base64 ở luồng IO và gọi `prepareAsync()` sẵn cho câu $N+1$. Câu $N$ vừa dứt, `standbyPlayer` bật lên trong **< 5 ms**!

5. **Tại sao cần Foreground Service + Low-Latency Wi-Fi Lock + Bong bóng nổi?**
   - **Foreground Service (`mediaProjection`):** Nếu chạy trong `Activity`, ngay khi người dùng bấm Home ra mở YouTube, Android sẽ đóng băng/giết app sau vài giây. `CabinCaptureService` kèm thông báo thường trực giữ toàn bộ luồng thu-phát sống bền bỉ ở chế độ nền.
   - **Wi-Fi Lock (`WIFI_MODE_FULL_LOW_LATENCY`):** Ngăn chip Wi-Fi điện thoại tự rơi vào chế độ tiết kiệm pin (gây nhảy ping 100–300ms khi gửi các gói âm thanh 64ms liên tục).
   - **Bong bóng nổi (`WindowManager.TYPE_APPLICATION_OVERLAY`):** Gắn 1 View trực tiếp lên tầng hiển thị toàn cục của Android để người dùng điều khiển (tạm dừng, tắt tiếng, đổi chế độ, ẩn bong bóng) ngay trên màn hình YouTube. Việc **ẩn/hiện bong bóng** xử lý hoàn toàn cục bộ bằng `ACTION_SET_OVERLAY_VISIBLE` / `ACTION_TOGGLE_OVERLAY` nên không bao giờ làm ngắt luồng WebSocket đang dịch.

---

### 3.2. Tầng 2: Giao Thức Truyền Tải WebSocket Full-Duplex

Tại sao không dùng REST API (`POST /translate`)?
- Với HTTP REST, mỗi câu phải mở request, đợi gửi hết câu, đợi xử lý xong mới nhận kết quả → trễ lớn, không truyền được âm thanh theo từng 64ms và Server không tự đẩy sự kiện (push) xuống Client được.
- Với **WebSocket Full-Duplex** (`wss://cabin-translate-backend.onrender.com/ws/cabin`), chỉ cần bắt tay (handshake) 1 lần duy nhất rồi mở **2 chiều chạy song song độc lập**:
  - **Chiều lên (Client → Server):**
    - *Binary Frame:* Luồng raw PCM16 16kHz mỗi 64ms (không mã hóa Base64 chiều lên để tiết kiệm 33% băng thông!).
    - *Text JSON Frame:* Gửi lệnh điều khiển bất cứ lúc nào mà không cần ngắt kết nối: `{"type": "config", ...}`, `{"type": "pacing", ...}`, `{"type": "flush"}`, `{"type": "reset"}`.
  - **Chiều xuống (Server → Client):**
    - *Text JSON Frame:* Trả về `live_audio` (gói PCM 24kHz cho E2E), `live_transcript` (phụ đề E2E), `segment` (câu dịch + âm thanh MP3/WAV + số liệu độ trễ cho 3 tầng), `warning` (ví dụ `DRM_SILENCE_DETECTED`), `status`.

---

### 3.3. Tầng 3: So Sánh 2 Kiến Trúc AI Trong Backend (Điểm Nhấn Khoa Học Của Đồ Án)

Hệ thống thiết kế **2 động cơ song song** trên cùng 1 cổng `/ws/cabin` (`backend/app/main.py`), cho phép chuyển nóng chỉ bằng 1 chạm để phục vụ cả trải nghiệm thực tế lẫn so sánh thực nghiệm trong đồ án:

| Tiêu chí so sánh | Nhánh A: End-to-End (`live_e2e`) | Nhánh B: Pipeline 3 tầng (`cascaded`) |
| :--- | :--- | :--- |
| **Mô hình cốt lõi** | `gemini-4-live-translate` (Multimodal Live API `v1beta`) | Silero VAD → Faster-Whisper / Gemini ASR → Gemini 3.5 Flash-Lite → Google/Gemini/Piper TTS |
| **Cơ chế xử lý** | **Âm thanh → Âm thanh trực tiếp** trong 1 mô hình duy nhất (không qua bước chữ trung gian). | **Âm thanh → Chữ gốc → Chữ dịch → Giọng đọc** (3 bước nối tiếp chạy song song theo dây chuyền). |
| **Độ trễ trung bình** | Thấp (~1.4s – 1.6s tính từ lúc cất tiếng). | Phụ thuộc thời lượng câu + 3 chặng (~1.0s – 2.5s trên GPU, cao hơn nếu dùng Cloud ASR). |
| **Chất lượng giọng & cảm xúc** | **Rất tự nhiên:** Hỗ trợ *Instant Voice Replication* — giữ nguyên giới tính, tông giọng, tốc độ, cảm xúc (vui/buồn/hào hứng) của diễn giả gốc (giống YouTube Dubbing / MrBeast). | Giọng đọc cố định theo bộ TTS chọn sẵn; ít cảm xúc ngữ cảnh hơn nhưng đọc rõ ràng, dễ kiểm soát tốc độ. |
| **Chi phí / Giới hạn** | Phụ thuộc API Gemini Live (1 kết nối dài, tránh lỗi giới hạn số request/phút theo từng câu). | Linh hoạt cao: có thể chạy **0 đồng hoàn toàn** (Whisper GPU + Fallback + Piper Offline). |
| **Khả năng kiểm soát từng tầng** | Hộp đen (khó can thiệp riêng lẻ bước nhận diện hay bước từ điển). | Minh bạch 100%: đo tách bạch được `asr_ms`, `translate_ms`, `tts_ms` để vẽ biểu đồ báo cáo đồ án. |

#### Các kỹ thuật xử lý bài toán thực tế (Engineering Highlights) trong 2 nhánh AI:

1. **Trong `live_e2e.py`:**
   - **Instant Voice Replication:** Cố tình để `speech_config=None` để kích hoạt chế độ nhân bản giọng gốc của `gemini-4-live-translate`.
   - **Gom gói 160ms & Lọc khung im lặng (`max < 45`):** Server gom dữ liệu PCM 24kHz thành từng khối `7.680 bytes` (160ms) trước khi gửi để giảm tải mạng, đồng thời loại bỏ các khung đệm im lặng ở cuối câu giúp Audio Ducking trên Android nhả lại âm lượng gốc ngay lập tức khi diễn giả ngừng nói.
   - **Xuất phụ đề tăng dần (Incremental Transcript):** Không chờ `turn_complete` (vốn hay bị trễ khi diễn giả nói liên tục), mà đẩy phụ đề ngay khi gặp dấu kết câu (`.`, `!`, `?`) hoặc sau 0.9 giây im lặng.

2. **Trong `vad.py` (Xử lý tín hiệu số — DSP):**
   - **Stateful Silero VAD ONNX:** Thay vì gọi hàm mặc định làm reset bộ nhớ mạng nơ-ron sau mỗi khung 32ms (từng gây lỗi đứng hình sau câu đầu tiên), hệ thống gọi trực tiếp `onnxruntime` session và **bảo toàn bộ trạng thái LSTM $(h, c, \text{ctx}_{64})$** xuyên suốt toàn bộ video, kèm **ngưỡng trễ (hysteresis)** (`0.40` để bắt đầu câu, `0.28` để duy trì câu đang nói) và bộ đệm **pre-roll 160ms** để không bị cụt âm tiết đầu.
   - **Adaptive Gain Control (AGC):** Tự động tính biên độ đỉnh (`peak`) và khuếch đại lên tới `20x` khi người dùng vặn nhỏ âm lượng video gốc, nhưng không khuếch đại nhiễu nền nhờ sàn nhiễu (`noise_floor_rms = 0.00035`).
   - **DRM Silence Detector:** Đếm số mẫu có biên độ tuyệt đối bằng `0` liên tiếp; nếu kéo dài > 4 giây, bắn cảnh báo `DRM_SILENCE_DETECTED` để hướng dẫn người dùng chuyển sang In-App Browser.

3. **Trong `orchestrator.py` (Chống dồn ứ thời gian thực — Anti-Backlog):**
   - *Bài toán kinh điển:* Nếu mạng chậm hoặc TTS nghẽn 5 giây, hàng đợi bình thường sẽ dồn ứ 15–20 câu khiến giọng dịch bị trễ tới 40–50 giây so với hình (*Head-of-Line Blocking*).
   - *4 cơ chế bảo vệ thời gian thực:*
     1. **Non-blocking Latest-Wins Queue (`maxsize = 5`):** Khi hàng đợi đầy, không bao giờ đứng chờ (`await put`), mà lập tức đẩy câu cũ nhất ra để nhường chỗ cho câu mới nhất.
     2. **Max-Age TTL (`9.0 giây`):** Mỗi đoạn giọng nói được gắn mốc thời gian `enqueued_at`. Trước khi chạy ASR, MT hay TTS, nếu tuổi của đoạn vượt quá 9 giây thì hủy bỏ ngay.
     3. **Smart Coalescing (Gộp mệnh đề thông minh):** Nếu trong lúc dịch câu $A$ mà ASR đã đẩy thêm câu $B$ ngắn vào hàng đợi, worker MT sẽ gộp $A + B$ (< 180 ký tự) thành 1 câu hoàn chỉnh để dịch trong **1 lần gọi API** — vừa không rớt câu vừa giảm số lần gọi mạng!
     4. **Anti-Repeat Deduplicator:** Dùng `SequenceMatcher` loại bỏ các câu Whisper bị lặp ảo giác (độ tương đồng $\ge 94\%$ trong vòng 5 giây).

4. **Thuật toán điều tốc tự thích ứng (Adaptive Pacing — Vòng hồi tiếp kín):**
   - Client liên tục đo tổng thời lượng âm thanh đang xếp hàng chờ đọc:
     $$Q_{\text{dur}} = t_{\text{còn lại của câu đang đọc}} + \sum_{i} \hat{t}_i$$
   - Tùy mức độ tồn đọng $Q_{\text{dur}}$, Client vừa **tự chỉnh tốc độ đọc** (`PlaybackParams.speed`, giữ nguyên cao độ `pitch = 1.0f`), vừa **gửi tín hiệu `pacing_mode` ngược về Server** để Gemini tự động rút gọn câu dịch:
     - $Q_{\text{dur}} \le 1.2\text{ s}$ → tốc độ gốc (`baseSpeed`), dịch **tự nhiên (`normal`)**.
     - $1.2\text{ s} < Q_{\text{dur}} \le 3.0\text{ s}$ → tăng `+0.10x`, vẫn dịch **`normal`**.
     - $3.0\text{ s} < Q_{\text{dur}} \le 5.5\text{ s}$ → tăng `+0.22x`, ra lệnh LLM dịch **cô đọng (`concise`)**.
     - $Q_{\text{dur}} > 5.5\text{ s}$ → tăng `+0.35x`, ra lệnh LLM **tóm tắt ý chính 50% (`summary`)**; vượt `9.0 s` thì tự xả bớt clip quá cũ.

---

### 3.4. Tầng 4: Đóng Gói & Vận Hành Cloud 24/7 (DevOps)

- **Tách nhẹ phụ thuộc Cloud vs Local:** Chạy local trên laptop có GPU RTX 3050 Ti dùng `pyproject.toml` (có Faster-Whisper + CUDA DLLs ~2.5GB). Khi đưa lên Cloud Free (RAM 512MB, không có GPU), `Dockerfile` chỉ cài `requirements-cloud.txt` (<100MB RAM) và đặt `ASR_PROVIDER=gemini`.
- **Triển khai tự động (CI/CD Blueprint):** `render.yaml` kết nối trực tiếp kho GitHub → Render tự build Docker image, cấp chứng chỉ SSL (`https://` và `wss://`) miễn phí.
- **Bảo mật API Key:** File `.env` bị chặn bởi `.gitignore`, không bao giờ xuất hiện trên GitHub hay trong file `.apk`. `GEMINI_API_KEY` chỉ nằm trong biến môi trường bí mật trên server Render; người dùng tải APK về chỉ việc bấm chạy, không cần nhập key.
- **Chống ngủ đông (Keep-Alive):** Gói miễn phí của Render tự tắt sau 15 phút không có truy cập → **UptimeRobot** gửi HTTP GET đến `/health` mỗi 5 phút để server luôn thức 24/7.

---

## 4. Bảng Tổng Hợp Công Nghệ & Thư Viện Đã Áp Dụng

| Nhóm | Công nghệ / Thư viện | Mục đích sử dụng trong dự án |
| :--- | :--- | :--- |
| **Android (Client)** | **Kotlin**, **Android SDK (API 29–35)** | Ngôn ngữ chính & nền tảng ứng dụng di động. |
| | **Material 3 (DayNight)** + **ViewBinding** | Giao diện hiện đại, hỗ trợ Light/Dark mode an toàn kiểu dữ liệu. |
| | **Kotlin Coroutines + StateFlow** | Đồng bộ trạng thái realtime (`CabinStateBus`) giữa Service nền, Activity và Bong bóng nổi. |
| | **MediaProjection + AudioPlaybackCapture** | Thu âm thanh nội bộ 16kHz PCM16 từ mọi app phát video trên máy. |
| | **AudioTrack / MediaPlayer / AudioManager** | Phát luồng PCM 24kHz không ngắt quãng, phát MP3 đệm đôi, chỉnh tốc độ giữ cao độ, Audio Ducking. |
| | **WindowManager Overlay + Foreground Service** | Vẽ bong bóng nổi toàn hệ thống và duy trì tiến trình nền kèm thông báo điều khiển. |
| | **OkHttp3 (WebSocket)** | Kết nối WebSocket `wss://` hai chiều ổn định kèm cơ chế `pingInterval` 20s. |
| **Backend (Server)** | **Python 3.12**, **uv** | Ngôn ngữ backend AI & quản lý môi trường ảo siêu nhanh. |
| | **FastAPI + Uvicorn (ASGI)** | Framework web bất đồng bộ hiệu năng cao hỗ trợ WebSocket native. |
| | **asyncio (Queue, Task, Lock, Event)** | Xử lý song song nhiều người dùng và chạy song song 3 tầng pipeline không chặn nhau. |
| | **Pydantic v2** | Kiểm tra và chuẩn hóa kiểu dữ liệu cấu hình/sự kiện JSON. |
| | **NumPy** | Xử lý mảng tín hiệu âm thanh PCM16 ↔ Float32, tính RMS, AGC, lọc im lặng. |
| | **httpx (AsyncClient)** | Gọi API HTTP bất đồng bộ cho Google Fast TTS và Fallback Translator. |
| **AI & Xử lý giọng nói** | **Google GenAI SDK (`google-genai >= 3.8`)** | SDK chính thức mới nhất kết nối Gemini Live API (`v1beta`) & Interactions API. |
| | **Gemini 4 Live Translate** | Mô hình End-to-End dịch giọng nói trực tiếp + nhân bản giọng & cảm xúc gốc. |
| | **Gemini 3.5 Flash-Lite / 3.8 TTS** | Mô hình LLM dịch cabin độ trễ thấp, Cloud ASR, và giọng đọc Studio. |
| | **Silero VAD (ONNX Runtime)** | Mô hình mạng LSTM siêu nhẹ phát hiện tiếng người thời gian thực (khung 32ms). |
| | **Faster-Whisper (CTranslate2 + CUDA 12)** | Mô hình Whisper tối ưu lượng tử hóa (`int8_float16`) chạy ~160ms trên GPU RTX 3050 Ti. |
| | **Piper TTS (ONNX)** | Tổng hợp giọng tiếng Việt offline siêu nhẹ (~60ms) làm lớp dự phòng. |
| **Web Tester** | **HTML5 / CSS3 / Vanilla JS + Web Audio API** | Công cụ kiểm thử PC: `getDisplayMedia`, `AudioContext`, `GainNode` (Auto-Ducking), xuất CSV đo đạc đồ án. |
| **Cloud & DevOps** | **Git / GitHub**, **Docker**, **Render.com**, **UptimeRobot** | Quản lý mã nguồn, đóng gói container, triển khai Cloud HTTPS/WSS miễn phí và giám sát 24/7. |

---

## 5. Lộ Trình Kiến Thức Cần Học Để Làm Chủ 100% Hệ Thống

> Bạn **không cần học thuộc từng dòng code**. Để hiểu sâu bản chất và trả lời vững vàng trước hội đồng đồ án, hãy học theo **5 trụ cột kiến thức** từ dưới lên theo đúng thứ tự dưới đây.

### Trụ cột 1: Nền tảng Mạng & Lập trình Bất đồng bộ (Bắt buộc nắm vững)
- **Kiến thức cần học:**
  1. Sự khác nhau giữa **HTTP (Request–Response)** và **WebSocket (Full-Duplex Persistent Connection)**, `ws://` vs `wss://` (TLS/SSL).
  2. **JSON** vs **Binary data** vs **Base64** (hiểu vì sao âm thanh chiều lên gửi dạng Binary, còn chiều xuống kèm metadata nên bọc JSON + Base64).
  3. **Lập trình bất đồng bộ (`async/await` trong Python `asyncio` và Kotlin `Coroutines`):** Tại sao server không bị "đơ" khi đang chờ Gemini trả lời cho người dùng A mà vẫn nhận được âm thanh tiếp theo?
  4. **Mô hình Producer – Consumer với Bounded Queue:** Hiểu cách 3 tầng ASR → MT → TTS giao tiếp qua `asyncio.Queue` và khái niệm *Backpressure / Head-of-Line Blocking*.
- **Từ khóa tự học:** `WebSocket vs HTTP`, `Python asyncio event loop`, `Producer Consumer Queue`, `Head-of-Line Blocking`.

### Trụ cột 2: Xử lý Tín hiệu Âm thanh Số cơ bản (DSP thực dụng)
- **Kiến thức cần học:**
  1. **PCM (Pulse-Code Modulation) là gì?** Tại sao âm thanh thô có dạng `16kHz, 16-bit signed, Mono` (1 giây = `16.000 × 2 = 32.000 bytes ≈ 32 KB/s`)? Sự khác biệt với MP3/WAV (WAV = header + PCM thô; MP3 = nén có mất mát).
  2. **RMS (Root Mean Square)** để đo độ to âm thanh (dùng cho thanh VU meter và ngưỡng im lặng).
  3. **AGC (Automatic Gain Control):** Nguyên lý khuếch đại động cho tín hiệu nhỏ.
  4. **VAD (Voice Activity Detection):** Khác biệt giữa VAD theo năng lượng đơn giản (hay nhận nhầm tiếng nhạc) vs **Silero VAD (mạng nơ-ron LSTM có trạng thái)** và khái niệm *hysteresis* (2 ngưỡng chống chập chờn).
- **Từ khóa tự học:** `PCM16 audio format`, `Sample rate & Bit depth`, `RMS audio amplitude`, `Silero VAD LSTM`.

### Trụ cột 3: Kiến trúc Ứng dụng Android (Kotlin)
- **Kiến thức cần học:**
  1. **Vòng đời (Lifecycle) của `Activity` vs `Foreground Service`:** Hiểu vì sao phải tách việc dịch ra `CabinCaptureService`.
  2. **StateFlow & Reactive UI (`CabinStateBus`):** Cách Service phát trạng thái mới và cả `MainActivity` lẫn `FloatingOverlayController` tự động cập nhật giao diện.
  3. **Hệ thống âm thanh Android:** `MediaProjection`, `AudioPlaybackCaptureConfiguration` (whitelist `USAGE_MEDIA` + `excludeUid`), `AudioAttributes`, `AudioFocus` (`MAY_DUCK`), sự khác nhau giữa `AudioTrack` (phát luồng PCM thô) và `MediaPlayer` (phát file nén MP3/WAV).
  4. **Android Overlay & Permissions:** `SYSTEM_ALERT_WINDOW`, `WindowManager`, `PendingIntent` trong Notification.
- **Từ khóa tự học:** `Android Foreground Service mediaProjection`, `Android AudioPlaybackCapture`, `Android AudioFocus Ducking`, `Kotlin StateFlow`.

### Trụ cột 4: Các Mô hình AI Giọng nói (Speech AI)
- **Kiến thức cần học:**
  1. **Pipeline 3 tầng cổ điển (Cascaded):**
     - **ASR (Whisper):** Biết kiến trúc Encoder–Decoder Transformer, vì sao *Faster-Whisper* (CTranslate2 + lượng tử hóa `int8_float16`) nhanh hơn Whisper gốc gấp 4 lần, và hiện tượng **ảo giác (hallucination)** của Whisper khi gặp nhạc nền.
     - **MT (LLM Cabin Translation):** Vai trò của *System Instruction*, *Sliding Window Context* (giữ ngữ cảnh mạch truyện), và *Fallback* khi API quá tải (HTTP 429).
     - **TTS:** So sánh Neural TTS Cloud vs Offline ONNX (Piper).
  2. **End-to-End Speech-to-Speech (`gemini-4-live-translate`):** Hiểu vì sao bỏ bước chuyển sang chữ trung gian giúp giữ được **prosody (ngữ điệu, nhấn nhá, cảm xúc)** và giảm độ trễ cộng dồn (*cascading latency*).
  3. **Các chỉ số đánh giá (Metrics cho báo cáo đồ án):** End-to-End Latency ($L_{\text{total}} = L_{\text{VAD}} + L_{\text{ASR}} + L_{\text{MT}} + L_{\text{TTS}} + L_{\text{net}}$), BLEU / COMET (chất lượng dịch), MOS (độ tự nhiên giọng đọc).
- **Từ khóa tự học:** `Whisper CTranslate2 quantization`, `Simultaneous Speech Translation`, `Cascaded vs End-to-End S2ST`, `LLM System Prompt & Rate Limit 429`.

### Trụ cột 5: Triển khai Phần mềm & Cloud (DevOps cơ bản)
- **Kiến thức cần học:**
  1. **Git cơ bản:** `commit`, `push`, `.gitignore` (bảo vệ file bí mật `.env`).
  2. **Docker cơ bản:** Hiểu `Dockerfile` là bản công thức đóng gói Python + thư viện + mã nguồn thành 1 hộp chạy giống hệt nhau trên mọi máy chủ Linux.
  3. **Cloud PaaS (Render.com):** Biến môi trường (`Environment Variables`), Reverse Proxy tự động bọc HTTPS/WSS, Health Check (`/health`), giới hạn Cold Start / Free Tier và cách scale ngang (Horizontal Scaling) khi nhiều người dùng.
- **Từ khóa tự học:** `Docker basics for Python FastAPI`, `Environment variables security`, `Cloud PaaS health check`.

---

### Lịch ôn nhanh 7 ngày trước khi bảo vệ đồ án
- **Ngày 1:** Đọc hiểu Mục 1 & Mục 2 của tài liệu này; tự vẽ lại sơ đồ kiến trúc bằng tay ra giấy mà không nhìn tài liệu.
- **Ngày 2:** Học Trụ cột 1 & 2 (WebSocket, PCM16 16kHz, Silero VAD, AGC) — đọc lướt `main.py` và `vad.py`.
- **Ngày 3:** Học Trụ cột 4 (So sánh `live_e2e` vs `cascaded`, chống dồn ứ `orchestrator.py`, Adaptive Pacing) — đọc lướt `live_e2e.py` và `orchestrator.py`.
- **Ngày 4:** Học Trụ cột 3 (Android `AudioPlaybackCapture`, chống dội âm, `AudioFocus` Ducking, `PcmStreamPlayer` vs `AdaptivePacingPlayer`).
- **Ngày 5:** Học Trụ cột 5 (Docker, Render, UptimeRobot, bảo mật API Key) + tự test lại luồng demo trên điện thoại thật.
- **Ngày 6:** Dùng Web Tester xuất 1 file CSV đo đạc thực nghiệm so sánh độ trễ của 2 chế độ để đưa bảng biểu vào slide thuyết trình.
- **Ngày 7:** Tập trả lời trôi chảy 10 câu hỏi hội đồng ở Mục 6 bên dưới!

---

## 6. 10 Câu Hỏi Hội Đồng Hay Hỏi Nhất & Gợi Ý Trả Lời Ghi Điểm

1. **Hỏi: "Làm sao điện thoại bắt được tiếng YouTube mà không bị thu ngược lại chính giọng tiếng Việt đang đọc?"**
   - *Trả lời:* Em dùng `AudioPlaybackCapture API` (Android 10+) lọc theo danh sách trắng chỉ bắt luồng `USAGE_MEDIA` và loại trừ chính UID ứng dụng (`excludeUid(Process.myUid())`). Giọng dịch tiếng Việt được phát qua kênh `USAGE_ASSISTANCE_ACCESSIBILITY` nên hệ điều hành tách biệt hoàn toàn 2 luồng ở mức nhân AudioFlinger, không bao giờ xảy ra vòng lặp dội âm.

2. **Hỏi: "Tại sao hệ thống lại làm tận 2 kiến trúc (End-to-End và 3 tầng)? Sao không bỏ hẳn 3 tầng đi?"**
   - *Trả lời:* Mỗi kiến trúc giải quyết một bài toán khác nhau và tạo cơ sở **so sánh khoa học** cho đồ án:
     - **End-to-End (`live_e2e`)** cho cảm xúc tự nhiên nhất (nhân bản giọng gốc), độ trễ thấp (~1.5s), phù hợp người dùng cuối.
     - **Cascaded 3 tầng** minh bạch từng chặng (`ASR / MT / TTS`), dễ tùy biến từ điển chuyên ngành, đo tách bạch độ trễ từng tầng, và có thể chạy **miễn phí/offline hoàn toàn** (Whisper GPU + Piper) khi không có ngân sách API.

3. **Hỏi: "Nếu video nói quá nhanh hoặc mạng chậm, giọng dịch có bị trễ dần tới vài chục giây không? Em xử lý thế nào?"**
   - *Trả lời:* Em áp dụng **2 lớp kiểm soát thời gian thực**:
     - *Phía Server:* 3 hàng đợi có giới hạn `Latest-Wins` (không chặn), cắt bỏ đoạn quá hạn `TTL > 9s`, và `Smart Coalescing` gộp mệnh đề ngắn.
     - *Phía Client (Adaptive Pacing):* Liên tục đo độ dài hàng đợi $Q_{\text{dur}}$ để tự tăng tốc đọc (giữ nguyên cao độ giọng) và gửi tín hiệu ngược về Server yêu cầu LLM chuyển sang chế độ dịch cô đọng (`concise`) hoặc tóm tắt (`summary`).

4. **Hỏi: "Tại sao tiếng gốc video và tiếng dịch không bị đè lên nhau gây khó nghe?"**
   - *Trả lời:* Trên Android, khi bộ phát giọng dịch có âm thanh, app xin quyền `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK` khiến hệ điều hành tự hạ nhỏ âm lượng nền của YouTube, và trả lại bình thường ngay khi câu dịch dừng. Với bản In-App Browser và Web Tester PC, em còn có thanh trượt chỉnh âm lượng tiếng gốc trực tiếp bằng JavaScript / `GainNode`.

5. **Hỏi: "Nếu người dùng mở các app có bảo vệ bản quyền (DRM) chặn thu âm như Netflix thì sao?"**
   - *Trả lời:* Theo chính sách bảo mật của Android, app bên thứ ba có thể đặt `allowAudioPlaybackCapture="false"`, lúc đó luồng thu về sẽ toàn số `0`. Hệ thống của em có bộ **DRM Silence Detector** phát hiện im lặng tuyệt đối > 4 giây để cảnh báo người dùng, đồng thời cung cấp chế độ dự phòng **In-App Browser** (hỗ trợ nút *Chia sẻ → Cabin Translate*) để phát video ngay trong WebView của app.

6. **Hỏi: "Tại sao phải dùng WebSocket mà không dùng REST API?"**
   - *Trả lời:* Dịch cabin đòi hỏi truyền luồng âm thanh liên tục mỗi 64ms chiều lên và nhận ngay các gói âm thanh 160ms chiều xuống đồng thời (Full-Duplex). REST API phát sinh chi phí bắt tay HTTP/TLS lặp đi lặp lại, không hỗ trợ streaming 2 chiều thực sự và gây trễ lớn.

7. **Hỏi: "Khi hạ nhỏ tiếng YouTube, tại sao hệ thống vẫn nhận diện và dịch được?"**
   - *Trả lời:* Trong tầng tiền xử lý (`vad.py` và `live_e2e.py`), em tích hợp thuật toán **AGC (Automatic Gain Control)** tự động đo biên độ đỉnh và khuếch đại tín hiệu tiếng nói nhỏ lên mức chuẩn trước khi đưa vào Silero VAD và ASR, trong khi vẫn giữ sàn nhiễu để không khuếch đại tiếng xì nền.

8. **Hỏi: "API Key bí mật của Gemini có bị lộ nếu ai đó dịch ngược file APK không?"**
   - *Trả lời:* Không ạ. File `.apk` hoàn toàn **không chứa API Key**. Điện thoại chỉ giao tiếp với Cloud Backend của em qua giao thức mã hóa `wss://`. API Key được cất an toàn trong biến môi trường bí mật trên máy chủ Render.com (và `.env` cục bộ bị chặn bởi `.gitignore`).

9. **Hỏi: "Nếu có 1.000 người dùng truy cập cùng lúc thì hệ thống hiện tại chịu nổi không và cần nâng cấp gì để thương mại hóa?"**
   - *Trả lời:* Bản đồ án hiện chạy trên Render Free (512MB RAM, 0.1 CPU) đủ phục vụ ổn định khoảng 10–30 kết nối WebSocket đồng thời cho mục đích demo/nghiên cứu. Để thương mại hóa 1.000 người dùng đồng thời, cần: (1) nâng cấp hạ tầng Cloud hỗ trợ **Auto-scaling + Load Balancer sticky WebSocket** (Cloud Run / Kubernetes), (2) nâng gói API Gemini trả phí theo hạn mức doanh nghiệp (Tier cao hơn để không chạm giới hạn RPM), (3) thêm xác thực người dùng (JWT/Firebase Auth) và giới hạn hạn mức (Rate Limiting / Quota) theo gói cước để kiểm soát chi phí API.

10. **Hỏi: "Trong quá trình làm đồ án, lỗi kỹ thuật khó nhất mà em từng gặp và giải quyết là gì?"**
    - *Trả lời (chọn 1–2 lỗi thực tế ấn tượng nhất của chính dự án này):*
      - *Lỗi 1 (Độ trễ dồn 51 giây → xuống ~1.5 giây):* Ban đầu dùng hàng đợi chặn thông thường khiến 3 tầng bị *Head-of-Line Blocking*, cộng với TTS online bị timeout. Em đã thiết kế lại hàng đợi *Latest-Wins + TTL + Double-Buffered MediaPlayer*, rồi tích hợp thêm nhánh *End-to-End Gemini 4 Live Translate*.
      - *Lỗi 2 (Đứng hình sau 1 câu & Ảo giác lặp vô hạn):* Do gọi Silero VAD không giữ trạng thái LSTM `(h, c, ctx)` làm rớt tiếng sau câu đầu, và truyền câu trước vào `initial_prompt` của Whisper làm Whisper tự lặp lại câu cũ khi gặp nhạc nền. Em đã sửa bằng cách chạy trực tiếp ONNX Runtime bảo toàn trạng thái LSTM, tắt `initial_prompt`, và thêm bộ lọc chống lặp `SequenceMatcher`.
