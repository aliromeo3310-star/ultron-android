package com.ultron.ai

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.view.View
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun UltronAvatarView(
    state: UltronOrbView.State,
    emotion: SoulEmotion,
    micLevel: Float = 0.2f,
    modifier: Modifier = Modifier.size(210.dp)
) {
    val webViewRef = remember { mutableStateOf<WebView?>(null) }

    val stateStr = state.name.uppercase()
    val emotionStr = when (emotion) {
        SoulEmotion.HAPPY -> "HAPPY"
        SoulEmotion.SAD -> "SAD"
        SoulEmotion.ANGRY -> "ANGRY"
        else -> "CARING"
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

    AndroidView(
        modifier = modifier.clip(CircleShape),
        factory = { context ->
            WebView(context).apply {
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

                loadUrl("file:///android_asset/vrm_avatar.html")
                webViewRef.value = this
            }
        }
    )
}
