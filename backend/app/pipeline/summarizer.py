"""AI Video / Lecture Transcript Summarizer & Key Vocabulary Extractor.

Uses the official google-genai SDK (Interactions API, gemini-3.5-flash-lite) to turn a
bilingual cabin translation session into 3-5 concise bullet points + key vocabulary notes,
with a resilient local fallback if Gemini is rate-limited or unavailable.
"""

import asyncio
import json
import logging
import re
from typing import Sequence

from app.config import LANGUAGE_OPTIONS, SOURCE_LANGUAGE_OPTIONS
from app.schemas import SummarizeResponse, TranscriptEntry, VocabItem

logger = logging.getLogger(__name__)

MAX_TRANSCRIPT_CHARS = 12000


def _build_transcript_block(entries: Sequence[TranscriptEntry]) -> str:
    lines: list[str] = []
    total_chars = 0
    for idx, item in enumerate(entries, start=1):
        src = (item.source or "").strip()
        tgt = (item.target or "").strip()
        if not src and not tgt:
            continue
        if src and tgt and src != tgt and not src.startswith("(Audio"):
            line = f"{idx}. [{src}] => {tgt}"
        else:
            line = f"{idx}. {tgt or src}"
        if total_chars + len(line) + 1 > MAX_TRANSCRIPT_CHARS:
            break
        lines.append(line)
        total_chars += len(line) + 1
    return "\n".join(lines)


def _extract_json_object(raw: str) -> dict:
    cleaned = (raw or "").strip()
    if cleaned.startswith("```"):
        cleaned = re.sub(r"^```(?:json)?\s*", "", cleaned, flags=re.IGNORECASE)
        cleaned = re.sub(r"\s*```$", "", cleaned)
    start = cleaned.find("{")
    end = cleaned.rfind("}")
    if start != -1 and end != -1 and end > start:
        cleaned = cleaned[start : end + 1]
    return json.loads(cleaned)


def _fallback_summary(entries: Sequence[TranscriptEntry], reason: str = "fallback") -> SummarizeResponse:
    targets = [e.target.strip() for e in entries if e.target and e.target.strip()]
    if not targets:
        targets = [e.source.strip() for e in entries if e.source and e.source.strip()]
    picked = targets[:5] if len(targets) <= 5 else [targets[0], targets[len(targets) // 3], targets[(2 * len(targets)) // 3], targets[-1]]
    return SummarizeResponse(
        title="Tóm tắt nhanh phiên dịch vừa xem",
        summary_points=picked or ["Chưa đủ nội dung để tóm tắt."],
        vocabulary=[],
        segment_count=len(entries),
        backend=reason,
    )


def _summarize_sync(
    api_key: str,
    model: str,
    transcript_block: str,
    source_lang: str,
    target_lang: str,
    entry_count: int,
) -> SummarizeResponse:
    from google import genai

    src_name = SOURCE_LANGUAGE_OPTIONS.get(source_lang, source_lang)
    tgt_name = LANGUAGE_OPTIONS.get(target_lang, target_lang)

    client = genai.Client(api_key=api_key)
    sys_inst = (
        f"Bạn là trợ lý học tập và tổng hợp nội dung video chuyên nghiệp. "
        f"Người dùng vừa xem video ({src_name} -> {tgt_name}). "
        f"Hãy trả về DUY NHẤT một đối tượng JSON hợp lệ (không thêm markdown, không giải thích ngoài JSON) "
        f"với cấu trúc chính xác sau:\n"
        f'{{"title": "Tiêu đề ngắn gọn bằng {tgt_name}", '
        f'"summary_points": ["3 đến 5 ý chính súc tích, rõ ràng bằng {tgt_name}"], '
        f'"vocabulary": [{{"term": "từ vựng/thuật ngữ quan trọng ở ngôn ngữ gốc", '
        f'"meaning": "nghĩa ngắn gọn bằng {tgt_name}", "note": "cách dùng hoặc ngữ cảnh ngắn"}}]}}\n'
        f"Chỉ chọn 4 đến 8 từ vựng/thuật ngữ thực sự đáng học xuất hiện trong bản ghi."
    )

    interaction = client.interactions.create(
        model=model,
        input=f"Bản ghi phụ đề phiên dịch:\n{transcript_block}",
        system_instruction=sys_inst,
        generation_config={"temperature": 0.2, "max_output_tokens": 900},
        store=False,
        timeout=15.0,
    )
    raw_text = (interaction.output_text or "").strip()
    data = _extract_json_object(raw_text)

    title = str(data.get("title") or "Tóm tắt nội dung video").strip()
    points_raw = data.get("summary_points") or []
    summary_points = [str(p).strip() for p in points_raw if str(p).strip()][:6]

    vocab_raw = data.get("vocabulary") or []
    vocabulary: list[VocabItem] = []
    for item in vocab_raw[:10]:
        if not isinstance(item, dict):
            continue
        term = str(item.get("term") or "").strip()
        meaning = str(item.get("meaning") or "").strip()
        note = str(item.get("note") or "").strip()
        if term and meaning:
            vocabulary.append(VocabItem(term=term, meaning=meaning, note=note))

    if not summary_points:
        raise ValueError("Gemini returned empty summary_points")

    return SummarizeResponse(
        title=title,
        summary_points=summary_points,
        vocabulary=vocabulary,
        segment_count=entry_count,
        backend=model,
    )


async def summarize_session(
    entries: Sequence[TranscriptEntry],
    source_lang: str,
    target_lang: str,
    api_key: str,
    model: str = "gemini-3.5-flash-lite",
) -> SummarizeResponse:
    transcript_block = _build_transcript_block(entries)
    if not transcript_block:
        return _fallback_summary(entries, reason="empty")

    if not api_key or not api_key.strip():
        return _fallback_summary(entries, reason="local-fallback")

    try:
        return await asyncio.wait_for(
            asyncio.to_thread(
                _summarize_sync,
                api_key.strip(),
                model,
                transcript_block,
                source_lang,
                target_lang,
                len(entries),
            ),
            timeout=18.0,
        )
    except Exception as exc:
        logger.warning("AI summarize failed (%s), returning local extractive fallback.", exc)
        return _fallback_summary(entries, reason="local-fallback")
