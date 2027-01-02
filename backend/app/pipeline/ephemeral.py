"""Tier 3 Architecture: Direct-to-Edge Ephemeral Auth Token Provisioner.

Mints short-lived, single-use (uses=1) Gemini Live API Ephemeral Tokens locked strictly
to `gemini-4-live-translate` with server-enforced translationConfig, speechConfig, and
systemInstruction. Clients (Android, Chrome Extension, Web) connect directly to Google's
BidiGenerateContentConstrained edge WebSocket without relaying media through Render,
cutting 150-300ms relay latency and enabling 1 small backend to broker 10,000+ users.
"""

import asyncio
import datetime
import logging
from typing import Any, Dict, Optional

from app.config import DOMAIN_PRESETS, LANGUAGE_OPTIONS, normalize_target_lang
from app.schemas import EphemeralTokenResponse

logger = logging.getLogger(__name__)

PRESET_STUDIO_VOICES = {"Kore", "Aoede", "Puck", "Charon"}
CONSTRAINED_WS_BASE = (
    "wss://generativelanguage.googleapis.com/ws/"
    "google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContentConstrained"
)


def build_live_translation_instruction(
    target_lang: str,
    domain: str = "general",
    glossary: str = "",
    speaker_mode: str = "auto",
) -> str:
    tgt_code = normalize_target_lang(target_lang)
    tgt_name = LANGUAGE_OPTIONS.get(tgt_code, tgt_code)
    domain_desc = DOMAIN_PRESETS.get(domain, DOMAIN_PRESETS["general"])

    clean_glossary = (glossary or "").strip()[:600]
    glossary_part = (
        f" Từ điển thuật ngữ & tên riêng bắt buộc tuân thủ: {clean_glossary}."
        if clean_glossary
        else ""
    )

    speaker_part = ""
    if speaker_mode == "multi_speaker":
        speaker_part = (
            " Video có nhiều diễn giả khác nhau: bám sát và phân biệt rõ ngữ điệu, sắc thái, "
            "giới tính giọng nói của từng người đang phát biểu."
        )

    return (
        f"Bạn là phiên dịch viên lồng tiếng cabin trực tiếp sang {tgt_name}. "
        f"Chuyên ngành: {domain_desc} "
        f"Dịch tự nhiên, truyền cảm, bám sát cảm xúc, nhịp nói và ngữ điệu của diễn giả gốc."
        f"{speaker_part}{glossary_part}"
    )


def _create_ephemeral_token_sync(
    api_key: str,
    model: str,
    target_lang: str,
    voice: str,
    glossary: str,
    speaker_mode: str,
    ttl_minutes: int = 60,
) -> EphemeralTokenResponse:
    from google import genai

    tgt_code = normalize_target_lang(target_lang)
    sys_inst = build_live_translation_instruction(
        target_lang=tgt_code,
        domain="general",
        glossary=glossary,
        speaker_mode=speaker_mode,
    )

    voice_name: Optional[str] = None
    voice_label = "live:clone (Nhân bản giọng gốc)"
    if speaker_mode != "multi_speaker" and voice.startswith("gemini:"):
        cand = voice.split(":", 1)[1]
        if cand in PRESET_STUDIO_VOICES:
            voice_name = cand
            voice_label = f"live:{cand}"

    now = datetime.datetime.now(tz=datetime.timezone.utc)
    expire_time = now + datetime.timedelta(minutes=ttl_minutes)
    new_session_expire_time = now + datetime.timedelta(minutes=2)

    sdk_live_cfg: Dict[str, Any] = {
        "response_modalities": ["AUDIO"],
        "input_audio_transcription": {},
        "output_audio_transcription": {},
        "context_window_compression": {"sliding_window": {}},
        "system_instruction": sys_inst,
        "translation_config": {
            "target_language_code": tgt_code,
            "echo_target_language": False,
        },
    }
    if voice_name:
        sdk_live_cfg["speech_config"] = {
            "voice_config": {
                "prebuilt_voice_config": {
                    "voice_name": voice_name,
                }
            }
        }

    client = genai.Client(api_key=api_key, http_options={"api_version": "v1beta"})
    token_obj = client.auth_tokens.create(
        config={
            "uses": 1,
            "expire_time": expire_time,
            "new_session_expire_time": new_session_expire_time,
            "live_connect_constraints": {
                "model": model,
                "config": sdk_live_cfg,
            },
        }
    )

    token_value = getattr(token_obj, "name", None) or str(token_obj)

    # Matching wire setup payload for raw WebSocket clients (Browser / Extension / Android OkHttp3)
    gen_cfg: Dict[str, Any] = {
        "responseModalities": ["AUDIO"],
        "translationConfig": {
            "targetLanguageCode": tgt_code,
            "echoTargetLanguage": False,
        },
    }
    if voice_name:
        gen_cfg["speechConfig"] = {
            "voiceConfig": {
                "prebuiltVoiceConfig": {
                    "voiceName": voice_name,
                }
            }
        }

    setup_message: Dict[str, Any] = {
        "setup": {
            "model": f"models/{model}",
            "systemInstruction": {
                "parts": [{"text": sys_inst}],
            },
            "inputAudioTranscription": {},
            "outputAudioTranscription": {},
            "contextWindowCompression": {"slidingWindow": {}},
            "generationConfig": gen_cfg,
        }
    }

    ws_url = f"{CONSTRAINED_WS_BASE}?access_token={token_value}"
    logger.info(
        "Minted Direct-to-Edge Ephemeral Token | model=%s | target=%s | voice=%s",
        model,
        tgt_code,
        voice_label,
    )
    return EphemeralTokenResponse(
        token=token_value,
        ws_url=ws_url,
        model=model,
        target_lang=tgt_code,
        voice_used=voice_label,
        expires_in_sec=ttl_minutes * 60,
        setup_message=setup_message,
    )


async def mint_ephemeral_token(
    api_key: str,
    model: str,
    target_lang: str,
    voice: str = "live:clone",
    glossary: str = "",
    speaker_mode: str = "auto",
) -> EphemeralTokenResponse:
    if not api_key or not api_key.strip():
        raise RuntimeError("GEMINI_API_KEY is not configured on the server.")
    return await asyncio.wait_for(
        asyncio.to_thread(
            _create_ephemeral_token_sync,
            api_key.strip(),
            model,
            target_lang,
            voice,
            glossary,
            speaker_mode,
        ),
        timeout=10.0,
    )
