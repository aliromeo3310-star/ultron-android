package com.ultron.ai
import android.os.Build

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
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    companion object {
        // Apni API key yahan rakh sakte ho (agar empty rahe to API Setup dialog khulega)
        private const val DEFAULT_GEMINI_API_KEY = ""
        private const val DEFAULT_GEMINI_MODEL = "gemini-3.5-flash-lite"
    }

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

    private val prefs by lazy { getSharedPreferences("ultron_prefs", MODE_PRIVATE) }

    // Known Urdu / Roman Urdu aliases mapped to package names
    private val knownAliases = mapOf(
        "com.whatsapp" to listOf("whatsapp", "wa", "واٹس ایپ", "واٹس", "واتساپ"),
        "com.google.android.youtube" to listOf("youtube", "yt", "یوٹیوب"),
        "com.instagram.android" to listOf("instagram", "insta", "انسٹاگرام", "انسٹا"),
        "com.android.chrome" to listOf("chrome", "browser", "کرم", "کروم"),
        "com.google.android.apps.maps" to listOf("maps", "google maps", "میپس"),
        "com.android.settings" to listOf("settings", "سیٹنگز", "سیٹنگ")
    )

    private val micPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) startVoiceInput()
            else replyText.text = "Mic permission nahi mili. Text box use karein."
        }

    private val speechLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                val spoken = matches?.firstOrNull()
                if (!spoken.isNullOrBlank()) {
                    inputBox.setText(spoken)
                    handlePrompt(spoken)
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
        apiBtn.setOnLongClickListener {
            showVoicePicker()
            true
        }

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
        handleWakeIntent(intent)
        ensureWakePermissionsAndStart()
    }
    
    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            ttsReady = true
            restoreOriginalVoice()
        }
    }

    private fun restoreOriginalVoice() {
        val savedName = prefs.getString("locked_voice_name", "").orEmpty()
        val savedVoice = if (savedName.isNotEmpty()) {
            tts?.voices?.firstOrNull { it.name == savedName }
        } else {
            null
        }

        if (savedVoice != null) {
            lockedVoice = savedVoice
            tts?.voice = savedVoice
        } else {
            // Purani working state: sirf ur-PK set karo, force fallback se voice mat badlo
            tts?.language = Locale("ur", "PK")
        }
    }

    private fun showVoicePicker() {
        val voices = tts?.voices
            ?.filter { v ->
                val lang = v.locale.language.lowercase(Locale.ROOT)
                lang == "ur" || lang == "hi" || lang == "en"
            }
            ?.sortedBy { it.name }
            .orEmpty()

        if (voices.isEmpty()) {
            speakAndShow("Phone mein extra voice list nahi mili.")
            return
        }

        val labels = (listOf("Default (ur-PK)") + voices.map { "${it.locale} — ${it.name}" }).toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Select Ultron Voice")
            .setItems(labels) { _, which ->
                if (which == 0) {
                    lockedVoice = null
                    prefs.edit().remove("locked_voice_name").apply()
                    tts?.language = Locale("ur", "PK")
                    tts?.speak("Assalam o alaikum, main Ultron hoon.", TextToSpeech.QUEUE_FLUSH, null, "test_voice")
                } else {
                    val chosen = voices[which - 1]
                    lockedVoice = chosen
                    tts?.voice = chosen
                    prefs.edit().putString("locked_voice_name", chosen.name).apply()
                    tts?.speak("Assalam o alaikum, main Ultron hoon.", TextToSpeech.QUEUE_FLUSH, null, "test_voice")
                }
            }
            .show()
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
        // Sirf pitch/rate; voice aur language ko har reply par dobara override nahi karte
        when (mood) {
            PersonaMood.WARM -> {
                tts?.setPitch(1.02f)
                tts?.setSpeechRate(0.98f)
            }
            PersonaMood.CONCERNED -> {
                tts?.setPitch(0.98f)
                tts?.setSpeechRate(0.94f)
            }
            PersonaMood.FOCUSED -> {
                tts?.setPitch(1.00f)
                tts?.setSpeechRate(1.00f)
            }
            PersonaMood.PLAYFUL -> {
                tts?.setPitch(1.05f)
                tts?.setSpeechRate(1.02f)
            }
            PersonaMood.CALM -> {
                tts?.setPitch(1.00f)
                tts?.setSpeechRate(0.96f)
            }
        }
    }

    private fun cleanForSpeech(text: String): String {
        return text
            .replace(Regex("[*#`]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifEmpty { text }
    }

    private fun setOrbState(state: UltronOrbView.State, label: String) {
        orbBtn.state = state
        statusText.text = label
    }

    private fun startVoiceInput() {
        setOrbState(UltronOrbView.State.LISTENING, "LISTENING...")
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ur-PK")
        }
        speechLauncher.launch(intent)
    }

    private fun normalizeModelName(raw: String?): String {
        val cleaned = raw
            .orEmpty()
            .replace("models/", "")
            .replace(" ", "")
            .trim()
            .lowercase(Locale.ROOT)
        return when {
            cleaned.isEmpty() -> DEFAULT_GEMINI_MODEL
            cleaned == "gemini-2.5-flash" || cleaned == "gemini-2.5flash" -> DEFAULT_GEMINI_MODEL
            else -> cleaned
        }
    }

    private fun getEffectiveApiKey(): String {
        val savedKey = prefs.getString("api_key", "")?.trim().orEmpty()
        return if (savedKey.isNotEmpty()) savedKey else DEFAULT_GEMINI_API_KEY.trim()
    }

    private fun showApiDialog() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 12)
        }

        val keyInput = EditText(this).apply {
            hint = "Gemini API Key (AIza...)"
            setText(getEffectiveApiKey())
        }
        val modelInput = EditText(this).apply {
            hint = "Model (default: gemini-3.5-flash-lite)"
            setText(normalizeModelName(prefs.getString("gemini_model", DEFAULT_GEMINI_MODEL)))
        }
        layout.addView(keyInput)
        layout.addView(modelInput)

        AlertDialog.Builder(this)
            .setTitle("API Setup")
            .setView(layout)
            .setPositiveButton("Save") { _, _ ->
                val cleanModel = normalizeModelName(modelInput.text.toString())
                prefs.edit()
                    .putString("api_key", keyInput.text.toString().trim())
                    .putString("gemini_model", cleanModel)
                    .apply()
                replyText.text = "API key aur model ($cleanModel) save ho gaye."
            }
            .setNeutralButton("Voice Picker") { _, _ -> showVoicePicker() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun handlePrompt(prompt: String) {
        val lower = prompt.lowercase(Locale.ROOT)
        currentMood = detectMood(prompt)

        if (lower.startsWith("yaad rakho ") || lower.startsWith("remember ")) {
            val note = prompt.substringAfter(" ").trim()
            val memories = getMemoryList().apply { add(note) }
            saveMemoryList(memories)
            speakAndShow("Theek hai, maine yaad rakh liya: $note")
            return
        }

        if (lower.contains("kya yaad hai") || lower.contains("memory dikhao") || lower.contains("کیا یاد ہے")) {
            val list = getMemoryList()
            if (list.isEmpty()) speakAndShow("Abhi koi memory save nahi hai.")
            else speakAndShow("Mujhe yaad hai: " + list.joinToString(" | "))
            return
        }

        val triggers = listOf("open", "kholo", "khol", "launch", "start", "کھولو", "کھول")
        if (triggers.any { lower.contains(it) }) {
            if (tryLaunchApp(lower)) return
        }

        sendToGemini(prompt)
    }

    private fun tryLaunchApp(lowerPrompt: String): Boolean {
        for ((pkg, aliases) in knownAliases) {
            if (aliases.any { lowerPrompt.contains(it) }) {
                val intent = packageManager.getLaunchIntentForPackage(pkg)
                if (intent != null) {
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(intent)
                    speakAndShow("${aliases.first().replaceFirstChar { it.uppercase() }} khol raha hoon.")
                    return true
                }
            }
        }

        val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val apps = packageManager.queryIntentActivities(mainIntent, 0)
        for (info in apps) {
            val label = info.loadLabel(packageManager).toString().lowercase(Locale.ROOT)
            val pkg = info.activityInfo.packageName
            if (label.length >= 3 && lowerPrompt.contains(label)) {
                val launchIntent = packageManager.getLaunchIntentForPackage(pkg)
                if (launchIntent != null) {
                    launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(launchIntent)
                    speakAndShow("$label khol raha hoon.")
                    return true
                }
            }
        }

        return false
    }

    private fun speakAndShow(text: String) {
        currentMood = detectMood(text)
        applyVoiceMood(currentMood)
        setOrbState(UltronOrbView.State.SPEAKING, "SPEAKING")
        replyText.text = text
        tts?.speak(cleanForSpeech(text), TextToSpeech.QUEUE_FLUSH, null, "ultron_utt")
        replyText.postDelayed({
            setOrbState(UltronOrbView.State.STANDBY, "STANDBY")
        }, 2500L)
    }

    private fun getMemoryList(): MutableList<String> {
        val raw = prefs.getString("saved_memories", "[]") ?: "[]"
        val arr = JSONArray(raw)
        return MutableList(arr.length()) { i -> arr.optString(i) }
    }

    private fun saveMemoryList(list: List<String>) {
        val trimmed = list.takeLast(20)
        val arr = JSONArray()
        trimmed.forEach { arr.put(it) }
        prefs.edit().putString("saved_memories", arr.toString()).apply()
    }

    private fun appendHistory(userMsg: String, replyMsg: String) {
        val raw = prefs.getString("chat_history", "[]") ?: "[]"
        val arr = JSONArray(raw)
        arr.put(JSONObject().put("role", "user").put("text", userMsg))
        arr.put(JSONObject().put("role", "model").put("text", replyMsg))

        val trimmed = JSONArray()
        val start = maxOf(0, arr.length() - 8)
        for (i in start until arr.length()) {
            trimmed.put(arr.get(i))
        }
        prefs.edit().putString("chat_history", trimmed.toString()).apply()
    }

    private fun buildSystemPrompt(): String {
        val memories = getMemoryList().joinToString(" | ")
        val base = """
            Tum Ultron ho — ek zinda-dil, samajhdar, caring aur thori si soul wali female AI partner.
            Urdu (Roman Urdu) aur natural Roman English mix mein mukhtasar, soft aur insaani lehje mein jawab do.
            Bullets, emojis, aur markdown (*, #, `) se bacho.
        """.trimIndent()
        return if (memories.isBlank()) base else "$base Saved memories: $memories"
    }

    private fun sendToGemini(prompt: String) {
        val apiKey = getEffectiveApiKey()
        if (apiKey.isEmpty()) {
            showApiDialog()
            return
        }

        val model = normalizeModelName(prefs.getString("gemini_model", DEFAULT_GEMINI_MODEL))

        setOrbState(UltronOrbView.State.THINKING, "THINKING...")
        replyText.text = "\"$prompt\""

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val url = URL(
                    "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"
                )
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    setRequestProperty("Content-Type", "application/json")
                    connectTimeout = 15000
                    readTimeout = 25000
                    doOutput = true
                }

                val contents = JSONArray()
                val historyRaw = prefs.getString("chat_history", "[]") ?: "[]"
                val historyArr = JSONArray(historyRaw)
                for (i in 0 until historyArr.length()) {
                    val item = historyArr.optJSONObject(i) ?: continue
                    contents.put(
                        JSONObject()
                            .put("role", item.optString("role", "user"))
                            .put("parts", JSONArray().put(JSONObject().put("text", item.optString("text", ""))))
                    )
                }
                contents.put(
                    JSONObject()
                        .put("role", "user")
                        .put("parts", JSONArray().put(JSONObject().put("text", prompt)))
                )

                val body = JSONObject().apply {
                    put(
                        "system_instruction",
                        JSONObject().put("parts", JSONArray().put(JSONObject().put("text", buildSystemPrompt())))
                    )
                    put("contents", contents)
                }

                OutputStreamWriter(conn.outputStream).use { it.write(body.toString()) }

                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val raw = BufferedReader(InputStreamReader(stream)).use { it.readText() }
                val json = JSONObject(raw)

                val reply = if (code in 200..299) {
                    json.optJSONArray("candidates")
                        ?.optJSONObject(0)
                        ?.optJSONObject("content")
                        ?.optJSONArray("parts")
                        ?.optJSONObject(0)
                        ?.optString("text")
                        ?: "Jawab nahi mila."
                } else {
                    "Error: " + (json.optJSONObject("error")?.optString("message") ?: "HTTP $code")
                }

                val cleanReply = reply.trim()
                if (code in 200..299) {
                    appendHistory(prompt, cleanReply)
                }

                withContext(Dispatchers.Main) {
                    speakAndShow(cleanReply)
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    setOrbState(UltronOrbView.State.STANDBY, "ERROR")
                    replyText.text = "Error: ${e.message}"
                }
            }
        }
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }    
override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    handleWakeIntent(intent)
}

private fun handleWakeIntent(intent: Intent?) {
    val wakePrompt = intent?.getStringExtra(UltronWakeService.EXTRA_WAKE_PROMPT)?.trim().orEmpty()
    if (wakePrompt.isNotEmpty()) {
        intent?.removeExtra(UltronWakeService.EXTRA_WAKE_PROMPT)
        inputBox.setText(wakePrompt)
        handlePrompt(wakePrompt)
    }
}

fun startUltronWakeService() {
    val intent = Intent(this, UltronWakeService::class.java).apply {
        action = UltronWakeService.ACTION_START
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        startForegroundService(intent)
    } else {
        startService(intent)
    }
}

fun stopUltronWakeService() {
    val intent = Intent(this, UltronWakeService::class.java).apply {
        action = UltronWakeService.ACTION_STOP
     }
     startService(intent)
   }
         private val wakePermissionsLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { perms ->
            val micOk = perms[Manifest.permission.RECORD_AUDIO] == true
            if (micOk) {
                startUltronWakeService()
            } else {
                replyText.text = "Wake service ke liye mic permission zaroori hai."
            }
        }

    private fun ensureWakePermissionsAndStart() {
        val needed = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val missing = needed.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            startUltronWakeService()
        } else {
            wakePermissionsLauncher.launch(missing.toTypedArray())
        }
    }

}
