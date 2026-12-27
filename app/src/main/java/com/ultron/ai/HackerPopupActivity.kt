package com.ultron.ai

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.random.Random

class HackerPopupActivity : ComponentActivity(), TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private lateinit var agent: UltronAgentEngine
    private var isPopupActive = false
    private var restartListeningAction: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        agent = UltronAgentEngine(this)
        tts = TextToSpeech(this, this)

        val initialPrompt = intent?.getStringExtra(UltronWakeService.EXTRA_WAKE_PROMPT).orEmpty()

        setContent {
            val scope = rememberCoroutineScope()
            var orbState by remember { mutableStateOf(UltronOrbView.State.STANDBY) }; var currentEmotion by remember { mutableStateOf(SoulEmotion.CARING) }; var showAvatar by remember { mutableStateOf(true) }
            var transcript by remember { mutableStateOf(if (initialPrompt.isNotBlank()) initialPrompt else "awaiting_voice_stream...") }
            var replyText by remember { mutableStateOf("ROOT ACCESS GRANTED // SPEAK COMMAND") }
            var micLevel by remember { mutableFloatStateOf(0.15f) }
            var cursorOn by remember { mutableStateOf(true) }
            var isUnlocked by remember {
                mutableStateOf(true)
            }
            var isVerifying by remember { mutableStateOf(false) }
            var isMicActive by remember { mutableStateOf(false) }

            val modeLabel = remember {
                val offlineOnly = UltronPrefs.isOfflineOnly(this@HackerPopupActivity)
                val hasKey = UltronPrefs.getApiKey(this@HackerPopupActivity).isNotBlank()
                when {
                    offlineOnly || !agent.isOnline() -> "OFFLINE // LOCAL CORE"
                    hasKey -> "ONLINE // GEMINI AI"
                    else -> "ONLINE // WEB ENGINE"
                }
            }

            fun stamp(msg: String): String {
                val t = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
                return "[$t] $msg"
            }

            val logs = remember {
                mutableStateListOf(
                    stamp("[BOOT] ULTRON@ROOT NEURAL HUD v2.0"),
                    stamp("[NET ] $modeLabel"),
                    stamp("[AUTH] ${if (isUnlocked) "BIOMETRIC BYPASS / OPEN" else "VOICE LOCK ACTIVE"}")
                )
            }

            LaunchedEffect(Unit) {
                while (true) {
                    delay(480L)
                    cursorOn = !cursorOn
                }
            }

            fun runCommand(cmd: String) {
                if (cmd.isBlank() || !isUnlocked) return
                transcript = cmd
                orbState = UltronOrbView.State.THINKING
                logs.add(stamp("[CMD ] > $cmd"))
                val memories = UltronPrefs.loadMemories(this@HackerPopupActivity)
                val msgs = UltronPrefs.loadMessages(this@HackerPopupActivity).toMutableList()
                msgs.add(ChatMessage(System.currentTimeMillis().toString(), "You", cmd, System.currentTimeMillis()))

                scope.launch {
                    val res = agent.processCommand(cmd, UltronPrefs.getSoulMode(this@HackerPopupActivity), memories)
                    replyText = res.text; currentEmotion = res.emotion
                    logs.add(stamp(res.logLine))
                    msgs.add(ChatMessage((System.currentTimeMillis() + 1).toString(), "Ultron", res.text, System.currentTimeMillis()))
                    UltronPrefs.saveMessages(this@HackerPopupActivity, msgs)
                    res.savedMemory?.let {
                        UltronPrefs.saveMemories(this@HackerPopupActivity, memories + it)
                    }
                    orbState = UltronOrbView.State.SPEAKING
                    tts?.speak(res.speakText, TextToSpeech.QUEUE_FLUSH, null, "ultron_popup")
                }
            }

            fun startListening() {
                if (!isUnlocked) return
                if (ContextCompat.checkSelfPermission(this@HackerPopupActivity, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    replyText = "ERR: RECORD_AUDIO permission required in Settings."
                    logs.add(stamp("[ERR ] MIC_ACCESS_DENIED"))
                    return
                }
                if (!SpeechRecognizer.isRecognitionAvailable(this@HackerPopupActivity)) {
                    replyText = "ERR: SpeechRecognizer unavailable."
                    logs.add(stamp("[ERR ] STT_ENGINE_MISSING"))
                    return
                }
                speechRecognizer?.destroy()
                speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this@HackerPopupActivity).apply {
                    setRecognitionListener(object : RecognitionListener {
                        override fun onReadyForSpeech(params: Bundle?) {
                            orbState = UltronOrbView.State.LISTENING
                            logs.add(stamp("[MIC ] STREAM_OPEN :: LISTENING"))
                        }
                        override fun onBeginningOfSpeech() {}
                        override fun onRmsChanged(rmsdB: Float) {
                            micLevel = ((rmsdB + 2f) / 12f).coerceIn(0.08f, 1.0f)
                        }
                        override fun onBufferReceived(buffer: ByteArray?) {}
                        override fun onEndOfSpeech() {
                            orbState = UltronOrbView.State.THINKING
                            micLevel = 0.18f
                        }
                        override fun onError(error: Int) {
                            micLevel = 0.12f
if (!isMicActive) return
                            if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                                orbState = UltronOrbView.State.STANDBY
                                logs.add(stamp("[MIC ] Sun nahi paya — dubara bolein"))
                                if (isPopupActive && isMicActive) {
                                    scope.launch {
                                        delay(800L)
                                        if (isPopupActive && isMicActive) startListening()
                                    }
                                }
                            } else if (error == 11 || error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || error == SpeechRecognizer.ERROR_CLIENT) { orbState = UltronOrbView.State.STANDBY; speechRecognizer?.destroy(); speechRecognizer = null; logs.add(stamp("[MIC ] Reconnecting speech service (code=$error)...")); if (isPopupActive && isMicActive) { scope.launch { delay(1500L); if (isPopupActive && isMicActive) startListening() } } } else {
                                orbState = UltronOrbView.State.STANDBY
                                if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                                    isMicActive = false
                                }
                                logs.add(stamp("[MIC ] RETRY_SIGNAL (code=$error)"))
                            }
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
                val langTag = UltronPrefs.getLanguageTag(this@HackerPopupActivity)
                val recIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (langTag == "auto") Locale.getDefault().toLanguageTag() else langTag)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                }
                speechRecognizer?.startListening(recIntent)
            }

            fun stopListeningByUser() {
                isMicActive = false
                speechRecognizer?.stopListening()
                speechRecognizer?.cancel()
                orbState = UltronOrbView.State.STANDBY
                logs.add(stamp("[MIC ] STOPPED BY USER"))
            }

            fun toggleMic() {
                if (isMicActive) {
                    stopListeningByUser()
                } else {
                    isMicActive = true
                    startListening()
                }
            }

            fun verifyVoice() {
                if (ContextCompat.checkSelfPermission(this@HackerPopupActivity, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    replyText = "Grant Microphone permission in Settings."
                    logs.add(stamp("[LOCK] RECORD_AUDIO missing"))
                    return
                }
                isVerifying = true
                orbState = UltronOrbView.State.THINKING
                replyText = "SPEAK 2 SECONDS TO VERIFY VOICEPRINT..."
                logs.add(stamp("[LOCK] SAMPLING VOICE VECTOR..."))
                scope.launch {
                    val (matched, score) = UltronVoiceLock.verify(this@HackerPopupActivity)
                    isVerifying = false
                    val pct = (score * 100).toInt()
                    if (matched) {
                        isUnlocked = true
                        logs.add(stamp("[LOCK] MATCH=${pct}% :: ACCESS GRANTED"))
                        replyText = "IDENTITY VERIFIED. LISTENING..."
                        startListening()
                    } else {
                        orbState = UltronOrbView.State.STANDBY
                        logs.add(stamp("[LOCK] MATCH=${pct}% :: ACCESS DENIED"))
                        replyText = "VOICE MISMATCH ($pct%). TAP VERIFY TO RETRY."
                    }
                }
            }

            LaunchedEffect(Unit) {
                restartListeningAction = { if (isPopupActive && isMicActive) startListening() }
                if (!isUnlocked) {
                    verifyVoice()
                } else if (initialPrompt.isNotBlank() && !initialPrompt.equals("ultron", ignoreCase = true)) {
                    runCommand(initialPrompt)
                } else {
                    val hasMicPerm = ContextCompat.checkSelfPermission(
                        this@HackerPopupActivity,
                        Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED
                    if (hasMicPerm) {
                        isMicActive = true
                        delay(400L)
                        if (isPopupActive && isMicActive) startListening()
                    } else {
                        isMicActive = false
                        replyText = "Mic permission required. Please allow Microphone permission in Settings."
                        logs.add(stamp("[MIC ] Settings mein Mic permission allow karein"))
                    }
                }
            }

            val matrixGreen = Color(0xFF00FF41)
            val darkGreen = Color(0xFF003B14)
            val cyan = Color(0xFF00F0FF)
            val alertRed = Color(0xFFFF3355)

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xF5010502))
            ) {
                // Full-screen animated Matrix falling code rain background
                MatrixRainBackground(color = matrixGreen)

                // Subtle CRT scanline overlay
                Canvas(modifier = Modifier.fillMaxSize()) {
                    var y = 0f
                    while (y < size.height) {
                        drawLine(
                            color = Color.Black.copy(alpha = 0.28f),
                            start = Offset(0f, y),
                            end = Offset(size.width, y),
                            strokeWidth = 2f
                        )
                        y += 6f
                    }
                }

                // Foreground Hacker Terminal HUD
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding().navigationBarsPadding().padding(14.dp)
                        .border(1.5.dp, matrixGreen.copy(alpha = 0.85f), RoundedCornerShape(8.dp))
                        .background(Color(0xB8020A04), RoundedCornerShape(8.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    // Terminal Title Bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, matrixGreen.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
                            .background(darkGreen.copy(alpha = 0.55f))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "┌─[ ULTRON@ROOT://LIVE-HUD ]",
                                color = matrixGreen,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                            Text(
                                text = "└─$modeLabel",
                                color = cyan,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { Text(text = if (showAvatar) "[ORB]" else "[FACE]", color = cyan, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 11.sp, modifier = Modifier.border(1.dp, cyan, RoundedCornerShape(4.dp)).clickable { showAvatar = !showAvatar }.padding(horizontal = 7.dp, vertical = 4.dp)); Text(text = "[EXIT]",
                            color = alertRed,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            modifier = Modifier
                                .border(1.dp, alertRed, RoundedCornerShape(4.dp))
                                .clickable { finish() }
                                .padding(horizontal = 8.dp, vertical = 4.dp)) }
                    }

                    // Orb + Live Audio Equalizer Waveform
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        if (showAvatar) { UltronAvatarView(state = orbState, emotion = currentEmotion, micLevel = micLevel, modifier = Modifier.size(185.dp).clickable { if (!isUnlocked) verifyVoice() else toggleMic() }) } else { AndroidView(
                            factory = { ctx -> UltronOrbView(ctx) },
                            update = { view -> view.state = orbState },
                            modifier = Modifier
                                .size(148.dp)
                                .clickable { if (!isUnlocked) verifyVoice() else toggleMic() }
                        )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        HackerWaveformBars(
                            level = if (orbState == UltronOrbView.State.LISTENING || orbState == UltronOrbView.State.SPEAKING) micLevel else 0.14f,
                            color = if (orbState == UltronOrbView.State.LISTENING) alertRed else matrixGreen
                        )
                    }

                    // Live Prompt / Output Terminal Panel
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = Color(0xCC031107),
                        border = BorderStroke(1.dp, matrixGreen.copy(alpha = 0.7f)),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(
                                text = "root@user:~$ $transcript${if (cursorOn) "█" else " "}",
                                color = cyan,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                maxLines = 2
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "ultron@core:> $replyText",
                                color = matrixGreen,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    // Scrolling System Log Console
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(vertical = 8.dp)
                            .background(Color(0xD9010703), RoundedCornerShape(6.dp))
                            .border(1.dp, matrixGreen.copy(alpha = 0.4f), RoundedCornerShape(6.dp))
                            .padding(8.dp)
                    ) {
                        items(logs.takeLast(14)) { line ->
                            Text(
                                text = line,
                                color = matrixGreen.copy(alpha = 0.9f),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp
                            )
                        }
                    }

                    // Bottom Action Bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { if (!isUnlocked) verifyVoice() else toggleMic() },
                            enabled = !isVerifying,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(4.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = if (isMicActive) alertRed else matrixGreen, contentColor = if (isMicActive) Color.White else Color.Black)
                        ) {
                            Text(
                                text = if (!isUnlocked) "VERIFY VOICE" else if (isMicActive) "MIC OFF" else "MIC ON",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        OutlinedButton(
                            onClick = { finish() },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(4.dp),
                            border = BorderStroke(1.dp, cyan)
                        ) {
                            Text(
                                text = "TERMINATE",
                                color = cyan,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            UltronVoiceHelper.configureNaturalVoice(this, tts)
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) {
                    if (utteranceId == "ultron_popup" && isPopupActive) {
                        window.decorView.postDelayed({
                            if (isPopupActive) restartListeningAction?.invoke()
                        }, 600L)
                    }
                }
                override fun onError(utteranceId: String?) {
                    if (utteranceId == "ultron_popup" && isPopupActive) {
                        window.decorView.postDelayed({
                            if (isPopupActive) restartListeningAction?.invoke()
                        }, 600L)
                    }
                }
            })
        }
    }
    override fun onResume() {
        super.onResume()
        isPopupActive = true
        if (UltronPrefs.isWakeEnabled(this)) {
            startService(Intent(this, UltronWakeService::class.java).apply {
                action = UltronWakeService.ACTION_PAUSE
            })
        }
    }

    override fun onPause() {
        isPopupActive = false
        if (UltronPrefs.isWakeEnabled(this)) {
            startService(Intent(this, UltronWakeService::class.java).apply {
                action = UltronWakeService.ACTION_RESUME
            })
        }
        super.onPause()
    }

    override fun onDestroy() {
        isPopupActive = false
        speechRecognizer?.destroy()
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }
}

@Composable
private fun MatrixRainBackground(color: Color) {
    val glyphs = "01アイウエオカキクケコサシスセソタチツテト#$%&*+<>/"
    val columns = 24
    val drops = remember { MutableList(columns) { Random.nextInt(0, 40) } }
    var tick by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(75L)
            for (i in drops.indices) {
                drops[i] = (drops[i] + 1) % 44
                if (Random.nextFloat() < 0.06f) drops[i] = 0
            }
            tick++
        }
    }

    Canvas(modifier = Modifier.fillMaxSize()) {
        val currentTick = tick // trigger redraw
        val colW = size.width / columns
        val rowH = 38f
        val paint = android.graphics.Paint().apply {
            isAntiAlias = true
            textSize = 26f
            typeface = android.graphics.Typeface.MONOSPACE
        }
        drawIntoCanvas { canvas ->
            for (c in 0 until columns) {
                val head = drops[c]
                for (trail in 0 until 8) {
                    val row = head - trail
                    if (row < 0) continue
                    val y = row * rowH
                    if (y > size.height) continue
                    val ch = glyphs[abs(c * 31 + row * 17 + currentTick) % glyphs.length].toString()
                    val alpha = if (trail == 0) 220 else (170 - trail * 20).coerceAtLeast(15)
                    paint.color = android.graphics.Color.argb(
                        alpha,
                        (color.red * 255).toInt(),
                        (color.green * 255).toInt(),
                        (color.blue * 255).toInt()
                    )
                    canvas.nativeCanvas.drawText(ch, c * colW + 4f, y, paint)
                }
            }
        }
    }
}

@Composable
private fun HackerWaveformBars(level: Float, color: Color) {
    val bars = 18
    var phase by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(90L)
            phase++
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth(0.8f)
            .height(26.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (i in 0 until bars) {
            val wave = ((sinLike(i + phase) * level) * 22f + 4f).coerceIn(4f, 24f)
            Box(
                modifier = Modifier
                    .width(5.dp)
                    .height(wave.dp)
                    .background(color.copy(alpha = 0.85f), RoundedCornerShape(2.dp))
            )
        }
    }
}

private fun sinLike(x: Int): Float {
    val v = kotlin.math.sin(x * 0.8).toFloat()
    return abs(v)
}
