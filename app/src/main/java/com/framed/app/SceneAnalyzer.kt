package com.framed.app

import androidx.camera.core.ImageProxy
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class FrameRect(
    val left: Float,   // 0..1
    val top: Float,    // 0..1
    val right: Float,  // 0..1
    val bottom: Float  // 0..1
)

data class SceneMetrics(
    val score: Int,
    val suggestedZoom: Float,
    val horizonMessage: String,
    val tip: String,
    val exposureLabel: String,
    val balanceLabel: String,
    val interestLabel: String,
    val horizonRatio: Float, // 0..1 top-to-bottom position
    val horizonTilt: Float,  // -1..1 (negative = left lower)
    val subjectX: Float,     // 0..1
    val subjectY: Float,     // 0..1
    val moveX: Float,        // -1..1
    val moveY: Float,        // -1..1
    val moveInstruction: String,
    val suggestedLook: String,
    val lookDescription: String,
    val exposureCompensation: Int, // suggested EV steps
    val frame: FrameRect     // suggested "shot inside" frame
)

object SceneAnalyzer {

    fun analyze(image: ImageProxy): SceneMetrics {
        val plane = image.planes[0]
        val buffer = plane.buffer
        val width = image.width
        val height = image.height
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride

        val sampleW = 96
        val sampleH = 72
        val luma = IntArray(sampleW * sampleH)

        var sum = 0.0
        var sumSq = 0.0
        for (y in 0 until sampleH) {
            val srcY = (y * height) / sampleH
            for (x in 0 until sampleW) {
                val srcX = (x * width) / sampleW
                val idx = srcY * rowStride + srcX * pixelStride
                val v = buffer.get(idx).toInt() and 0xFF
                luma[y * sampleW + x] = v
                sum += v
                sumSq += v * v
            }
        }

        val n = sampleW * sampleH
        val mean = sum / n
        val variance = (sumSq / n) - (mean * mean)
        val contrast = sqrt(max(0.0, variance))

        val exposureDist = abs(mean - 130.0)
        val exposureScore = (100.0 - (exposureDist * 0.9)).coerceIn(0.0, 100.0)
        val contrastScore = ((contrast - 15.0) * 2.2).coerceIn(0.0, 100.0)

        // Horizon estimation
        var bestRow = sampleH / 2
        var bestRowStrength = -1.0
        for (y in 0 until sampleH - 1) {
            var s = 0.0
            for (x in 0 until sampleW) {
                val a = luma[y * sampleW + x]
                val b = luma[(y + 1) * sampleW + x]
                s += abs(a - b)
            }
            val avg = s / sampleW
            if (avg > bestRowStrength) {
                bestRowStrength = avg
                bestRow = y
            }
        }
        val horizonRatio = bestRow.toFloat() / (sampleH - 1).toFloat()

        fun horizonForRange(xStart: Int, xEnd: Int): Int {
            var br = sampleH / 2
            var bs = -1.0
            for (y in 0 until sampleH - 1) {
                var s = 0.0
                var count = 0
                for (x in xStart until xEnd) {
                    val a = luma[y * sampleW + x]
                    val b = luma[(y + 1) * sampleW + x]
                    s += abs(a - b)
                    count++
                }
                val avg = s / max(1, count)
                if (avg > bs) { bs = avg; br = y }
            }
            return br
        }
        val leftH = horizonForRange(0, sampleW / 3)
        val rightH = horizonForRange((2 * sampleW) / 3, sampleW)
        val tilt = ((rightH - leftH).toFloat() / sampleH.toFloat()).coerceIn(-1f, 1f)
        val horizonLevelScore = (100.0 - (abs(tilt) * 400.0)).coerceIn(0.0, 100.0)

        val dThird = min(abs(horizonRatio - (1f / 3f)), abs(horizonRatio - (2f / 3f)))
        val thirdsScore = (100.0 - (dThird * 420.0)).coerceIn(0.0, 100.0)

        // Interest/subject: block with highest local contrast (edge energy).
        val gridCols = 6
        val gridRows = 4
        var bestEnergy = -1.0
        var bestCol = gridCols / 2
        var bestRowBlock = gridRows / 2
        val energies = Array(gridRows) { DoubleArray(gridCols) }
        for (gy in 0 until gridRows) {
            for (gx in 0 until gridCols) {
                val x0 = gx * sampleW / gridCols
                val x1 = ((gx + 1) * sampleW / gridCols).coerceAtMost(sampleW - 1)
                val y0 = gy * sampleH / gridRows
                val y1 = ((gy + 1) * sampleH / gridRows).coerceAtMost(sampleH - 1)
                var e = 0.0
                for (y in y0 until y1) {
                    for (x in x0 until x1) {
                        val c = luma[y * sampleW + x]
                        val r = luma[y * sampleW + (x + 1).coerceAtMost(sampleW - 1)]
                        val d = luma[(y + 1).coerceAtMost(sampleH - 1) * sampleW + x]
                        e += abs(c - r) + abs(c - d)
                    }
                }
                energies[gy][gx] = e
                if (e > bestEnergy) { bestEnergy = e; bestCol = gx; bestRowBlock = gy }
            }
        }
        val subjectX = (bestCol + 0.5f) / gridCols
        val subjectY = (bestRowBlock + 0.5f) / gridRows

        val points = listOf(
            Pair(1f / 3f, 1f / 3f), Pair(2f / 3f, 1f / 3f),
            Pair(1f / 3f, 2f / 3f), Pair(2f / 3f, 2f / 3f)
        )
        val nearest = points.minByOrNull { (px, py) ->
            val dx = subjectX - px; val dy = subjectY - py; dx * dx + dy * dy
        } ?: Pair(2f / 3f, 1f / 3f)
        val minDist = run { val dx = subjectX - nearest.first; val dy = subjectY - nearest.second; sqrt(dx * dx + dy * dy) }
        val subjectPlacementScore = (100.0 - (minDist * 260.0)).coerceIn(0.0, 100.0)

        var leftE = 0.0; var rightE = 0.0
        for (gy in 0 until gridRows) for (gx in 0 until gridCols) {
            if (gx < gridCols / 2) leftE += energies[gy][gx] else rightE += energies[gy][gx]
        }
        val balanceRatio = if (leftE + rightE == 0.0) 1.0 else min(leftE, rightE) / max(leftE, rightE)
        val balanceScore = (balanceRatio * 100.0).coerceIn(0.0, 100.0)

        val horizonConfidence = (bestRowStrength / 35.0).coerceIn(0.0, 1.0)
        val confidenceScore = (horizonConfidence * 100.0)

        val finalScore = (
            exposureScore * 0.20 +
                contrastScore * 0.15 +
                horizonLevelScore * 0.20 +
                thirdsScore * 0.15 +
                subjectPlacementScore * 0.15 +
                balanceScore * 0.10 +
                confidenceScore * 0.05
            ).roundToInt().coerceIn(0, 100)

        val moveX = (nearest.first - subjectX).coerceIn(-1f, 1f)
        val moveY = (nearest.second - subjectY).coerceIn(-1f, 1f)

        val suggestedZoom = suggestZoom(subjectX, subjectY, subjectPlacementScore, horizonRatio, thirdsScore, balanceScore)
        val horizonMessage = when {
            abs(tilt) < 0.015f -> "Horizonte nivelado"
            tilt < 0 -> "Horizonte inclinado: sube el lado izquierdo"
            else -> "Horizonte inclinado: sube el lado derecho"
        }
        val moveInstruction = buildMoveInstruction(moveX, moveY, tilt, suggestedZoom, subjectPlacementScore)
        val (look, lookDesc) = suggestLook(mean, contrast, horizonRatio)
        val ev = suggestExposureCompensation(mean)
        val tip = buildTip(tilt, horizonRatio, subjectX, subjectY, mean, contrast, suggestedZoom)

        // Suggested "shot inside": a frame around the interest point / horizon composition.
        val frame = suggestFrame(subjectX, subjectY, horizonRatio, suggestedZoom)

        return SceneMetrics(
            score = finalScore,
            suggestedZoom = suggestedZoom,
            horizonMessage = horizonMessage,
            tip = tip,
            exposureLabel = labelForExposure(mean),
            balanceLabel = labelForPercent(balanceScore),
            interestLabel = labelForPercent(subjectPlacementScore),
            horizonRatio = horizonRatio,
            horizonTilt = tilt,
            subjectX = subjectX,
            subjectY = subjectY,
            moveX = moveX,
            moveY = moveY,
            moveInstruction = moveInstruction,
            suggestedLook = look,
            lookDescription = lookDesc,
            exposureCompensation = ev,
            frame = frame
        )
    }

    private fun suggestFrame(subjectX: Float, subjectY: Float, horizonRatio: Float, zoom: Float): FrameRect {
        // Propose a tasteful crop/frame inside the view. Wider for landscapes.
        val frameW = (0.78f / max(1f, zoom * 0.85f)).coerceIn(0.55f, 0.88f)
        val frameH = (frameW * 0.72f).coerceIn(0.40f, 0.78f) // landscape-ish ratio
        // Center frame around a blend of subject and thirds sweet spot.
        val targetCx = (subjectX * 0.6f + 0.55f * 0.4f)
        val targetCy = when {
            horizonRatio < 0.45f -> (horizonRatio * 0.5f + subjectY * 0.5f)
            horizonRatio > 0.6f -> (horizonRatio * 0.5f + subjectY * 0.5f)
            else -> subjectY
        }
        val left = (targetCx - frameW / 2f).coerceIn(0.04f, 0.96f - frameW)
        val top = (targetCy - frameH / 2f).coerceIn(0.06f, 0.94f - frameH)
        return FrameRect(left, top, left + frameW, top + frameH)
    }

    private fun suggestZoom(subjectX: Float, subjectY: Float, subjectPlacementScore: Double, horizonRatio: Float, thirdsScore: Double, balanceScore: Double): Float {
        if (subjectPlacementScore > 70 && thirdsScore > 70 && balanceScore > 60) return 1.0f
        val dx = abs(subjectX - 0.5f)
        val dy = abs(subjectY - 0.5f)
        val centerDist = sqrt(dx * dx + dy * dy)
        var zoom = 1.0f
        if (centerDist > 0.28f) zoom += 0.3f
        if (centerDist > 0.38f) zoom += 0.3f
        if (subjectPlacementScore < 40) zoom += 0.2f
        if (thirdsScore < 40) zoom += 0.1f
        if (abs(horizonRatio - 0.5f) < 0.07f) zoom += 0.1f
        return zoom.coerceIn(1.0f, 2.0f)
    }

    private fun buildMoveInstruction(moveX: Float, moveY: Float, tilt: Float, zoom: Float, subjectPlacementScore: Double): String {
        if (abs(tilt) > 0.03f) {
            return if (tilt < 0) "Gira el teléfono: sube el lado IZQUIERDO" else "Gira el teléfono: sube el lado DERECHO"
        }
        if (subjectPlacementScore > 72 && zoom <= 1.05f) return "Perfecto, mantén así"
        val parts = mutableListOf<String>()
        if (abs(moveX) > 0.06f) parts.add(if (moveX > 0) "mueve la cámara a la DERECHA" else "mueve la cámara a la IZQUIERDA")
        if (abs(moveY) > 0.06f) parts.add(if (moveY > 0) "baja un poco" else "sube un poco")
        if (zoom > 1.15f) parts.add("zoom ${"%.1f".format(zoom)}x automático")
        return if (parts.isEmpty()) "Buen encuadre, mantén así" else parts.joinToString(" · ").replaceFirstChar { it.uppercase() }
    }

    private fun suggestLook(mean: Double, contrast: Double, horizonRatio: Float): Pair<String, String> {
        return when {
            mean > 170 && contrast < 30 -> "Natural" to "Escena brillante suave"
            mean > 150 -> "Vivid" to "Mucha luz: realza colores"
            mean < 75 -> "Night" to "Poca luz: más exposición"
            contrast > 45 && horizonRatio < 0.45 -> "Drama" to "Alto contraste"
            contrast < 22 -> "Soft" to "Contraste bajo, suave y cálido"
            horizonRatio > 0.55 -> "Film" to "Paisaje: look de película"
            else -> "Natural" to "Equilibrado"
        }
    }

    private fun suggestExposureCompensation(mean: Double): Int = when {
        mean < 60 -> 2
        mean < 90 -> 1
        mean > 190 -> -2
        mean > 165 -> -1
        else -> 0
    }

    private fun buildTip(tilt: Float, horizonRatio: Float, subjectX: Float, subjectY: Float, exposureMean: Double, contrast: Double, suggestedZoom: Float): String {
        if (abs(tilt) > 0.03f) return if (tilt < 0) "Nivela el horizonte subiendo el lado izquierdo." else "Nivela el horizonte subiendo el lado derecho."
        if (exposureMean < 70) return "Escena oscura: subiendo exposición automáticamente."
        if (exposureMean > 185) return "Mucha luz: bajando exposición automáticamente."
        if (contrast < 18) return "Poca definición: acércate al sujeto o busca contraste."
        if (abs(horizonRatio - 0.5f) < 0.08f) return "Coloca el horizonte en el tercio superior o inferior."
        if (subjectX in 0.4f..0.6f && subjectY in 0.4f..0.6f) return "Lleva el sujeto a una intersección de la cuadrícula."
        if (suggestedZoom > 1.1f) return "Zoom ${"%.1f".format(suggestedZoom)}x sugerido para mejorar el encuadre."
        return "Buen encuadre. Mantén el horizonte nivelado y dispara."
    }

    private fun labelForExposure(mean: Double): String = when {
        mean < 70 -> "baja"; mean > 185 -> "alta"; mean in 100.0..150.0 -> "buena"; else -> "ok"
    }
    private fun labelForPercent(v: Double): String = when { v >= 70 -> "bueno"; v >= 45 -> "medio"; else -> "bajo" }
}
