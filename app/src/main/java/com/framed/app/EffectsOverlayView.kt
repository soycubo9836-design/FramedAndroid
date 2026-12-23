package com.framed.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import kotlin.math.min
import kotlin.random.Random

/**
 * Draws "film" effects on top of the camera preview: grain, halation, light leaks.
 * These are preview-only effects to simulate the chosen look.
 */
class EffectsOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var grain: Int = 10        // 0..100
        set(value) { field = value.coerceIn(0, 100); invalidate() }
    var halation: Int = 0      // 0..100
        set(value) { field = value.coerceIn(0, 100); invalidate() }
    var lightLeak: Int = 0     // 0..100
        set(value) { field = value.coerceIn(0, 100); invalidate() }

    private val grainPaint = Paint().apply { style = Paint.Style.FILL }
    private val halationPaint = Paint().apply { style = Paint.Style.FILL }
    private val leakPaint = Paint().apply { style = Paint.Style.FILL }
    private val vignettePaint = Paint().apply { style = Paint.Style.FILL }

    // Pre-generate grain dots positions (stable-ish but refreshed occasionally)
    private var grainDots: FloatArray = FloatArray(0)
    private var grainSeed = 0

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // Light leak: warm gradient from a corner
        if (lightLeak > 0) {
            val alpha = (lightLeak * 1.8f).toInt().coerceIn(0, 160)
            val shader = LinearGradient(
                w * 0.6f, 0f, 0f, h * 0.8f,
                intArrayOf(
                    Color.argb(alpha, 255, 120, 60),
                    Color.argb((alpha * 0.6f).toInt(), 255, 200, 80),
                    Color.argb(0, 255, 200, 80)
                ),
                floatArrayOf(0f, 0.35f, 1f),
                Shader.TileMode.CLAMP
            )
            leakPaint.shader = shader
            canvas.drawRect(0f, 0f, w, h, leakPaint)

            // secondary leak
            val a2 = (lightLeak * 1.2f).toInt().coerceIn(0, 120)
            val shader2 = RadialGradient(
                w * 0.85f, h * 0.2f, min(w, h) * 0.6f,
                intArrayOf(Color.argb(a2, 255, 80, 120), Color.argb(0, 255, 80, 120)),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
            leakPaint.shader = shader2
            canvas.drawRect(0f, 0f, w, h, leakPaint)
        }

        // Halation: soft red/orange glow from center (simulates film halation)
        if (halation > 0) {
            val alpha = (halation * 1.2f).toInt().coerceIn(0, 110)
            val radius = min(w, h) * (0.35f + halation / 200f)
            val shader = RadialGradient(
                w * 0.5f, h * 0.45f, radius,
                intArrayOf(
                    Color.argb((alpha * 0.4f).toInt(), 255, 90, 60),
                    Color.argb(alpha, 255, 70, 40),
                    Color.argb(0, 255, 70, 40)
                ),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
            halationPaint.shader = shader
            canvas.drawRect(0f, 0f, w, h, halationPaint)
        }

        // Vignette (subtle, adds to film look when effects active)
        if (grain > 20 || halation > 10 || lightLeak > 10) {
            val strength = ((grain + halation + lightLeak) / 3 * 0.9f).toInt().coerceIn(20, 120)
            val shader = RadialGradient(
                w * 0.5f, h * 0.5f, min(w, h) * 0.85f,
                intArrayOf(Color.argb(0, 0, 0, 0), Color.argb(strength, 0, 0, 0)),
                floatArrayOf(0.5f, 1f),
                Shader.TileMode.CLAMP
            )
            vignettePaint.shader = shader
            canvas.drawRect(0f, 0f, w, h, vignettePaint)
        }

        // Grain: draw random small dots
        if (grain > 0) {
            val dotCount = (grain * 18).coerceIn(0, 1800)
            if (grainDots.size != dotCount * 2) {
                val rnd = Random(grainSeed)
                grainDots = FloatArray(dotCount * 2) {
                    if (it % 2 == 0) rnd.nextFloat() * w else rnd.nextFloat() * h
                }
            }
            // vary grain slightly each frame
            grainSeed = (grainSeed + 1) % 100
            val alpha = (grain * 0.9f).toInt().coerceIn(10, 90)
            grainPaint.color = Color.argb(alpha, 255, 255, 255)
            // draw as points in batches
            val r = Random(grainSeed)
            val size = if (grain > 60) 3f else 2f
            for (i in 0 until dotCount) {
                val x = r.nextFloat() * w
                val y = r.nextFloat() * h
                grainPaint.alpha = (alpha * (0.4f + r.nextFloat() * 0.6f)).toInt().coerceIn(5, 120)
                canvas.drawCircle(x, y, size, grainPaint)
            }
            // trigger redraw for animated grain
            if (grain > 0) postInvalidateOnAnimation()
        }
    }
}
