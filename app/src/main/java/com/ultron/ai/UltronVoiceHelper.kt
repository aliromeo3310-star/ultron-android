package com.ultron.ai

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import java.util.Locale

object UltronVoiceHelper {
    private const val PREF_NAME = "ultron_voice_prefs"
    private const val KEY_VOICE_NAME = "selected_tts_voice"

    data class VoiceOption(
        val id: String,
        val label: String,
        val langTag: String
    )

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun getSelectedVoiceId(ctx: Context): String = prefs(ctx).getString(KEY_VOICE_NAME, "auto") ?: "auto"
    fun setSelectedVoiceId(ctx: Context, voiceId: String) = prefs(ctx).edit().putString(KEY_VOICE_NAME, voiceId).apply()

    fun listUrduVoices(tts: TextToSpeech?): List<VoiceOption> {
        val result = mutableListOf(VoiceOption("auto", "Auto (Best Urdu Voice)", "auto"))
        if (tts == null) return result
        return try {
            val voices = tts.voices.orEmpty()
                .filter { v ->
                    val lang = v.locale.language.lowercase(Locale.ROOT)
                    (lang == "ur" || lang == "hi" || lang == "en") &&
                        !v.features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
                }
                .sortedWith(
                    compareByDescending<Voice> { it.locale.language.equals("ur", true) }
                        .thenByDescending { it.locale.language.equals("hi", true) }
                        .thenByDescending { it.name.contains("neural", true) || it.name.contains("wavenet", true) }
                        .thenByDescending { it.name.contains("network", true) || it.isNetworkConnectionRequired }
                        .thenByDescending { it.quality }
                )
                .take(12)

            voices.forEach { v ->
                val langLabel = when (v.locale.language.lowercase(Locale.ROOT)) {
                    "ur" -> "Urdu (${v.locale.country.ifBlank { "PK" }})"
                    "hi" -> "Hindi/Urdu (${v.locale.country.ifBlank { "IN" }})"
                    else -> "English (${v.locale.country.ifBlank { "US" }})"
                }
                val qualityTag = when {
                    v.name.contains("neural", true) -> "Neural"
                    v.name.contains("network", true) || v.isNetworkConnectionRequired -> "HD Online"
                    v.quality >= Voice.QUALITY_VERY_HIGH -> "Very High"
                    v.quality >= Voice.QUALITY_HIGH -> "High"
                    else -> "Standard"
                }
                val shortId = v.name.takeLast(6)
                result.add(VoiceOption(v.name, "$langLabel • $qualityTag ($shortId)", v.locale.toLanguageTag()))
            }
            result
        } catch (_: Exception) {
            result
        }
    }

    fun configureNaturalVoice(context: Context, tts: TextToSpeech?) {
        tts ?: return
        val selectedId = getSelectedVoiceId(context)

        try {
            val voices = tts.voices.orEmpty()
            if (selectedId != "auto") {
                val chosen = voices.firstOrNull { it.name == selectedId }
                if (chosen != null) {
                    tts.voice = chosen
                    tts.setSpeechRate(0.92f)
                    tts.setPitch(1.12f)
                    return
                }
            }

            val target = UltronPrefs.getLocale(context)
            val res = tts.setLanguage(target)
            val activeLocale = if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                val hiRes = tts.setLanguage(Locale("hi", "IN"))
                if (hiRes == TextToSpeech.LANG_MISSING_DATA || hiRes == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts.language = Locale.US
                    Locale.US
                } else {
                    Locale("hi", "IN")
                }
            } else {
                target
            }

            val matching = voices.filter { v ->
                v.locale.language.equals(activeLocale.language, ignoreCase = true) &&
                    !v.features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
            }
            val best: Voice? = matching.maxByOrNull { v ->
                var score = v.quality
                val name = v.name
                if (v.isNetworkConnectionRequired) score += 200
                if (name.contains("network", ignoreCase = true)) score += 150
                if (name.contains("neural", ignoreCase = true) || name.contains("wavenet", ignoreCase = true)) score += 250
                if (v.locale.country.equals(activeLocale.country, ignoreCase = true)) score += 50
                if (
                    name.contains("female", ignoreCase = true) ||
                    name.contains("woman", ignoreCase = true) ||
                    name.contains("cfn", ignoreCase = true) ||
                    name.contains("urf", ignoreCase = true) ||
                    name.contains("sfg", ignoreCase = true) ||
                    name.contains("-f-", ignoreCase = true)
                ) {
                    score += 180
                } else if (
                    name.contains("male", ignoreCase = true) ||
                    name.contains("urm", ignoreCase = true)
                ) {
                    score -= 80
                }
                score
            }
            if (best != null) {
                tts.voice = best
            }
        } catch (_: Exception) {
        }

        tts.setSpeechRate(0.92f)
        tts.setPitch(1.12f)
    }
}
