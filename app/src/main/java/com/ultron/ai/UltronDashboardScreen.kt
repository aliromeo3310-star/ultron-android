package com.ultron.ai
import com.ultron.ai.UltronViewModel
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.background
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun UltronDashboardScreen(
    viewModel: UltronViewModel
) {
    val soulMode by viewModel.soulMode.collectAsState(initial = ....)
    val messages by viewModel.messages.collectAsState(initial = ....)
    val memories by viewModel.memories.collectAsState(initial = ....)

    var newText by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = "ULTRON AI Dashboard",
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White
        )

        // Soul Mode Selector
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SoulMode.values().forEach { mode ->
                Button(
                    onClick = { viewModel.setSoulMode(mode) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (soulMode == mode) Color(0xFF6200EE) else Color.Gray
                    ),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(mode.label)
                }
            }
        }

        // Add dummy message button for testing
        Button(
            onClick = {
                viewModel.addMessage("User", "Hello Ultron! Mode is $soulMode")
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Send Test Message")
        }

        Divider()

        // Messages List
        Text(
            text = "Chat History",
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color.White
        )
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(messages) { msg ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = Color(0xFF1E1E1E)
                    )
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = msg.sender,
                            fontWeight = FontWeight.Bold,
                            color = Color.Cyan
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = msg.text,
                            color = Color.White
                        )
                    }
                }
            }
        }
    }
}
