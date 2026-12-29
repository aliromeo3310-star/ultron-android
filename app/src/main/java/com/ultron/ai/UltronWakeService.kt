package com.ultron.ai

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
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
    private var isScreenOff = false
    private var lastWakeLaunchMs = 0L
    private var beepMuted = false
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private val audioManager by lazy { getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    private val powerManager by lazy { getSystemService(Context.POWER_SERVICE) as PowerManager }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    isScreenOff = true
                    mainHandler.removeCallbacksAndMessages(null)
                    stopWakeListening()
                    updateNotification("Paused while screen is off")
                }
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                    isScreenOff = false
                    if (isRunning && !isPaused) {
                        updateNotification("Listening for \"Ultron\"...")
                        scheduleRestart(600L)
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
        isScreenOff = !powerManager.isInteractive
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(screenReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(screenReceiver, filter)
            }
        } catch (_: Exception) {
        }
    }

    private fun muteRecognizerBeep() {
        if (beepMuted) return
        try {
            audioManager.adjustStreamVolume(AudioManager.STREAM_NOTIFICATION, AudioManager.ADJUST_MUTE, 0)
            audioManager.adjustStreamVolume(AudioManager.STREAM_SYSTEM, AudioManager.ADJUST_MUTE, 0)
            beepMuted = true
        } catch (_: Exception) {
        }
    }

    private fun unmuteRecognizerBeep() {
        if (!beepMuted) return
        try {
            audioManager.adjustStreamVolume(AudioManager.STREAM_NOTIFICATION, AudioManager.ADJUST_UNMUTE, 0)
            audioManager.adjustStreamVolume(AudioManager.STREAM_SYSTEM, AudioManager.ADJUST_UNMUTE, 0)
        } catch (_: Exception) {
        } finally {
            beepMuted = false
        }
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
                if (isRunning && !isScreenOff) {
                    updateNotification("Listening for \"Ultron\"...")
                    scheduleRestart(500L)
                }
            }
            else -> {
                isRunning = true
                isPaused = false
                isScreenOff = !powerManager.isInteractive
                startForeground(NOTIF_ID, buildNotification("Ultron listening in background — say Ultron"))
                if (!isScreenOff) startWakeListening()
            }
        }
        return START_STICKY
    }

    private fun startWakeListening() {
        if (!isRunning || isPaused || isScreenOff || isListening) return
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
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE,
                UltronPrefs.getLanguageTag(this@UltronWakeService).let {
                    if (it == "auto") java.util.Locale.getDefault().toLanguageTag() else it
                }
            )
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2000L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
        }

        isListening = true
        muteRecognizerBeep()
        try {
            recognizer?.startListening(intent)
        } catch (_: Exception) {
            isListening = false
            destroyRecognizer()
            unmuteRecognizerBeep()
            updateNotification("Mic retry in 2.5s...")
            if (!isPaused && !isScreenOff) scheduleRestart(2500L)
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
            .replace(Regex("(?i)\\b(ultron|altron|oltron|ultran|tron)\\b"), "")
            .replace("الٹرون", "")
            .replace("ٹرون", "")
            .replace("ولٹرون", "")
            .trim()
            .ifEmpty { "ultron" }

        isPaused = true
        mainHandler.removeCallbacksAndMessages(null)
        stopWakeListening()
        updateNotification("Ultron active in corner overlay")
        launchCornerOverlaySession(cleanedPrompt)
    }

    private fun launchCornerOverlaySession(prompt: String) {
        val overlayIntent = Intent(this, UltronFloatingOverlayService::class.java).apply {
            action = UltronFloatingOverlayService.ACTION_START_SESSION
            putExtra(
                UltronFloatingOverlayService.EXTRA_PROMPT,
                if (prompt == "ultron") "" else prompt
            )
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(overlayIntent)
            } else {
                startService(overlayIntent)
            }
        } catch (_: Exception) {
            isPaused = false
            if (isRunning && !isScreenOff) scheduleRestart(2000L)
        }
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            if (!isPaused && !isScreenOff) updateNotification("Listening for \"Ultron\"...")
        }

        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}

        override fun onEndOfSpeech() {
            isListening = false
        }

        override fun onError(error: Int) {
            isListening = false
            if (isPaused || isScreenOff) {
                stopWakeListening()
                return
            }
            val fatal = error != SpeechRecognizer.ERROR_NO_MATCH &&
                error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT
            if (fatal) {
                destroyRecognizer()
            } else {
                try { recognizer?.cancel() } catch (_: Exception) {}
            }
            val delay = when (error) {
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 4500L
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> 1800L
                else -> 3500L
            }
            scheduleRestart(delay)
        }

        override fun onResults(results: Bundle?) {
            isListening = false
            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            handleWakePhrase(matches?.firstOrNull())
            if (!isPaused && !isScreenOff) scheduleRestart(1200L)
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            handleWakePhrase(matches?.firstOrNull())
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    private fun scheduleRestart(delayMs: Long) {
        if (!isRunning || isPaused || isScreenOff) return
        mainHandler.removeCallbacksAndMessages(null)
        mainHandler.postDelayed({
            if (isRunning && !isPaused && !isScreenOff) startWakeListening()
        }, delayMs)
    }

    private fun destroyRecognizer() {
        try {
            recognizer?.stopListening()
            recognizer?.cancel()
            recognizer?.destroy()
        } catch (_: Exception) {
        }
        recognizer = null
    }

    private fun stopWakeListening() {
        isListening = false
        destroyRecognizer()
        unmuteRecognizerBeep()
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
        try { unregisterReceiver(screenReceiver) } catch (_: Exception) {}
        stopWakeListening()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
