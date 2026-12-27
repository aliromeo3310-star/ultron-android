package com.ultron.ai

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import java.util.Locale

class HackerPopupActivity : ComponentActivity(), TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private lateinit var agent: UltronAgentEngine

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        agent = UltronAgentEngine(this)
        tts = TextToSpeech(this, this)

        val initialPrompt = intent?.getStringExtra(UltronWakeService.EXTRA_WAKE_PROMPT).orEmpty()

        setContent {
            val scope = rememberCoroutineScope()
            var orbState by remember { mutableStateOf(UltronOrbView.State.STANDBY) }
            var transcript by remember { mutableStateOf(if (initialPrompt.isNotBlank()) initialPrompt else "Awaiting voice input...") }
            var replyText by remember { mutableStateOf("ULTRON HUD ONLINE // SAY COMMAND") }
            val logs = remember {
                mutableStateListOf(
                    "[BOOT] NEURAL HUD INITIALIZED",
                    "[MODE] ${if (UltronPrefs.isOfflineOnly(this)) "OFFLINE ONLY" else if (agent.isOnline()) "ONLINE + OFFLINE" else "OFFLINE"}",
                    "[VOICE] MIC & TTS READY"
                )
            }

            fun runCommand(cmd: String) {
                if (cmd.isBlank()) return
                transcript = cmd
                orbState = UltronOrbView.State.THINKING
                logs.add("[CMD] > $cmd")
                val memories = UltronPrefs.loadMemories(this@HackerPopupActivity)
                val msgs = UltronPrefs.loadMessages(this@HackerPopupActivity).toMutableList()
                msgs.add(ChatMessage(System.currentTimeMillis().toString(), "You", cmd, System.currentTimeMillis()))

                scope.launch {
                    val res = agent.processCommand(cmd, UltronPrefs.getSoulMode(this@HackerPopupActivity), memories)
                    replyText = res.text
                    logs.add(res.logLine)
                    msgs.add(ChatMessage((System.currentTimeMillis() + 1).toString(), "Ultron", res.text, System.currentTimeMillis()))
                    UltronPrefs.saveMessages(this@HackerPopupActivity, msgs)
                    res.savedMemory?.let {
                        UltronPrefs.saveMemories(this@HackerPopupActivity, memories + it)
                    }
                    orbState = UltronOrbView.State.SPEAKING
                    tts?.speak(res.text, TextToSpeech.QUEUE_FLUSH, null, "ultron_popup")
                }
            }

            fun startListening() {
                if (ContextCompat.checkSelfPermission(this@HackerPopupActivity, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    replyText = "Grant Microphone permission in Settings."
                    logs.add("[ERR] RECORD_AUDIO missing")
                    return
                }
                if (!SpeechRecognizer.isRecognitionAvailable(this@HackerPopupActivity)) {
                    replyText = "Speech recognizer unavailable on this device."
                    logs.add("[ERR] SpeechRecognizer unavailable")
                    return
                }
                speechRecognizer?.destroy()
                speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this@HackerPopupActivity).apply {
                    setRecognitionListener(object : RecognitionListener {
                        override fun onReadyForSpeech(params: Bundle?) {
                            orbState = UltronOrbView.State.LISTENING
                            logs.add("[MIC] LISTENING...")
                        }
                        override fun onBeginningOfSpeech() {}
                        override fun onRmsChanged(rmsdB: Float) {}
                        override fun onBufferReceived(buffer: ByteArray?) {}
                        override fun onEndOfSpeech() {
                            orbState = UltronOrbView.State.THINKING
                        }
                        override fun onError(error: Int) {
                            orbState = UltronOrbView.State.STANDBY
                            logs.add("[MIC] Retry needed (code $error)")
                        }
                        override fun onResults(results: Bundle?) {
                            val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                            if (!spoken.isNullOrBlank()) {
                                runCommand(spoken)
                            } else {
                                orbState = UltronOrbView.State.STANDBY
                            }
                        }
                        override fun onPartialResults(partialResults: Bundle?) {
                            val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                            if (!partial.isNullOrBlank()) transcript = partial
                        }
                        override fun onEvent(eventType: Int, params: Bundle?) {}
                    })
                }
                val recIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, UltronPrefs.getLanguageTag(this@HackerPopupActivity).let { if (it == "auto") Locale.getDefault().toLanguageTag() else it })
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    if (UltronPrefs.isOfflineOnly(this@HackerPopupActivity) || !agent.isOnline()) {
                        putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                    }
                }
                speechRecognizer?.startListening(recIntent)
            }
            var isUnlocked by remember { mutableStateOf(!(UltronVoiceLock.isEnabled(this@HackerPopupActivity) && UltronVoiceLock.hasVoiceprint(this@HackerPopupActivity))) }
            var isVerifying by remember { mutableStateOf(false) }
            fun verifyVoice() { if (ContextCompat.checkSelfPermission(this@HackerPopupActivity, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { replyText = "Grant Microphone permission in Settings."; logs.add("[LOCK] RECORD_AUDIO missing"); return }; isVerifying = true; orbState = UltronOrbView.State.THINKING; replyText = "Speak for 2 seconds to verify your voice..."; logs.add("[LOCK] Sampling voiceprint..."); scope.launch { val (matched, score) = UltronVoiceLock.verify(this@HackerPopupActivity); isVerifying = false; val pct = (score * 100).toInt(); if (matched) { isUnlocked = true; logs.add("[LOCK] VERIFIED ($pct%) - UNLOCKED"); replyText = "Voice verified. Listening..."; startListening() } else { orbState = UltronOrbView.State.STANDBY; logs.add("[LOCK] MISMATCH ($pct%) - ACCESS DENIED"); replyText = "Voice did not match ($pct%). Tap VERIFY VOICE to retry." } } }
            LaunchedEffect(Unit) {
                if (!isUnlocked) { verifyVoice() } else if (initialPrompt.isNotBlank() && !initialPrompt.equals("ultron", ignoreCase = true)) {
                    runCommand(initialPrompt)
                } else {
                    startListening()
                }
            }

            val green = Color(0xFF00FF66)
            val cyan = Color(0xFF28E6FF)
            val bg = Color(0xE8020705)

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(bg)
                    .padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(0.86f),
                    shape = RoundedCornerShape(18.dp),
                    color = Color(0xFF040D0A),
                    border = BorderStroke(1.5.dp, green)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = "ULTRON // LIVE HUD",
                                    color = green,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 16.sp
                                )
                                Text(
                                    text = if (agent.isOnline() && !UltronPrefs.isOfflineOnly(this@HackerPopupActivity)) "STATUS: ONLINE+OFFLINE" else "STATUS: OFFLINE CORE",
                                    color = cyan,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp
                                )
                            }
                            Text(
                                text = "[ X ]",
                                color = Color(0xFFFF4D6D),
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .border(1.dp, Color(0xFFFF4D6D), RoundedCornerShape(6.dp))
                                    .clickable { finish() }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(190.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            AndroidView(
                                factory = { ctx -> UltronOrbView(ctx) },
                                update = { view -> view.state = orbState },
                                modifier = Modifier
                                    .size(180.dp)
                                    .clickable { if (isUnlocked) startListening() else verifyVoice() }
                            )
                        }

                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = Color(0xFF071612),
                            border = BorderStroke(1.dp, cyan.copy(alpha = 0.6f)),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text("INPUT > $transcript", color = cyan, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                                Spacer(modifier = Modifier.height(6.dp))
                                Text("ULTRON > $replyText", color = green, fontFamily = FontFamily.Monospace, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            }
                        }

                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .padding(vertical = 10.dp)
                                .background(Color(0xFF020806), RoundedCornerShape(8.dp))
                                .border(1.dp, green.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                                .padding(8.dp)
                        ) {
                            items(logs.takeLast(12)) { line ->
                                Text(line, color = green.copy(alpha = 0.85f), fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = { if (isUnlocked) startListening() else verifyVoice() },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = green, contentColor = Color.Black)
                            ) {
                                Text(if (isUnlocked) "LISTEN NOW" else "VERIFY VOICE", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(
                                onClick = { finish() },
                                modifier = Modifier.weight(1f),
                                border = BorderStroke(1.dp, cyan)
                            ) {
                                Text("HIDE HUD", color = cyan, fontFamily = FontFamily.Monospace)
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val target = UltronPrefs.getLocale(this)
            val res = tts?.setLanguage(target)
            if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) tts?.language = Locale.US
        }
    }

    override fun onDestroy() {
        speechRecognizer?.destroy()
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }
}
