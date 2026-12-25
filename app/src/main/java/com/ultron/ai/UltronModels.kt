package com.ultron.ai

enum class SoulMode(val label: String) {
    FOCUS("Focus"),
    CREATIVE("Creative"),
    BALANCE("Balance")
}

data class ChatMessage(
    val id: String,
    val sender: String,
    val text: String,
    val timestamp: Long
)

data class MemoryItem(
    val id: String,
    val title: String,
    val content: String,
    val savedAt: Long
)
