"""AI Video / Lecture Transcript Summarizer & Key Vocabulary Extractor.

Uses the official google-genai SDK (Interactions API, gemini-3.5-flash-lite — 1M token window)
to turn short clips OR full multi-hour (1h-3h, 4,000+ segment) interviews/lectures into
comprehensive chronological key points + high-value vocabulary notes, with a resilient
local fallback if Gemini is rate-limited or unavailable.
"""

import asyncio
import json
import logging
import re
from typing import Sequence

from app.config import LANGUAGE_OPTIONS, SOURCE_LANGUAGE_OPTIONS
from app.schemas import SummarizeResponse, TranscriptEntry, VocabItem

logger = logging.getLogger(__name__)

# Gemini 3.5 Flash-Lite supports a 1M-token context window; 220k chars (~60k tokens)
# comfortably fits a full 2-3 hour interview or lecture from minute 0 to the end.
MAX_TRANSCRIPT_CHARS = 220_000


def _clean_source(src: str) -> str:
    s = (src or "").strip()
    if not s or s.startswith("(Audio"):
        return ""
    return s


def _build_transcript_block(entries: Sequence[TranscriptEntry]) -> str:
    """Group fragmented live segments into compact chronological sections covering 0%..100%."""
    cleaned: list[tuple[str, str]] = []
    for item in entries:
        src = _clean_source(item.source)
        tgt = (item.target or "").strip()
        if not src and not tgt:
            continue
        cleaned.append((src, tgt))

    if not cleaned:
        return ""

    # Short transcripts: keep line-by-line bilingual clarity
    if len(cleaned) <= 80:
        lines: list[str] = []
        for idx, (src, tgt) in enumerate(cleaned, start=1):
            if src and tgt and src != tgt:
                lines.append(f"{idx}. [{src}] => {tgt}")
            else:
                lines.append(f"{idx}. {tgt or src}")
        return "\n".join(lines)[:MAX_TRANSCRIPT_CHARS]

    # Long videos (100 - 10,000+ segments): merge fragments into 8-20 chronological sections
    num_sections = min(20, max(8, len(cleaned) // 220))
    sec_size = max(1, (len(cleaned) + num_sections - 1) // num_sections)
    sections: list[str] = []
    for sec_idx in range(0, len(cleaned), sec_size):
        chunk = cleaned[sec_idx : sec_idx + sec_size]
        part_no = (sec_idx // sec_size) + 1
        tgt_text = " ".join(tgt for _, tgt in chunk if tgt)
        src_text = " ".join(src for src, _ in chunk if src)
        block = f"=== Phần {part_no} (đoạn {sec_idx + 1}-{sec_idx + len(chunk)}) ===\n"
        if tgt_text:
            block += f"Bản dịch: {tgt_text}\n"
        if src_text and src_text != tgt_text:
            block += f"Bản gốc: {src_text}\n"
        sections.append(block.strip())

    joined = "\n\n".join(sections)
    if len(joined) <= MAX_TRANSCRIPT_CHARS:
        return joined

    # Ultra-long streams (>5 hours): trim each section evenly so start, middle, and end stay covered
    per_section_budget = max(800, (MAX_TRANSCRIPT_CHARS // len(sections)) - 40)
    balanced = [sec[:per_section_budget] for sec in sections]
    return "\n\n".join(balanced)[:MAX_TRANSCRIPT_CHARS]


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
    if len(targets) <= 5:
        picked = targets
    else:
        idxs = [0, len(targets) // 4, len(targets) // 2, (3 * len(targets)) // 4, len(targets) - 1]
        picked = [targets[i] for i in idxs]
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
    is_long = entry_count >= 250

    bullet_guide = (
        f"6 đến 10 ý chính toàn diện theo trình tự từ đầu đến cuối toàn bộ nội dung bằng {tgt_name} "
        f"(bao quát hết các chủ đề lớn xuyên suốt tất cả các phần, không bỏ sót phần đầu hay giữa)"
        if is_long
        else f"3 đến 5 ý chính súc tích, rõ ràng bằng {tgt_name}"
    )
    vocab_guide = (
        "6 đến 10 từ vựng/thuật ngữ nổi bật xuyên suốt buổi nói chuyện"
        if is_long
        else "4 đến 8 từ vựng/thuật ngữ thực sự đáng học"
    )

    client = genai.Client(api_key=api_key)
    sys_inst = (
        f"Bạn là trợ lý học tập và tổng hợp nội dung video chuyên nghiệp. "
        f"Người dùng vừa xem video ({src_name} -> {tgt_name}, tổng cộng {entry_count} đoạn phụ đề). "
        f"Hãy trả về DUY NHẤT một đối tượng JSON hợp lệ (không thêm markdown, không giải thích ngoài JSON) "
        f"với cấu trúc chính xác sau:\n"
        f'{{"title": "Tiêu đề bao quát toàn bộ nội dung bằng {tgt_name}", '
        f'"summary_points": ["{bullet_guide}"], '
        f'"vocabulary": [{{"term": "từ vựng/thuật ngữ quan trọng ở ngôn ngữ gốc", '
        f'"meaning": "nghĩa ngắn gọn bằng {tgt_name}", "note": "cách dùng hoặc ngữ cảnh ngắn"}}]}}\n'
        f"Chỉ chọn {vocab_guide} xuất hiện trong bản ghi."
    )

    interaction = client.interactions.create(
        model=model,
        input=f"Bản ghi phụ đề toàn bộ phiên dịch:\n{transcript_block}",
        system_instruction=sys_inst,
        generation_config={"temperature": 0.2, "max_output_tokens": 2000 if is_long else 1000},
        store=False,
        timeout=42.0,
    )
    raw_text = (interaction.output_text or "").strip()
    data = _extract_json_object(raw_text)

    title = str(data.get("title") or "Tóm tắt nội dung video").strip()
    points_raw = data.get("summary_points") or []
    max_pts = 10 if is_long else 6
    summary_points = [str(p).strip() for p in points_raw if str(p).strip()][:max_pts]

    vocab_raw = data.get("vocabulary") or []
    vocabulary: list[VocabItem] = []
    for item in vocab_raw[:12]:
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
            timeout=45.0,
        )
    except Exception as exc:
        logger.warning("AI summarize failed (%s), returning local extractive fallback.", exc)
        return _fallback_summary(entries, reason="local-fallback")
