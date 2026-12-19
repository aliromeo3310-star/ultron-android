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
    private var tts: TextToSpeech? = null

    private val prefs by lazy { getSharedPreferences("ultron_prefs", MODE_PRIVATE) }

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
                    sendToGemini(spoken)
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tts = TextToSpeech(this, this)

        statusText = findViewById(R.id.statusText)
        replyText = findViewById(R.id.replyText)
        inputBox = findViewById(R.id.inputBox)

        val orbBtn: Button = findViewById(R.id.orbBtn)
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
                sendToGemini(prompt)
            }
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.language = Locale("ur", "PK")
        }
    }

    private fun startVoiceInput() {
        statusText.text = "LISTENING..."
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

    private fun sendToGemini(prompt: String) {
        val apiKey = prefs.getString("api_key", "")?.trim().orEmpty()
        if (apiKey.isEmpty()) {
            showApiDialog()
            return
        }

        statusText.text = "THINKING..."
        replyText.text = "\"$prompt\""

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val url = URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent?key=$apiKey")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    setRequestProperty("Content-Type", "application/json")
                    doOutput = true
                }

                val body = JSONObject().apply {
                    put("system_instruction", JSONObject().put(
                        "parts", JSONArray().put(JSONObject().put("text", "Tum Ultron ho. Mukhtasar aur seedha jawab do."))
                    ))
                    put("contents", JSONArray().put(
                        JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))
                    ))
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

                withContext(Dispatchers.Main) {
                    statusText.text = "SPEAKING"
                    replyText.text = reply.trim()
                    tts?.speak(reply.trim(), TextToSpeech.QUEUE_FLUSH, null, "ultron_utt")
                    statusText.text = "STANDBY"
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    statusText.text = "ERROR"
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
