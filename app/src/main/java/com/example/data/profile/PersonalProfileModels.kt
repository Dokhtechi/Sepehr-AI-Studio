package com.example.data.profile

import org.json.JSONArray
import org.json.JSONObject

enum class ResponseDetailLevel { CONCISE, BALANCED, DETAILED }
enum class ResponseToneStyle { FORMAL, FRIENDLY, NEUTRAL }
enum class TechnicalDepthLevel { GENERAL, INTERMEDIATE, EXPERT }
enum class DirectnessLevel { GENTLE, DIRECT, CRITICAL }
enum class PreferredResponseLanguage { AUTO, PERSIAN, ENGLISH }

enum class MemoryCategory(val labelFa: String, val labelEn: String) {
    IDENTITY("هویت و ترجیحات", "Identity & Preferences"),
    WORK_PROJECT("کار و پروژه‌ها", "Work & Projects"),
    LEARNING("یادگیری و مهارت", "Learning & Skills"),
    STYLE("سبک پاسخ‌دهی", "Response Style"),
    GENERAL("عمومی", "General");

    companion object {
        fun fromWire(value: String): MemoryCategory =
            entries.firstOrNull { it.name.equals(value.trim(), ignoreCase = true) } ?: GENERAL
    }
}

data class PersonalProfile(
    val enabled: Boolean = true,
    // General
    val preferredName: String = "",
    val ageRange: String = "",
    val country: String = "",
    val city: String = "",
    val primaryLanguage: String = "فارسی",
    val otherLanguages: String = "",
    // Professional
    val occupation: String = "",
    val specialties: String = "",
    val experienceSummary: String = "",
    val skills: String = "",
    val currentProjects: String = "",
    val focusDomains: String = "",
    val careerGoals: String = "",
    // Personal Interests
    val selectedInterests: List<String> = emptyList(),
    val customInterests: String = "",
    // Response Style
    val detailLevel: ResponseDetailLevel = ResponseDetailLevel.BALANCED,
    val tone: ResponseToneStyle = ResponseToneStyle.FRIENDLY,
    val technicalDepth: TechnicalDepthLevel = TechnicalDepthLevel.INTERMEDIATE,
    val directnessLevel: DirectnessLevel = DirectnessLevel.DIRECT,
    val useExamples: Boolean = true,
    val useTables: Boolean = false,
    val responseLanguage: PreferredResponseLanguage = PreferredResponseLanguage.AUTO,
    val keepEnglishTechnicalTerms: Boolean = true,
    // Free-form personal instruction
    val customInstruction: String = "",
    val updatedAtMillis: Long = 0L
) {
    fun hasAnyContent(): Boolean =
        preferredName.isNotBlank() ||
            ageRange.isNotBlank() ||
            country.isNotBlank() ||
            city.isNotBlank() ||
            otherLanguages.isNotBlank() ||
            occupation.isNotBlank() ||
            specialties.isNotBlank() ||
            experienceSummary.isNotBlank() ||
            skills.isNotBlank() ||
            currentProjects.isNotBlank() ||
            focusDomains.isNotBlank() ||
            careerGoals.isNotBlank() ||
            selectedInterests.isNotEmpty() ||
            customInterests.isNotBlank() ||
            customInstruction.isNotBlank()

    fun toJson(): JSONObject = JSONObject().apply {
        put("enabled", enabled)
        put("preferredName", preferredName)
        put("ageRange", ageRange)
        put("country", country)
        put("city", city)
        put("primaryLanguage", primaryLanguage)
        put("otherLanguages", otherLanguages)
        put("occupation", occupation)
        put("specialties", specialties)
        put("experienceSummary", experienceSummary)
        put("skills", skills)
        put("currentProjects", currentProjects)
        put("focusDomains", focusDomains)
        put("careerGoals", careerGoals)
        put("selectedInterests", JSONArray(selectedInterests))
        put("customInterests", customInterests)
        put("detailLevel", detailLevel.name)
        put("tone", tone.name)
        put("technicalDepth", technicalDepth.name)
        put("directnessLevel", directnessLevel.name)
        put("useExamples", useExamples)
        put("useTables", useTables)
        put("responseLanguage", responseLanguage.name)
        put("keepEnglishTechnicalTerms", keepEnglishTechnicalTerms)
        put("customInstruction", customInstruction)
        put("updatedAtMillis", updatedAtMillis)
    }

    companion object {
        val DEFAULT_INTEREST_OPTIONS: List<Pair<String, String>> = listOf(
            "Technology" to "تکنولوژی",
            "Science" to "علم",
            "AI" to "هوش مصنوعی",
            "Engineering" to "مهندسی",
            "Travel" to "سفر",
            "Nature" to "طبیعت",
            "Reading" to "کتاب",
            "Art" to "هنر"
        )

        fun fromJson(obj: JSONObject?): PersonalProfile {
            if (obj == null) return PersonalProfile()
            val interestsArr = obj.optJSONArray("selectedInterests")
            val interests = buildList {
                if (interestsArr != null) {
                    for (i in 0 until interestsArr.length()) {
                        val s = interestsArr.optString(i, "").trim()
                        if (s.isNotEmpty()) add(s)
                    }
                }
            }
            return PersonalProfile(
                enabled = obj.optBoolean("enabled", true),
                preferredName = obj.optString("preferredName", ""),
                ageRange = obj.optString("ageRange", ""),
                country = obj.optString("country", ""),
                city = obj.optString("city", ""),
                primaryLanguage = obj.optString("primaryLanguage", "فارسی"),
                otherLanguages = obj.optString("otherLanguages", ""),
                occupation = obj.optString("occupation", ""),
                specialties = obj.optString("specialties", ""),
                experienceSummary = obj.optString("experienceSummary", ""),
                skills = obj.optString("skills", ""),
                currentProjects = obj.optString("currentProjects", ""),
                focusDomains = obj.optString("focusDomains", ""),
                careerGoals = obj.optString("careerGoals", ""),
                selectedInterests = interests,
                customInterests = obj.optString("customInterests", ""),
                detailLevel = runCatching { ResponseDetailLevel.valueOf(obj.optString("detailLevel", "BALANCED")) }
                    .getOrDefault(ResponseDetailLevel.BALANCED),
                tone = runCatching { ResponseToneStyle.valueOf(obj.optString("tone", "FRIENDLY")) }
                    .getOrDefault(ResponseToneStyle.FRIENDLY),
                technicalDepth = runCatching { TechnicalDepthLevel.valueOf(obj.optString("technicalDepth", "INTERMEDIATE")) }
                    .getOrDefault(TechnicalDepthLevel.INTERMEDIATE),
                directnessLevel = runCatching { DirectnessLevel.valueOf(obj.optString("directnessLevel", "DIRECT")) }
                    .getOrDefault(DirectnessLevel.DIRECT),
                useExamples = obj.optBoolean("useExamples", true),
                useTables = obj.optBoolean("useTables", false),
                responseLanguage = runCatching { PreferredResponseLanguage.valueOf(obj.optString("responseLanguage", "AUTO")) }
                    .getOrDefault(PreferredResponseLanguage.AUTO),
                keepEnglishTechnicalTerms = obj.optBoolean("keepEnglishTechnicalTerms", true),
                customInstruction = obj.optString("customInstruction", ""),
                updatedAtMillis = obj.optLong("updatedAtMillis", 0L)
            )
        }
    }
}

data class OptInMemoryItem(
    val id: String,
    val content: String,
    val category: MemoryCategory = MemoryCategory.GENERAL,
    val createdAtMillis: Long,
    val updatedAtMillis: Long = createdAtMillis,
    val userApproved: Boolean = true
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("content", content)
        put("category", category.name)
        put("createdAtMillis", createdAtMillis)
        put("updatedAtMillis", updatedAtMillis)
        put("userApproved", userApproved)
    }

    companion object {
        fun fromJson(obj: JSONObject): OptInMemoryItem = OptInMemoryItem(
            id = obj.optString("id", ""),
            content = obj.optString("content", ""),
            category = MemoryCategory.fromWire(obj.optString("category", "GENERAL")),
            createdAtMillis = obj.optLong("createdAtMillis", System.currentTimeMillis()),
            updatedAtMillis = obj.optLong("updatedAtMillis", obj.optLong("createdAtMillis", System.currentTimeMillis())),
            userApproved = obj.optBoolean("userApproved", true)
        )
    }
}

data class MemoryConflictWarning(
    val existingItem: OptInMemoryItem,
    val similarityScore: Float,
    val reasonFa: String,
    val reasonEn: String
)

data class UserPersonalProfileBundle(
    val profile: PersonalProfile = PersonalProfile(),
    val memories: List<OptInMemoryItem> = emptyList()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("schemaVersion", 1)
        put("profile", profile.toJson())
        put("memories", JSONArray().apply { memories.forEach { put(it.toJson()) } })
    }

    companion object {
        fun fromJson(raw: String): UserPersonalProfileBundle {
            val root = JSONObject(raw)
            val profile = PersonalProfile.fromJson(root.optJSONObject("profile"))
            val memArr = root.optJSONArray("memories")
            val memories = buildList {
                if (memArr != null) {
                    for (i in 0 until memArr.length()) {
                        val item = OptInMemoryItem.fromJson(memArr.getJSONObject(i))
                        if (item.id.isNotBlank() && item.content.isNotBlank()) add(item)
                    }
                }
            }.sortedByDescending { it.updatedAtMillis }
            return UserPersonalProfileBundle(profile = profile, memories = memories)
        }
    }
}
