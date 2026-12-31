"""Pydantic schemas for WebSocket messages and Pipeline data."""

from typing import Literal, Optional
from pydantic import BaseModel, Field, field_validator

from app.config import normalize_target_lang

PacingMode = Literal["normal", "concise", "summary"]
PipelineMode = Literal["cascaded", "live_e2e"]
DomainKey = Literal["general", "it", "business", "academic"]
SpeakerMode = Literal["auto", "multi_speaker", "single_voice"]
SourceLangKey = str
TargetLangKey = str


class SessionConfig(BaseModel):
    mode: PipelineMode = "cascaded"
    source_lang: SourceLangKey = "auto"
    target_lang: TargetLangKey = "vi"
    domain: DomainKey = "general"
    voice: str = "gtts:auto"
    pacing_mode: PacingMode = "normal"
    adaptive_pacing_enabled: bool = True
    glossary: str = ""
    speaker_mode: SpeakerMode = "auto"

    @field_validator("target_lang", mode="before")
    @classmethod
    def _norm_target(cls, v: str) -> str:
        return normalize_target_lang(v)

    @field_validator("source_lang", mode="before")
    @classmethod
    def _norm_source(cls, v: str) -> str:
        raw = (v or "auto").strip()
        return "auto" if raw.lower() == "auto" else normalize_target_lang(raw)


class LatencyMetrics(BaseModel):
    asr_ms: float = 0.0
    translate_ms: float = 0.0
    tts_ms: float = 0.0
    total_ms: float = 0.0
    audio_duration_ms: float = 0.0


class CabinSegmentEvent(BaseModel):
    type: Literal["segment"] = "segment"
    segment_id: int
    source_lang: str = "en"
    target_lang: str = "vi"
    source_en: str  # kept as source_en for backward compatibility (holds source text in any source_lang)
    target_vi: str  # kept as target_vi for backward compatibility (holds translated text in target_lang)
    audio_b64: str
    audio_mime: str = "audio/wav"
    pacing_mode_used: PacingMode = "normal"
    translator_backend: str = "gemini"
    tts_voice_used: str = "piper:vais1000"
    metrics: LatencyMetrics = Field(default_factory=LatencyMetrics)


class StatusEvent(BaseModel):
    type: Literal["status", "warning", "error"] = "status"
    code: str
    message: str
    details: Optional[dict] = None


class TextTestRequest(BaseModel):
    text: str
    source_lang: SourceLangKey = "en"
    target_lang: TargetLangKey = "vi"
    domain: DomainKey = "general"
    voice: str = "gtts:auto"
    pacing_mode: PacingMode = "normal"
    glossary: str = ""


class TranscriptEntry(BaseModel):
    source: str = ""
    target: str = ""


class SummarizeRequest(BaseModel):
    entries: list[TranscriptEntry]
    source_lang: SourceLangKey = "en"
    target_lang: TargetLangKey = "vi"


class VocabItem(BaseModel):
    term: str
    meaning: str
    note: str = ""


class SummarizeResponse(BaseModel):
    title: str
    summary_points: list[str]
    vocabulary: list[VocabItem]
    segment_count: int
    backend: str


class EphemeralTokenRequest(BaseModel):
    target_lang: TargetLangKey = "vi"
    voice: str = "live:clone"
    glossary: str = ""
    speaker_mode: SpeakerMode = "auto"

    @field_validator("target_lang", mode="before")
    @classmethod
    def _norm_target(cls, v: str) -> str:
        return normalize_target_lang(v)


class EphemeralTokenResponse(BaseModel):
    token: str
    ws_url: str
    model: str
    target_lang: str
    voice_used: str
    expires_in_sec: int
    setup_message: dict
