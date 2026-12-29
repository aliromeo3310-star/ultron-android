package com.ultron.ai

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min

class UltronFloatingOverlayService : Service() {

    companion object {
        const val ACTION_SHOW = "com.ultron.ai.overlay.SHOW"
        const val ACTION_HIDE = "com.ultron.ai.overlay.HIDE"
        const val ACTION_UPDATE = "com.ultron.ai.overlay.UPDATE"
        const val ACTION_START_SESSION = "com.ultron.ai.overlay.START_SESSION"
        const val EXTRA_STATE = "state"
        const val EXTRA_CAPTION = "caption"
        const val EXTRA_PROMPT = "prompt"

        private const val CHANNEL_ID = "ultron_overlay_channel"
        private const val NOTIF_ID = 4102

        fun start(context: Context, caption: String = "Listening...", state: String = "LISTENING") {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(context)) {
                return
            }
            val intent = Intent(context, UltronFloatingOverlayService::class.java).apply {
                action = ACTION_SHOW
                putExtra(EXTRA_CAPTION, caption)
                putExtra(EXTRA_STATE, state)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun updateStatus(context: Context, state: String, caption: String) {
            val intent = Intent(context, UltronFloatingOverlayService::class.java).apply {
                action = ACTION_UPDATE
                putExtra(EXTRA_STATE, state)
                putExtra(EXTRA_CAPTION, caption)
            }
            context.startService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, UltronFloatingOverlayService::class.java).apply {
                action = ACTION_HIDE
            }
            context.startService(intent)
        }
    }

    private lateinit var windowManager: WindowManager
    private lateinit var agentEngine: UltronAgentEngine
    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private val SILENCE_TIMEOUT_MS = 10_000L
    private var lastActivityMs = 0L
    private var isSessionActive = false
    private var isExecutingCommand = false
    private var isListening = false
    private var sessionRecognizer: SpeechRecognizer? = null

    private val silenceTimeoutRunnable = Runnable {
        if (!isExecutingCommand && isSessionActive) {
            closeSessionAndResumeWake()
        }
    }

    private val restartListenRunnable = Runnable {
        if (isSessionActive && !isExecutingCommand) {
            if (System.currentTimeMillis() - lastActivityMs >= SILENCE_TIMEOUT_MS) {
                closeSessionAndResumeWake()
            } else {
                startSessionListening()
            }
        }
    }

    private var edgeGlowView: UltronEdgeGlowView? = null
    private var floatingRoot: LinearLayout? = null
    private var captionView: TextView? = null
    private var avatarView: HoloFemaleBubbleView? = null
    private var floatingParams: WindowManager.LayoutParams? = null
    private var pulseAnimator: ObjectAnimator? = null

    private fun dp(value: Float): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value,
            resources.displayMetrics
        ).toInt()
    }

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        agentEngine = UltronAgentEngine(this)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIF_ID, buildNotification())
        when (intent?.action) {
            ACTION_HIDE -> {
                closeSessionAndResumeWake()
                return START_NOT_STICKY
            }
            ACTION_UPDATE -> {
                ensureOverlays()
                val stateStr = intent.getStringExtra(EXTRA_STATE) ?: "LISTENING"
                val caption = intent.getStringExtra(EXTRA_CAPTION) ?: ""
                applyState(stateStr, caption)
            }
            ACTION_START_SESSION -> {
                ensureOverlays()
                isSessionActive = true
                resetSilenceTimer()
                val initialPrompt = intent.getStringExtra(EXTRA_PROMPT)?.trim().orEmpty()
                if (initialPrompt.isNotEmpty()) {
                    handleVoiceCommand(initialPrompt)
                } else {
                    applyState("LISTENING", "Listening... bolo")
                    startSessionListening()
                }
            }
            else -> {
                ensureOverlays()
                val stateStr = intent?.getStringExtra(EXTRA_STATE) ?: "LISTENING"
                val caption = intent?.getStringExtra(EXTRA_CAPTION) ?: "Listening..."
                applyState(stateStr, caption)
            }
        }
        return START_STICKY
    }

    private fun resetSilenceTimer() {
        lastActivityMs = System.currentTimeMillis()
        mainHandler.removeCallbacks(silenceTimeoutRunnable)
        mainHandler.postDelayed(silenceTimeoutRunnable, SILENCE_TIMEOUT_MS)
    }

    private fun startSessionListening() {
        if (!isSessionActive || isExecutingCommand || isListening) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            applyState("LISTENING", "Mic unavailable")
            return
        }

        mainHandler.post {
            if (!isSessionActive || isExecutingCommand || isListening) return@post
            try {
                if (sessionRecognizer == null) {
                    sessionRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
                        setRecognitionListener(sessionListener)
                    }
                }
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(
                        RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                        RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                    )
                    putExtra(
                        RecognizerIntent.EXTRA_LANGUAGE,
                        UltronPrefs.getLanguageTag(this@UltronFloatingOverlayService).let {
                            if (it == "auto") Locale.getDefault().toLanguageTag() else it
                        }
                    )
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                }
                isListening = true
                applyState("LISTENING", "Listening...")
                sessionRecognizer?.startListening(intent)
            } catch (_: Exception) {
                isListening = false
                scheduleNextListen(1500L)
            }
        }
    }

    private fun stopSessionListening() {
        isListening = false
        mainHandler.removeCallbacks(restartListenRunnable)
        try {
            sessionRecognizer?.stopListening()
            sessionRecognizer?.destroy()
        } catch (_: Exception) {
        }
        sessionRecognizer = null
    }

    private fun scheduleNextListen(delayMs: Long) {
        if (!isSessionActive || isExecutingCommand) return
        if (System.currentTimeMillis() - lastActivityMs >= SILENCE_TIMEOUT_MS) {
            closeSessionAndResumeWake()
            return
        }
        mainHandler.removeCallbacks(restartListenRunnable)
        mainHandler.postDelayed(restartListenRunnable, delayMs)
    }

    private val sessionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            if (isSessionActive && !isExecutingCommand) {
                applyState("LISTENING", "Listening...")
            }
        }

        override fun onBeginningOfSpeech() {
            resetSilenceTimer()
        }

        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}

        override fun onEndOfSpeech() {
            isListening = false
        }

        override fun onError(error: Int) {
            isListening = false
            if (!isSessionActive || isExecutingCommand) return
            if (System.currentTimeMillis() - lastActivityMs >= SILENCE_TIMEOUT_MS) {
                closeSessionAndResumeWake()
            } else {
                scheduleNextListen(1500L)
            }
        }

        override fun onResults(results: Bundle?) {
            isListening = false
            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            val command = matches?.firstOrNull()?.trim().orEmpty()
            if (command.isNotEmpty()) {
                resetSilenceTimer()
                handleVoiceCommand(command)
            } else {
                scheduleNextListen(1500L)
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            val partial = matches?.firstOrNull()?.trim().orEmpty()
            if (partial.isNotEmpty()) {
                resetSilenceTimer()
                applyState("LISTENING", partial)
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    private fun handleVoiceCommand(command: String) {
        if (command.isBlank()) return
        isExecutingCommand = true
        stopSessionListening()
        mainHandler.removeCallbacks(silenceTimeoutRunnable)
        applyState("ACTING", command)

        serviceScope.launch {
            try {
                val lower = command.lowercase(Locale.getDefault())
                val isMultiStep = listOf(
                    "whatsapp", "msg", "message", "bhejo", "youtube", "chrome",
                    "search", "play", "send", "type", "likho", "click", "tap"
                ).any { lower.contains(it) }

                val acc = UltronAccessibilityService.instance
                if (UltronAccessibilityService.isConnected && acc != null && isMultiStep) {
                    val history = mutableListOf<String>()
                    var finalStatus = "Kaam complete ho gaya."
                    for (stepIndex in 1..6) {
                        val currentPkg = acc.getCurrentPackageName().orEmpty()
                        val screen = acc.readScreenSummary(45)
                        val action = agentEngine.decideNextScreenAction(command, currentPkg, screen, history)
                        if (action == null) {
                            if (stepIndex == 1) {
                                val fallback = agentEngine.processCommand(command, SoulMode.values().first(), emptyList())
                                finalStatus = fallback.text
                            }
                            break
                        }
                        finalStatus = action.status
                        withContext(Dispatchers.Main) {
                            applyState("ACTING", action.status)
                        }
                        history.add("${action.action}:${action.value}")

                        when (action.action) {
                            "open_app" -> {
                                val opened = acc.openApp(action.value) || launchAppByName(action.value)
                                if (!opened) {
                                    finalStatus = "${action.value} open nahi ho saki."
                                }
                            }
                            "click" -> {
                                acc.clickByText(action.value)
                            }
                            "type" -> {
                                acc.typeText(action.value)
                            }
                            "scroll_down" -> {
                                val dm = resources.displayMetrics
                                acc.swipe(dm.widthPixels / 2f, dm.heightPixels * 0.72f, dm.widthPixels / 2f, dm.heightPixels * 0.28f)
                            }
                            "scroll_up" -> {
                                val dm = resources.displayMetrics
                                acc.swipe(dm.widthPixels / 2f, dm.heightPixels * 0.28f, dm.widthPixels / 2f, dm.heightPixels * 0.72f)
                            }
                            "back" -> {
                                acc.goBack()
                            }
                            "open_url" -> {
                                acc.openUrl(action.value)
                            }
                            "done" -> {
                                break
                            }
                        }
                        delay(1400L)
                    }
                    withContext(Dispatchers.Main) {
                        applyState("LISTENING", finalStatus)
                    }
                } else {
                    val reply = agentEngine.processCommand(command, SoulMode.values().first(), emptyList())
                    withContext(Dispatchers.Main) {
                        applyState("LISTENING", reply.text)
                    }
                }
            } catch (_: Exception) {
                withContext(Dispatchers.Main) {
                    applyState("LISTENING", "Kuch masla aaya, dobara bolo.")
                }
            } finally {
                withContext(Dispatchers.Main) {
                    isExecutingCommand = false
                    if (isSessionActive) {
                        resetSilenceTimer()
                        scheduleNextListen(1200L)
                    }
                }
            }
        }
    }

    private fun launchAppByName(target: String): Boolean {
        return try {
            val clean = target.trim().lowercase(Locale.getDefault())
            val pm = packageManager
            val mainIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            val apps = pm.queryIntentActivities(mainIntent, 0)
            val match = apps.firstOrNull { info ->
                val label = info.loadLabel(pm).toString().lowercase(Locale.getDefault())
                val pkg = info.activityInfo.packageName.lowercase(Locale.getDefault())
                label == clean || label.contains(clean) || pkg.contains(clean)
            }
            if (match != null) {
                val launch = pm.getLaunchIntentForPackage(match.activityInfo.packageName)
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(launch)
                    true
                } else false
            } else false
        } catch (_: Exception) {
            false
        }
    }

    private fun closeSessionAndResumeWake() {
        isSessionActive = false
        isExecutingCommand = false
        mainHandler.removeCallbacksAndMessages(null)
        stopSessionListening()
        serviceScope.cancel()
        removeOverlays()
        try {
            val resumeIntent = Intent(this, UltronWakeService::class.java).apply {
                action = UltronWakeService.ACTION_RESUME
            }
            startService(resumeIntent)
        } catch (_: Exception) {
        }
        stopSelf()
    }

    override fun onDestroy() {
        isSessionActive = false
        isExecutingCommand = false
        mainHandler.removeCallbacksAndMessages(null)
        stopSessionListening()
        serviceScope.cancel()
        removeOverlays()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun overlayType(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
    }

    private fun ensureOverlays() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            return
        }

        if (edgeGlowView == null) {
            val edgeParams = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            )
            edgeGlowView = UltronEdgeGlowView(this)
            windowManager.addView(edgeGlowView, edgeParams)
        }

        if (floatingRoot == null) {
            val root = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            val caption = TextView(this).apply {
                text = "Listening..."
                setTextColor(Color.parseColor("#E6FCFF"))
                textSize = 13f
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                maxWidth = dp(200f)
                setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#E6020810"))
                    cornerRadius = dp(18f).toFloat()
                    setStroke(dp(1.2f), Color.parseColor("#AA00F0FF"))
                }
            }
            captionView = caption

            val closeBtn = TextView(this).apply {
                text = "×"
                setTextColor(Color.parseColor("#00F0FF"))
                textSize = 16f
                gravity = Gravity.CENTER
                setPadding(dp(8f), dp(4f), dp(8f), dp(4f))
                setOnClickListener {
                    closeSessionAndResumeWake()
                }
            }

            val pillContainer = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(caption)
                addView(closeBtn)
            }

            val bubbleFrame = FrameLayout(this).apply {
                val size = dp(74f)
                layoutParams = LinearLayout.LayoutParams(size, size).apply {
                    leftMargin = dp(8f)
                }
            }

            val avatar = HoloFemaleBubbleView(this)
            avatarView = avatar
            bubbleFrame.addView(
                avatar,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )

            root.addView(pillContainer)
            root.addView(bubbleFrame)

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.END
                x = dp(12f)
                y = dp(72f)
            }

            floatingParams = params
            floatingRoot = root
            attachDragAndTap(bubbleFrame, params)
            windowManager.addView(root, params)
            startAvatarPulse(bubbleFrame)
        }
    }

    private fun attachDragAndTap(target: View, params: WindowManager.LayoutParams) {
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var moved = false

        target.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (initialTouchX - event.rawX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (abs(dx) > 10 || abs(dy) > 10) moved = true
                    params.x = (initialX + dx).coerceAtLeast(0)
                    params.y = (initialY + dy).coerceAtLeast(dp(24f))
                    floatingRoot?.let { windowManager.updateViewLayout(it, params) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        val popup = Intent(this, HackerPopupActivity::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        }
                        startActivity(popup)
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun startAvatarPulse(view: View) {
        pulseAnimator?.cancel()
        val scaleX = PropertyValuesHolder.ofFloat(View.SCALE_X, 0.96f, 1.04f)
        val scaleY = PropertyValuesHolder.ofFloat(View.SCALE_Y, 0.96f, 1.04f)
        pulseAnimator = ObjectAnimator.ofPropertyValuesHolder(view, scaleX, scaleY).apply {
            duration = 1400L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            interpolator = AccelerateDecelerateInterpolator()
            start()
        }
    }

    private fun applyState(stateStr: String, caption: String) {
        val state = try {
            UltronEdgeGlowView.GlowState.valueOf(stateStr.uppercase())
        } catch (_: Exception) {
            UltronEdgeGlowView.GlowState.LISTENING
        }
        edgeGlowView?.setState(state)
        avatarView?.setActive(state != UltronEdgeGlowView.GlowState.IDLE)
        if (caption.isNotEmpty()) {
            captionView?.text = caption
            captionView?.visibility = View.VISIBLE
        }
    }

    private fun removeOverlays() {
        pulseAnimator?.cancel()
        pulseAnimator = null
        edgeGlowView?.let {
            try { windowManager.removeView(it) } catch (_: Exception) {}
        }
        edgeGlowView = null
        floatingRoot?.let {
            try { windowManager.removeView(it) } catch (_: Exception) {}
        }
        floatingRoot = null
        captionView = null
        avatarView = null
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Ultron Hologram Overlay",
                NotificationManager.IMPORTANCE_LOW
            )
            val nm = getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setContentTitle("Ultron Hologram Active")
            .setContentText("Floating cyan hologram assistant is running")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .build()
    }

    private class HoloFemaleBubbleView(context: Context) : View(context) {
        private var portrait: Bitmap? = null
        private var shaderPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.parseColor("#00F0FF")
        }
        private val outerGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.parseColor("#6600F0FF")
        }
        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FF000306")
        }
        private val scanPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val density = resources.displayMetrics.density
        private var scanPos = 0f
        private var isActive = true
        private var scanAnimator: ValueAnimator? = null

        init {
            portrait = try {
                context.assets.open("11005.jpg").use { BitmapFactory.decodeStream(it) }
            } catch (_: Exception) {
                null
            }
        }

        fun setActive(active: Boolean) {
            isActive = active
            invalidate()
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            scanAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 2200L
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener {
                    scanPos = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        override fun onDetachedFromWindow() {
            scanAnimator?.cancel()
            scanAnimator = null
            super.onDetachedFromWindow()
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            val bmp = portrait ?: return
            if (w <= 0 || h <= 0) return
            val scale = maxOf(w.toFloat() / bmp.width, h.toFloat() / bmp.height)
            val matrix = Matrix().apply {
                setScale(scale, scale)
                val dx = (w - bmp.width * scale) / 2f
                val dy = (h - bmp.height * scale) * 0.25f
                postTranslate(dx, dy)
            }
            val shader = BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            shader.setLocalMatrix(matrix)
            shaderPaint.shader = shader
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f
            val cy = height / 2f
            val radius = min(cx, cy) - 4f * density
            if (radius <= 0f) return

            outerGlowPaint.strokeWidth = 5f * density
            outerGlowPaint.alpha = if (isActive) 130 else 60
            canvas.drawCircle(cx, cy, radius + 1.5f * density, outerGlowPaint)

            canvas.drawCircle(cx, cy, radius, bgPaint)

            if (portrait != null) {
                canvas.drawCircle(cx, cy, radius - 1.5f * density, shaderPaint)
            }

            if (isActive) {
                val beamY = cy - radius + (radius * 2f * scanPos)
                scanPaint.shader = LinearGradient(
                    0f, beamY - 12f * density, 0f, beamY + 12f * density,
                    intArrayOf(Color.TRANSPARENT, Color.parseColor("#6600F0FF"), Color.TRANSPARENT),
                    null,
                    Shader.TileMode.CLAMP
                )
                canvas.save()
                val clipPath = android.graphics.Path().apply {
                    addCircle(cx, cy, radius - 1.5f * density, android.graphics.Path.Direction.CW)
                }
                canvas.clipPath(clipPath)
                canvas.drawRect(cx - radius, beamY - 12f * density, cx + radius, beamY + 12f * density, scanPaint)
                canvas.restore()
            }

            ringPaint.strokeWidth = 2f * density
            ringPaint.alpha = if (isActive) 245 else 140
            canvas.drawCircle(cx, cy, radius, ringPaint)
        }
    }
}
