package com.ultron.ai

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.os.Bundle
import android.speech.RecognizerIntent
import android.util.Base64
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
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

class MainActivity : AppCompatActivity() {

    companion object {
        // Apni free Gemini API key yahan rakh sakte ho (agar empty rahe to API Setup dialog khulega)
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
    private var mediaPlayer: MediaPlayer? = null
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
            else replyText.text = "مائیک کی اجازت نہیں ملی۔ ٹیکسٹ باکس استعمال کریں۔"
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

        statusText = findViewById(R.id.statusText)
        replyText = findViewById(R.id.replyText)
        inputBox = findViewById(R.id.inputBox)
        orbBtn = findViewById(R.id.orbBtn)

        val sendBtn: Button = findViewById(R.id.sendBtn)
        val apiBtn: Button = findViewById(R.id.apiBtn)

        apiBtn.setOnClickListener { showApiDialog() }
        apiBtn.setOnLongClickListener {
            replyText.text = "روبوٹک آواز بند ہے۔ کلاؤڈ اردو یو آر ایل سیٹ ہونے پر آڈیو چلے گی۔"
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
    }

    private fun detectMood(text: String): PersonaMood {
        val lower = text.lowercase(Locale.ROOT)
        return when {
            lower.contains("تھک") || lower.contains("sad") || lower.contains("مسئلہ") -> PersonaMood.CONCERNED
            lower.contains("کھولو") || lower.contains("open") || lower.contains("کوڈ") -> PersonaMood.FOCUSED
            lower.contains("مذاق") || lower.contains("joke") || lower.contains("haha") -> PersonaMood.PLAYFUL
            else -> PersonaMood.WARM
        }
    }

    private fun cleanForSpeech(text: String): String =
        text.replace(Regex("[*#`]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifEmpty { text }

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
        val cleaned = raw.orEmpty()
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
        val ttsInput = EditText(this).apply {
            hint = "Cloud TTS Endpoint URL یا Key (اختیاری)"
            setText(prefs.getString("cloud_tts_endpoint", "") ?: "")
        }

        layout.addView(keyInput)
        layout.addView(modelInput)
        layout.addView(ttsInput)

        AlertDialog.Builder(this)
            .setTitle("API Setup")
            .setView(layout)
            .setPositiveButton("Save") { _, _ ->
                val cleanModel = normalizeModelName(modelInput.text.toString())
                prefs.edit()
                    .putString("api_key", keyInput.text.toString().trim())
                    .putString("gemini_model", cleanModel)
                    .putString("cloud_tts_endpoint", ttsInput.text.toString().trim())
                    .apply()
                replyText.text = "محفوظ ہو گیا ($cleanModel)۔"
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun handlePrompt(prompt: String) {
        val lower = prompt.lowercase(Locale.ROOT)
        currentMood = detectMood(prompt)

        // 1. Save explicit memory
        if (lower.startsWith("yaad rakho ") || lower.startsWith("remember ")) {
            val note = prompt.substringAfter(" ").trim()
            val memories = getMemoryList().apply { add(note) }
            saveMemoryList(memories)
            speakAndShow("ٹھیک ہے، میں نے یاد رکھ لیا: $note")
            return
        }

        // 2. Show saved memory
        if (lower.contains("kya yaad hai") || lower.contains("memory dikhao") || lower.contains("کیا یاد ہے")) {
            val list = getMemoryList()
            if (list.isEmpty()) speakAndShow("ابھی کوئی یادداشت محفوظ نہیں ہے۔")
            else speakAndShow("مجھے یاد ہے: " + list.joinToString(" ، "))
            return
        }

        // 3. Dynamic All-Apps Launcher (Urdu + Roman Urdu + English)
        val triggers = listOf("open", "kholo", "khol", "launch", "start", "کھولو", "کھول")
        if (triggers.any { lower.contains(it) } && tryLaunchApp(lower)) return

        // 4. Gemini with memory & history
        sendToGemini(prompt)
    }

    private fun tryLaunchApp(lowerPrompt: String): Boolean {
        for ((pkg, aliases) in knownAliases) {
            if (aliases.any { lowerPrompt.contains(it) }) {
                val intent = packageManager.getLaunchIntentForPackage(pkg)
                if (intent != null) {
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(intent)
                    speakAndShow("${aliases.last()} کھول رہی ہوں۔")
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
                    speakAndShow("$label کھول رہی ہوں۔")
                    return true
                }
            }
        }
        return false
    }

    private fun normalizeTtsUrl(raw: String): String =
        if (raw.contains(":synthesize") || raw.startsWith("http")) raw
        else "https://texttospeech.googleapis.com/v1/text:synthesize?key=$raw"

    private fun speakAndShow(text: String) {
        val cleanText = cleanForSpeech(text)
        currentMood = detectMood(text)
        setOrbState(UltronOrbView.State.SPEAKING, "SPEAKING")
        replyText.text = text

        val endpointOrKey = prefs.getString("cloud_tts_endpoint", "")?.trim().orEmpty()
        if (endpointOrKey.isEmpty()) {
            // Robotic local TTS off; text + orb only
            replyText.postDelayed({ setOrbState(UltronOrbView.State.STANDBY, "STANDBY") }, 1500L)
            return
        }

        CoroutineScope(Dispatchers.IO).launch {
            val played = tryPlayCloudUrdu(cleanText, endpointOrKey)
            withContext(Dispatchers.Main) {
                if (!played) {
                    setOrbState(UltronOrbView.State.STANDBY, "STANDBY")
                }
            }
        }
    }

    private fun tryPlayCloudUrdu(text: String, endpointOrKey: String): Boolean {
        return try {
            val url = URL(normalizeTtsUrl(endpointOrKey))
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("Content-Type", "application/json")
                connectTimeout = 12000
                readTimeout = 20000
                doOutput = true
            }
            val payload = JSONObject().apply {
                put("input", JSONObject().put("text", text))
                put("voice", JSONObject().put("languageCode", "ur-PK").put("ssmlGender", "FEMALE"))
                put("audioConfig", JSONObject().put("audioEncoding", "MP3").put("speakingRate", 0.96).put("pitch", 1.5))
            }
            OutputStreamWriter(conn.outputStream).use { it.write(payload.toString()) }
            if (conn.responseCode !in 200..299) return false

            val raw = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
            val audioB64 = JSONObject(raw).optString("audioContent", "")
            if (audioB64.isEmpty()) return false

            val tempFile = File.createTempFile("ultron_urdu_", ".mp3", cacheDir)
            FileOutputStream(tempFile).use { it.write(Base64.decode(audioB64, Base64.DEFAULT)) }

            val mp = MediaPlayer().apply {
                setDataSource(tempFile.absolutePath)
                setOnCompletionListener { player ->
                    player.release()
                    tempFile.delete()
                    runOnUiThread { setOrbState(UltronOrbView.State.STANDBY, "STANDBY") }
                }
                setOnErrorListener { player, _, _ ->
                    player.release()
                    tempFile.delete()
                    false
                }
                prepare()
                start()
            }
            mediaPlayer?.release()
            mediaPlayer = mp
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun getMemoryList(): MutableList<String> {
        val raw = prefs.getString("saved_memories", "[]") ?: "[]"
        val arr = JSONArray(raw)
        return MutableList(arr.length()) { i -> arr.optString(i) }
    }

    private fun saveMemoryList(list: List<String>) {
        val arr = JSONArray()
        list.takeLast(20).forEach { arr.put(it) }
        prefs.edit().putString("saved_memories", arr.toString()).apply()
    }

    private fun appendHistory(userMsg: String, replyMsg: String) {
        val raw = prefs.getString("chat_history", "[]") ?: "[]"
        val arr = JSONArray(raw)
        arr.put(JSONObject().put("role", "user").put("text", userMsg))
        arr.put(JSONObject().put("role", "model").put("text", replyMsg))
        val trimmed = JSONArray()
        for (i in maxOf(0, arr.length() - 8) until arr.length()) trimmed.put(arr.get(i))
        prefs.edit().putString("chat_history", trimmed.toString()).apply()
    }

    private fun buildSystemPrompt(): String {
        val memories = getMemoryList().joinToString(" | ")
        val base = """
            تم الٹرون ہو۔ ایک نرم، قدرتی اور مختصر اردو میں بات کرو۔
            انگریزی الفاظ، رومن اردو، ایموجیز، بلٹس اور مارک ڈاؤن سے بچو۔
            جملے چھوٹے اور عام بول چال جیسے رکھو۔
        """.trimIndent()
        return if (memories.isBlank()) base else "$base یادداشت: $memories"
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
                val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    setRequestProperty("Content-Type", "application/json")
                    connectTimeout = 15000
                    readTimeout = 25000
                    doOutput = true
                }
                val contents = JSONArray()
                val historyArr = JSONArray(prefs.getString("chat_history", "[]") ?: "[]")
                for (i in 0 until historyArr.length()) {
                    val item = historyArr.optJSONObject(i) ?: continue
                    contents.put(
                        JSONObject().put("role", item.optString("role", "user"))
                            .put("parts", JSONArray().put(JSONObject().put("text", item.optString("text", ""))))
                    )
                }
                contents.put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", prompt))))

                val body = JSONObject().apply {
                    put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", buildSystemPrompt()))))
                    put("contents", contents)
                }
                OutputStreamWriter(conn.outputStream).use { it.write(body.toString()) }

                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val raw = BufferedReader(InputStreamReader(stream)).use { it.readText() }
                val json = JSONObject(raw)
                val reply = if (code in 200..299) {
                    json.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")
                        ?.optJSONArray("parts")?.optJSONObject(0)?.optString("text") ?: "جواب نہیں ملا۔"
                } else {
                    "Error: " + (json.optJSONObject("error")?.optString("message") ?: "HTTP $code")
                }
                val cleanReply = reply.trim()
                if (code in 200..299) appendHistory(prompt, cleanReply)
                withContext(Dispatchers.Main) { speakAndShow(cleanReply) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    setOrbState(UltronOrbView.State.STANDBY, "ERROR")
                    replyText.text = "Error: ${e.message}"
                }
            }
        }
    }

    override fun onDestroy() {
        mediaPlayer?.release()
        mediaPlayer = null
        super.onDestroy()
    }
}
