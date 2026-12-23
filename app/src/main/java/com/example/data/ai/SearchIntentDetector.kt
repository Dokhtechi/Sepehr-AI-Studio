package com.example.data.ai

import com.example.domain.model.SearchGroundingMode

/**
 * Deterministic query router for Smart Google Search Grounding.
 *
 * Why this exists:
 * On Gemini Developer API, Grounding with Google Search (`Tool.googleSearch()`) draws from a
 * separate, much tighter free-tier quota pool (and paid pricing per 1,000 grounding queries)
 * than standard Gemini inference. Attaching Google Search blindly to everyday greetings, coding,
 * translation, or image-analysis prompts burns Search quota within a few turns.
 *
 * In `SearchGroundingMode.AUTO` (the default):
 * - Standard prompts run WITHOUT `Tool.googleSearch()`, preserving Search quota.
 * - Prompts that explicitly request web search OR ask about current/live news, prices, weather,
 *   sports scores, recent 2026+ events, or live facts automatically attach `Tool.googleSearch()`.
 * - Users can also override per-conversation using the standalone Search toggle (`ON` / `OFF` / `AUTO`).
 */
object SearchIntentDetector {

    private val EXPLICIT_WEB_PHRASES = listOf(
        // Persian explicit web / live cues
        "جستجو کن",
        "جست‌وجو کن",
        "سرچ کن",
        "در اینترنت",
        "در گوگل",
        "در وب",
        "آخرین خبر",
        "اخبار امروز",
        "اخبار جدید",
        "خبر جدید",
        "قیمت امروز",
        "قیمت دلار",
        "قیمت طلا",
        "قیمت سکه",
        "قیمت بیت‌کوین",
        "قیمت بیت کوین",
        "نرخ ارز",
        "آب و هوا",
        "آب‌وهوا",
        "هوای امروز",
        "نتیجه بازی",
        "نتایج بازی",
        "جدول لیگ",
        "امروز چندم",
        "تاریخ امروز",
        "در یک سال اخیر",
        "در یکسال اخیر",
        "اخیر",
        "تازه‌ترین",
        "به‌روزترین",
        "به روزترین",
        "الان چه خبر",
        "جدیدترین نسخه",
        "حمله کرده",
        "رئیس جمهور فعلی",
        "رئیس‌جمهور فعلی",
        // English explicit web / live cues
        "search the web",
        "search google",
        "look up online",
        "latest news",
        "today's news",
        "breaking news",
        "current price",
        "stock price",
        "exchange rate",
        "bitcoin price",
        "weather today",
        "weather in ",
        "forecast for ",
        "live score",
        "match result",
        "who won ",
        "what happened today",
        "this week",
        "this month",
        "recent events",
        "up to date",
        "up-to-date",
        "real-time",
        "realtime",
        "latest version",
        "latest release",
        "current president",
        "current ceo"
    )

    private val RECENCY_REGEX = Regex(
        pattern = "(?:\\b202[6-9]\\b|\\b203\\d\\b|\\b140[5-9]\\b|\\btoday\\b|\\byesterday\\b|\\bcurrently\\b|\\bright now\\b|\\bامروز\\b|\\bدیروز\\b|\\bالان\\b|\\bهم‌اکنون\\b|\\bهم اکنون\\b|\\bاخیراً\\b|\\bاخیرا\\b)",
        option = RegexOption.IGNORE_CASE
    )

    private val LIVE_DOMAIN_REGEX = Regex(
        pattern = "(?:\\bnews\\b|\\bprice\\b|\\bweather\\b|\\bscore\\b|\\belection\\b|\\bwar\\b|\\battack\\b|\\brelease\\b|\\bخبر\\b|\\bاخبار\\b|\\bقیمت\\b|\\bنرخ\\b|\\bبورس\\b|\\bانتخابات\\b|\\bجنگ\\b|\\bحمله\\b|\\bهواشناسی\\b)",
        option = RegexOption.IGNORE_CASE
    )

    fun shouldAttachGoogleSearch(
        mode: SearchGroundingMode,
        userPrompt: String,
        hasMediaAttachments: Boolean = false
    ): Boolean = when (mode) {
        SearchGroundingMode.ON -> true
        SearchGroundingMode.OFF -> false
        SearchGroundingMode.AUTO -> needsLiveWebSearch(userPrompt, hasMediaAttachments)
    }

    fun needsLiveWebSearch(
        userPrompt: String,
        hasMediaAttachments: Boolean = false
    ): Boolean {
        val clean = userPrompt.trim().lowercase()
        if (clean.isEmpty()) return false

        // Explicit web search or live news/price/weather phrases always qualify
        if (EXPLICIT_WEB_PHRASES.any { it in clean }) return true

        // If the user attached an image/audio/PDF and didn't explicitly request live web data,
        // prefer standard multimodal inference to preserve Search Grounding quota
        if (hasMediaAttachments) return false

        // Recency markers combined with live-fact domains (news, prices, events, releases)
        if (RECENCY_REGEX.containsMatchIn(clean) && LIVE_DOMAIN_REGEX.containsMatchIn(clean)) {
            return true
        }

        // Direct year 2026+ factual queries
        if (Regex("\\b(?:2026|2027|1405|1406)\\b").containsMatchIn(clean) && clean.length >= 12) {
            return true
        }

        return false
    }
}
