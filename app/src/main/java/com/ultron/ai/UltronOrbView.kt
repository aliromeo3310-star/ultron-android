package com.ultron.ai

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import kotlin.math.sin

class UltronOrbView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    enum class State { STANDBY, LISTENING, THINKING, SPEAKING }

    var state: State = State.STANDBY
        set(value) {
            field = value
            invalidate()
        }

    private val outerRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val midRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val coreGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    private val rect = RectF()
    private var angle = 0f
    private var pulse = 0f

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val cx = width / 2f
        val cy = height / 2f
        val baseRadius = minOf(width, height) * 0.42f

        val (primaryColor, glowColor, speed, label) = when (state) {
            State.STANDBY -> Quad(Color.parseColor("#00D4FF"), Color.argb(65, 0, 212, 255), 0.7f, "ULTRON")
            State.LISTENING -> Quad(Color.parseColor("#FF2E4C"), Color.argb(110, 255, 46, 76), 2.8f, "LISTENING")
            State.THINKING -> Quad(Color.parseColor("#FFB300"), Color.argb(95, 255, 179, 0), 4.0f, "THINKING")
            State.SPEAKING -> Quad(Color.parseColor("#00F5A0"), Color.argb(105, 0, 245, 160), 2.2f, "SPEAKING")
        }

        angle = (angle + speed) % 360f
        pulse += 0.08f
        val breath = sin(pulse) * 6f

        outerRingPaint.color = primaryColor
        outerRingPaint.strokeWidth = 6f
        rect.set(cx - baseRadius, cy - baseRadius, cx + baseRadius, cy + baseRadius)
        canvas.save()
        canvas.rotate(angle, cx, cy)
        for (i in 0 until 6) {
            canvas.drawArc(rect, i * 60f, 38f, false, outerRingPaint)
        }
        canvas.restore()

        midRingPaint.color = Color.argb(
            170,
            Color.red(primaryColor),
            Color.green(primaryColor),
            Color.blue(primaryColor)
        )
        midRingPaint.strokeWidth = 4f
        val midR = baseRadius * 0.80f
        rect.set(cx - midR, cy - midR, cx + midR, cy + midR)
        canvas.save()
        canvas.rotate(-angle * 1.4f, cx, cy)
        for (i in 0 until 4) {
            canvas.drawArc(rect, i * 90f, 55f, false, midRingPaint)
        }
        canvas.restore()

        coreGlowPaint.color = glowColor
        canvas.drawCircle(cx, cy, baseRadius * 0.62f + breath, coreGlowPaint)

        corePaint.color = Color.parseColor("#090D16")
        canvas.drawCircle(cx, cy, baseRadius * 0.48f, corePaint)

        outerRingPaint.strokeWidth = 3f
        canvas.drawCircle(cx, cy, baseRadius * 0.48f, outerRingPaint)

        textPaint.textSize = baseRadius * 0.19f
        textPaint.color = primaryColor
        val textY = cy - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(label, cx, textY, textPaint)

        postInvalidateOnAnimation()
    }

    private data class Quad(val primary: Int, val glow: Int, val speed: Float, val label: String)
}
