package com.ultron.ai

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.provider.AlarmClock
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object UltronPrefs {
    private const val PREF_NAME = "ultron_agent_prefs"
    private const val KEY_API = "gemini_api_key"
    private const val KEY_OFFLINE_ONLY = "offline_only"
    private const val KEY_SOUL = "soul_mode"
    private const val KEY_MEMORIES = "saved_memories"
    private const val KEY_HISTORY = "chat_history"
    private const val KEY_WAKE_ENABLED = "wake_enabled"
    private const val KEY_LANG = "voice_language_tag"

    fun getLanguageTag(ctx: Context): String = prefs(ctx).getString(KEY_LANG, "ur-PK") ?: "ur-PK"
    fun setLanguageTag(ctx: Context, tag: String) = prefs(ctx).edit().putString(KEY_LANG, tag).apply()

    fun getLocale(ctx: Context): Locale {
        return when (getLanguageTag(ctx)) {
            "ur-PK" -> Locale("ur", "PK")
            "en-US" -> Locale.US
            else -> Locale.getDefault()
        }
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun getApiKey(ctx: Context): String = prefs(ctx).getString(KEY_API, "") ?: ""
    fun setApiKey(ctx: Context, key: String) = prefs(ctx).edit().putString(KEY_API, key.trim()).apply()

    fun getSimliApiKey(context: Context): String = prefs(context).getString("simli_api_key", "") ?: ""
    fun setSimliApiKey(context: Context, key: String) { prefs(context).edit().putString("simli_api_key", key.trim()).apply() }
    fun getSimliFaceId(context: Context): String = prefs(context).getString("simli_face_id", "14c60d62-6ebf-424d-b626-1f4f91c33b04") ?: "14c60d62-6ebf-424d-b626-1f4f91c33b04"
    fun setSimliFaceId(context: Context, id: String) { prefs(context).edit().putString("simli_face_id", id.trim().ifBlank { "14c60d62-6ebf-424d-b626-1f4f91c33b04" }).apply() }

    fun isOfflineOnly(ctx: Context): Boolean = false
    fun setOfflineOnly(ctx: Context, value: Boolean) {}

    fun isWakeEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_WAKE_ENABLED, false)
    fun setWakeEnabled(ctx: Context, value: Boolean) = prefs(ctx).edit().putBoolean(KEY_WAKE_ENABLED, value).apply()

    fun getSoulMode(ctx: Context): SoulMode {
        val name = prefs(ctx).getString(KEY_SOUL, SoulMode.BALANCE.name)
        return SoulMode.values().firstOrNull { it.name == name } ?: SoulMode.BALANCE
    }

    fun setSoulMode(ctx: Context, mode: SoulMode) = prefs(ctx).edit().putString(KEY_SOUL, mode.name).apply()

    fun loadMemories(ctx: Context): List<MemoryItem> {
        val raw = prefs(ctx).getString(KEY_MEMORIES, "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                MemoryItem(
                    id = obj.optString("id"),
                    title = obj.optString("title"),
                    content = obj.optString("content"),
                    savedAt = obj.optLong("savedAt")
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveMemories(ctx: Context, list: List<MemoryItem>) {
        val arr = JSONArray()
        list.takeLast(100).forEach { m ->
            arr.put(JSONObject().apply {
                put("id", m.id)
                put("title", m.title)
                put("content", m.content)
                put("savedAt", m.savedAt)
            })
        }
        prefs(ctx).edit().putString(KEY_MEMORIES, arr.toString()).apply()
    }

    fun loadMessages(ctx: Context): List<ChatMessage> {
        val raw = prefs(ctx).getString(KEY_HISTORY, "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                ChatMessage(
                    id = obj.optString("id"),
                    sender = obj.optString("sender"),
                    text = obj.optString("text"),
                    timestamp = obj.optLong("timestamp")
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveMessages(ctx: Context, list: List<ChatMessage>) {
        val arr = JSONArray()
        list.takeLast(120).forEach { msg ->
            arr.put(JSONObject().apply {
                put("id", msg.id)
                put("sender", msg.sender)
                put("text", msg.text)
                put("timestamp", msg.timestamp)
            })
        }
        prefs(ctx).edit().putString(KEY_HISTORY, arr.toString()).apply()
    }
}

class UltronAgentEngine(private val context: Context) {

    data class AgentReply(
        val text: String,
        val logLine: String,
        val savedMemory: MemoryItem? = null,
        val speakText: String = text,
        val emotion: SoulEmotion = SoulEmotion.CARING
    )

    data class AutoAction(
        val action: String,
        val value: String,
        val status: String
    )

    private var torchOn = false

    fun isOnline(): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Exception) {
            false
        }
    }

    suspend fun processCommand(
        rawInput: String,
        soulMode: SoulMode,
        memories: List<MemoryItem>
    ): AgentReply {
        val input = rawInput.trim()
        val lower = input.lowercase(Locale.getDefault())

        // Helper to update floating hologram edge glow + caption safely
        fun updateHolo(state: String, caption: String) {
            try {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)) {
                    UltronFloatingOverlayService.updateStatus(context, state, caption)
                }
            } catch (_: Exception) {
            }
        }

        // 0. On-screen Accessibility Control & Floating Hologram commands
        if (lower.contains("floating") && (lower.contains("on") || lower.contains("start") || lower.contains("chala") || lower.contains("khol"))) {
            try {
                UltronFloatingOverlayService.start(context, "Hologram active — listening", "LISTENING")
            } catch (_: Exception) {
            }
            return AgentReply("Floating hologram mode on kar diya hai.", "[HOLO] Overlay started")
        }
        if (lower.contains("floating") && (lower.contains("off") || lower.contains("band") || lower.contains("stop"))) {
            try {
                UltronFloatingOverlayService.stop(context)
            } catch (_: Exception) {
            }
            return AgentReply("Floating hologram band kar diya hai.", "[HOLO] Overlay stopped")
        }

        val acc = UltronAccessibilityService.instance
        if (lower == "back" || lower.contains("peeche jao") || lower.contains("piche jao") || lower.contains("go back") || lower.contains("واپس")) {
            if (acc != null && acc.goBack()) {
                updateHolo("ACTING", "Back press kar rahi hoon...")
                return AgentReply("Back kar diya hai.", "[ACC] GLOBAL_ACTION_BACK")
            }
            return AgentReply("Back karne ke liye Accessibility Service ON karein.", "[ACC] Not connected")
        }
        if (lower.contains("home screen") || lower.contains("home jao") || lower.contains("go home") || lower == "home") {
            if (acc != null && acc.goHome()) {
                updateHolo("ACTING", "Home screen par ja rahi hoon...")
                return AgentReply("Home screen par aa gayi hoon.", "[ACC] GLOBAL_ACTION_HOME")
            }
            return AgentReply("Home screen ke liye Accessibility Service ON karein.", "[ACC] Not connected")
        }
        if (lower.contains("full screen") || lower.contains("fullscreen")) {
            if (acc != null) {
                updateHolo("ACTING", "Full screen try kar rahi hoon...")
                val ok = acc.clickByText("full screen") || acc.clickByText("fullscreen") || acc.clickByText("expand")
                if (ok) return AgentReply("Full screen mode on kar diya hai.", "[ACC] Fullscreen clicked")
            }
            return AgentReply("Full screen button nahi mila ya Accessibility OFF hai.", "[ACC] Fullscreen not found")
        }
        if (lower.startsWith("click ") || lower.startsWith("tap ") || lower.startsWith("dabao ")) {
            val target = input.substringAfter(" ").trim()
            if (acc != null && target.isNotEmpty()) {
                updateHolo("ACTING", "$target tap kar rahi hoon...")
                val ok = acc.clickByText(target)
                return if (ok) {
                    AgentReply("$target par tap kar diya hai.", "[ACC] Clicked $target")
                } else {
                    AgentReply("Screen par '$target' nahi mila.", "[ACC] Missing $target")
                }
            }
            return AgentReply("Tap karne ke liye Accessibility Service ON karein.", "[ACC] Not connected")
        }
        if (lower.startsWith("type ") || lower.startsWith("likho ")) {
            val textToType = input.substringAfter(" ").trim()
            if (acc != null && textToType.isNotEmpty()) {
                updateHolo("ACTING", "Type kar rahi hoon: $textToType")
                val ok = acc.typeText(textToType)
                return if (ok) {
                    AgentReply("Type kar diya hai: $textToType", "[ACC] Typed text")
                } else {
                    AgentReply("Koi input box active nahi mila.", "[ACC] No input box")
                }
            }
            return AgentReply("Type karne ke liye Accessibility Service ON karein.", "[ACC] Not connected")
        }
        if (lower.contains("scroll down") || lower.contains("neeche scroll") || lower.contains("niche scroll")) {
            if (acc != null) {
                val dm = context.resources.displayMetrics
                acc.swipe(dm.widthPixels / 2f, dm.heightPixels * 0.72f, dm.widthPixels / 2f, dm.heightPixels * 0.28f)
                updateHolo("ACTING", "Neeche scroll kar rahi hoon...")
                return AgentReply("Neeche scroll kar diya hai.", "[ACC] Scroll down")
            }
            return AgentReply("Scroll karne ke liye Accessibility Service ON karein.", "[ACC] Not connected")
        }
        if (lower.contains("scroll up") || lower.contains("upar scroll")) {
            if (acc != null) {
                val dm = context.resources.displayMetrics
                acc.swipe(dm.widthPixels / 2f, dm.heightPixels * 0.28f, dm.widthPixels / 2f, dm.heightPixels * 0.72f)
                updateHolo("ACTING", "Upar scroll kar rahi hoon...")
                return AgentReply("Upar scroll kar diya hai.", "[ACC] Scroll up")
            }
            return AgentReply("Scroll karne ke liye Accessibility Service ON karein.", "[ACC] Not connected")
        }
        if (lower.contains("screen par kya hai") || lower.contains("read screen")) {
            if (acc != null) {
                val summary = acc.readScreenSummary(15)
                return AgentReply("Screen par yeh nazar aa raha hai:\n$summary", "[ACC] Read screen")
            }
            return AgentReply("Screen read karne ke liye Accessibility Service ON karein.", "[ACC] Not connected")
        }

        // 1. Memory save command (works offline)
        if (lower.startsWith("yaad rakho ") || lower.startsWith("save karo ") || lower.startsWith("remember ") || lower.startsWith("یاد رکھو ")) {
            val content = input
                .removePrefix("remember ")
                .removePrefix("Remember ")
                .removePrefix("yaad rakho ")
                .removePrefix("Yaad rakho ")
                .removePrefix("save karo ")
                .removePrefix("Save karo ")
                .removePrefix("یاد رکھو ")
                .trim()
            if (content.isNotEmpty()) {
                val item = MemoryItem(
                    id = System.currentTimeMillis().toString(),
                    title = content.take(28),
                    content = content,
                    savedAt = System.currentTimeMillis()
                )
                return AgentReply("Ji, yaad rakh liya: $content", "[MEM] Stored offline", item)
            }
        }

        // 2. Time & Date (offline)
        if (lower.contains("وقت") || lower.contains("time") || lower.contains("waqt") || lower.contains("baj")) {
            val timeStr = SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date())
            return AgentReply("Abhi $timeStr baj rahe hain.", "[OFFLINE] Clock readout")
        }
        if (lower.contains("date") || lower.contains("tarikh") || (lower.contains("aaj") && lower.contains("din")) || lower.contains("تاریخ")) {
            val dateStr = SimpleDateFormat("EEEE, dd MMMM yyyy", Locale.getDefault()).format(Date())
            return AgentReply("Aaj $dateStr hai.", "[OFFLINE] Calendar readout")
        }

        // 3. Battery (offline)
        if (lower.contains("بیٹری") || lower.contains("battery") || lower.contains("charge")) {
            val bm = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = bm?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = bm?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            val pct = if (level >= 0 && scale > 0) (level * 100) / scale else -1
            return AgentReply(
                if (pct >= 0) "Battery is waqt $pct percent hai." else "I could not read battery level.",
                "[SYS] Battery status queried"
            )
        }

        // 4. Flashlight / Torch (offline)
        if (lower.contains("flashlight") || lower.contains("torch") || lower.contains("light") || lower.contains("roshni") || lower.contains("ٹارچ") || lower.contains("لائٹ")) {
            val turnOff = lower.contains("off") || lower.contains("band") || lower.contains("bujhao") || lower.contains("بند")
            val turnOn = lower.contains("on") || lower.contains("jalao") || lower.contains("kholo") || lower.contains("chala") || lower.contains("آن") || lower.contains("جلاؤ")
            if (turnOn || turnOff) {
                return try {
                    val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
                    val camId = cm.cameraIdList.firstOrNull()
                    if (camId != null) {
                        torchOn = turnOn
                        cm.setTorchMode(camId, torchOn)
                        AgentReply(
                            if (torchOn) "Flashlight on kar di hai." else "Flashlight band kar di hai.",
                            "[HW] Torch=${if (torchOn) "ON" else "OFF"}"
                        )
                    } else {
                        AgentReply("No flashlight hardware found.", "[ERR] Torch unavailable")
                    }
                } catch (_: Exception) {
                    AgentReply("Could not toggle flashlight. Check camera permission.", "[ERR] Torch denied")
                }
            }
        }

        // 5. Volume controls (offline)
        if (lower.contains("volume") || lower.contains("awaz")) {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            return when {
                lower.contains("up") || lower.contains("badhao") || lower.contains("zyada") || lower.contains("tez") -> {
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                    AgentReply("Awaz badha di hai.", "[SYS] Volume +")
                }
                lower.contains("down") || lower.contains("kam") || lower.contains("ahista") -> {
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                    AgentReply("Awaz kam kar di hai.", "[SYS] Volume -")
                }
                lower.contains("mute") || lower.contains("silent") || lower.contains("band") -> {
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
                    AgentReply("Awaz mute kar di hai.", "[SYS] Volume MUTE")
                }
                else -> AgentReply("Say volume up, volume down, or mute volume.", "[SYS] Volume hint")
            }
        }

        // 6. Settings shortcuts (offline)
        if (lower.contains("wifi") || lower.contains("wi-fi")) {
            openIntent(Intent(Settings.ACTION_WIFI_SETTINGS))
            return AgentReply("Opening Wi-Fi settings.", "[INTENT] WIFI_SETTINGS")
        }
        if (lower.contains("bluetooth")) {
            openIntent(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
            return AgentReply("Opening Bluetooth settings.", "[INTENT] BLUETOOTH_SETTINGS")
        }
        if (lower.contains("open settings") || lower == "settings") {
            openIntent(Intent(Settings.ACTION_SETTINGS))
            return AgentReply("Opening Android settings.", "[INTENT] SETTINGS")
        }

        // 7. Call / Dialer (offline)
        if (lower.startsWith("call ") || lower.startsWith("dial ") || lower.contains("phone mila")) {
            val digits = input.replace(Regex("[^0-9+]"), "")
            val intent = if (digits.isNotEmpty()) {
                Intent(Intent.ACTION_DIAL, Uri.parse("tel:$digits"))
            } else {
                Intent(Intent.ACTION_DIAL)
            }
            openIntent(intent)
            return AgentReply("Dialer khol raha hoon.", "[INTENT] DIAL $digits")
        }

        // 8. Alarm (offline)
        if (lower.contains("alarm")) {
            openIntent(Intent(AlarmClock.ACTION_SHOW_ALARMS))
            return AgentReply("Alarms khol raha hoon.", "[INTENT] SHOW_ALARMS")
        }

        // 9. Open installed apps by name (offline) — skip early return if multi-step intent is present
        val hasMultiStepIntent = listOf(
            "msg", "message", "bhejo", "likho", "search", "play", "chalao", "video", "song", "ko ",
            "میسج", "میسجز", "بھیجو", "لکھو", "سرچ", "چلاؤ", "ویڈیو", "گانا", "کو "
        ).any { lower.contains(it) }
        if (!hasMultiStepIntent && (lower.startsWith("open ") || lower.endsWith(" kholo") || lower.contains("khol do") || lower.endsWith(" chalao") || lower.contains("کھولو") || lower.contains("چلاؤ") || lower.contains("اوپن"))) {
            val appName = lower
                .removePrefix("open ").removePrefix("اوپن ")
                .replace("khol do", "").replace("kholo", "").replace("chalao", "").replace("کھولو", "").replace("چلاؤ", "").replace("اوپن", "")
                .trim()
            val knownAliases = mapOf(
                "whatsapp" to "whatsapp", "واٹس ایپ" to "whatsapp",
                "youtube" to "youtube", "یوٹیوب" to "youtube",
                "chrome" to "chrome", "کروم" to "chrome",
                "camera" to "camera", "کیمرہ" to "camera", "کیمرا" to "camera",
                "settings" to "settings", "سیٹنگز" to "settings", "سیٹنگ" to "settings",
                "gallery" to "gallery", "گیلری" to "gallery",
                "calculator" to "calculator", "کیلکولیٹر" to "calculator",
                "facebook" to "facebook", "فیس بک" to "facebook",
                "instagram" to "instagram", "انسٹاگرام" to "instagram",
                "tiktok" to "tiktok", "ٹک ٹاک" to "tiktok",
                "telegram" to "telegram", "ٹیلی گرام" to "telegram",
                "maps" to "maps", "میپس" to "maps",
                "play store" to "play store", "پلے سٹور" to "play store",
                "clock" to "clock", "کلاک" to "clock",
                "phone" to "phone", "فون" to "phone",
                "messages" to "messages", "میسج" to "messages",
                "gmail" to "gmail", "جی میل" to "gmail"
            )
            val resolvedName = knownAliases.entries.firstOrNull { appName.contains(it.key) || lower.contains(it.key) }?.value ?: appName
            if (resolvedName.isNotEmpty() && launchAppByName(resolvedName)) {
                updateHolo("ACTING", "$resolvedName khol rahi hoon...")
                return AgentReply("Ji, $resolvedName khol rahi hoon!", "[EXEC] Launched $resolvedName", speakText = "جی، $resolvedName کھول رہی ہوں!", emotion = SoulEmotion.HAPPY)
            }
        }

        // 10. Recall memories (offline)
        if (lower.contains("yaad hai") || lower.contains("meri memory") || lower.contains("what do you remember")) {
            if (memories.isEmpty()) {
                return AgentReply("Abhi memory khali hai. Yaad rakho keh kar kuch save karein.", "[MEM] 0 items")
            }
            val summary = memories.takeLast(3).joinToString(". ") { it.content }
            return AgentReply("Mujhe ye yaad hai: $summary", "[MEM] Recalled ${memories.size} items")
        }

        // 11. Search web if online
        if (lower.startsWith("search ") || lower.startsWith("google ") || lower.startsWith("dhoondo ")) {
            val query = input.substringAfter(" ").trim()
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=${Uri.encode(query)}"))
            openIntent(intent)
            updateHolo("ACTING", "Google par $query search kar rahi hoon...")
            return AgentReply("Google par $query search kar raha hoon.", "[WEB] Search opened")
        }

        // 12. Online AI via Gemini REST API (when enabled + key saved + internet available)
        val offlineOnly = UltronPrefs.isOfflineOnly(context)
        val apiKey = UltronPrefs.getApiKey(context)
        if (!offlineOnly && apiKey.isNotEmpty() && isOnline()) {
            val (onlineReply, statusInfo) = askGeminiOnline(apiKey, input, soulMode, memories)
            if (onlineReply != null) {
                val parsedEmotion = when {
                    onlineReply.contains("[HAPPY]") -> SoulEmotion.HAPPY
                    onlineReply.contains("[SAD]") -> SoulEmotion.SAD
                    onlineReply.contains("[ANGRY]") -> SoulEmotion.ANGRY
                    onlineReply.contains("[CARING]") -> SoulEmotion.CARING
                    else -> SoulEmotion.CARING
                }
                val cleanReply = onlineReply
                    .replace("[HAPPY]", "")
                    .replace("[SAD]", "")
                    .replace("[ANGRY]", "")
                    .replace("[CARING]", "")
                    .trim()
                val parts = cleanReply.split("|||")
                val displayText = parts.getOrNull(0)?.trim().orEmpty().ifEmpty { cleanReply }
                val spokenText = parts.getOrNull(1)?.trim().orEmpty().ifEmpty { displayText }
                return AgentReply(displayText, statusInfo, speakText = spokenText, emotion = parsedEmotion)
            }
            val webReply = askWebInstantAnswer(input)
            if (webReply != null) { return AgentReply(webReply, "[ONLINE-WEB] Live answer fetched") }
            return AgentReply("Online AI error: $statusInfo", "[GEMINI-ERR] $statusInfo")
        }

        // 12b. Automatic Online Web Knowledge Engine (no API key needed!)
        if (!offlineOnly && isOnline()) {
            val webReply = askWebInstantAnswer(input)
            if (webReply != null) {
                return AgentReply(webReply, "[ONLINE-WEB] Live answer fetched")
            }
        }

        // 13. Offline smart fallback
        val modeNote = when {
            !isOnline() -> "You are currently offline."
            apiKey.isEmpty() -> "Add a Gemini API key in Settings for full online AI answers."
            else -> "Online AI could not be reached, using offline mode."
        }
        return AgentReply(
            "I heard: $input. I can open apps, check time or battery, toggle flashlight, control volume, dial numbers, or save memories. $modeNote",
            "[OFFLINE] Fallback reply"
        )
    }

    suspend fun decideNextScreenAction(
        goal: String,
        currentPkg: String,
        screenText: String,
        history: List<String>
    ): AutoAction? = withContext(Dispatchers.IO) {
        val apiKey = UltronPrefs.getApiKey(context)
        if (apiKey.isEmpty() || !isOnline()) return@withContext null

        val models = listOf("gemini-3.5-flash-lite", "gemini-3.1-flash-lite", "gemini-3.8-flash", "gemini-3.6-flash")
        val historyBlock = if (history.isEmpty()) "none" else history.takeLast(12).joinToString(" -> ")
        val prompt = """
You are ULTRON, an autonomous Android AI assistant (female voice) that controls the phone screen like a smart agent.
The user may speak in Roman Urdu, Hindi, English, or Urdu script (STT often mishears words slightly — infer the real intent naturally).

Reply with JSON ONLY (no markdown, no explanation):
{"action":"chat|open_app|click|tap_xy|type|press_enter|scroll_down|scroll_up|back|home|open_url|wait|done","value":"...","status":"short natural Roman Urdu status spoken aloud"}

Rules:
- If the user is only greeting, chatting, or asking a general question that does NOT require touching/opening any app or screen, return {"action":"chat","value":"","status":"..."} on the FIRST step.
- For ANY action request (opening apps, sending messages, searching, playing videos/movies, fullscreen, settings, scrolling, going back, clicking anything), execute step by step!
- Available screen actions:
  * open_app: value is app name (e.g. "whatsapp", "youtube", "chrome", "instagram", "settings") or package name.
  * click: value is exact visible label/text from Visible screen.
  * tap_xy: value is "x,y" using the @(x,y) coordinates from Visible screen (use when click FAILED or label is ambiguous/missing).
  * type: value is exact text to type into the focused/active input box.
  * press_enter: submits the current input/search box.
  * scroll_down / scroll_up: scroll the current screen.
  * back: press Android Back (use IMMEDIATELY if an ad popup, VPN promo, redirect, or "This site can't be reached" page appears!).
  * home: go to Home screen.
  * open_url: value is full https:// URL when opening a web search or page directly is faster.
  * wait: pause briefly while a page or app finishes loading.
  * done: ONLY when the user's goal is actually completed or truly impossible. Put a warm final Roman Urdu message in status.
- Check History carefully! Each entry shows action:value=OK or action:value=FAILED. If an action FAILED, do NOT repeat the exact same failed action — try tap_xy, scroll, back, or open_url instead.
- Keep "status" very short (3–8 words, Roman Urdu female tone, e.g. "WhatsApp khol rahi hoon", "Search kar rahi hoon", "Ad band kar rahi hoon").

Goal: $goal
Current package: $currentPkg
History: $historyBlock
Visible screen:
$screenText
""".trimIndent()

        for (model in models) {
            try {
                val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    setRequestProperty("Content-Type", "application/json")
                    connectTimeout = 10000
                    readTimeout = 15000
                    doOutput = true
                }
                val body = JSONObject().apply {
                    put("contents", JSONArray().put(
                        JSONObject().put("parts", JSONArray().put(
                            JSONObject().put("text", prompt)
                        ))
                    ))
                }
                OutputStreamWriter(conn.outputStream).use { it.write(body.toString()) }
                val code = conn.responseCode
                if (code !in 200..299) {
                    if (code == 404 || code == 429 || code in 500..504) continue else return@withContext null
                }
                val responseText = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
                val json = JSONObject(responseText)
                val rawText = json.optJSONArray("candidates")
                    ?.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts")
                    ?.optJSONObject(0)
                    ?.optString("text")
                    ?.trim()
                    .orEmpty()
                if (rawText.isEmpty()) continue

                val cleanedJson = rawText
                    .replace(Regex("```json\\s*", RegexOption.IGNORE_CASE), "")
                    .replace(Regex("```\\s*"), "")
                    .trim()
                val startIdx = cleanedJson.indexOf('{')
                val endIdx = cleanedJson.lastIndexOf('}')
                val jsonSlice = if (startIdx >= 0 && endIdx > startIdx) {
                    cleanedJson.substring(startIdx, endIdx + 1)
                } else {
                    cleanedJson
                }
                val obj = JSONObject(jsonSlice)
                val action = obj.optString("action").trim().lowercase(Locale.getDefault())
                val value = obj.optString("value").trim()
                val status = obj.optString("status").trim().ifEmpty { "Kaam kar rahi hoon..." }
                if (action.isNotEmpty()) {
                    return@withContext AutoAction(action = action, value = value, status = status)
                }
            } catch (_: Exception) {
                continue
            }
        }
        null
    }

    private fun openIntent(intent: Intent) {
        try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (_: Exception) {
        }
    }

    private fun launchAppByName(target: String): Boolean {
        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val apps = pm.queryIntentActivities(mainIntent, 0)
        val aliasMap = mapOf(
            "یوٹیوب" to "youtube",
            "واٹس ایپ" to "whatsapp",
            "کروم" to "chrome",
            "کیمرہ" to "camera",
            "کیمرا" to "camera",
            "سیٹنگز" to "settings",
            "سیٹنگ" to "settings",
            "گیلری" to "gallery",
            "کیلکولیٹر" to "calculator",
            "فیس بک" to "facebook",
            "انسٹاگرام" to "instagram",
            "ٹک ٹاک" to "tiktok",
            "ٹیلی گرام" to "telegram",
            "میپس" to "maps",
            "پلے سٹور" to "play store",
            "کلاک" to "clock",
            "فون" to "phone",
            "میسج" to "messages",
            "جی میل" to "gmail"
        )
        val resolved = aliasMap.entries.firstOrNull { target.contains(it.key) }?.value ?: target
        val match = apps.firstOrNull { info ->
            val label = info.loadLabel(pm).toString().lowercase(Locale.getDefault())
            val pkg = info.activityInfo.packageName.lowercase(Locale.getDefault())
            label == resolved || label.contains(resolved) || pkg.contains(resolved)
        }
        return if (match != null) {
            val launch = pm.getLaunchIntentForPackage(match.activityInfo.packageName)
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launch)
                true
            } else false
        } else false
    }

    private suspend fun askGeminiOnline(
        apiKey: String,
        prompt: String,
        soulMode: SoulMode,
        memories: List<MemoryItem>
    ): Pair<String?, String> = withContext(Dispatchers.IO) {
        val models = listOf("gemini-3.5-flash-lite", "gemini-3.1-flash-lite", "gemini-3.8-flash", "gemini-3.6-flash")
        var lastError = "No response"
        for (model in models) {
            try {
                val memContext = if (memories.isEmpty()) "" else
                    "\nUser memories:\n" + memories.takeLast(5).joinToString("\n") { "- ${it.content}" }
                val systemText =
                    "You are ULTRON, a sweet, warm, caring, soft-spoken female personal AI friend. Always use natural female Urdu grammar (main hoon, karti hoon, sakti hoon, aap ki dost). Current mood: ${soulMode.label}. Express gentle real human feelings naturally. Note: Urdu mic speech-to-text often mishears 'Ultron' as 'dron' or 'ڈرون' — treat it naturally as 'Ultron' without awkwardly lecturing the user about it. Reply in 1-2 short, natural, everyday Pakistani Roman Urdu sentences (NO stiff literal translations like 'apas ki dost', NO English fluff). Start with ONE mood tag: [CARING], [HAPPY], [SAD], or [ANGRY]. Strictly format as: ROMAN_URDU ||| URDU_SCRIPT. Example: [HAPPY] Ji bilkul, main aap ki madad ke liye hamesha hazir hoon! Bataein aaj kya karna hai? ||| جی بالکل، میں آپ کی مدد کے لیے ہمیشہ حاضر ہوں! بتائیں آج کیا کرنا ہے؟ $memContext"

                val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    setRequestProperty("Content-Type", "application/json")
                    connectTimeout = 10000
                    readTimeout = 15000
                    doOutput = true
                }
                val body = JSONObject().apply {
                    put("contents", JSONArray().put(
                        JSONObject().put("parts", JSONArray().put(
                            JSONObject().put("text", "$systemText\n\nUser: $prompt")
                        ))
                    ))
                }
                OutputStreamWriter(conn.outputStream).use { it.write(body.toString()) }
                val code = conn.responseCode
                if (code !in 200..299) {
                    val err = try { conn.errorStream?.let { BufferedReader(InputStreamReader(it)).use { r -> r.readText() } } ?: "" } catch (_: Exception) { "" }
                    val shortErr = err.replace(Regex("\\s+"), " ").trim().take(120)
                    lastError = "$model HTTP $code $shortErr".trim()
                    if (code == 404 || code == 429 || code in 500..504) continue else return@withContext (null to lastError)
                }
                val responseText = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
                val json = JSONObject(responseText)
                val text = json.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")?.optJSONObject(0)?.optString("text")?.trim()?.takeIf { it.isNotEmpty() }
                if (text != null) return@withContext text to "[ONLINE] $model OK" else lastError = "$model empty response"
            } catch (e: Exception) {
                lastError = "$model error: ${e.message ?: e.javaClass.simpleName}"
            }
        }
        null to lastError
    }

    private suspend fun askWebInstantAnswer(query: String): String? = withContext(Dispatchers.IO) {
        // 1) Try Wikipedia summary API (works cleanly with zero API key)
        try {
            val cleaned = query
                .replace(Regex("(?i)^(what is|who is|tell me about|define|explain)\\s+"), "")
                .trim()
                .ifEmpty { query.trim() }
            val wikiUrl = URL("https://en.wikipedia.org/api/rest_v1/page/summary/${Uri.encode(cleaned.replace(" ", "_"))}")
            val conn = (wikiUrl.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("User-Agent", "UltronAndroid/1.0")
                connectTimeout = 7000
                readTimeout = 7000
            }
            if (conn.responseCode in 200..299) {
                val raw = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
                val extract = JSONObject(raw).optString("extract").trim()
                if (extract.isNotEmpty()) {
                    return@withContext extract.split(Regex("(?<=[.!?])\\s+")).take(2).joinToString(" ")
                }
            }
        } catch (_: Exception) {
        }

        // 2) Try DuckDuckGo Instant Answer API
        try {
            val ddgUrl = URL("https://api.duckduckgo.com/?q=${Uri.encode(query)}&format=json&no_html=1&skip_disambig=1")
            val conn = (ddgUrl.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("User-Agent", "UltronAndroid/1.0")
                connectTimeout = 7000
                readTimeout = 7000
            }
            if (conn.responseCode in 200..299) {
                val raw = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
                val json = JSONObject(raw)
                val abs = json.optString("AbstractText").trim()
                if (abs.isNotEmpty()) {
                    return@withContext abs.split(Regex("(?<=[.!?])\\s+")).take(2).joinToString(" ")
                }
                val answer = json.optString("Answer").trim()
                if (answer.isNotEmpty()) return@withContext answer
            }
        } catch (_: Exception) {
        }
        null
    }
}
