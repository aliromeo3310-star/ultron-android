package com.ultron.ai

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class UltronViewModel : ViewModel() {

    private val _soulMode = MutableStateFlow(SoulMode.BALANCE)
    val soulMode: StateFlow<SoulMode> = _soulMode.asStateFlow()

    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

    private val _memories = MutableStateFlow<List<MemoryItem>>(emptyList())
    val memories: StateFlow<List<MemoryItem>> = _memories.asStateFlow()

    fun setSoulMode(mode: SoulMode) {
        _soulMode.value = mode
    }

    fun addMessage(sender: String, text: String) {
        val newMessage = ChatMessage(
            id = System.currentTimeMillis().toString(),
            sender = sender,
            text = text,
            timestamp = System.currentTimeMillis()
        )
        _messages.update { currentList -> currentList + newMessage }
    }

    fun addMemory(title: String, content: String) {
        val newMemory = MemoryItem(
            id = System.currentTimeMillis().toString(),
            title = title,
            content = content,
            savedAt = System.currentTimeMillis()
        )
        _memories.update { currentList -> currentList + newMemory }
    }
}
