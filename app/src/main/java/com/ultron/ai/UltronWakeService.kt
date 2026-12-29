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
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.app.NotificationCompat

class UltronWakeService : Service() {

    companion object {
        const val ACTION_START = "com.ultron.ai.action.START_WAKE"
        const val ACTION_STOP = "com.ultron.ai.action.STOP_WAKE"
const val ACTION_PAUSE = "com.ultron.ai.action.PAUSE_WAKE"
const val ACTION_RESUME = "com.ultron.ai.action.RESUME_WAKE"
        const val EXTRA_WAKE_PROMPT = "extra_wake_prompt"
        private const val CHANNEL_ID = "ultron_wake_channel"
        private const val POPUP_CHANNEL_ID = "ultron_popup_channel"
        private const val NOTIF_ID = 2026
        private const val POPUP_NOTIF_ID = 2027
    }

    private var recognizer: SpeechRecognizer? = null
    private var isListening = false
    private var isRunning = false
    private var isPaused = false
    private var lastWakeLaunchMs = 0L
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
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
            ACTION_PAUSE -> {
                isPaused = true
                mainHandler.removeCallbacksAndMessages(null)
                stopWakeListening()
            }
            ACTION_RESUME -> {
                isPaused = false
                if (isRunning) startWakeListening()
            }
            else -> {
                isRunning = true
                startForeground(NOTIF_ID, buildNotification("Ultron listening in background — say Ultron"))
                startWakeListening()
            }
        }
        return START_STICKY
    }

    private fun startWakeListening() {
        if (!isRunning || isPaused || isListening) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            updateNotification("Speech recognizer unavailable")
            return
        }

        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
                setRecognitionListener(listener)
            }
        }

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, UltronPrefs.getLanguageTag(this@UltronWakeService).let { if (it == "auto") java.util.Locale.getDefault().toLanguageTag() else it })
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        }

        isListening = true
        try {
            recognizer?.startListening(intent)
        } catch (_: Exception) {
            isListening = false
            stopWakeListening()
            updateNotification("Mic retry in 2s...")
            scheduleRestart(2000L)
        }
    }

    private fun handleWakePhrase(spoken: String?) {
        val cleanSpoken = spoken?.trim().orEmpty()
        if (cleanSpoken.isEmpty()) return
        val lowerSpoken = cleanSpoken.lowercase(java.util.Locale.getDefault())
        val hasWake = listOf("ultron", "altron", "oltron", "ultran", "tron", "الٹرون", "ٹرون", "ولٹرون", "الٹرا")
            .any { lowerSpoken.contains(it) }
        if (!hasWake) return

        val now = System.currentTimeMillis()
        if (now - lastWakeLaunchMs < 4000L) return
        lastWakeLaunchMs = now

        val cleanedPrompt = cleanSpoken
            .replace(Regex("(?i)\\b(ultron|altron|oltron|ultran|tron)\\b"), "").replace("الٹرون", "").replace("ٹرون", "").replace("ولٹرون", "")
            .trim()
            .ifEmpty { "ultron" }

        stopWakeListening()
        launchHackerPopup(cleanedPrompt)
        scheduleRestart(3500L)
    }

    private fun launchHackerPopup(prompt: String) {
        try {
            UltronFloatingOverlayService.start(
                this,
                if (prompt == "ultron") "Listening..." else "Sun liya: $prompt",
                "LISTENING"
            )
        } catch (_: Exception) {
        }

        val popupIntent = Intent(this, HackerPopupActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(EXTRA_WAKE_PROMPT, prompt)
        }

        try {
            startActivity(popupIntent)
        } catch (_: Exception) {
        }

        val fullScreenPending = PendingIntent.getActivity(
            this,
            POPUP_NOTIF_ID,
            popupIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif = NotificationCompat.Builder(this, POPUP_CHANNEL_ID)
            .setContentTitle("ULTRON AI Activated")
            .setContentText("Tap to open live hacker HUD")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setFullScreenIntent(fullScreenPending, true)
            .setContentIntent(fullScreenPending)
            .setAutoCancel(true)
            .build()

        val manager = getSystemService(NotificationManager::class.java)
        manager?.notify(POPUP_NOTIF_ID, notif)
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            updateNotification("Listening for \"Ultron\"...")
        }

        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}

        override fun onEndOfSpeech() {
            isListening = false
        }

        override fun onError(error: Int) {
            isListening = false
            stopWakeListening()
            val delay = when (error) {
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 6000L
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> 4000L
                else -> 5000L
            }
            if (!isPaused) scheduleRestart(delay)
        }

        override fun onResults(results: Bundle?) {
            isListening = false
            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            handleWakePhrase(matches?.firstOrNull())
            scheduleRestart(2500L)
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            handleWakePhrase(matches?.firstOrNull())
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    private fun scheduleRestart(delayMs: Long) {
        if (!isRunning || isPaused) return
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

    private fun updateNotification(text: String) {
        if (!isRunning) return
        val manager = getSystemService(NotificationManager::class.java)
        manager?.notify(NOTIF_ID, buildNotification(text))
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }

        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Ultron Wake Service")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Ultron Wake Service", NotificationManager.IMPORTANCE_LOW)
            )
            manager?.createNotificationChannel(
                NotificationChannel(POPUP_CHANNEL_ID, "Ultron Live Popup", NotificationManager.IMPORTANCE_HIGH)
            )
        }
    }
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (UltronPrefs.isWakeEnabled(this)) {
            val restartIntent = Intent(this, UltronWakeService::class.java).apply {
                action = ACTION_START
            }
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(restartIntent)
                } else {
                    startService(restartIntent)
                }
            } catch (_: Exception) {
            }
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        isRunning = false
        mainHandler.removeCallbacksAndMessages(null)
        stopWakeListening()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
