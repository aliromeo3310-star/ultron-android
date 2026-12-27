package com.ultron.ai

import android.content.Context

object UltronVoiceLock {
    fun isEnabled(ctx: Context): Boolean = false
    fun setEnabled(ctx: Context, enabled: Boolean) {}
    fun hasVoiceprint(ctx: Context): Boolean = false
    fun clearVoiceprint(ctx: Context) {}
    suspend fun enroll(ctx: Context): Pair<Boolean, String> = false to "Voice Lock removed."
    suspend fun verify(ctx: Context): Pair<Boolean, Double> = true to 1.0
}
