package com.ultron.ai

enum class SoulMode(val label: String) {
    CARING("Narmi / Caring"),
    HAPPY("Happy / Khush"),
    SAD("Sad / Udas"),
    ANGRY("Angry / Gussa"),
    FOCUS("Focus"),
    CREATIVE("Creative"),
    BALANCE("Balance")
}

enum class SoulEmotion {
    NEUTRAL,
    CARING,
    HAPPY,
    SAD,
    ANGRY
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
