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

    private lateinit var statusText: TextView
    private lateinit var replyText: TextView
    private lateinit var inputBox: EditText
    private lateinit var orbBtn: UltronOrbView
    private var tts: TextToSpeech? = null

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
            tts?.language = Locale("ur", "PK")
        }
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

    private fun showApiDialog() {
        val edit = EditText(this).apply {
            hint = "Gemini API Key (AIza...)"
            setText(prefs.getString("api_key", "") ?: "")
        }
        AlertDialog.Builder(this)
            .setTitle("API Setup")
            .setView(edit)
            .setPositiveButton("Save") { _, _ ->
                prefs.edit().putString("api_key", edit.text.toString().trim()).apply()
                replyText.text = "API key save ho gayi."
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun handlePrompt(prompt: String) {
        val lower = prompt.lowercase(Locale.ROOT)

        // 1. Save explicit memory
        if (lower.startsWith("yaad rakho ") || lower.startsWith("remember ")) {
            val note = prompt.substringAfter(" ").trim()
            val memories = getMemoryList().apply { add(note) }
            saveMemoryList(memories)
            speakAndShow("Theek hai, maine yaad rakh liya: $note")
            return
        }

        // 2. Show saved memory
        if (lower.contains("kya yaad hai") || lower.contains("memory dikhao") || lower.contains("کیا یاد ہے")) {
            val list = getMemoryList()
            if (list.isEmpty()) speakAndShow("Abhi koi memory save nahi hai.")
            else speakAndShow("Mujhe yaad hai: " + list.joinToString(" | "))
            return
        }

        // 3. Dynamic All-Apps Launcher (Urdu + Roman Urdu + English)
        val triggers = listOf("open", "kholo", "khol", "launch", "start", "کھولو", "کھول")
        if (triggers.any { lower.contains(it) }) {
            if (tryLaunchApp(lower)) return
        }

        // 4. Gemini with memory & history
        sendToGemini(prompt)
    }

    private fun tryLaunchApp(lowerPrompt: String): Boolean {
        // First check known aliases (Urdu / Roman Urdu / English)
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

        // Then scan all installed launchable apps on the device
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
        setOrbState(UltronOrbView.State.SPEAKING, "SPEAKING")
        replyText.text = text
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "ultron_utt")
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
        return if (memories.isBlank()) {
            "Tum Ultron ho. Mukhtasar aur seedha jawab do."
        } else {
            "Tum Ultron ho. Mukhtasar aur seedha jawab do. Saved memories: $memories"
        }
    }

    private fun sendToGemini(prompt: String) {
        val apiKey = prefs.getString("api_key", "")?.trim().orEmpty()
        if (apiKey.isEmpty()) {
            showApiDialog()
            return
        }

        setOrbState(UltronOrbView.State.THINKING, "THINKING...")
        replyText.text = "\"$prompt\""

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val url = URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent?key=$apiKey")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    setRequestProperty("Content-Type", "application/json")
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
}
