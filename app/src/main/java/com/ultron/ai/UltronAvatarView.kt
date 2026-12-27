package com.ultron.ai

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.sin

@Composable
fun UltronAvatarView(
    state: UltronOrbView.State,
    emotion: SoulEmotion,
    micLevel: Float = 0.2f,
    modifier: Modifier = Modifier.size(190.dp)
) {
    var tick by remember { mutableIntStateOf(0) }
    var isBlinking by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(55L)
            tick++
            val mod = tick % 65
            isBlinking = mod == 0 || mod == 1
        }
    }

    val auraColor = when {
        state == UltronOrbView.State.LISTENING -> Color(0xFF00F0FF)
        emotion == SoulEmotion.HAPPY -> Color(0xFF00FF88)
        emotion == SoulEmotion.SAD -> Color(0xFF5FA8FF)
        emotion == SoulEmotion.ANGRY -> Color(0xFFFF3355)
        else -> Color(0xFFFF7BD5) // warm caring pink-cyan glow
    }

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val cy = h / 2f
        val t = tick * 0.14f

        val isSpeaking = state == UltronOrbView.State.SPEAKING
        val isThinking = state == UltronOrbView.State.THINKING

        // Gentle head sway + subtle vertical bob/nod
        val headTilt = when {
            isSpeaking -> sin(t * 1.1f) * 3.8f
            isThinking -> 5.0f + sin(t * 0.6f) * 1.5f
            else -> sin(t * 0.55f) * 2.0f
        }
        val headBob = if (isSpeaking) abs(sin(t * 1.9f)) * 4f else sin(t * 0.6f) * 2.5f

        // Background glowing ring
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(auraColor.copy(alpha = 0.36f), Color.Transparent),
                center = Offset(cx, cy),
                radius = w * 0.52f
            ),
            radius = w * 0.50f,
            center = Offset(cx, cy)
        )
        drawCircle(
            color = auraColor.copy(alpha = 0.55f),
            radius = w * 0.45f,
            center = Offset(cx, cy),
            style = Stroke(width = 3f)
        )

        // Animated head group
        rotate(degrees = headTilt, pivot = Offset(cx, cy + headBob)) {
            val headCy = cy + headBob

            // Long dark stylized hair behind head
            drawOval(
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFF14182B), Color(0xFF231942), Color(0xFF0A0D18))
                ),
                topLeft = Offset(cx - w * 0.30f, headCy - h * 0.31f),
                size = Size(w * 0.60f, h * 0.68f)
            )
            // Hair neon highlight strands
            drawArc(
                color = auraColor.copy(alpha = 0.55f),
                startAngle = 200f,
                sweepAngle = 140f,
                useCenter = false,
                topLeft = Offset(cx - w * 0.27f, headCy - h * 0.29f),
                size = Size(w * 0.54f, h * 0.40f),
                style = Stroke(width = 4f, cap = StrokeCap.Round)
            )

            // Neck & shoulders silhouette
            drawRoundRect(
                color = Color(0xFFF3CFC0),
                topLeft = Offset(cx - w * 0.06f, headCy + h * 0.16f),
                size = Size(w * 0.12f, h * 0.14f),
                cornerRadius = CornerRadius(12f, 12f)
            )
            drawArc(
                color = Color(0xFF0E1D28),
                startAngle = 180f,
                sweepAngle = 180f,
                useCenter = true,
                topLeft = Offset(cx - w * 0.27f, headCy + h * 0.24f),
                size = Size(w * 0.54f, h * 0.34f)
            )

            // Soft glowing face
            drawOval(
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFFFFE5D9), Color(0xFFF4C7B5))
                ),
                topLeft = Offset(cx - w * 0.21f, headCy - h * 0.23f),
                size = Size(w * 0.42f, h * 0.45f)
            )

            // Front bangs (soft layered fringe)
            val bangs = Path().apply {
                moveTo(cx - w * 0.21f, headCy - h * 0.05f)
                quadraticBezierTo(cx - w * 0.18f, headCy - h * 0.28f, cx, headCy - h * 0.27f)
                quadraticBezierTo(cx + w * 0.18f, headCy - h * 0.28f, cx + w * 0.21f, headCy - h * 0.05f)
                quadraticBezierTo(cx + w * 0.12f, headCy - h * 0.15f, cx + w * 0.04f, headCy - h * 0.11f)
                quadraticBezierTo(cx - w * 0.02f, headCy - h * 0.18f, cx - w * 0.09f, headCy - h * 0.11f)
                quadraticBezierTo(cx - w * 0.15f, headCy - h * 0.15f, cx - w * 0.21f, headCy - h * 0.05f)
                close()
            }
            drawPath(bangs, color = Color(0xFF191D32))

            // Subtle blush on cheeks
            val blushColor = if (emotion == SoulEmotion.ANGRY) Color(0x55FF3355) else Color(0x45FF8FAB)
            drawOval(
                color = blushColor,
                topLeft = Offset(cx - w * 0.16f, headCy + h * 0.02f),
                size = Size(w * 0.09f, h * 0.04f)
            )
            drawOval(
                color = blushColor,
                topLeft = Offset(cx + w * 0.07f, headCy + h * 0.02f),
                size = Size(w * 0.09f, h * 0.04f)
            )

            // Expressive eyebrows based on emotion
            val browY = headCy - h * 0.065f
            val leftBrowStart = Offset(cx - w * 0.145f, browY + if (emotion == SoulEmotion.SAD) 4f else if (emotion == SoulEmotion.ANGRY) -4f else 0f)
            val leftBrowEnd = Offset(cx - w * 0.055f, browY + if (emotion == SoulEmotion.SAD) -4f else if (emotion == SoulEmotion.ANGRY) 6f else if (emotion == SoulEmotion.HAPPY) -3f else 0f)
            val rightBrowStart = Offset(cx + w * 0.055f, leftBrowEnd.y)
            val rightBrowEnd = Offset(cx + w * 0.145f, leftBrowStart.y)

            drawLine(Color(0xFF2B2338), leftBrowStart, leftBrowEnd, strokeWidth = 4.5f, cap = StrokeCap.Round)
            drawLine(Color(0xFF2B2338), rightBrowStart, rightBrowEnd, strokeWidth = 4.5f, cap = StrokeCap.Round)

            // Animated eyes (blink + iris glow)
            val eyeY = headCy - h * 0.01f
            val eyePositions = listOf(cx - w * 0.095f, cx + w * 0.095f)
            eyePositions.forEach { ex ->
                if (isBlinking) {
                    drawLine(
                        color = Color(0xFF1F1A2C),
                        start = Offset(ex - w * 0.04f, eyeY),
                        end = Offset(ex + w * 0.04f, eyeY),
                        strokeWidth = 5f,
                        cap = StrokeCap.Round
                    )
                } else {
                    drawOval(
                        color = Color.White,
                        topLeft = Offset(ex - w * 0.043f, eyeY - h * 0.036f),
                        size = Size(w * 0.086f, h * 0.068f)
                    )
                    drawCircle(
                        color = auraColor.copy(alpha = 0.9f),
                        radius = w * 0.028f,
                        center = Offset(ex, eyeY)
                    )
                    drawCircle(
                        color = Color(0xFF12121F),
                        radius = w * 0.015f,
                        center = Offset(ex, eyeY)
                    )
                    // Eye sparkle highlight
                    drawCircle(
                        color = Color.White,
                        radius = w * 0.008f,
                        center = Offset(ex - w * 0.010f, eyeY - h * 0.012f)
                    )
                }
            }

            // Small cute nose
            drawLine(
                color = Color(0xFFD69F8E),
                start = Offset(cx, headCy + h * 0.035f),
                end = Offset(cx - 2f, headCy + h * 0.065f),
                strokeWidth = 3f,
                cap = StrokeCap.Round
            )

            // Real-time lip-sync animated mouth
            val mouthCy = headCy + h * 0.115f
            if (isSpeaking) {
                val openAmount = (abs(sin(t * 2.8f)) * 0.65f + (micLevel * 0.35f)).coerceIn(0.18f, 1.0f)
                val mouthW = w * (0.08f + 0.04f * abs(sin(t * 1.7f)))
                val mouthH = h * (0.02f + 0.055f * openAmount)
                drawOval(
                    color = Color(0xFF7B2135),
                    topLeft = Offset(cx - mouthW / 2f, mouthCy - mouthH / 2f),
                    size = Size(mouthW, mouthH)
                )
                drawOval(
                    color = Color(0xFFFF758F),
                    topLeft = Offset(cx - mouthW * 0.30f, mouthCy + mouthH * 0.05f),
                    size = Size(mouthW * 0.60f, mouthH * 0.35f)
                )
            } else {
                val mouthPath = Path().apply {
                    when (emotion) {
                        SoulEmotion.HAPPY, SoulEmotion.CARING -> {
                            moveTo(cx - w * 0.055f, mouthCy - 2f)
                            quadraticBezierTo(cx, mouthCy + 14f, cx + w * 0.055f, mouthCy - 2f)
                        }
                        SoulEmotion.SAD -> {
                            moveTo(cx - w * 0.05f, mouthCy + 8f)
                            quadraticBezierTo(cx, mouthCy - 6f, cx + w * 0.05f, mouthCy + 8f)
                        }
                        SoulEmotion.ANGRY -> {
                            moveTo(cx - w * 0.05f, mouthCy + 3f)
                            lineTo(cx + w * 0.05f, mouthCy + 3f)
                        }
                        else -> {
                            moveTo(cx - w * 0.045f, mouthCy)
                            quadraticBezierTo(cx, mouthCy + 8f, cx + w * 0.045f, mouthCy)
                        }
                    }
                }
                drawPath(mouthPath, color = Color(0xFFB5485F), style = Stroke(width = 4.5f, cap = StrokeCap.Round))
            }
        }
    }
}
