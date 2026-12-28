package com.ultron.ai

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import org.json.JSONObject

private class UltronAvatarBridge(
    private val onStatus: (String) -> Unit
) {
    @JavascriptInterface
    fun reportStatus(msg: String) {
        onStatus(msg.take(40))
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun UltronAvatarView(
    state: UltronOrbView.State,
    emotion: SoulEmotion,
    micLevel: Float = 0.2f,
    modifier: Modifier = Modifier.size(260.dp)
) {
    val webViewRef = remember { mutableStateOf<WebView?>(null) }
    var webStatus by remember { mutableStateOf("INITIALIZING...") }

    val stateStr = state.name
    val emotionStr = when (emotion) {
        SoulEmotion.HAPPY -> "HAPPY"
        SoulEmotion.SAD -> "SAD"
        SoulEmotion.ANGRY -> "ANGRY"
        else -> "CARING"
    }

    val accentColor = when (emotionStr) {
        "HAPPY" -> Color(0xFF10F5A0)
        "SAD" -> Color(0xFF60A5FA)
        "ANGRY" -> Color(0xFFFB7185)
        else -> Color(0xFF00F0FF)
    }

    LaunchedEffect(stateStr, emotionStr, webViewRef.value) {
        webViewRef.value?.evaluateJavascript(
            "window.setUltronState && window.setUltronState(${JSONObject.quote(stateStr)});" +
                "window.setUltronEmotion && window.setUltronEmotion(${JSONObject.quote(emotionStr)});",
            null
        )
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef.value?.destroy()
            webViewRef.value = null
        }
    }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(238.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(Color(0xFF000306))
                .border(1.2.dp, accentColor.copy(alpha = 0.45f), RoundedCornerShape(22.dp)),
            contentAlignment = Alignment.Center
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        setBackgroundColor(android.graphics.Color.parseColor("#000306"))
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.allowFileAccess = true
                        settings.allowContentAccess = true
                        settings.mediaPlaybackRequiresUserGesture = false
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                        webChromeClient = WebChromeClient()
                        addJavascriptInterface(
                            UltronAvatarBridge { status ->
                                post { webStatus = status }
                            },
                            "UltronBridge"
                        )
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                view?.evaluateJavascript(
                                    "window.setUltronState && window.setUltronState(${JSONObject.quote(stateStr)});" +
                                        "window.setUltronEmotion && window.setUltronEmotion(${JSONObject.quote(emotionStr)});",
                                    null
                                )
                            }
                        }
                        loadUrl("file:///android_asset/holo_avatar.html")
                        webViewRef.value = this
                    }
                }
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = "$stateStr // $emotionStr • $webStatus",
            color = accentColor,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            letterSpacing = 1.sp,
            modifier = Modifier
                .background(Color(0xDD020E16), RoundedCornerShape(999.dp))
                .border(1.dp, accentColor.copy(alpha = 0.4f), RoundedCornerShape(999.dp))
                .padding(horizontal = 12.dp, vertical = 4.dp)
        )
    }
}
