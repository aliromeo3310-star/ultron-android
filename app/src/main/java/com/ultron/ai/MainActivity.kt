package com.ultron.ai

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import java.util.Locale

class MainActivity : ComponentActivity(), TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = null
    private lateinit var agent: UltronAgentEngine

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        agent = UltronAgentEngine(this)
        tts = TextToSpeech(this, this)

        setContent {
            val scope = rememberCoroutineScope()
            var activeScreen by remember { mutableStateOf("Home") }
            var soulMode by remember { mutableStateOf(UltronPrefs.getSoulMode(this)) }
            var memories by remember { mutableStateOf(UltronPrefs.loadMemories(this)) }
            var messages by remember { mutableStateOf(UltronPrefs.loadMessages(this)) }
            var wakeEnabled by remember { mutableStateOf(UltronPrefs.isWakeEnabled(this)) }
            var offlineOnly by remember { mutableStateOf(UltronPrefs.isOfflineOnly(this)) }
            var apiKey by remember { mutableStateOf(UltronPrefs.getApiKey(this)) }
            var voiceStatusText by remember { mutableStateOf("Voice engine ready") }
            var isListening by remember { mutableStateOf(false) }
            var voiceLang by remember { mutableStateOf(UltronPrefs.getLanguageTag(this)) }
            var selectedVoiceId by remember { mutableStateOf(UltronVoiceHelper.getSelectedVoiceId(this)) }
            var availableVoices by remember { mutableStateOf(UltronVoiceHelper.listUrduVoices(tts)) }
            var voiceLockEnabled by remember { mutableStateOf(UltronVoiceLock.isEnabled(this)) }
            var hasVoiceprint by remember { mutableStateOf(UltronVoiceLock.hasVoiceprint(this)) }
            var voiceLockStatus by remember {
                mutableStateOf(if (UltronVoiceLock.hasVoiceprint(this)) "Voiceprint enrolled" else "Not enrolled yet")
            }
            val permissionLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestMultiplePermissions()
            ) { result ->
                val micOk = result[Manifest.permission.RECORD_AUDIO] == true
                voiceStatusText = if (micOk) "Mic permission granted" else "Mic permission needed"
            }

            fun requestNeededPermissions() {
                val perms = mutableListOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    perms.add(Manifest.permission.POST_NOTIFICATIONS)
                }
                permissionLauncher.launch(perms.toTypedArray())
            }

            fun openHackerPopup() {
                isListening = true
                voiceStatusText = "Live HUD active"
                startActivity(Intent(this@MainActivity, HackerPopupActivity::class.java))
            }

            fun toggleWakeService(enable: Boolean) {
                if (enable && ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    requestNeededPermissions()
                    voiceStatusText = "Grant Mic first, then turn ON Wake Service"
                    return
                }
                wakeEnabled = enable
                UltronPrefs.setWakeEnabled(this@MainActivity, enable)
                val svc = Intent(this@MainActivity, UltronWakeService::class.java).apply {
                    action = if (enable) UltronWakeService.ACTION_START else UltronWakeService.ACTION_STOP
                }
                if (enable) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        startForegroundService(svc)
                    } else {
                        startService(svc)
                    }
                    voiceStatusText = "Listening for \"Ultron\"..."
                } else {
                    startService(svc)
                    voiceStatusText = "Wake service paused"
                }
            }

            fun sendPrompt(text: String) {
                val clean = text.trim()
                if (clean.isEmpty()) return
                val updatedWithUser = messages + ChatMessage(System.currentTimeMillis().toString(), "You", clean, System.currentTimeMillis())
                messages = updatedWithUser
                UltronPrefs.saveMessages(this@MainActivity, updatedWithUser)
                voiceStatusText = "Processing..."

                scope.launch {
                    val res = agent.processCommand(clean, soulMode, memories)
                    val updatedAll = updatedWithUser + ChatMessage((System.currentTimeMillis() + 1).toString(), "Ultron", res.text, System.currentTimeMillis())
                    messages = updatedAll
                    UltronPrefs.saveMessages(this@MainActivity, updatedAll)
                    res.savedMemory?.let {
                        val nextMem = memories + it
                        memories = nextMem
                        UltronPrefs.saveMemories(this@MainActivity, nextMem)
                    }
                    voiceStatusText = res.logLine
                    tts?.speak(res.speakText, TextToSpeech.QUEUE_FLUSH, null, "ultron_main")
                }
            }

            val briefItems = remember(messages, memories, wakeEnabled, apiKey) {
                listOf(
                    "Mode: ${if (apiKey.isNotBlank()) "ONLINE // GEMINI" else "ONLINE // WEB"}",
                    "Wake: ${if (wakeEnabled) "ON" else "OFF"} | Mem: ${memories.size}"
                )
            }

            MaterialTheme(colorScheme = darkColorScheme()) {
                when (activeScreen) {
                    "Home" -> {
                        UltronDashboardScreen(
                            isListening = isListening || wakeEnabled,
                            voiceStatusText = voiceStatusText,
                            briefItems = briefItems,
                            onBackClick = { finish() },
                            onMemoryClick = { activeScreen = "Memory" },
                            onChatClick = { activeScreen = "Chat" },
                            onSoulClick = { activeScreen = "Soul" },
                            onSettingsClick = { activeScreen = "Settings" },
                            onVoiceClick = { openHackerPopup() },
                            onHistoryClick = { activeScreen = "History" },
                            onHomeClick = { activeScreen = "Home" }
                        )
                    }
                    "Memory" -> {
                        MemoryScreen(
                            memories = memories,
                            onAdd = { title, content ->
                                val next = memories + MemoryItem(System.currentTimeMillis().toString(), title, content, System.currentTimeMillis())
                                memories = next
                                UltronPrefs.saveMemories(this@MainActivity, next)
                                voiceStatusText = "Memory saved"
                            },
                            onDelete = { item ->
                                val next = memories.filterNot { it.id == item.id }
                                memories = next
                                UltronPrefs.saveMemories(this@MainActivity, next)
                            },
                            onBack = { activeScreen = "Home" }
                        )
                    }
                    "Chat" -> {
                        ChatScreen(
                            messages = messages,
                            onSend = { sendPrompt(it) },
                            onOpenVoiceHud = { openHackerPopup() },
                            onBack = { activeScreen = "Home" }
                        )
                    }
                    "Soul" -> {
                        SoulScreen(
                            currentMode = soulMode,
                            onSelect = { mode ->
                                soulMode = mode
                                UltronPrefs.setSoulMode(this@MainActivity, mode)
                                voiceStatusText = "Soul set to ${mode.label}"
                            },
                            onBack = { activeScreen = "Home" }
                        )
                    }
                    "History" -> {
                        HistoryScreen(
                            messages = messages,
                            onClear = {
                                messages = emptyList()
                                UltronPrefs.saveMessages(this@MainActivity, emptyList())
                                voiceStatusText = "History cleared"
                            },
                            onBack = { activeScreen = "Home" }
                        )
                    }
                    "Settings" -> {
                        SettingsScreen(
                            wakeEnabled = wakeEnabled,
                            offlineOnly = offlineOnly,
                            apiKey = apiKey, 
                           voiceLang = voiceLang,
                           voiceLockEnabled = voiceLockEnabled,
                           hasVoiceprint = hasVoiceprint,
                           voiceLockStatus = voiceLockStatus,
                           onSelectLang = { tag -> UltronPrefs.setLanguageTag(this@MainActivity, tag); voiceLang = tag; tts?.setLanguage(UltronPrefs.getLocale(this@MainActivity)) },
                            onEnrollVoice = { if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { requestNeededPermissions() } else { scope.launch { val (_, msg) = UltronVoiceLock.enroll(this@MainActivity); hasVoiceprint = UltronVoiceLock.hasVoiceprint(this@MainActivity); voiceLockStatus = msg; voiceStatusText = msg } } },
                            onToggleVoiceLock = { enabled -> if (hasVoiceprint) { UltronVoiceLock.setEnabled(this@MainActivity, enabled); voiceLockEnabled = enabled } },
                            onClearVoiceprint = { UltronVoiceLock.clearVoiceprint(this@MainActivity); hasVoiceprint = false; voiceLockEnabled = false; voiceLockStatus = "Voiceprint cleared" },
                            onToggleWake = { toggleWakeService(it) },
                            onToggleOffline = {
                                offlineOnly = it
                                UltronPrefs.setOfflineOnly(this@MainActivity, it)
                                voiceStatusText = if (it) "Offline mode ON" else "Online+Offline mode ON"
                            },
                            onSaveApiKey = {
                                apiKey = it
                                UltronPrefs.setApiKey(this@MainActivity, it)
                                voiceStatusText = if (it.isBlank()) "API key cleared" else "Online AI key saved"
                            },
                            onRequestPermissions = { requestNeededPermissions() },
                            onOpenOverlayPermission = {
                                val intent = Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:$packageName")
                                )
                                startActivity(intent)
                            },
                            onTestVoice = {
                                tts?.speak("Ultron AI online and ready for your command.", TextToSpeech.QUEUE_FLUSH, null, "ultron_test")
                            },
                            selectedVoiceId = selectedVoiceId,
                            availableVoices = availableVoices,
                            onSelectVoice = { option ->
                                UltronVoiceHelper.setSelectedVoiceId(this@MainActivity, option.id)
                                selectedVoiceId = option.id
                                UltronVoiceHelper.configureNaturalVoice(this@MainActivity, tts)
                                tts?.speak("السلام علیکم! میں آپ کا الٹرون ہوں۔ بتائیں آج آپ کی کیا مدد کروں؟", TextToSpeech.QUEUE_FLUSH, null, "ultron_voice_preview")
                            },
                            onRefreshVoices = {
                                availableVoices = UltronVoiceHelper.listUrduVoices(tts)
                            },
                            onOpenTtsSettings = {
                                startActivity(Intent("com.android.settings.TTS_SETTINGS"))
                            },
                            onLaunchHud = { openHackerPopup() },
                            onBack = { activeScreen = "Home" }
                        )
                    }
                    else -> {
                        activeScreen = "Home"
                    }
                }
            }
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            UltronVoiceHelper.configureNaturalVoice(this, tts)
        }
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }
}

@Composable
fun UltronDashboardScreen(
    isListening: Boolean,
    voiceStatusText: String = "Voice engine optimized",
    briefItems: List<String> = listOf(
        "Neuralink: First human patient",
        "Global market shift towards"
    ),
    onBackClick: () -> Unit,
    onMemoryClick: () -> Unit,
    onChatClick: () -> Unit,
    onSoulClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onVoiceClick: () -> Unit,
    onHistoryClick: () -> Unit,
    onHomeClick: () -> Unit
) {
    val bgBrush = Brush.verticalGradient(
        colors = listOf(Color(0xFF050B11), Color(0xFF07131C), Color(0xFF04080D))
    )
    val cyanNeon = Color(0xFF28E6FF)

    Scaffold(
        containerColor = Color.Transparent,
        bottomBar = {
            UltronBottomBar(
                selectedTab = 0,
                onHomeClick = onHomeClick,
                onChatClick = onChatClick,
                onVoiceClick = onVoiceClick,
                onHistoryClick = onHistoryClick,
                onSettingsClick = onSettingsClick
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(bgBrush)
                .padding(innerPadding)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBackClick,
                    modifier = Modifier
                        .size(46.dp)
                        .border(1.dp, cyanNeon.copy(alpha = 0.45f), CircleShape)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = cyanNeon
                    )
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "ULTRON AI",
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.2.sp
                    )
                    Text(
                        text = if (isListening) "Listening..." else "Personal AI Agent",
                        color = cyanNeon.copy(alpha = 0.85f),
                        fontSize = 12.sp
                    )
                }

                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF0A2430))
                        .border(1.5.dp, cyanNeon, RoundedCornerShape(12.dp))
                        .clickable { onVoiceClick() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.GraphicEq,
                        contentDescription = "Mic",
                        tint = cyanNeon
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1.15f),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    NeonPillButton("MEMORY", Icons.Default.Memory, Color(0xFF2AA7FF), onMemoryClick)
                    NeonPillButton("CHAT", Icons.AutoMirrored.Filled.Chat, Color(0xFFFFA726), onChatClick)
                    NeonPillButton("SOUL", Icons.Default.AutoAwesome, Color(0xFFB36CFF), onSoulClick)
                    NeonPillButton("SETTINGS", Icons.Default.Settings, Color(0xFF39E58C), onSettingsClick)
                }

                Spacer(modifier = Modifier.width(12.dp))

                Box(
                    modifier = Modifier
                        .weight(0.85f)
                        .aspectRatio(1f)
                        .shadow(28.dp, CircleShape, ambientColor = cyanNeon, spotColor = cyanNeon)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                colors = listOf(
                                    Color.White,
                                    cyanNeon,
                                    Color(0xFF0B4F6C),
                                    Color(0xFF06131C)
                                )
                            )
                        )
                        .border(2.dp, cyanNeon.copy(alpha = 0.7f), CircleShape)
                        .clickable { onVoiceClick() },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "LIVE",
                        color = Color(0xFF031018),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                Column(modifier = Modifier.weight(1.15f)) {
                    Text(
                        text = "INTELLIGENCE BRIEF",
                        color = cyanNeon,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    briefItems.take(2).forEach { line ->
                        Row(
                            modifier = Modifier.padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(14.dp)
                                    .background(cyanNeon)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(line, color = Color(0xFFDCEBF2), fontSize = 12.sp, maxLines = 1)
                        }
                    }
                    Text(
                        text = "TAP ORB FOR HUD",
                        color = cyanNeon,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .padding(top = 4.dp)
                            .clickable { onVoiceClick() }
                    )
                }

                Surface(
                    modifier = Modifier.weight(0.95f),
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xFF0B1822),
                    border = BorderStroke(1.dp, cyanNeon.copy(alpha = 0.35f))
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("SYSTEM LOG", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            Text(
                                text = if (isListening) "Listening" else "Running",
                                color = cyanNeon,
                                fontSize = 11.sp
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { if (isListening) 0.9f else 0.72f },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = cyanNeon,
                            trackColor = Color(0xFF173142)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("• $voiceStatusText", color = Color(0xFFB7D3E0), fontSize = 11.sp, maxLines = 2)
                    }
                }
            }
        }
    }
}

@Composable
private fun ScreenHeader(title: String, onBack: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color(0xFF28E6FF))
        }
        Spacer(modifier = Modifier.width(6.dp))
        Text(title, color = Color(0xFF28E6FF), fontSize = 20.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun MemoryScreen(
    memories: List<MemoryItem>,
    onAdd: (String, String) -> Unit,
    onDelete: (MemoryItem) -> Unit,
    onBack: () -> Unit
) {
    var title by remember { mutableStateOf("") }
    var content by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF050B11))
            .padding(16.dp)
    ) {
        ScreenHeader("MEMORY VAULT", onBack)
        OutlinedTextField(
            value = title,
            onValueChange = { title = it },
            label = { Text("Title") },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
            value = content,
            onValueChange = { content = it },
            label = { Text("What should Ultron remember?") },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(8.dp))
        Button(
            onClick = {
                if (content.isNotBlank()) {
                    onAdd(title.ifBlank { content.take(24) }, content.trim())
                    title = ""
                    content = ""
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Save Memory")
        }
        Spacer(modifier = Modifier.height(12.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(memories.reversed(), key = { it.id }) { item ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF0C1A24))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.title, color = Color(0xFF28E6FF), fontWeight = FontWeight.Bold)
                            Text(item.content, color = Color.White, fontSize = 13.sp)
                        }
                        IconButton(onClick = { onDelete(item) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete", tint = Color(0xFFFF5C7A))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatScreen(
    messages: List<ChatMessage>,
    onSend: (String) -> Unit,
    onOpenVoiceHud: () -> Unit,
    onBack: () -> Unit
) {
    var input by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF050B11))
            .padding(16.dp)
    ) {
        ScreenHeader("ULTRON CHAT", onBack)
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(messages, key = { it.id }) { msg ->
                val isUser = msg.sender == "You"
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isUser) Color(0xFF102A3A) else Color(0xFF091B14)
                    )
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            msg.sender,
                            color = if (isUser) Color(0xFF28E6FF) else Color(0xFF00FF66),
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                        Text(msg.text, color = Color.White, fontSize = 14.sp)
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text("Ask or say: open youtube, battery...") },
                modifier = Modifier.weight(1f),
                singleLine = true
            )
            IconButton(onClick = onOpenVoiceHud) {
                Icon(Icons.Default.Mic, contentDescription = "Voice HUD", tint = Color(0xFF00FF66))
            }
            Button(onClick = {
                if (input.isNotBlank()) {
                    onSend(input)
                    input = ""
                }
            }) {
                Text("Send")
            }
        }
    }
}

@Composable
private fun SoulScreen(
    currentMode: SoulMode,
    onSelect: (SoulMode) -> Unit,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF050B11))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ScreenHeader("SOUL MODE", onBack)
        Text("Choose Ultron's personality and response style:", color = Color(0xFFB7D3E0))
        SoulMode.values().forEach { mode ->
            val selected = mode == currentMode
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelect(mode) },
                shape = RoundedCornerShape(14.dp),
                color = if (selected) Color(0xFF1A2842) else Color(0xFF0B1520),
                border = BorderStroke(1.5.dp, if (selected) Color(0xFFB36CFF) else Color(0xFF28E6FF).copy(alpha = 0.35f))
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(mode.label, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text(
                        when (mode) {
                            SoulMode.CARING -> "Naram, meethi aur khayal rakhne wali larki ki shakhsiat."
                            SoulMode.HAPPY -> "Khush mizaj, pyari aur energetic andaaz."
                            SoulMode.SAD -> "Halke jazbaati aur naram udas andaaz."
                            SoulMode.ANGRY -> "Thora naraz aur tez attitude wala andaaz."
                            SoulMode.FOCUS -> "Short, direct, fast task execution."
                            SoulMode.CREATIVE -> "Expressive, inventive, idea-focused replies."
                            SoulMode.BALANCE -> "Calm, caring everyday personal companion."
                        },
                        color = Color(0xFFB7D3E0),
                        fontSize = 13.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun HistoryScreen(
    messages: List<ChatMessage>,
    onClear: () -> Unit,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF050B11))
            .padding(16.dp)
    ) {
        ScreenHeader("HISTORY", onBack)
        Button(onClick = onClear, modifier = Modifier.fillMaxWidth()) {
            Text("Clear All History")
        }
        Spacer(modifier = Modifier.height(10.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(messages.reversed(), key = { it.id }) { msg ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF0C1A24))
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(msg.sender, color = Color(0xFF28E6FF), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        Text(msg.text, color = Color.White, fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsScreen(
    wakeEnabled: Boolean,
    offlineOnly: Boolean,
    apiKey: String,
    onToggleWake: (Boolean) -> Unit,
    onToggleOffline: (Boolean) -> Unit,
    onSaveApiKey: (String) -> Unit,
    onRequestPermissions: () -> Unit,
    onOpenOverlayPermission: () -> Unit,
    onTestVoice: () -> Unit,
    selectedVoiceId: String,
    availableVoices: List<UltronVoiceHelper.VoiceOption>,
    onSelectVoice: (UltronVoiceHelper.VoiceOption) -> Unit,
    onRefreshVoices: () -> Unit,
    onOpenTtsSettings: () -> Unit,
    onLaunchHud: () -> Unit,
        voiceLang: String, onSelectLang: (String) -> Unit, voiceLockEnabled: Boolean, hasVoiceprint: Boolean, voiceLockStatus: String, onEnrollVoice: () -> Unit, onToggleVoiceLock: (Boolean) -> Unit, onClearVoiceprint: () -> Unit,
    onBack: () -> Unit
) {
    var keyDraft by remember(apiKey) { mutableStateOf(apiKey) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF050B11))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { ScreenHeader("SETTINGS", onBack) }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Hey Ultron Wake Service", color = Color.White, fontWeight = FontWeight.Bold)
                    Text("Background voice trigger for hacker popup", color = Color(0xFF8FA9B8), fontSize = 12.sp)
                }
                Switch(checked = wakeEnabled, onCheckedChange = onToggleWake)
            }
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Offline Only Mode", color = Color.White, fontWeight = FontWeight.Bold)
                    Text("Run only on-device commands", color = Color(0xFF8FA9B8), fontSize = 12.sp)
                }
                Switch(checked = offlineOnly, onCheckedChange = onToggleOffline)
            }
        } 
        item { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { Text("Voice Language", color = Color.White, fontWeight = FontWeight.Bold); Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) { if (voiceLang == "ur-PK") Button(onClick = { onSelectLang("ur-PK") }, modifier = Modifier.weight(1f)) { Text("اردو") } else OutlinedButton(onClick = { onSelectLang("ur-PK") }, modifier = Modifier.weight(1f)) { Text("اردو") }; if (voiceLang == "en-US") Button(onClick = { onSelectLang("en-US") }, modifier = Modifier.weight(1f)) { Text("English") } else OutlinedButton(onClick = { onSelectLang("en-US") }, modifier = Modifier.weight(1f)) { Text("English") }; if (voiceLang == "auto") Button(onClick = { onSelectLang("auto") }, modifier = Modifier.weight(1f)) { Text("Auto") } else OutlinedButton(onClick = { onSelectLang("auto") }, modifier = Modifier.weight(1f)) { Text("Auto") } } } }
        item { Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) { Text("Voice Lock (Personal Voiceprint)", color = Color.White, fontWeight = FontWeight.Bold); Text(voiceLockStatus, color = Color(0xFF8FA9B8), fontSize = 12.sp); Button(onClick = onEnrollVoice, modifier = Modifier.fillMaxWidth()) { Text("Enroll My Voice (2s)") }; Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) { Text("Enable Voice Lock", color = Color.White); Switch(checked = voiceLockEnabled && hasVoiceprint, onCheckedChange = onToggleVoiceLock, enabled = hasVoiceprint) }; OutlinedButton(onClick = onClearVoiceprint, modifier = Modifier.fillMaxWidth(), enabled = hasVoiceprint) { Text("Clear Voiceprint") } } }
        item {
            OutlinedTextField(
                value = keyDraft,
                onValueChange = { keyDraft = it },
                label = { Text("Gemini API Key (Optional for Online AI)") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            Spacer(modifier = Modifier.height(6.dp))
            Button(onClick = { onSaveApiKey(keyDraft) }, modifier = Modifier.fillMaxWidth()) {
                Text("Save API Key")
            }
        }
        item { val simliCtx = androidx.compose.ui.platform.LocalContext.current; var simliKeyDraft by remember { mutableStateOf(UltronPrefs.getSimliApiKey(simliCtx)) }; var simliFaceIdDraft by remember { mutableStateOf(UltronPrefs.getSimliFaceId(simliCtx)) }; OutlinedTextField(value = simliKeyDraft, onValueChange = { simliKeyDraft = it; UltronPrefs.setSimliApiKey(simliCtx, it) }, label = { Text("Simli API Key (Live Hologram)") }, modifier = Modifier.fillMaxWidth(), singleLine = true); Spacer(modifier = Modifier.height(6.dp)); OutlinedTextField(value = simliFaceIdDraft, onValueChange = { simliFaceIdDraft = it; UltronPrefs.setSimliFaceId(simliCtx, it) }, label = { Text("Simli Face ID (Optional)") }, placeholder = { Text("14c60d62-6ebf-424d-b626-1f4f91c33b04") }, modifier = Modifier.fillMaxWidth(), singleLine = true) }
        item {
            Button(onClick = onRequestPermissions, modifier = Modifier.fillMaxWidth()) {
                Text("Grant Mic / Camera / Notification Permissions")
            }
        }
        item {
            OutlinedButton(onClick = onOpenOverlayPermission, modifier = Modifier.fillMaxWidth()) {
                Text("Allow Display Over Other Apps (Popup)")
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Text("Select Urdu Voice", color = Color.White, fontWeight = FontWeight.Bold)
                availableVoices.forEach { option ->
                    val isSelected = option.id == selectedVoiceId
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectVoice(option) },
                        shape = RoundedCornerShape(10.dp),
                        color = if (isSelected) Color(0xFF103040) else Color(0xFF0C1A24),
                        border = BorderStroke(1.dp, if (isSelected) Color(0xFF28E6FF) else Color(0xFF28E6FF).copy(alpha = 0.25f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(option.label, color = if (isSelected) Color(0xFF28E6FF) else Color.White, fontSize = 13.sp)
                            if (isSelected) {
                                Icon(Icons.Default.Check, contentDescription = "Selected", tint = Color(0xFF28E6FF), modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = onRefreshVoices, modifier = Modifier.weight(1f)) {
                        Text("Refresh Voices", fontSize = 12.sp)
                    }
                    OutlinedButton(onClick = onOpenTtsSettings, modifier = Modifier.weight(1f)) {
                        Text("Install More Urdu Voices", fontSize = 12.sp)
                    }
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = onTestVoice, modifier = Modifier.weight(1f)) {
                    Text("Test Voice")
                }
                Button(onClick = onLaunchHud, modifier = Modifier.weight(1f)) {
                    Text("Open Live HUD")
                }
            }
        }
    }
}

@Composable
private fun NeonPillButton(
    label: String,
    icon: ImageVector,
    accent: Color,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp)
            .shadow(10.dp, RoundedCornerShape(26.dp), ambientColor = accent, spotColor = accent)
            .clickable { onClick() },
        shape = RoundedCornerShape(26.dp),
        color = Color(0xFF0B1520).copy(alpha = 0.92f),
        border = BorderStroke(1.5.dp, accent)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.2f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = label, tint = accent, modifier = Modifier.size(16.dp))
            }
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = label,
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.8.sp
            )
        }
    }
}

@Composable
private fun UltronBottomBar(
    selectedTab: Int,
    onHomeClick: () -> Unit,
    onChatClick: () -> Unit,
    onVoiceClick: () -> Unit,
    onHistoryClick: () -> Unit,
    onSettingsClick: () -> Unit
) {
    NavigationBar(containerColor = Color(0xFF061018)) {
        val items = listOf(
            Triple("Home", Icons.Default.Home, onHomeClick),
            Triple("Chat", Icons.AutoMirrored.Filled.Chat, onChatClick),
            Triple("Voice", Icons.Default.Mic, onVoiceClick),
            Triple("History", Icons.Default.History, onHistoryClick),
            Triple("Settings", Icons.Default.Settings, onSettingsClick)
        )
        items.forEachIndexed { index, (title, icon, action) ->
            NavigationBarItem(
                selected = selectedTab == index,
                onClick = action,
                icon = { Icon(icon, contentDescription = title) },
                label = { Text(title, fontSize = 11.sp) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = Color(0xFF28E6FF),
                    selectedTextColor = Color(0xFF28E6FF),
                    unselectedIconColor = Color(0xFF8FA9B8),
                    unselectedTextColor = Color(0xFF8FA9B8),
                    indicatorColor = Color.Transparent
                )
            )
        }
    }
}
