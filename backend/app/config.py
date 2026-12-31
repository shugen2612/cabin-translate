"""Configuration for Cabin Translate Backend."""

from pathlib import Path
from typing import Dict
from pydantic_settings import BaseSettings, SettingsConfigDict

PROJECT_ROOT = Path(__file__).resolve().parents[2]
BACKEND_ROOT = Path(__file__).resolve().parents[1]
ENV_FILE = PROJECT_ROOT / ".env"

PIPER_MODELS_DIR = BACKEND_ROOT / "models" / "piper" / "vi" / "vi_VN"

DEFAULT_PIPER_MODEL = (
    PIPER_MODELS_DIR / "vais1000" / "medium" / "vi_VN-vais1000-medium.onnx"
)
PIPER_VIVOS_MODEL = (
    PIPER_MODELS_DIR / "vivos" / "x_low" / "vi_VN-vivos-x_low.onnx"
)
PIPER_25H_MODEL = (
    PIPER_MODELS_DIR / "25hours_single" / "low" / "vi_VN-25hours_single-low.onnx"
)

DOMAIN_PRESETS: Dict[str, str] = {
    "general": (
        "Tự động nhận diện chủ đề video: dịch tự nhiên, trôi chảy như thuyết minh viên chuyên nghiệp; "
        "tự giữ nguyên các thuật ngữ chuyên ngành quốc tế phổ biến (IT, AI, kinh tế, khoa học như "
        "API, server, latency, ROI, KPI...) khi ngữ cảnh phù hợp thay vì dịch gượng ép."
    ),
    "it": (
        "Công nghệ thông tin & Lập trình (IT/AI): giữ nguyên các thuật ngữ chuyên ngành phổ biến "
        "(API, database, framework, model, latency, backend, cloud, token, Docker...) thay vì dịch gượng ép."
    ),
    "business": (
        "Kinh tế & Kinh doanh: dùng văn phong chuyên nghiệp, chính xác thuật ngữ tài chính, "
        "marketing, đầu tư (ROI, KPI, doanh thu, biên lợi nhuận, chuỗi cung ứng...)."
    ),
    "academic": (
        "Học thuật & Khoa học (Coursera/MIT/TED): dịch mạch lạc, giữ đúng khái niệm khoa học "
        "và logic lập luận của giảng viên."
    ),
}

# Complete official 78 languages supported by Gemini 4 Live Translate (BCP-47 codes).
# Popular languages are ordered first for fast selection, followed alphabetically.
LANGUAGE_OPTIONS: Dict[str, str] = {
    # Popular languages first
    "vi": "Tiếng Việt (Vietnamese)",
    "en": "Tiếng Anh (English)",
    "zh-Hans": "Tiếng Trung Giản thể (Chinese Simplified)",
    "zh-Hant": "Tiếng Trung Phồn thể (Chinese Traditional)",
    "ja": "Tiếng Nhật (Japanese)",
    "ko": "Tiếng Hàn (Korean)",
    "fr": "Tiếng Pháp (French)",
    "de": "Tiếng Đức (German)",
    "es": "Tiếng Tây Ban Nha (Spanish)",
    "ru": "Tiếng Nga (Russian)",
    "th": "Tiếng Thái (Thai)",
    "id": "Tiếng Indonesia (Indonesian)",
    "pt-BR": "Tiếng Bồ Đào Nha — Brazil (Portuguese Brazil)",
    "pt-PT": "Tiếng Bồ Đào Nha — Bồ Đào Nha (Portuguese Portugal)",
    "it": "Tiếng Ý (Italian)",
    "ar": "Tiếng Ả Rập (Arabic)",
    "hi": "Tiếng Hindi (Hindi)",
    # Remaining official supported languages (alphabetical)
    "af": "Tiếng Afrikaans (Afrikaans)",
    "ak": "Tiếng Akan (Akan)",
    "sq": "Tiếng Albania (Albanian)",
    "am": "Tiếng Amhara (Amharic)",
    "hy": "Tiếng Armenia (Armenian)",
    "az": "Tiếng Azerbaijan (Azerbaijani)",
    "eu": "Tiếng Basque (Basque)",
    "be": "Tiếng Belarus (Belarusian)",
    "bn": "Tiếng Bengal (Bengali)",
    "bg": "Tiếng Bulgaria (Bulgarian)",
    "my": "Tiếng Miến Điện (Burmese)",
    "ca": "Tiếng Catalan (Catalan)",
    "hr": "Tiếng Croatia (Croatian)",
    "cs": "Tiếng Séc (Czech)",
    "da": "Tiếng Đan Mạch (Danish)",
    "nl": "Tiếng Hà Lan (Dutch)",
    "et": "Tiếng Estonia (Estonian)",
    "fil": "Tiếng Philippines (Filipino)",
    "fi": "Tiếng Phần Lan (Finnish)",
    "gl": "Tiếng Galicia (Galician)",
    "ka": "Tiếng Gruzia (Georgian)",
    "el": "Tiếng Hy Lạp (Greek)",
    "gu": "Tiếng Gujarat (Gujarati)",
    "ha": "Tiếng Hausa (Hausa)",
    "he": "Tiếng Do Thái (Hebrew)",
    "hu": "Tiếng Hungary (Hungarian)",
    "is": "Tiếng Iceland (Icelandic)",
    "jv": "Tiếng Java (Javanese)",
    "kn": "Tiếng Kannada (Kannada)",
    "kk": "Tiếng Kazakh (Kazakh)",
    "km": "Tiếng Khmer (Khmer)",
    "rw": "Tiếng Kinyarwanda (Kinyarwanda)",
    "lo": "Tiếng Lào (Lao)",
    "lv": "Tiếng Latvia (Latvian)",
    "lt": "Tiếng Litva (Lithuanian)",
    "mk": "Tiếng Macedonia (Macedonian)",
    "ms": "Tiếng Mã Lai (Malay)",
    "ml": "Tiếng Malayalam (Malayalam)",
    "mr": "Tiếng Marathi (Marathi)",
    "mn": "Tiếng Mông Cổ (Mongolian)",
    "ne": "Tiếng Nepal (Nepali)",
    "no": "Tiếng Na Uy (Norwegian)",
    "fa": "Tiếng Ba Tư (Persian)",
    "pl": "Tiếng Ba Lan (Polish)",
    "pa": "Tiếng Punjab (Punjabi)",
    "ro": "Tiếng Romania (Romanian)",
    "sr": "Tiếng Serbia (Serbian)",
    "sd": "Tiếng Sindhi (Sindhi)",
    "si": "Tiếng Sinhala (Sinhala)",
    "sk": "Tiếng Slovakia (Slovak)",
    "sl": "Tiếng Slovenia (Slovenian)",
    "su": "Tiếng Sunda (Sundanese)",
    "sw": "Tiếng Swahili (Swahili)",
    "sv": "Tiếng Thụy Điển (Swedish)",
    "ta": "Tiếng Tamil (Tamil)",
    "te": "Tiếng Telugu (Telugu)",
    "tr": "Tiếng Thổ Nhĩ Kỳ (Turkish)",
    "uk": "Tiếng Ukraina (Ukrainian)",
    "ur": "Tiếng Urdu (Urdu)",
    "uz": "Tiếng Uzbek (Uzbek)",
    "zu": "Tiếng Zulu (Zulu)",
}

# Normalize legacy short codes (e.g., "zh" -> "zh-Hans", "nb" -> "no")
LANGUAGE_ALIASES: Dict[str, str] = {
    "zh": "zh-Hans",
    "zh-cn": "zh-Hans",
    "zh-tw": "zh-Hant",
    "pt": "pt-BR",
    "nb": "no",
    "tl": "fil",
    "iw": "he",
}


def normalize_target_lang(code: str) -> str:
    raw = (code or "vi").strip()
    if raw in LANGUAGE_OPTIONS:
        return raw
    lowered = raw.lower()
    if lowered in LANGUAGE_ALIASES:
        return LANGUAGE_ALIASES[lowered]
    for k in LANGUAGE_OPTIONS:
        if k.lower() == lowered:
            return k
    return "vi"


SOURCE_LANGUAGE_OPTIONS: Dict[str, str] = {
    "auto": "Tự động nhận diện (70+ ngôn ngữ)",
    **LANGUAGE_OPTIONS,
}

VOICE_OPTIONS: Dict[str, str] = {
    "gtts:auto": "Google TTS — Giọng chuẩn dấu, dễ nghe (~250ms, khuyên dùng Live)",
    "gemini:Kore": "Gemini Studio — Nữ truyền cảm tự nhiên nhất (Đa ngôn ngữ)",
    "gemini:Aoede": "Gemini Studio — Nữ ấm áp (Đa ngôn ngữ)",
    "gemini:Puck": "Gemini Studio — Nam trẻ trung (Đa ngôn ngữ)",
    "gemini:Charon": "Gemini Studio — Nam trầm phát thanh viên (Đa ngôn ngữ)",
    "piper:vais1000": "Piper Offline — Nữ Việt (~60ms, không cần mạng)",
    "piper:vivos:8": "Piper Offline — Nam Trầm (~40ms, không cần mạng)",
}


class Settings(BaseSettings):
    model_config = SettingsConfigDict(
        env_file=str(ENV_FILE),
        env_file_encoding="utf-8",
        extra="ignore",
    )

    # Gemini API
    gemini_api_key: str = ""
    gemini_model: str = "gemini-3.5-flash-lite"
    gemini_transcribe_model: str = "gemini-3.5-flash-lite"
    gemini_live_translate_model: str = "gemini-4-live-translate"

    # ASR Provider: "auto" (Local GPU Whisper if installed, else Cloud Gemini), "local", or "gemini"
    asr_provider: str = "auto"

    # Faster-Whisper ASR (multilingual 'small' supports EN/VI/ZH/JA/KO on RTX 3050 Ti CUDA)
    whisper_model: str = "small"
    whisper_device: str = "auto"  # auto | cuda | cpu
    whisper_compute_type: str = "int8_float16"

    # Default language pair
    default_source_lang: str = "en"
    default_target_lang: str = "vi"

    # TTS (Default: Google Fast TTS — crisp Vietnamese tones ~250ms; Gemini Studio & Piper Offline available)
    tts_default_voice: str = "gtts:auto"
    piper_model_path: str = str(DEFAULT_PIPER_MODEL)
    piper_vivos_path: str = str(PIPER_VIVOS_MODEL)
    piper_25h_path: str = str(PIPER_25H_MODEL)
    tts_online_timeout_sec: float = 3.0

    # VAD / Simultaneous Cabin Chunking
    sample_rate: int = 16000
    vad_silence_ms: int = 340
    vad_min_speech_ms: int = 650
    vad_max_speech_ms: int = 2600
    vad_energy_threshold: float = 0.010
    drm_silence_alert_sec: float = 4.0

    # Server
    host: str = "0.0.0.0"
    port: int = 8000


settings = Settings()
