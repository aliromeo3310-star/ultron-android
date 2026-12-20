package com.ultron.ai

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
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
            tts?.language = Locale("ur", "PK")
            applyVoiceMood(currentMood)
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

        val femaleVoice = tts?.voices?.firstOrNull { v ->
            val name = v.name.lowercase(Locale.ROOT)
            val lang = v.locale.language.lowercase(Locale.ROOT)
            (lang == "ur" || lang == "hi" || lang == "en") &&
                (name.contains("female") || name.contains("f0") || name.contains("tpc"))
        }
        if (femaleVoice != null) {
            tts?.voice = femaleVoice
            tts?.language = femaleVoice.locale
        } else {
            tts?.language = Locale("ur", "PK")
        }

        when (mood) {
            PersonaMood.WARM -> {
                tts?.setPitch(1.18f)
                tts?.setSpeechRate(0.96f)
            }
            PersonaMood.CONCERNED -> {
                tts?.setPitch(1.08f)
                tts?.setSpeechRate(0.88f)
            }
            PersonaMood.FOCUSED -> {
                tts?.setPitch(1.06f)
                tts?.setSpeechRate(1.02f)
            }
            PersonaMood.PLAYFUL -> {
                tts?.setPitch(1.24f)
                tts?.setSpeechRate(1.04f)
            }
            PersonaMood.CALM -> {
                tts?.setPitch(1.14f)
                tts?.setSpeechRate(0.94f)
            }
        }
    }

    private fun speakAndShow(text: String) {
        currentMood = detectMood(text)
        applyVoiceMood(currentMood)
        setOrbState(UltronOrbView.State.SPEAKING, "SPEAKING")
        replyText.text = text
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "ultron_utt")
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
        CoroutineScope(Dispatchers.Main).launch {
            // Apna existing Gemini + app-launch + SharedPreferences call yahan rakhein
            speakAndShow("Samajh gayi, aap ne kaha: $prompt")
        }
    }

    private fun showApiDialog() {
        val dialogInput = EditText(this)
        AlertDialog.Builder(this)
            .setTitle("Gemini API Key")
            .setView(dialogInput)
            .setPositiveButton("Save") { _, _ ->
                val key = dialogInput.text.toString().trim()
                getSharedPreferences("ultron_prefs", MODE_PRIVATE)
                    .edit()
                    .putString("gemini_api_key", key)
                    .apply()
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
