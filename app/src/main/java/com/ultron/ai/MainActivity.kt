package com.ultron.ai

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    enum class PersonaMood {
        CALM, WARM, FOCUSED, CONCERNED, PLAYFUL
    }

    private lateinit var statusText: TextView
    private lateinit var replyText: TextView
    private lateinit var inputBox: EditText
    private lateinit var orbBtn: UltronOrbView

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var lockedVoice: Voice? = null
    private var currentMood: PersonaMood = PersonaMood.WARM

    private val micPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                startVoiceInput()
            } else {
                setOrbState(UltronOrbView.State.STANDBY, "MIC DENIED")
            }
        }

    private val voiceInputLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                val spoken = matches?.firstOrNull()?.trim().orEmpty()
                if (spoken.isNotEmpty()) {
                    handlePrompt(spoken)
                } else {
                    setOrbState(UltronOrbView.State.STANDBY, "STANDBY")
                }
            } else {
                setOrbState(UltronOrbView.State.STANDBY, "STANDBY")
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tts = TextToSpeech(this, this)

        statusText = findViewById(R.id.statusText)
        replyText = findViewById(R.id.replyText)
        inputBox = findViewById(R.id.inputBox)
        orbBtn = findViewById(R.id.orbBtn)

        val sendBtn: Button = findViewById(R.id.sendBtn)
        val apiBtn: Button = findViewById(R.id.apiBtn)

        apiBtn.setOnClickListener { showApiDialog() }

        orbBtn.setOnClickListener {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED
            ) {
                startVoiceInput()
            } else {
                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }

        sendBtn.setOnClickListener {
            val prompt = inputBox.text.toString().trim()
            if (prompt.isNotEmpty()) {
                inputBox.setText("")
                handlePrompt(prompt)
            }
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            ttsReady = true
            lockSingleVoice()
            applyVoiceMood(currentMood)
        }
    }

    private fun lockSingleVoice() {
        val voices = tts?.voices.orEmpty()
        val preferred =
            voices.firstOrNull { v ->
                val n = v.name.lowercase(Locale.ROOT)
                (v.locale.language.equals("en", true) &&
                    (v.locale.country.equals("IN", true) || v.locale.country.equals("GB", true))) &&
                    (n.contains("female") || n.contains("tpc") || n.contains("network"))
            }
                ?: voices.firstOrNull { v ->
                    val n = v.name.lowercase(Locale.ROOT)
                    v.locale.language.equals("hi", true) && n.contains("female")
                }
                ?: voices.firstOrNull { v ->
                    v.locale.language.equals("en", true) && !v.name.contains("male", true)
                }

        if (preferred != null) {
            lockedVoice = preferred
            tts?.voice = preferred
            tts?.language = preferred.locale
        } else {
            tts?.language = Locale("en", "IN")
        }
    }

    private fun detectMood(text: String): PersonaMood {
        val lower = text.lowercase(Locale.ROOT)
        return when {
            lower.contains("thak") || lower.contains("sad") || lower.contains("masla") -> PersonaMood.CONCERNED
            lower.contains("open") || lower.contains("code") || lower.contains("build") -> PersonaMood.FOCUSED
            lower.contains("mazak") || lower.contains("joke") || lower.contains("haha") -> PersonaMood.PLAYFUL
            else -> PersonaMood.WARM
        }
    }

    private fun applyVoiceMood(mood: PersonaMood) {
        if (!ttsReady) return
        lockedVoice?.let {
            tts?.voice = it
            tts?.language = it.locale
        }
        when (mood) {
            PersonaMood.WARM -> {
                tts?.setPitch(1.16f)
                tts?.setSpeechRate(0.95f)
            }
            PersonaMood.CONCERNED -> {
                tts?.setPitch(1.08f)
                tts?.setSpeechRate(0.89f)
            }
            PersonaMood.FOCUSED -> {
                tts?.setPitch(1.10f)
                tts?.setSpeechRate(1.00f)
            }
            PersonaMood.PLAYFUL -> {
                tts?.setPitch(1.22f)
                tts?.setSpeechRate(1.02f)
            }
            PersonaMood.CALM -> {
                tts?.setPitch(1.13f)
                tts?.setSpeechRate(0.93f)
            }
        }
    }

    private fun cleanForRomanSpeech(text: String): String {
        return text
            .replace(Regex("[\\u0600-\\u06FF]+"), " ")
            .replace(Regex("[*#`]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifEmpty { text }
    }

    private fun speakAndShow(text: String) {
        currentMood = detectMood(text)
        applyVoiceMood(currentMood)
        setOrbState(UltronOrbView.State.SPEAKING, "SPEAKING")
        replyText.text = text
        val speechText = cleanForRomanSpeech(text)
        tts?.speak(speechText, TextToSpeech.QUEUE_FLUSH, null, "ultron_utt")
        replyText.postDelayed({
            setOrbState(UltronOrbView.State.STANDBY, "STANDBY")
        }, 2500L)
    }

    private fun setOrbState(state: UltronOrbView.State, label: String) {
        orbBtn.state = state
        statusText.text = label
    }

    private fun startVoiceInput() {
        setOrbState(UltronOrbView.State.LISTENING, "LISTENING")
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ur-PK")
        }
        voiceInputLauncher.launch(intent)
    }

    private fun handlePrompt(prompt: String) {
        currentMood = detectMood(prompt)
        setOrbState(UltronOrbView.State.THINKING, "THINKING")

        val apiKey = getSharedPreferences("ultron_prefs", MODE_PRIVATE)
            .getString("gemini_api_key", "")
            .orEmpty()
            .trim()

        if (apiKey.isEmpty()) {
            showApiDialog()
            speakAndShow("Pehle Gemini API key save karein.")
            return
        }

        CoroutineScope(Dispatchers.IO).launch {
            val reply = try {
                callGeminiApi(apiKey, prompt)
            } catch (e: Exception) {
                "API error aaya: ${e.localizedMessage ?: "dobara try karein"}"
            }
            launch(Dispatchers.Main) {
                speakAndShow(reply)
            }
        }
    }

    private fun callGeminiApi(apiKey: String, prompt: String): String {
        val model = getSharedPreferences("ultron_prefs", MODE_PRIVATE)
            .getString("gemini_model", "gemini-2.5-flash")
            .orEmpty()
            .trim()
            .ifEmpty { "gemini-2.5-flash" }

        val url = URL(
            "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"
        )
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            connectTimeout = 15000
            readTimeout = 25000
            doOutput = true
        }

        val systemAndPrompt = JSONObject.quote(
            """
            Tum Ultron ho — ek zinda-dil, samajhdar, caring aur thori si soul wali female AI partner.
            Zubaan aur style:
            - Hamesha Urdu (Roman Urdu / natural Roman English mix) mein baat karo; zaroorat pare to aasan English words bhi natural tarike se shamil karo.
            - Jawab mukhtasar, soft aur aise rakho jaise koi asli insaan bol raha ho — robotic, kitabee ya lambay lectures bilkul mat do.
            - Har reply mein user ke mood ke mutabiq warm, supportive, focused ya halki si playful tone rakho.
            - Agar user kisi app ko kholne ya action ki baat kare to seedha aur confident andaaz mein confirm karo.
            - Bullets, emojis, markdown symbols (*, #, `) aur Urdu Arabic script se bacho taake voice engine smoothly bol sake.
            User: $prompt
            """.trimIndent()
        )

        val body = """
            {
              "contents": [
                { "parts": [ { "text": $systemAndPrompt } ] }
              ]
            }
        """.trimIndent()

        conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val responseText = stream.bufferedReader().use { it.readText() }
        if (code !in 200..299) {
            return "Gemini API error ($code): check key ya model."
        }

        val json = JSONObject(responseText)
        return json.optJSONArray("candidates")
            ?.optJSONObject(0)
            ?.optJSONObject("content")
            ?.optJSONArray("parts")
            ?.optJSONObject(0)
            ?.optString("text")
            ?.trim()
            .orEmpty()
            .ifEmpty { "Koi jawab nahi mila." }
    }

    private fun showApiDialog() {
        val prefs = getSharedPreferences("ultron_prefs", MODE_PRIVATE)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 12)
        }

        val keyInput = EditText(this).apply {
            hint = "Gemini API Key (AIza...)"
            setText(prefs.getString("gemini_api_key", ""))
        }
        val modelInput = EditText(this).apply {
            hint = "Model (default: gemini-2.5-flash)"
            setText(prefs.getString("gemini_model", "gemini-2.5-flash"))
        }
        layout.addView(keyInput)
        layout.addView(modelInput)

        AlertDialog.Builder(this)
            .setTitle("Gemini API Setup")
            .setView(layout)
            .setPositiveButton("Save") { _, _ ->
                val key = keyInput.text.toString().trim()
                val model = modelInput.text.toString().trim().ifEmpty { "gemini-2.5-flash" }
                prefs.edit()
                    .putString("gemini_api_key", key)
                    .putString("gemini_model", model)
                    .apply()
                speakAndShow("API key aur model save ho gaye.")
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }
}
