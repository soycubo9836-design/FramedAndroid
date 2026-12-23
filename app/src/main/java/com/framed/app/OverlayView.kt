package com.framed.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

class OverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(90, 255, 255, 255)
        strokeWidth = 1.5f
        style = Paint.Style.STROKE
    }
    private val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(230, 255, 255, 255)
        strokeWidth = 3f
        style = Paint.Style.STROKE
    }
    private val frameShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(140, 0, 0, 0)
        strokeWidth = 7f
        style = Paint.Style.STROKE
    }
    private val frameFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(18, 255, 255, 255)
        style = Paint.Style.FILL
    }
    private val markedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(245, 124, 255, 178)
        strokeWidth = 4f
        style = Paint.Style.STROKE
    }
    private val markedFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(28, 124, 255, 178)
        style = Paint.Style.FILL
    }
    private val horizonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(200, 124, 255, 178)
        strokeWidth = 4f
        style = Paint.Style.STROKE
    }
    private val horizonBadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(235, 255, 209, 102)
        strokeWidth = 5f
        style = Paint.Style.STROKE
    }
    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(245, 124, 255, 178)
        strokeWidth = 8f
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val arrowFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(245, 124, 255, 178)
        style = Paint.Style.FILL
    }
    private val textBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(170, 0, 0, 0)
        style = Paint.Style.FILL
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 40f
        style = Paint.Style.FILL
        isFakeBoldText = true
    }
    private val smallText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(230, 220, 255, 235)
        textSize = 30f
        style = Paint.Style.FILL
    }
    private val dimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(90, 0, 0, 0)
        style = Paint.Style.FILL
    }

    var horizonRatio: Float = 0.5f
        set(value) { field = value.coerceIn(0f, 1f); invalidate() }
    var horizonTilt: Float = 0f
        set(value) { field = value.coerceIn(-1f, 1f); invalidate() }
    var frameRectNorm: FrameRect = FrameRect(0.15f, 0.2f, 0.85f, 0.75f)
        set(value) { field = value; invalidate() }
    var marked: Boolean = false
        set(value) { field = value; invalidate() }
    var moveInstruction: String = "Apunta a algo. Encuentro el encuadre."
        set(value) { field = value; invalidate() }
    var aligned: Boolean = false
        set(value) { field = value; invalidate() }
    var showGuides: Boolean = true
        set(value) { field = value; invalidate() }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!showGuides) return
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // subtle thirds grid
        val t1x = w / 3f; val t2x = 2f * w / 3f
        val t1y = h / 3f; val t2y = 2f * h / 3f
        for (x in listOf(t1x, t2x)) canvas.drawLine(x, 0f, x, h, gridPaint)
        for (y in listOf(t1y, t2y)) canvas.drawLine(0f, y, w, y, gridPaint)

        // Suggested/marked frame (the "shot inside")
        val fr = RectF(
            frameRectNorm.left * w,
            frameRectNorm.top * h,
            frameRectNorm.right * w,
            frameRectNorm.bottom * h
        )
        val paint = if (marked) markedPaint else framePaint
        val fill = if (marked) markedFill else frameFill
        // dim outside frame slightly
        canvas.drawRect(0f, 0f, w, fr.top, dimPaint)
        canvas.drawRect(0f, fr.bottom, w, h, dimPaint)
        canvas.drawRect(0f, fr.top, fr.left, fr.bottom, dimPaint)
        canvas.drawRect(fr.right, fr.top, w, fr.bottom, dimPaint)

        canvas.drawRoundRect(fr, 10f, 10f, fill)
        canvas.drawRoundRect(fr, 10f, 10f, frameShadow)
        canvas.drawRoundRect(fr, 10f, 10f, paint)
        drawCorners(canvas, fr, paint)

        // Horizon line
        val centerY = horizonRatio * h
        val tiltOffset = horizonTilt * h * 0.8f
        val leftY = centerY - tiltOffset / 2f
        val rightY = centerY + tiltOffset / 2f
        val hp = if (abs(horizonTilt) < 0.015f) horizonPaint else horizonBadPaint
        canvas.drawLine(0f, leftY, w, rightY, hp)

        // Movement arrow toward frame center when marked
        val cx = w / 2f
        val cy = h / 2f
        val tx = fr.centerX()
        val ty = fr.centerY()
        val dx = tx - cx
        val dy = ty - cy
        val dist = sqrt(dx * dx + dy * dy)
        val minDist = min(w, h) * 0.05f
        if (marked && !aligned && dist > minDist) {
            val arrowLen = (dist * 0.35f).coerceIn(min(w, h) * 0.10f, min(w, h) * 0.22f)
            val ux = dx / dist
            val uy = dy / dist
            val startX = cx + ux * min(w, h) * 0.05f
            val startY = cy + uy * min(w, h) * 0.05f
            val endX = startX + ux * arrowLen
            val endY = startY + uy * arrowLen
            canvas.drawLine(startX, startY, endX, endY, arrowPaint)
            drawArrowHead(canvas, endX, endY, ux, uy)
        } else {
            // center dot
            canvas.drawCircle(cx, cy, 6f, arrowFill)
            canvas.drawCircle(cx, cy, 28f, paint)
        }

        // Label
        val label = if (marked) (if (aligned) "✓ Encuadre listo" else moveInstruction) else "Toca ✦ para marcar el encuadre"
        val sub = if (marked) "Encuadre marcado" else "Apunta a algo. Encuentro el encuadre."
        val textW = kotlin.math.max(textPaint.measureText(label), smallText.measureText(sub))
        val padX = 26f
        val padY = 16f
        val boxCx = w / 2f
        val top = h * 0.14f - 44f - padY
        val bottom = h * 0.14f + padY + 34f
        canvas.drawRoundRect(boxCx - textW / 2f - padX, top, boxCx + textW / 2f + padX, bottom, 28f, 28f, textBg)
        canvas.drawText(label, boxCx - textPaint.measureText(label) / 2f, h * 0.14f, textPaint)
        canvas.drawText(sub, boxCx - smallText.measureText(sub) / 2f, h * 0.14f + 36f, smallText)
    }

    private fun drawCorners(canvas: Canvas, r: RectF, paint: Paint) {
        val c = 26f
        val p = Paint(paint).apply { strokeWidth = 5f }
        // top-left
        canvas.drawLine(r.left, r.top, r.left + c, r.top, p)
        canvas.drawLine(r.left, r.top, r.left, r.top + c, p)
        // top-right
        canvas.drawLine(r.right - c, r.top, r.right, r.top, p)
        canvas.drawLine(r.right, r.top, r.right, r.top + c, p)
        // bottom-left
        canvas.drawLine(r.left, r.bottom, r.left + c, r.bottom, p)
        canvas.drawLine(r.left, r.bottom - c, r.left, r.bottom, p)
        // bottom-right
        canvas.drawLine(r.right - c, r.bottom, r.right, r.bottom, p)
        canvas.drawLine(r.right, r.bottom - c, r.right, r.bottom, p)
    }

    private fun drawArrowHead(canvas: Canvas, tipX: Float, tipY: Float, ux: Float, uy: Float) {
        val size = 28f
        val angle = atan2(uy, ux)
        val a1 = angle + Math.PI * 0.78
        val a2 = angle - Math.PI * 0.78
        val p = Path()
        p.moveTo(tipX, tipY)
        p.lineTo(tipX + (cos(a1) * size).toFloat(), tipY + (sin(a1) * size).toFloat())
        p.lineTo(tipX + (cos(a2) * size).toFloat(), tipY + (sin(a2) * size).toFloat())
        p.close()
        canvas.drawPath(p, arrowFill)
    }
}
