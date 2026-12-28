package com.ultron.ai

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

private class UltronAvatarBridge(
    private val onStatus: (String) -> Unit
) {
    @JavascriptInterface
    fun reportStatus(msg: String) {
        onStatus(msg.take(36))
    }
}

@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
@Composable
fun UltronAvatarView(
    state: UltronOrbView.State,
    emotion: SoulEmotion,
    micLevel: Float = 0.2f,
    modifier: Modifier = Modifier.size(220.dp)
) {
    val context = LocalContext.current
    val webViewRef = remember { mutableStateOf<WebView?>(null) }
    var webStatus by remember { mutableStateOf("STARTING 3D...") }

    val simliKey = remember(context) { UltronPrefs.getSimliApiKey(context) }
    val simliFaceId = remember(context) { UltronPrefs.getSimliFaceId(context) }
    val useSimli = simliKey.isNotBlank()
    
    val htmlAsset = remember(useSimli) {
        try {
            context.assets.open(if (useSimli) "simli_avatar.html" else "vrm_avatar.html").bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            webStatus = "ASSET ERR: ${e.message ?: "missing"}"
            "<html><body style='background:#020b0e;color:#00f0ff;font-family:monospace;text-align:center;padding-top:80px;'>Avatar asset missing</body></html>"
        }
    }

    val stateStr = state.name.uppercase()
    val emotionStr = when (emotion) {
        SoulEmotion.HAPPY -> "HAPPY"
        SoulEmotion.SAD -> "SAD"
        SoulEmotion.ANGRY -> "ANGRY"
        else -> "CARING"
    }
    val accentColor = when (emotion) {
        SoulEmotion.HAPPY -> Color(0xFF4ADEFF)
        SoulEmotion.SAD -> Color(0xFF60A5FA)
        SoulEmotion.ANGRY -> Color(0xFFFB7185)
        else -> Color(0xFF00F0FF)
    }

    LaunchedEffect(stateStr, emotionStr, webViewRef.value) {
        val wv = webViewRef.value ?: return@LaunchedEffect
        wv.evaluateJavascript("if (window.setUltronState) window.setUltronState('$stateStr');", null)
        wv.evaluateJavascript("if (window.setUltronEmotion) window.setUltronEmotion('$emotionStr');", null)
    }

    DisposableEffect(Unit) {
        onDispose {
            if (useSimli) webViewRef.value?.evaluateJavascript("window.stopSimliSession?.();", null)
            webViewRef.value?.destroy()
            webViewRef.value = null
        }
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = modifier
                .background(Color(0xFF020B0E), RoundedCornerShape(18.dp))
                .border(1.5.dp, accentColor.copy(alpha = 0.7f), RoundedCornerShape(18.dp))
                .padding(3.dp),
            contentAlignment = Alignment.Center
        ) {
            AndroidView(
                modifier = Modifier.size(214.dp),
                factory = { ctx ->
                    WebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        setBackgroundColor(AndroidColor.rgb(2, 11, 14))
                        overScrollMode = View.OVER_SCROLL_NEVER
                        isVerticalScrollBarEnabled = false
                        isHorizontalScrollBarEnabled = false

                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            allowFileAccess = true
                            allowContentAccess = true
                            useWideViewPort = true
                            loadWithOverviewMode = true
                            @Suppress("DEPRECATION")
                            allowFileAccessFromFileURLs = true
                            @Suppress("DEPRECATION")
                            allowUniversalAccessFromFileURLs = true
                            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                            mediaPlaybackRequiresUserGesture = false
                            cacheMode = WebSettings.LOAD_DEFAULT
                        }

                        addJavascriptInterface(
                            UltronAvatarBridge { msg -> post { webStatus = msg } },
                            "UltronBridge"
                        )

                        webChromeClient = object : WebChromeClient() {
                            override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                                if (consoleMessage != null && consoleMessage.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                                    post { webStatus = "JS: ${consoleMessage.message().take(30)}" }
                                }
                                return super.onConsoleMessage(consoleMessage)
                            }
                        }
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url))
                                if (useSimli) view?.evaluateJavascript("window.startSimliSession(${org.json.JSONObject.quote(simliKey)}, ${org.json.JSONObject.quote(simliFaceId)});", null)
                                view?.evaluateJavascript("if (window.setUltronState) window.setUltronState('$stateStr');", null)
                                view?.evaluateJavascript("if (window.setUltronEmotion) window.setUltronEmotion('$emotionStr');", null)
                            }

                            override fun onReceivedError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                error: WebResourceError?
                            ) {
                                super.onReceivedError(view, request, error)
                                if (request?.isForMainFrame == true) {
                                    post { webStatus = "NET: ${error?.description?.toString()?.take(24) ?: "failed"}" }
                                }
                            }
                        }

                        loadDataWithBaseURL(
                            "https://appassets.androidplatform.net/",
                            htmlAsset,
                            "text/html",
                            "UTF-8",
                            null
                        )
                        webViewRef.value = this
                    }
                }
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "$stateStr // $emotionStr • $webStatus",
            color = accentColor,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .background(Color(0xCC020E12), RoundedCornerShape(999.dp))
                .border(1.dp, accentColor.copy(alpha = 0.6f), RoundedCornerShape(999.dp))
                .padding(horizontal = 10.dp, vertical = 3.dp)
        )
    }
}
