package com.ultron.ai

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SweepGradient
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.sin

class UltronEdgeGlowView(context: Context) : View(context) {

    enum class GlowState {
        IDLE, LISTENING, THINKING, ACTING, SPEAKING
    }

    private var glowState: GlowState = GlowState.LISTENING
    private var phase: Float = 0f
    private var animator: ValueAnimator? = null

    private val rect = RectF()
    private val shaderMatrix = Matrix()
    private var sweepGradient: SweepGradient? = null

    private val outerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    private val innerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    private val colors = intArrayOf(
        Color.parseColor("#00F0FF"),
        Color.parseColor("#0077FF"),
        Color.parseColor("#00FFE0"),
        Color.parseColor("#003B73"),
        Color.parseColor("#00F0FF")
    )

    private val density = resources.displayMetrics.density

    fun setState(state: GlowState) {
        glowState = state
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            sweepGradient = SweepGradient(w / 2f, h / 2f, colors, null)
            outerPaint.shader = sweepGradient
            innerPaint.shader = sweepGradient
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        startAnimation()
    }

    override fun onDetachedFromWindow() {
        stopAnimation()
        super.onDetachedFromWindow()
    }

    private fun startAnimation() {
        if (animator?.isRunning == true) return
        animator = ValueAnimator.ofFloat(0f, 360f).apply {
            duration = 2800L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { anim ->
                phase = anim.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun stopAnimation() {
        animator?.cancel()
        animator = null
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val gradient = sweepGradient ?: return
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val rad = Math.toRadians(phase.toDouble())
        val pulse = (0.5 + 0.5 * sin(rad * 2.0)).toFloat()

        val speedMultiplier = when (glowState) {
            GlowState.IDLE -> 0.5f
            GlowState.LISTENING -> 1.0f
            GlowState.THINKING -> 1.8f
            GlowState.ACTING -> 2.4f
            GlowState.SPEAKING -> 1.5f
        }

        val outerAlpha = when (glowState) {
            GlowState.IDLE -> (50 + 35 * pulse).toInt()
            GlowState.LISTENING -> (95 + 65 * pulse).toInt()
            GlowState.THINKING -> (120 + 60 * pulse).toInt()
            GlowState.ACTING -> (145 + 70 * pulse).toInt()
            GlowState.SPEAKING -> (135 + 85 * pulse).toInt()
        }

        val innerAlpha = (outerAlpha + 70).coerceAtMost(255)
        val strokeBase = when (glowState) {
            GlowState.IDLE -> 4f
            GlowState.LISTENING -> 7f + 2f * pulse
            GlowState.THINKING -> 8f + 3f * pulse
            GlowState.ACTING -> 10f + 3f * pulse
            GlowState.SPEAKING -> 9f + 4f * pulse
        }

        val cornerRadius = 30f * density
        val outerWidth = strokeBase * 2.2f * density
        val innerWidth = (strokeBase * 0.65f) * density

        shaderMatrix.setRotate(phase * speedMultiplier, w / 2f, h / 2f)
        gradient.setLocalMatrix(shaderMatrix)

        outerPaint.strokeWidth = outerWidth
        outerPaint.alpha = outerAlpha
        val outerInset = outerWidth * 0.25f
        rect.set(outerInset, outerInset, w - outerInset, h - outerInset)
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, outerPaint)

        innerPaint.strokeWidth = innerWidth
        innerPaint.alpha = innerAlpha
        val innerInset = innerWidth * 0.5f
        rect.set(innerInset, innerInset, w - innerInset, h - innerInset)
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, innerPaint)
    }
}
