package com.ultron.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            var isExpectingCommand by remember { mutableStateOf(false) }
            var activeScreen by remember { mutableStateOf("Home") }
            var voiceStatusText by remember { mutableStateOf("Voice engine optimized") }

            MaterialTheme(colorScheme = darkColorScheme()) {
                when (activeScreen) {
                    "Home" -> {
                        UltronDashboardScreen(
                            isListening = isExpectingCommand,
                            voiceStatusText = voiceStatusText,
                            briefItems = listOf(
                                "Neuralink: First human patient",
                                "Global market shift towards"
                            ),
                            onBackClick = { finish() },
                            onMemoryClick = { activeScreen = "Memory" },
                            onChatClick = { activeScreen = "Chat" },
                            onSoulClick = { activeScreen = "Soul" },
                            onSettingsClick = { activeScreen = "Settings" },
                            onVoiceClick = {
                                isExpectingCommand = !isExpectingCommand
                                voiceStatusText = if (isExpectingCommand) {
                                    "Listening for command..."
                                } else {
                                    "Voice engine optimized"
                                }
                            },
                            onHistoryClick = { activeScreen = "History" },
                            onHomeClick = { activeScreen = "Home" }
                        )
                    }

                    else -> {
                        UltronSubScreen(
                            title = activeScreen,
                            onBack = { activeScreen = "Home" }
                        )
                    }
                }
            }
        }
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
                        text = if (isListening) "Listening..." else "Style Variant 1 (Top)",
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
                        .clickable { onVoiceClick() }
                )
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
                        text = "+7 MORE",
                        color = cyanNeon,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 4.dp)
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
                        Text("• $voiceStatusText", color = Color(0xFFB7D3E0), fontSize = 11.sp)
                    }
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

@Composable
private fun UltronSubScreen(
    title: String,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF050B11))
            .padding(20.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(text = title, color = Color(0xFF28E6FF), fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Spacer(modifier = Modifier.height(16.dp))
        Button(onClick = onBack) {
            Text("Back to Ultron AI")
        }
    }
}
