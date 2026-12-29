package com.ultron.ai

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun UltronDashboardScreen(
    viewModel: UltronViewModel
) {
    val context = LocalContext.current
    val soulMode by viewModel.soulMode.collectAsState()
    val messages by viewModel.messages.collectAsState()

    val hasOverlay = remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)
        )
    }
    val hasAccessibility = remember {
        mutableStateOf(UltronAccessibilityService.isConnected)
    }

    val cyan = Color(0xFF00F0FF)
    val bgDark = Color(0xFF000306)
    val cardDark = Color(0xFF06131C)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(bgDark)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "ULTRON PRO HOLOGRAM",
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = cyan
        )

        // Floating Hologram + Accessibility Controls
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, cyan.copy(alpha = 0.5f)),
            colors = CardDefaults.cardColors(containerColor = cardDark)
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Floating Hologram & Screen Agent",
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            val overlayOk = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)
                            hasOverlay.value = overlayOk
                            if (!overlayOk) {
                                val intent = Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:${context.packageName}")
                                ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                                context.startActivity(intent)
                            } else {
                                UltronFloatingOverlayService.start(context, "Ultron ready — listening", "LISTENING")
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = cyan,
                            contentColor = bgDark
                        ),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("START HOLO", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = { UltronFloatingOverlayService.stop(context) },
                        border = BorderStroke(1.dp, cyan.copy(alpha = 0.7f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = cyan),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("STOP HOLO", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Screen Control: ${if (UltronAccessibilityService.isConnected) "ON" else "OFF"}",
                        color = if (UltronAccessibilityService.isConnected) cyan else Color.LightGray,
                        fontSize = 12.sp
                    )
                    TextButton(
                        onClick = {
                            hasAccessibility.value = UltronAccessibilityService.isConnected
                            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            context.startActivity(intent)
                        }
                    ) {
                        Text("ACCESSIBILITY SETTINGS", color = cyan, fontSize = 11.sp)
                    }
                }
            }
        }

        // Soul Mode Selector
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SoulMode.values().forEach { mode ->
                Button(
                    onClick = { viewModel.setSoulMode(mode) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (soulMode == mode) cyan else Color(0xFF102430),
                        contentColor = if (soulMode == mode) bgDark else Color.White
                    ),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(mode.label, fontSize = 12.sp)
                }
            }
        }

        // Add dummy message button for testing
        OutlinedButton(
            onClick = {
                viewModel.addMessage("User", "Hello Ultron! Mode is $soulMode")
            },
            border = BorderStroke(1.dp, cyan.copy(alpha = 0.4f)),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Send Test Message")
        }

        HorizontalDivider(color = cyan.copy(alpha = 0.25f))

        // Messages List
        Text(
            text = "Chat History",
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            color = cyan
        )
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(messages) { msg ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = cardDark),
                    border = BorderStroke(0.8.dp, cyan.copy(alpha = 0.25f))
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = msg.sender,
                            fontWeight = FontWeight.Bold,
                            color = cyan,
                            fontSize = 12.sp
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = msg.text,
                            color = Color.White,
                            fontSize = 14.sp
                        )
                    }
                }
            }
        }
    }
}
