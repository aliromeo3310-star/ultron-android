package com.ultron.ai

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.view.View
import android.webkit.WebChromeClient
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun UltronAvatarView(
    state: UltronOrbView.State,
    emotion: SoulEmotion,
    micLevel: Float = 0.2f,
    modifier: Modifier = Modifier.size(210.dp)
) {
    val context = LocalContext.current
    val webViewRef = remember { mutableStateOf<WebView?>(null) }
    val htmlAsset = remember {
        try {
            context.assets.open("vrm_avatar.html").bufferedReader().use { it.readText() }
        } catch (_: Exception) {
            "<html><body style='color:#00f0ff;font-family:monospace;text-align:center;'>Avatar asset missing</body></html>"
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
                .clip(CircleShape)
                .border(1.5.dp, accentColor.copy(alpha = 0.65f), CircleShape)
                .background(Color(0xFF020B0E)),
            contentAlignment = Alignment.Center
        ) {
            AndroidView(
                modifier = Modifier.matchParentSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        setBackgroundColor(AndroidColor.TRANSPARENT)
                        setLayerType(View.LAYER_TYPE_HARDWARE, null)
                        overScrollMode = View.OVER_SCROLL_NEVER
                        isVerticalScrollBarEnabled = false
                        isHorizontalScrollBarEnabled = false

                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            allowFileAccess = true
                            allowContentAccess = true
                            @Suppress("DEPRECATION")
                            allowFileAccessFromFileURLs = true
                            @Suppress("DEPRECATION")
                            allowUniversalAccessFromFileURLs = true
                            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                            mediaPlaybackRequiresUserGesture = false
                            cacheMode = WebSettings.LOAD_DEFAULT
                        }

                        webChromeClient = WebChromeClient()
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                view?.evaluateJavascript("if (window.setUltronState) window.setUltronState('$stateStr');", null)
                                view?.evaluateJavascript("if (window.setUltronEmotion) window.setUltronEmotion('$emotionStr');", null)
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
            text = "$stateStr // $emotionStr",
            color = accentColor,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier
                .background(Color(0xCC020E12), RoundedCornerShape(999.dp))
                .border(1.dp, accentColor.copy(alpha = 0.6f), RoundedCornerShape(999.dp))
                .padding(horizontal = 12.dp, vertical = 3.dp)
        )
    }
}
