package com.ultron.ai

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import java.util.Locale

object UltronVoiceHelper {
    fun configureNaturalVoice(context: Context, tts: TextToSpeech?) {
        tts ?: return
        val target = UltronPrefs.getLocale(context)
        val res = tts.setLanguage(target)
        val activeLocale = if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
            tts.language = Locale.US
            Locale.US
        } else {
            target
        }

        // Prefer highest-quality / network neural voice when available
        try {
            val voices = tts.voices.orEmpty()
            val matching = voices.filter { v ->
                v.locale.language.equals(activeLocale.language, ignoreCase = true) &&
                    !v.features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
            }
            val online = !UltronPrefs.isOfflineOnly(context) && UltronAgentEngine(context).isOnline()
            val best: Voice? = matching.maxByOrNull { v ->
                var score = v.quality
                if (online && v.isNetworkConnectionRequired) score += 200
                if (online && v.name.contains("network", ignoreCase = true)) score += 150
                if (v.name.contains("neural", ignoreCase = true) || v.name.contains("wavenet", ignoreCase = true)) score += 250
                if (v.locale.country.equals(activeLocale.country, ignoreCase = true)) score += 50
                score
            }
            if (best != null) {
                tts.voice = best
            }
        } catch (_: Exception) {
        }

        // Natural warm conversational cadence instead of stiff default 1.0/1.0
        tts.setSpeechRate(0.95f)
        tts.setPitch(0.96f)
    }
}
