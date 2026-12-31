package com.cabintranslate.app.model

import java.text.Normalizer
import java.util.Locale

data class CabinLanguage(
    val code: String,
    val label: String,
) {
    val shortName: String by lazy {
        val noParens = label.substringBefore(" (").trim()
        val firstSpace = noParens.indexOf(' ')
        if (firstSpace in 1..6) noParens.substring(firstSpace + 1).trim() else noParens
    }

    val searchKey: String by lazy {
        normalizeForSearch("$label $code")
    }

    companion object {
        fun normalizeForSearch(raw: String): String {
            val nfd = Normalizer.normalize(raw.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            return nfd.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "").replace("đ", "d")
        }
    }
}

/**
 * Complete official 78 output languages supported by Gemini 4 Live Translate (BCP-47).
 * Popular languages are listed first, followed alphabetically.
 */
object CabinLanguages {
    val ALL: List<CabinLanguage> = listOf(
        // Popular languages first
        CabinLanguage("vi", "🇻🇳 Tiếng Việt (Vietnamese)"),
        CabinLanguage("en", "🇬🇧 Tiếng Anh (English)"),
        CabinLanguage("zh-Hans", "🇨🇳 Tiếng Trung Giản thể (Chinese Simplified)"),
        CabinLanguage("zh-Hant", "🇹🇼 Tiếng Trung Phồn thể (Chinese Traditional)"),
        CabinLanguage("ja", "🇯🇵 Tiếng Nhật (Japanese)"),
        CabinLanguage("ko", "🇰🇷 Tiếng Hàn (Korean)"),
        CabinLanguage("fr", "🇫🇷 Tiếng Pháp (French)"),
        CabinLanguage("de", "🇩🇪 Tiếng Đức (German)"),
        CabinLanguage("es", "🇪🇸 Tiếng Tây Ban Nha (Spanish)"),
        CabinLanguage("ru", "🇷🇺 Tiếng Nga (Russian)"),
        CabinLanguage("th", "🇹🇭 Tiếng Thái (Thai)"),
        CabinLanguage("id", "🇮🇩 Tiếng Indonesia (Indonesian)"),
        CabinLanguage("pt-BR", "🇧🇷 Tiếng Bồ Đào Nha — Brazil (Portuguese Brazil)"),
        CabinLanguage("pt-PT", "🇵🇹 Tiếng Bồ Đào Nha — Bồ Đào Nha (Portuguese Portugal)"),
        CabinLanguage("it", "🇮🇹 Tiếng Ý (Italian)"),
        CabinLanguage("ar", "🇸🇦 Tiếng Ả Rập (Arabic)"),
        CabinLanguage("hi", "🇮🇳 Tiếng Hindi (Hindi)"),
        // Remaining official languages (alphabetical)
        CabinLanguage("af", "🇿🇦 Tiếng Afrikaans (Afrikaans)"),
        CabinLanguage("ak", "🇬🇭 Tiếng Akan (Akan)"),
        CabinLanguage("sq", "🇦🇱 Tiếng Albania (Albanian)"),
        CabinLanguage("am", "🇪🇹 Tiếng Amhara (Amharic)"),
        CabinLanguage("hy", "🇦🇲 Tiếng Armenia (Armenian)"),
        CabinLanguage("az", "🇦🇿 Tiếng Azerbaijan (Azerbaijani)"),
        CabinLanguage("eu", "🌐 Tiếng Basque (Basque)"),
        CabinLanguage("be", "🇧🇾 Tiếng Belarus (Belarusian)"),
        CabinLanguage("bn", "🇧🇩 Tiếng Bengal (Bengali)"),
        CabinLanguage("bg", "🇧🇬 Tiếng Bulgaria (Bulgarian)"),
        CabinLanguage("my", "🇲🇲 Tiếng Miến Điện (Burmese)"),
        CabinLanguage("ca", "🌐 Tiếng Catalan (Catalan)"),
        CabinLanguage("hr", "🇭🇷 Tiếng Croatia (Croatian)"),
        CabinLanguage("cs", "🇨🇿 Tiếng Séc (Czech)"),
        CabinLanguage("da", "🇩🇰 Tiếng Đan Mạch (Danish)"),
        CabinLanguage("nl", "🇳🇱 Tiếng Hà Lan (Dutch)"),
        CabinLanguage("et", "🇪🇪 Tiếng Estonia (Estonian)"),
        CabinLanguage("fil", "🇵🇭 Tiếng Philippines (Filipino)"),
        CabinLanguage("fi", "🇫🇮 Tiếng Phần Lan (Finnish)"),
        CabinLanguage("gl", "🌐 Tiếng Galicia (Galician)"),
        CabinLanguage("ka", "🇬🇪 Tiếng Gruzia (Georgian)"),
        CabinLanguage("el", "🇬🇷 Tiếng Hy Lạp (Greek)"),
        CabinLanguage("gu", "🇮🇳 Tiếng Gujarat (Gujarati)"),
        CabinLanguage("ha", "🇳🇬 Tiếng Hausa (Hausa)"),
        CabinLanguage("he", "🇮🇱 Tiếng Do Thái (Hebrew)"),
        CabinLanguage("hu", "🇭🇺 Tiếng Hungary (Hungarian)"),
        CabinLanguage("is", "🇮🇸 Tiếng Iceland (Icelandic)"),
        CabinLanguage("jv", "🇮🇩 Tiếng Java (Javanese)"),
        CabinLanguage("kn", "🇮🇳 Tiếng Kannada (Kannada)"),
        CabinLanguage("kk", "🇰🇿 Tiếng Kazakh (Kazakh)"),
        CabinLanguage("km", "🇰🇭 Tiếng Khmer (Khmer)"),
        CabinLanguage("rw", "🇷🇼 Tiếng Kinyarwanda (Kinyarwanda)"),
        CabinLanguage("lo", "🇱🇦 Tiếng Lào (Lao)"),
        CabinLanguage("lv", "🇱🇻 Tiếng Latvia (Latvian)"),
        CabinLanguage("lt", "🇱🇹 Tiếng Litva (Lithuanian)"),
        CabinLanguage("mk", "🇲🇰 Tiếng Macedonia (Macedonian)"),
        CabinLanguage("ms", "🇲🇾 Tiếng Mã Lai (Malay)"),
        CabinLanguage("ml", "🇮🇳 Tiếng Malayalam (Malayalam)"),
        CabinLanguage("mr", "🇮🇳 Tiếng Marathi (Marathi)"),
        CabinLanguage("mn", "🇲🇳 Tiếng Mông Cổ (Mongolian)"),
        CabinLanguage("ne", "🇳🇵 Tiếng Nepal (Nepali)"),
        CabinLanguage("no", "🇳🇴 Tiếng Na Uy (Norwegian)"),
        CabinLanguage("fa", "🇮🇷 Tiếng Ba Tư (Persian)"),
        CabinLanguage("pl", "🇵🇱 Tiếng Ba Lan (Polish)"),
        CabinLanguage("pa", "🇮🇳 Tiếng Punjab (Punjabi)"),
        CabinLanguage("ro", "🇷🇴 Tiếng Romania (Romanian)"),
        CabinLanguage("sr", "🇷🇸 Tiếng Serbia (Serbian)"),
        CabinLanguage("sd", "🇵🇰 Tiếng Sindhi (Sindhi)"),
        CabinLanguage("si", "🇱🇰 Tiếng Sinhala (Sinhala)"),
        CabinLanguage("sk", "🇸🇰 Tiếng Slovakia (Slovak)"),
        CabinLanguage("sl", "🇸🇮 Tiếng Slovenia (Slovenian)"),
        CabinLanguage("su", "🇮🇩 Tiếng Sunda (Sundanese)"),
        CabinLanguage("sw", "🇰🇪 Tiếng Swahili (Swahili)"),
        CabinLanguage("sv", "🇸🇪 Tiếng Thụy Điển (Swedish)"),
        CabinLanguage("ta", "🇮🇳 Tiếng Tamil (Tamil)"),
        CabinLanguage("te", "🇮🇳 Tiếng Telugu (Telugu)"),
        CabinLanguage("tr", "🇹🇷 Tiếng Thổ Nhĩ Kỳ (Turkish)"),
        CabinLanguage("uk", "🇺🇦 Tiếng Ukraina (Ukrainian)"),
        CabinLanguage("ur", "🇵🇰 Tiếng Urdu (Urdu)"),
        CabinLanguage("uz", "🇺🇿 Tiếng Uzbek (Uzbek)"),
        CabinLanguage("zu", "🇿🇦 Tiếng Zulu (Zulu)"),
    )

    val QUICK_CYCLE_CODES: List<String> = listOf("vi", "en", "zh-Hans", "ja", "ko", "fr", "de", "es")

    private val ALIASES = mapOf(
        "zh" to "zh-Hans",
        "zh-cn" to "zh-Hans",
        "zh-tw" to "zh-Hant",
        "pt" to "pt-BR",
        "nb" to "no",
        "tl" to "fil",
        "iw" to "he",
    )

    fun normalizeCode(code: String?): String {
        val raw = code?.trim().orEmpty()
        if (raw.isEmpty()) return "vi"
        ALL.firstOrNull { it.code.equals(raw, ignoreCase = true) }?.let { return it.code }
        ALIASES[raw.lowercase(Locale.ROOT)]?.let { return it }
        return "vi"
    }

    fun findByCode(code: String?): CabinLanguage {
        val norm = normalizeCode(code)
        return ALL.firstOrNull { it.code == norm } ?: ALL.first()
    }

    fun shortBadge(code: String?): String {
        val norm = normalizeCode(code)
        return when (norm) {
            "zh-Hans" -> "ZH-S"
            "zh-Hant" -> "ZH-T"
            else -> norm.substringBefore("-").uppercase(Locale.US)
        }
    }
}
