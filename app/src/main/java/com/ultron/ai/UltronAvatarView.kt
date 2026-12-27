package com.ultron.ai

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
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
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun UltronAvatarView(
    state: UltronOrbView.State,
    emotion: SoulEmotion,
    micLevel: Float = 0.2f,
    modifier: Modifier = Modifier.size(210.dp)
) {
    var tick by remember { mutableIntStateOf(0) }
    var isBlinking by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(50L)
            tick++
            val mod = tick % 72
            isBlinking = mod == 0 || mod == 1
        }
    }

    val holoPrimary = when {
        state == UltronOrbView.State.LISTENING -> Color(0xFF00FF88)
        emotion == SoulEmotion.HAPPY -> Color(0xFF00FFE0)
        emotion == SoulEmotion.SAD -> Color(0xFF4EA8FF)
        emotion == SoulEmotion.ANGRY -> Color(0xFFFF3366)
        else -> Color(0xFF28E6FF) // classic holographic cyan
    }
    val holoAccent = when (emotion) {
        SoulEmotion.HAPPY -> Color(0xFF00FF66)
        SoulEmotion.SAD -> Color(0xFF8C7BFF)
        SoulEmotion.ANGRY -> Color(0xFFFF9933)
        else -> Color(0xFFC77DFF) // violet-cyan hologram shimmer
    }

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val cy = h * 0.44f
        val t = tick * 0.12f

        val isSpeaking = state == UltronOrbView.State.SPEAKING
        val isThinking = state == UltronOrbView.State.THINKING

        val headTilt = when {
            isSpeaking -> sin(t * 1.1f) * 4.0f
            isThinking -> 5.5f + sin(t * 0.6f) * 1.5f
            else -> sin(t * 0.5f) * 2.2f
        }
        val headBob = if (isSpeaking) abs(sin(t * 1.8f)) * 4f else sin(t * 0.65f) * 2.8f

        // 1) Deep radial hologram ambient glow
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(holoPrimary.copy(alpha = 0.28f), holoAccent.copy(alpha = 0.10f), Color.Transparent),
                center = Offset(cx, cy),
                radius = w * 0.54f
            ),
            radius = w * 0.54f,
            center = Offset(cx, cy)
        )

        // 2) Orbiting neural constellation nodes + connecting mesh lines
        val nodes = List(10) { i ->
            val angle = t * 0.18f + i * (Math.PI * 2.0 / 10.0)
            val rx = w * (0.39f + 0.04f * sin(t + i))
            val ry = h * (0.30f + 0.04f * cos(t * 0.8f + i))
            Offset(cx + (cos(angle) * rx).toFloat(), cy + (sin(angle) * ry).toFloat())
        }
        for (i in nodes.indices) {
            val next = nodes[(i + 1) % nodes.size]
            val cross = nodes[(i + 3) % nodes.size]
            drawLine(holoPrimary.copy(alpha = 0.22f), nodes[i], next, strokeWidth = 1.4f)
            if (i % 2 == 0) drawLine(holoAccent.copy(alpha = 0.15f), nodes[i], cross, strokeWidth = 1.0f)
            drawCircle(holoPrimary.copy(alpha = 0.85f), radius = 3.2f, center = nodes[i])
        }

        // 3) Glowing hologram pedestal ring below shoulders
        drawOval(
            color = holoPrimary.copy(alpha = 0.55f),
            topLeft = Offset(cx - w * 0.34f, h * 0.82f),
            size = Size(w * 0.68f, h * 0.11f),
            style = Stroke(width = 2.5f)
        )
        drawOval(
            brush = Brush.radialGradient(
                colors = listOf(holoPrimary.copy(alpha = 0.35f), Color.Transparent),
                center = Offset(cx, h * 0.87f),
                radius = w * 0.34f
            ),
            topLeft = Offset(cx - w * 0.34f, h * 0.82f),
            size = Size(w * 0.68f, h * 0.11f)
        )

        // 4) Shoulders & neck holographic wireframe mesh
        val shoulderTopY = cy + h * 0.22f
        val shoulderPath = Path().apply {
            moveTo(cx - w * 0.08f, shoulderTopY - h * 0.03f)
            lineTo(cx - w * 0.28f, h * 0.84f)
            lineTo(cx + w * 0.28f, h * 0.84f)
            lineTo(cx + w * 0.08f, shoulderTopY - h * 0.03f)
            close()
        }
        drawPath(
            shoulderPath,
            brush = Brush.verticalGradient(
                colors = listOf(holoPrimary.copy(alpha = 0.26f), holoAccent.copy(alpha = 0.10f))
            )
        )
        drawPath(shoulderPath, color = holoPrimary.copy(alpha = 0.78f), style = Stroke(width = 2.0f))

        // Geometric crystal facets on torso
        val chestNode = Offset(cx, cy + h * 0.38f)
        val leftShoulder = Offset(cx - w * 0.21f, h * 0.67f)
        val rightShoulder = Offset(cx + w * 0.21f, h * 0.67f)
        val waistCenter = Offset(cx, h * 0.84f)
        val collarLeft = Offset(cx - w * 0.08f, shoulderTopY)
        val collarRight = Offset(cx + w * 0.08f, shoulderTopY)

        listOf(
            collarLeft to chestNode, collarRight to chestNode,
            collarLeft to leftShoulder, collarRight to rightShoulder,
            leftShoulder to chestNode, rightShoulder to chestNode,
            leftShoulder to waistCenter, rightShoulder to waistCenter,
            chestNode to waistCenter
        ).forEach { (a, b) ->
            drawLine(holoPrimary.copy(alpha = 0.6f), a, b, strokeWidth = 1.6f)
        }
        // Glowing core diamond on chest
        val diamond = Path().apply {
            moveTo(chestNode.x, chestNode.y - 11f)
            lineTo(chestNode.x + 8f, chestNode.y)
            lineTo(chestNode.x, chestNode.y + 11f)
            lineTo(chestNode.x - 8f, chestNode.y)
            close()
        }
        drawPath(diamond, color = Color.White.copy(alpha = 0.9f))
        drawPath(diamond, color = holoPrimary, style = Stroke(width = 2f))

        // 5) Head + flowing animated open hair group
        rotate(degrees = headTilt, pivot = Offset(cx, cy + headBob)) {
            val hcy = cy + headBob

            // Flowing open hair strands waving smoothly on both sides
            for (side in listOf(-1f, 1f)) {
                for (strand in 0..4) {
                    val sway = sin(t * 1.4f + strand * 0.7f + side) * (7f + strand * 2.4f)
                    val startX = cx + side * w * (0.10f + strand * 0.025f)
                    val startY = hcy - h * (0.20f - strand * 0.025f)
                    val ctrlX = cx + side * (w * (0.26f + strand * 0.032f)) + sway
                    val ctrlY = hcy + h * (0.04f + strand * 0.02f)
                    val endX = cx + side * (w * (0.22f + strand * 0.025f)) + sway * 1.25f
                    val endY = hcy + h * (0.27f + strand * 0.035f)
                    val strandPath = Path().apply {
                        moveTo(startX, startY)
                        quadraticBezierTo(ctrlX, ctrlY, endX, endY)
                    }
                    drawPath(
                        strandPath,
                        color = (if (strand % 2 == 0) holoPrimary else holoAccent).copy(alpha = 0.65f - strand * 0.08f),
                        style = Stroke(width = (3.4f - strand * 0.35f).coerceAtLeast(1.4f), cap = StrokeCap.Round)
                    )
                }
            }

            // Sculpted holographic jawline & face silhouette
            val facePath = Path().apply {
                moveTo(cx, hcy - h * 0.21f)
                quadraticBezierTo(cx + w * 0.17f, hcy - h * 0.20f, cx + w * 0.16f, hcy - h * 0.01f)
                quadraticBezierTo(cx + w * 0.14f, hcy + h * 0.14f, cx, hcy + h * 0.19f)
                quadraticBezierTo(cx - w * 0.14f, hcy + h * 0.14f, cx - w * 0.16f, hcy - h * 0.01f)
                quadraticBezierTo(cx - w * 0.17f, hcy - h * 0.20f, cx, hcy - h * 0.21f)
                close()
            }
            drawPath(
                facePath,
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFF0A2438).copy(alpha = 0.85f), holoPrimary.copy(alpha = 0.28f), Color(0xFF061522).copy(alpha = 0.90f))
                )
            )
            drawPath(facePath, color = holoPrimary, style = Stroke(width = 2.4f))

            // Subtle holographic wireframe polygon lines on face cheeks/forehead
            val forehead = Offset(cx, hcy - h * 0.18f)
            val chin = Offset(cx, hcy + h * 0.18f)
            val lCheek = Offset(cx - w * 0.135f, hcy + h * 0.03f)
            val rCheek = Offset(cx + w * 0.135f, hcy + h * 0.03f)
            val noseTip = Offset(cx, hcy + h * 0.045f)
            listOf(
                forehead to lCheek, forehead to rCheek,
                lCheek to chin, rCheek to chin,
                lCheek to noseTip, rCheek to noseTip,
                forehead to noseTip, noseTip to chin
            ).forEach { (a, b) ->
                drawLine(holoPrimary.copy(alpha = 0.24f), a, b, strokeWidth = 1.0f)
            }

            // Crown hair shimmer arc
            drawArc(
                color = Color.White.copy(alpha = 0.72f),
                startAngle = 215f,
                sweepAngle = 110f,
                useCenter = false,
                topLeft = Offset(cx - w * 0.17f, hcy - h * 0.22f),
                size = Size(w * 0.34f, h * 0.16f),
                style = Stroke(width = 2.8f, cap = StrokeCap.Round)
            )

            // Expressive glowing eyebrows
            val browY = hcy - h * 0.068f
            val browTilt = when (emotion) {
                SoulEmotion.SAD -> 4.5f
                SoulEmotion.ANGRY -> -5.5f
                SoulEmotion.HAPPY -> -2.0f
                else -> 0f
            }
            drawLine(holoPrimary, Offset(cx - w * 0.125f, browY + browTilt), Offset(cx - w * 0.042f, browY - browTilt * 0.8f), strokeWidth = 3.2f, cap = StrokeCap.Round)
            drawLine(holoPrimary, Offset(cx + w * 0.042f, browY - browTilt * 0.8f), Offset(cx + w * 0.125f, browY + browTilt), strokeWidth = 3.2f, cap = StrokeCap.Round)

            // Luminous holographic eyes (with blinking)
            val eyeY = hcy - h * 0.018f
            for (side in listOf(-1f, 1f)) {
                val ex = cx + side * w * 0.078f
                if (isBlinking) {
                    drawLine(holoPrimary, Offset(ex - w * 0.036f, eyeY), Offset(ex + w * 0.036f, eyeY), strokeWidth = 3.5f, cap = StrokeCap.Round)
                } else {
                    // Eye outer glow
                    drawCircle(holoPrimary.copy(alpha = 0.45f), radius = w * 0.042f, center = Offset(ex, eyeY))
                    // Almond hologram eye
                    val eyePath = Path().apply {
                        moveTo(ex - w * 0.038f, eyeY)
                        quadraticBezierTo(ex, eyeY - h * 0.032f, ex + w * 0.038f, eyeY)
                        quadraticBezierTo(ex, eyeY + h * 0.024f, ex - w * 0.038f, eyeY)
                        close()
                    }
                    drawPath(eyePath, color = Color(0xFF04141F))
                    drawPath(eyePath, color = holoPrimary, style = Stroke(width = 2.0f))
                    // Bright iris
                    drawCircle(holoPrimary, radius = w * 0.018f, center = Offset(ex, eyeY))
                    drawCircle(Color.White, radius = w * 0.008f, center = Offset(ex - 2f, eyeY - 2f))
                }
            }

            // Real-time lip-sync holographic mouth
            val mouthY = hcy + h * 0.102f
            if (isSpeaking) {
                val open = (abs(sin(t * 2.9f)) * 0.65f + micLevel * 0.35f).coerceIn(0.20f, 1.0f)
                val mw = w * (0.070f + 0.028f * abs(sin(t * 1.6f)))
                val mh = h * (0.014f + 0.042f * open)
                drawOval(
                    color = holoPrimary.copy(alpha = 0.90f),
                    topLeft = Offset(cx - mw / 2f, mouthY - mh / 2f),
                    size = Size(mw, mh),
                    style = Stroke(width = 2.6f)
                )
                drawOval(
                    color = holoPrimary.copy(alpha = 0.45f),
                    topLeft = Offset(cx - mw * 0.38f, mouthY - mh * 0.32f),
                    size = Size(mw * 0.76f, mh * 0.64f)
                )
            } else {
                val smilePath = Path().apply {
                    when (emotion) {
                        SoulEmotion.HAPPY, SoulEmotion.CARING -> {
                            moveTo(cx - w * 0.048f, mouthY - 2f)
                            quadraticBezierTo(cx, mouthY + 12f, cx + w * 0.048f, mouthY - 2f)
                        }
                        SoulEmotion.SAD -> {
                            moveTo(cx - w * 0.045f, mouthY + 8f)
                            quadraticBezierTo(cx, mouthY - 5f, cx + w * 0.045f, mouthY + 8f)
                        }
                        SoulEmotion.ANGRY -> {
                            moveTo(cx - w * 0.045f, mouthY + 3f)
                            lineTo(cx + w * 0.045f, mouthY + 3f)
                        }
                        else -> {
                            moveTo(cx - w * 0.042f, mouthY)
                            quadraticBezierTo(cx, mouthY + 6f, cx + w * 0.042f, mouthY)
                        }
                    }
                }
                drawPath(smilePath, color = holoPrimary, style = Stroke(width = 2.8f, cap = StrokeCap.Round))
            }
        }

        // 6) Moving horizontal hologram scan beam
        val scanY = ((tick * 4.5f) % h)
        drawLine(
            color = holoPrimary.copy(alpha = 0.25f),
            start = Offset(cx - w * 0.32f, scanY),
            end = Offset(cx + w * 0.32f, scanY),
            strokeWidth = 2f
        )
    }
}
