package com.ultron.ai

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.app.NotificationCompat
import java.util.Locale

class UltronWakeService : Service() {

    companion object {
        const val ACTION_START = "com.ultron.ai.action.START_WAKE"
        const val ACTION_STOP = "com.ultron.ai.action.STOP_WAKE"
        const val EXTRA_WAKE_PROMPT = "extra_wake_prompt"
        private const val CHANNEL_ID = "ultron_wake_channel"
        private const val NOTIF_ID = 2026
    }

    private var recognizer: SpeechRecognizer? = null
    private var isListening = false
    private var isRunning = false
    private val mainHandler by lazy { Handler(mainLooper) }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                isRunning = false
                mainHandler.removeCallbacksAndMessages(null)
                stopWakeListening()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                isRunning = true
                startForeground(NOTIF_ID, buildNotification("Wake mode active (\"Ultron\" bolo)"))
                startWakeListening()
            }
        }
        return START_STICKY
    }

    private fun startWakeListening() {
        if (!isRunning || isListening) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) return

        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
                setRecognitionListener(listener)
            }
        }

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ur-PK")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }

        isListening = true
        try {
            recognizer?.startListening(intent)
        } catch (_: Exception) {
            isListening = false
            scheduleRestart(2000L)
        }
    }

    private fun scheduleRestart(delayMs: Long) {
        if (!isRunning) return
        mainHandler.removeCallbacksAndMessages(null)
        mainHandler.postDelayed({
            if (isRunning) startWakeListening()
        }, delayMs)
    }

    private fun stopWakeListening() {
        isListening = false
        try {
            recognizer?.stopListening()
            recognizer?.destroy()
        } catch (_: Exception) {
        }
        recognizer = null
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {
            isListening = false
        }

        override fun onError(error: Int) {
            isListening = false
            scheduleRestart(1800L)
        }

        override fun onResults(results: Bundle?) {
            isListening = false
            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
            val spoken = matches.firstOrNull()?.trim().orEmpty()

            if (spoken.isNotEmpty() && spoken.lowercase(Locale.ROOT).contains("ultron")) {
                val cleanedPrompt = spoken
                    .replace(Regex("(?i)\\bultron\\b"), "")
                    .trim()
                    .ifEmpty { spoken }

                val launchIntent = Intent(this@UltronWakeService, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    putExtra(EXTRA_WAKE_PROMPT, cleanedPrompt)
                }
                startActivity(launchIntent)
            }
            scheduleRestart(1200L)
        }

        override fun onPartialResults(partialResults: Bundle?) {}
        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, UltronWakeService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Ultron Wake Service")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(pendingIntent)
            .addAction(0, "Stop", stopPendingIntent)
            .setOngoing(true)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Ultron Wake Service",
                NotificationManager.IMPORTANCE_LOW
            )
            manager.createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        isRunning = false
        mainHandler.removeCallbacksAndMessages(null)
        stopWakeListening()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
