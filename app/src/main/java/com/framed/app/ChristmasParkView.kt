package com.framed.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.SurfaceHolder
import android.view.SurfaceView
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Full-screen animated Christmas park rendered on a dedicated thread.
 * Reacts to music beats by illuminating trees, houses, garlands and launching fireworks.
 */
class ChristmasParkView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : SurfaceView(context, attrs), SurfaceHolder.Callback {

    private val renderThread = RenderThread(holder)
    private var running = false

    private var w = 0
    private var h = 0

    // Opening transition
    @Volatile private var targetOpen = 0f
    @Volatile private var openProgress = 0f
    private var openStartTime = 0L

    // Music reactivity
    @Volatile private var beatEnergy = 0f
    @Volatile private var smoothEnergy = 0f
    @Volatile private var musicPlaying = false
    private var beatCount = 0
    private var nextAutoFireworkMs = 0L

    // Scene state
    private val stars = mutableListOf<Star>()
    private val snow = mutableListOf<Snowflake>()
    private val fireworks = mutableListOf<Firework>()
    private val sparks = mutableListOf<Spark>()
    private var timeSec = 0f
    private var lastFrameMs = 0L
    private var rand = Random(20261224)

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val path = Path()

    private val bulbColors = intArrayOf(
        0xFFFFD86B.toInt(), 0xFFFF6B7A.toInt(), 0xFF7BE3FF.toInt(),
        0xFF8CFFB6.toInt(), 0xFFFFA8D8.toInt(), 0xFFFFFFFF.toInt()
    )

    init {
        holder.addCallback(this)
        setWillNotDraw(false)
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        running = true
        if (!renderThread.isAlive) renderThread.start()
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        w = width
        h = height
        buildScene()
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        running = false
        renderThread.interrupt()
        try {
            renderThread.join(1500)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    private fun buildScene() {
        if (w <= 0 || h <= 0) return
        rand = Random(20261224)
        stars.clear()
        for (i in 0 until 110) {
            stars.add(
                Star(
                    x = rand.nextFloat() * w,
                    y = rand.nextFloat() * h * 0.66f,
                    r = (0.7f + rand.nextFloat() * 1.8f) * (min(w, h) / 800f),
                    phase = rand.nextFloat() * 6.28f,
                    speed = 0.8f + rand.nextFloat() * 2.4f
                )
            )
        }
        snow.clear()
        for (layer in 0..2) {
            val count = intArrayOf(60, 55, 35)[layer]
            repeat(count) {
                snow.add(
                    Snowflake(
                        x = rand.nextFloat() * w,
                        y = rand.nextFloat() * h,
                        r = (1.0f + layer * 1.1f + rand.nextFloat() * 1.6f) * (min(w, h) / 800f),
                        speed = (22f + layer * 30f + rand.nextFloat() * 28f) * (h / 1600f),
                        drift = 10f + layer * 12f,
                        phase = rand.nextFloat() * 6.28f,
                        layer = layer,
                        alpha = intArrayOf(95, 150, 215)[layer]
                    )
                )
            }
        }
        fireworks.clear()
        sparks.clear()
    }

    /** Opens the gift: the park lights up progressively and music-driven effects begin. */
    fun open() {
        targetOpen = 1f
        openStartTime = System.nanoTime()
        musicPlaying = true
        nextAutoFireworkMs = System.currentTimeMillis() + 650L
    }

    fun setMusicPlaying(playing: Boolean) {
        musicPlaying = playing
    }

    /** Called by the music engine on every beat / strong note. */
    fun onBeat(strength: Float) {
        beatEnergy = max(beatEnergy, strength.coerceIn(0.15f, 1.6f))
        beatCount++
        if (openProgress > 0.45f && beatCount % 2 == 0 && rand.nextFloat() < 0.42f) {
            launchFirework()
        }
    }

    fun launchFirework(x: Float? = null) {
        if (w <= 0 || h <= 0) return
        val startX = x ?: (w * (0.12f + rand.nextFloat() * 0.76f))
        val targetX = (startX + (rand.nextFloat() - 0.5f) * w * 0.08f).coerceIn(w * 0.06f, w * 0.94f)
        val targetY = h * (0.10f + rand.nextFloat() * 0.34f)
        val startY = h * 0.72f
        val duration = 0.58f + rand.nextFloat() * 0.28f
        fireworks.add(
            Firework(
                startX = startX,
                startY = startY,
                targetX = targetX,
                targetY = targetY,
                color = bulbColors[rand.nextInt(bulbColors.size)],
                age = 0f,
                duration = duration
            )
        )
    }

    fun celebrate() {
        repeat(3) { launchFirework() }
        beatEnergy = 1.4f
    }

    private fun burst(f: Firework) {
        val count = 42 + rand.nextInt(28)
        val shape = rand.nextInt(3)
        for (i in 0 until count) {
            val angle = (i.toFloat() / count) * 2f * Math.PI.toFloat() + (rand.nextFloat() - 0.5f) * 0.12f
            val speedScale = if (shape == 1) {
                (0.55f + 0.45f * abs(sin(angle * 3f)))
            } else {
                0.65f + rand.nextFloat() * 0.55f
            }
            val speed = (110f + rand.nextFloat() * 150f) * (min(w, h) / 800f) * speedScale
            sparks.add(
                Spark(
                    x = f.targetX,
                    y = f.targetY,
                    vx = cos(angle) * speed,
                    vy = sin(angle) * speed,
                    color = if (rand.nextFloat() < 0.28f) 0xFFFFFFFF.toInt() else f.color,
                    life = 0.8f + rand.nextFloat() * 0.9f,
                    age = 0f,
                    size = (1.4f + rand.nextFloat() * 2.0f) * (min(w, h) / 800f),
                    twinkle = rand.nextFloat() * 6.28f
                )
            )
        }
    }

    private inner class RenderThread(private val surfaceHolder: SurfaceHolder) : Thread("ChristmasParkRender") {
        override fun run() {
            while (running) {
                val frameStart = System.currentTimeMillis()
                val canvas = surfaceHolder.lockCanvas()
                if (canvas != null) {
                    try {
                        synchronized(surfaceHolder) {
                            update(frameStart)
                            renderScene(canvas)
                        }
                    } finally {
                        surfaceHolder.unlockCanvasAndPost(canvas)
                    }
                }
                val elapsed = System.currentTimeMillis() - frameStart
                val sleep = 16L - elapsed
                if (sleep > 0) {
                    try {
                        Thread.sleep(sleep)
                    } catch (_: InterruptedException) {
                        break
                    }
                }
            }
        }
    }

    private fun update(nowMs: Long) {
        if (lastFrameMs == 0L) lastFrameMs = nowMs
        val dt = min((nowMs - lastFrameMs) / 1000f, 0.05f)
        lastFrameMs = nowMs
        timeSec += dt

        if (targetOpen > openProgress) {
            val elapsed = (System.nanoTime() - openStartTime) / 1_000_000_000f
            val t = (elapsed / 1.5f).coerceIn(0f, 1f)
            openProgress = 1f - (1f - t) * (1f - t) * (1f - t)
        }

        beatEnergy *= Math.pow(0.045, dt.toDouble()).toFloat()
        if (beatEnergy < 0.001f) beatEnergy = 0f
        smoothEnergy += (beatEnergy - smoothEnergy) * min(1f, dt * 9f)

        if (musicPlaying && openProgress > 0.6f && nowMs >= nextAutoFireworkMs) {
            launchFirework()
            nextAutoFireworkMs = nowMs + (2200L + rand.nextLong(2600L))
        }

        for (s in snow) {
            s.y += s.speed * dt
            s.x += sin(timeSec * 0.7f + s.phase) * s.drift * dt
            if (s.y > h + 8f) {
                s.y = -8f
                s.x = rand.nextFloat() * w
            }
            if (s.x < -10f) s.x = w + 8f
            if (s.x > w + 10f) s.x = -8f
        }

        val itR = fireworks.iterator()
        while (itR.hasNext()) {
            val f = itR.next()
            f.age += dt
            if (f.age >= f.duration) {
                burst(f)
                itR.remove()
            }
        }

        val itS = sparks.iterator()
        while (itS.hasNext()) {
            val s = itS.next()
            s.age += dt
            s.x += s.vx * dt
            s.y += s.vy * dt
            s.vy += 95f * (h / 1600f) * dt
            s.vx *= Math.pow(0.28, dt.toDouble()).toFloat()
            s.vy *= Math.pow(0.55, dt.toDouble()).toFloat()
            if (s.age >= s.life) itS.remove()
        }
    }

    private fun renderScene(canvas: Canvas) {
        if (w <= 0 || h <= 0) return
        drawSky(canvas)
        drawStars(canvas)
        drawMoon(canvas)
        drawFireworks(canvas)
        drawHills(canvas)
        if (openProgress > 0.01f) {
            val alpha = (openProgress * 255).toInt().coerceIn(0, 255)
            paint.alpha = alpha
            glowPaint.alpha = alpha
            drawGround(canvas)
            drawHouses(canvas)
            drawFestoonLights(canvas)
            drawBackgroundTrees(canvas)
            drawLampPosts(canvas)
            drawHeroTree(canvas)
            drawFrontTrees(canvas)
            drawSnowman(canvas)
            drawPresents(canvas)
            paint.alpha = 255
            glowPaint.alpha = 255
        }
        drawSnow(canvas)
        drawVignette(canvas)
    }

    private fun drawSky(canvas: Canvas) {
        val grad = LinearGradient(
            0f, 0f, 0f, h * 0.85f,
            intArrayOf(0xFF04091E.toInt(), 0xFF0B1A40.toInt(), 0xFF1B3366.toInt(), 0xFF2C497E.toInt()),
            floatArrayOf(0f, 0.42f, 0.78f, 1f),
            Shader.TileMode.CLAMP
        )
        paint.shader = grad
        paint.alpha = 255
        paint.style = Paint.Style.FILL
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
        paint.shader = null

        // Warm aurora-like horizon glow that brightens with the music
        val glowAlpha = (32 + 55 * openProgress + 55 * smoothEnergy).toInt().coerceIn(0, 170)
        drawRadialGlow(canvas, w * 0.5f, h * 0.70f, w * 0.85f, 0xFF6A8FD9.toInt(), glowAlpha)
    }

    private fun drawStars(canvas: Canvas) {
        paint.style = Paint.Style.FILL
        for (s in stars) {
            val twinkle = 0.45f + 0.55f * (0.5f + 0.5f * sin(timeSec * s.speed + s.phase))
            paint.color = Color.argb((twinkle * 230).toInt(), 232, 242, 255)
            canvas.drawCircle(s.x, s.y, s.r * (0.8f + 0.4f * twinkle), paint)
            if (s.r > 1.9f) {
                paint.color = Color.argb((twinkle * 90).toInt(), 200, 225, 255)
                canvas.drawCircle(s.x, s.y, s.r * 3f, paint)
            }
        }
    }

    private fun drawMoon(canvas: Canvas) {
        val cx = w * 0.82f
        val cy = h * 0.115f
        val r = min(w, h) * 0.042f
        drawRadialGlow(canvas, cx, cy, r * 5.5f, 0xFFDCE9FF.toInt(), 60)
        paint.style = Paint.Style.FILL
        paint.color = 0xFFF4F5E8.toInt()
        canvas.drawCircle(cx, cy, r, paint)
        paint.color = 0xFFE3E8DA.toInt()
        canvas.drawCircle(cx - r * 0.28f, cy - r * 0.18f, r * 0.19f, paint)
        canvas.drawCircle(cx + r * 0.25f, cy + r * 0.28f, r * 0.13f, paint)
        canvas.drawCircle(cx + r * 0.16f, cy - r * 0.34f, r * 0.09f, paint)
    }

    private fun drawHills(canvas: Canvas) {
        val base = h * 0.70f
        paint.style = Paint.Style.FILL
        paint.alpha = 255

        // Far mountain ridge
        paint.color = 0xFF162B58.toInt()
        path.reset()
        path.moveTo(0f, base)
        path.lineTo(0f, base - h * 0.085f)
        path.lineTo(w * 0.12f, base - h * 0.15f)
        path.lineTo(w * 0.24f, base - h * 0.09f)
        path.lineTo(w * 0.40f, base - h * 0.17f)
        path.lineTo(w * 0.56f, base - h * 0.10f)
        path.lineTo(w * 0.72f, base - h * 0.16f)
        path.lineTo(w * 0.88f, base - h * 0.095f)
        path.lineTo(w.toFloat(), base - h * 0.13f)
        path.lineTo(w.toFloat(), base)
        path.close()
        canvas.drawPath(path, paint)

        // Snow cap highlights on peaks
        linePaint.color = 0x66C9DFFF.toInt()
        linePaint.strokeWidth = max(1f, min(w, h) * 0.003f)
        path.reset()
        path.moveTo(w * 0.06f, base - h * 0.12f)
        path.lineTo(w * 0.12f, base - h * 0.15f)
        path.lineTo(w * 0.18f, base - h * 0.114f)
        path.moveTo(w * 0.34f, base - h * 0.14f)
        path.lineTo(w * 0.40f, base - h * 0.17f)
        path.lineTo(w * 0.46f, base - h * 0.132f)
        path.moveTo(w * 0.66f, base - h * 0.14f)
        path.lineTo(w * 0.72f, base - h * 0.16f)
        path.lineTo(w * 0.78f, base - h * 0.127f)
        canvas.drawPath(path, linePaint)

        // Closer pine-forest silhouette
        paint.color = 0xFF0C2340.toInt()
        path.reset()
        path.moveTo(0f, base + 6f)
        var x = -w * 0.02f
        var i = 0
        while (x < w * 1.02f) {
            val th = h * (0.045f + (i % 4) * 0.012f)
            val tw = w * 0.032f
            path.moveTo(x - tw, base + 6f)
            path.lineTo(x, base - th)
            path.lineTo(x + tw, base + 6f)
            path.close()
            x += tw * 1.55f
            i++
        }
        canvas.drawPath(path, paint)
    }

    private fun drawGround(canvas: Canvas) {
        val gy = h * 0.71f
        val grad = LinearGradient(
            0f, gy, 0f, h.toFloat(),
            intArrayOf(0xFFC9DDF5.toInt(), 0xFFE8F1FF.toInt(), 0xFFB7CDE9.toInt()),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )
        paint.shader = grad
        paint.style = Paint.Style.FILL
        path.reset()
        path.moveTo(0f, gy)
        path.quadTo(w * 0.25f, gy - h * 0.018f, w * 0.5f, gy + h * 0.005f)
        path.quadTo(w * 0.75f, gy + h * 0.025f, w.toFloat(), gy - h * 0.008f)
        path.lineTo(w.toFloat(), h.toFloat())
        path.lineTo(0f, h.toFloat())
        path.close()
        canvas.drawPath(path, paint)
        paint.shader = null

        // Winding snowy park path
        paint.color = 0x9AAED1D8.toInt()
        path.reset()
        path.moveTo(w * 0.44f, gy + h * 0.01f)
        path.quadTo(w * 0.62f, gy + h * 0.12f, w * 0.38f, h.toFloat())
        path.lineTo(w * 0.70f, h.toFloat())
        path.quadTo(w * 0.58f, gy + h * 0.12f, w * 0.56f, gy + h * 0.01f)
        path.close()
        canvas.drawPath(path, paint)

        // Warm light pool spilling onto the snow from the big tree
        val poolAlpha = (45 + 95 * openProgress + 90 * smoothEnergy).toInt().coerceIn(0, 220)
        drawRadialGlow(canvas, w * 0.5f, h * 0.86f, w * 0.55f, 0xFFFFC978.toInt(), poolAlpha)
    }

    private fun drawRadialGlow(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        color: Int,
        alpha: Int
    ) {
        if (radius <= 0f || alpha <= 0) return
        val a = alpha.coerceIn(0, 255)
        val r = Color.red(color)
        val g = Color.green(color)
        val b = Color.blue(color)
        glowPaint.shader = RadialGradient(
            cx, cy, radius,
            intArrayOf(Color.argb(a, r, g, b), Color.argb(a / 3, r, g, b), Color.argb(0, r, g, b)),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )
        glowPaint.style = Paint.Style.FILL
        glowPaint.alpha = 255
        canvas.drawCircle(cx, cy, radius, glowPaint)
        glowPaint.shader = null
    }

    private fun drawFireworks(canvas: Canvas) {
        for (f in fireworks) {
            val t = (f.age / f.duration).coerceIn(0f, 1f)
            val ease = 1f - (1f - t) * (1f - t)
            val x = f.startX + (f.targetX - f.startX) * ease
            val y = f.startY + (f.targetY - f.startY) * ease
            val tailT = (ease - 0.12f).coerceIn(0f, 1f)
            val tx = f.startX + (f.targetX - f.startX) * tailT
            val ty = f.startY + (f.targetY - f.startY) * tailT
            linePaint.color = f.color
            linePaint.strokeWidth = max(2f, min(w, h) * 0.004f)
            linePaint.alpha = 230
            canvas.drawLine(tx, ty, x, y, linePaint)
            linePaint.alpha = 255
            paint.style = Paint.Style.FILL
            paint.color = 0xFFFFFFFF.toInt()
            canvas.drawCircle(x, y, max(2f, min(w, h) * 0.005f), paint)
        }

        for (s in sparks) {
            val lifeT = (s.age / s.life).coerceIn(0f, 1f)
            val fade = (1f - lifeT) * (0.65f + 0.35f * abs(sin(timeSec * 18f + s.twinkle)))
            val a = (fade * 255).toInt().coerceIn(0, 255)
            if (a <= 0) continue
            val r = Color.red(s.color)
            val g = Color.green(s.color)
            val b = Color.blue(s.color)
            paint.color = Color.argb(a, r, g, b)
            paint.style = Paint.Style.FILL
            canvas.drawCircle(s.x, s.y, s.size * (1f - lifeT * 0.4f), paint)
        }
    }

    private fun drawHouses(canvas: Canvas) {
        drawHouse(canvas, w * 0.135f, h * 0.785f, w * 0.20f, h * 0.145f, 0)
        drawHouse(canvas, w * 0.865f, h * 0.785f, w * 0.20f, h * 0.145f, 1)
        drawHouse(canvas, w * 0.285f, h * 0.745f, w * 0.115f, h * 0.095f, 2)
        drawHouse(canvas, w * 0.715f, h * 0.745f, w * 0.115f, h * 0.095f, 3)
    }

    private fun drawHouse(canvas: Canvas, cx: Float, baseY: Float, hw: Float, hh: Float, seed: Int) {
        val left = cx - hw / 2f
        val right = cx + hw / 2f
        val top = baseY - hh
        val lit = (0.55f + 0.45f * sin(timeSec * 1.5f + seed) + 0.45f * smoothEnergy).coerceIn(0.35f, 1.35f)

        // Chimney
        paint.style = Paint.Style.FILL
        paint.color = 0xFF5B3E38.toInt()
        canvas.drawRect(cx + hw * 0.22f, top - hh * 0.45f, cx + hw * 0.35f, top + hh * 0.18f, paint)
        paint.color = 0xFFF0F6FF.toInt()
        canvas.drawRect(cx + hw * 0.20f, top - hh * 0.48f, cx + hw * 0.37f, top - hh * 0.40f, paint)

        // House body
        paint.color = if (seed % 2 == 0) 0xFF6D4638.toInt() else 0xFF5B3E3A.toInt()
        canvas.drawRect(left, top, right, baseY, paint)

        // Warm wall glow
        drawRadialGlow(canvas, cx, baseY - hh * 0.45f, hw * 0.85f, 0xFFFFB45C.toInt(), (38 * lit).toInt().coerceIn(0, 120))

        // Roof
        paint.color = 0xFF3D2730.toInt()
        path.reset()
        path.moveTo(left - hw * 0.10f, top + hh * 0.05f)
        path.lineTo(cx, top - hh * 0.48f)
        path.lineTo(right + hw * 0.10f, top + hh * 0.05f)
        path.close()
        canvas.drawPath(path, paint)

        // Snow on roof
        paint.color = 0xFFF2F7FF.toInt()
        path.reset()
        path.moveTo(left - hw * 0.09f, top + hh * 0.04f)
        path.lineTo(cx, top - hh * 0.50f)
        path.lineTo(right + hw * 0.09f, top + hh * 0.04f)
        path.lineTo(right + hw * 0.05f, top + hh * 0.10f)
        path.lineTo(cx, top - hh * 0.36f)
        path.lineTo(left - hw * 0.05f, top + hh * 0.10f)
        path.close()
        canvas.drawPath(path, paint)

        // Windows (illuminate with the beat)
        val winW = hw * 0.22f
        val winH = hh * 0.25f
        val winY = top + hh * 0.24f
        val winXs = floatArrayOf(cx - hw * 0.30f, cx + hw * 0.10f)
        for (wx in winXs) {
            val glow = (185 * lit).toInt().coerceIn(80, 255)
            drawRadialGlow(canvas, wx + winW / 2f, winY + winH / 2f, winW * 2.2f, 0xFFFFC45E.toInt(), (glow * 0.45f).toInt())
            paint.color = Color.argb(glow, 255, 205, 110)
            canvas.drawRect(wx, winY, wx + winW, winY + winH, paint)
            paint.color = 0xFF4A2E2A.toInt()
            canvas.drawRect(wx + winW * 0.46f, winY, wx + winW * 0.54f, winY + winH, paint)
            canvas.drawRect(wx, winY + winH * 0.46f, wx + winW, winY + winH * 0.54f, paint)
            paint.color = 0xFFF4F8FF.toInt()
            canvas.drawRect(wx - winW * 0.06f, winY + winH, wx + winW * 1.06f, winY + winH * 1.14f, paint)
        }

        // Door + wreath
        val dw = hw * 0.18f
        val dh = hh * 0.36f
        paint.color = 0xFF3C2624.toInt()
        canvas.drawRect(cx - dw / 2f, baseY - dh, cx + dw / 2f, baseY, paint)
        linePaint.color = 0xFF2E8B57.toInt()
        linePaint.strokeWidth = max(1.5f, hw * 0.025f)
        canvas.drawCircle(cx, baseY - dh * 0.62f, dw * 0.26f, linePaint)
        linePaint.color = 0xFFFF6B7A.toInt()
        canvas.drawCircle(cx, baseY - dh * 0.38f, max(1f, dw * 0.07f), paint.apply { color = 0xFFFF6B7A.toInt() })

        // String lights along eaves
        val bulbs = 7
        for (i in 0 until bulbs) {
            val t = i / (bulbs - 1).toFloat()
            val bx = left + (right - left) * t
            val by = top + hh * 0.08f + sin(t * Math.PI.toFloat()) * hh * 0.06f
            drawBulb(canvas, bx, by, max(1.8f, hw * 0.022f), i + seed * 3, 0.9f)
        }
    }

    private fun drawFestoonLights(canvas: Canvas) {
        val y = h * 0.565f
        val sag = h * 0.055f
        drawFestoon(canvas, 0f, y - h * 0.035f, w * 0.5f, y + h * 0.02f, sag, 0)
        drawFestoon(canvas, w * 0.5f, y + h * 0.02f, w.toFloat(), y - h * 0.035f, sag, 11)
        drawFestoon(canvas, w * 0.08f, y - h * 0.09f, w * 0.30f, y - h * 0.06f, sag * 0.7f, 23)
        drawFestoon(canvas, w * 0.70f, y - h * 0.06f, w * 0.92f, y - h * 0.09f, sag * 0.7f, 37)
    }

    private fun drawFestoon(
        canvas: Canvas,
        x1: Float, y1: Float,
        x2: Float, y2: Float,
        sag: Float,
        seed: Int
    ) {
        val cpx = (x1 + x2) / 2f
        val cpy = (y1 + y2) / 2f + sag * 2f
        linePaint.color = 0x882B3B4E.toInt()
        linePaint.strokeWidth = max(1f, min(w, h) * 0.0018f)
        path.reset()
        path.moveTo(x1, y1)
        path.quadTo(cpx, cpy, x2, y2)
        canvas.drawPath(path, linePaint)

        val bulbs = 12
        for (i in 1 until bulbs) {
            val t = i / bulbs.toFloat()
            val inv = 1f - t
            val bx = inv * inv * x1 + 2f * inv * t * cpx + t * t * x2
            val by = inv * inv * y1 + 2f * inv * t * cpy + t * t * y2
            drawBulb(canvas, bx, by + min(w, h) * 0.004f, max(2.2f, min(w, h) * 0.0045f), seed + i, 1f)
        }
    }

    private fun drawBulb(canvas: Canvas, x: Float, y: Float, r: Float, index: Int, boost: Float) {
        val chase = 0.55f + 0.45f * sin(timeSec * 4.2f - index * 0.55f)
        val pulse = (chase + 0.55f * smoothEnergy) * boost
        val color = bulbColors[abs(index) % bulbColors.size]
        val alpha = (min(1f, pulse) * 255).toInt().coerceIn(90, 255)
        if (pulse > 0.85f) {
            drawRadialGlow(canvas, x, y, r * 4.2f, color, (min(1f, pulse) * 85).toInt())
        }
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))
        canvas.drawCircle(x, y, r * (0.9f + 0.25f * pulse), paint)
        paint.color = Color.argb((alpha * 0.75f).toInt(), 255, 255, 255)
        canvas.drawCircle(x - r * 0.22f, y - r * 0.25f, r * 0.34f, paint)
    }

    private fun drawBackgroundTrees(canvas: Canvas) {
        val scale = min(w, h).toFloat()
        drawTree(canvas, w * 0.365f, h * 0.745f, h * 0.17f, w * 0.13f, 7, false, scale)
        drawTree(canvas, w * 0.635f, h * 0.745f, h * 0.17f, w * 0.13f, 13, false, scale)
        drawTree(canvas, w * 0.04f, h * 0.76f, h * 0.20f, w * 0.14f, 19, false, scale)
        drawTree(canvas, w * 0.96f, h * 0.76f, h * 0.20f, w * 0.14f, 29, false, scale)
    }

    private fun drawFrontTrees(canvas: Canvas) {
        val scale = min(w, h).toFloat()
        drawTree(canvas, w * 0.22f, h * 0.835f, h * 0.28f, w * 0.20f, 3, true, scale)
        drawTree(canvas, w * 0.78f, h * 0.835f, h * 0.28f, w * 0.20f, 17, true, scale)
    }

    private fun drawHeroTree(canvas: Canvas) {
        val scale = min(w, h).toFloat()
        drawTree(canvas, w * 0.5f, h * 0.88f, h * 0.44f, w * 0.42f, 0, true, scale)
    }

    private fun drawTree(
        canvas: Canvas,
        cx: Float,
        baseY: Float,
        height: Float,
        width: Float,
        seed: Int,
        hero: Boolean,
        scale: Float
    ) {
        val topY = baseY - height
        val trunkW = width * 0.11f
        val trunkH = height * 0.10f

        // Warm tree halo
        val halo = (28 + 55 * openProgress + 85 * smoothEnergy).toInt().coerceIn(0, 190)
        drawRadialGlow(canvas, cx, baseY - height * 0.45f, width * 0.95f, 0xFFFFC86E.toInt(), halo)

        // Trunk
        paint.style = Paint.Style.FILL
        paint.color = 0xFF4A3024.toInt()
        canvas.drawRect(cx - trunkW / 2f, baseY - trunkH, cx + trunkW / 2f, baseY, paint)

        val tiers = if (hero) 6 else 4
        for (i in 0 until tiers) {
            val t = i.toFloat() / tiers
            val tierBase = baseY - trunkH * 0.5f - height * 0.84f * t
            val tierTop = baseY - trunkH * 0.5f - height * 0.84f * ((i + 1.35f) / tiers)
            val halfW = width * 0.5f * (1f - t * 0.76f)
            val yTop = max(topY + height * (if (hero) 0.07f else 0.10f), tierTop)

            paint.color = if (i % 2 == 0) 0xFF105137.toInt() else 0xFF176844.toInt()
            path.reset()
            path.moveTo(cx - halfW, tierBase)
            path.lineTo(cx, yTop)
            path.lineTo(cx + halfW, tierBase)
            path.close()
            canvas.drawPath(path, paint)

            // Snow-dusted edge
            linePaint.color = 0xCCE9F5FF.toInt()
            linePaint.strokeWidth = max(1f, scale * (if (hero) 0.003f else 0.002f))
            path.reset()
            path.moveTo(cx - halfW * 0.94f, tierBase - height * 0.006f)
            path.lineTo(cx, yTop + height * 0.008f)
            path.lineTo(cx + halfW * 0.94f, tierBase - height * 0.006f)
            canvas.drawPath(path, linePaint)

            // Garland + bulbs across the tier
            val bulbs = if (hero) 7 - i else 5 - min(i, 2)
            for (b in 0..bulbs) {
                val u = b / bulbs.toFloat()
                val bx = cx - halfW * 0.82f + u * halfW * 1.64f
                val by = tierBase - (tierBase - yTop) * (0.22f + 0.30f * sin(u * Math.PI.toFloat()))
                drawBulb(
                    canvas, bx, by,
                    max(1.6f, scale * (if (hero) 0.0052f else 0.0034f)),
                    seed + i * 11 + b,
                    1f + 0.25f * smoothEnergy
                )
            }

            // Ornaments
            if (hero || i % 2 == 0) {
                val ornaments = if (hero) 3 else 2
                for (o in 0 until ornaments) {
                    val u = (o + 0.5f) / ornaments
                    val ox = cx - halfW * 0.6f + u * halfW * 1.2f
                    val oy = tierBase - (tierBase - yTop) * (0.45f + 0.12f * ((o + i) % 2))
                    val or = max(2f, scale * (if (hero) 0.0085f else 0.0055f))
                    paint.color = if ((o + i + seed) % 2 == 0) 0xFFE63950.toInt() else 0xFFFFD166.toInt()
                    canvas.drawCircle(ox, oy, or, paint)
                    paint.color = 0xAAFFFFFF.toInt()
                    canvas.drawCircle(ox - or * 0.28f, oy - or * 0.3f, or * 0.28f, paint)
                }
            }
        }

        // Star topper
        val starR = max(5f, scale * (if (hero) 0.028f else 0.015f))
        val starY = topY + height * (if (hero) 0.045f else 0.075f)
        val starPulse = 0.75f + 0.25f * sin(timeSec * 3.2f + seed) + 0.5f * smoothEnergy
        drawRadialGlow(canvas, cx, starY, starR * 5.5f, 0xFFFFE08A.toInt(), (min(1.4f, starPulse) * 140).toInt().coerceIn(0, 220))
        drawStar(canvas, cx, starY, starR, starR * 0.44f, 5, 0xFFFFE48A.toInt())
        if (hero) {
            linePaint.color = Color.argb((min(1f, starPulse) * 190).toInt(), 255, 232, 150)
            linePaint.strokeWidth = max(1f, scale * 0.0022f)
            val ray = starR * (2.1f + 0.8f * smoothEnergy)
            canvas.drawLine(cx - ray, starY, cx + ray, starY, linePaint)
            canvas.drawLine(cx, starY - ray, cx, starY + ray, linePaint)
        }
    }

    private fun drawStar(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        outerR: Float,
        innerR: Float,
        points: Int,
        color: Int
    ) {
        path.reset()
        for (i in 0 until points * 2) {
            val angle = -Math.PI / 2 + i * Math.PI / points
            val r = if (i % 2 == 0) outerR else innerR
            val x = cx + cos(angle.toFloat()) * r
            val y = cy + sin(angle.toFloat()) * r
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        paint.style = Paint.Style.FILL
        paint.color = color
        canvas.drawPath(path, paint)
    }

    private fun drawLampPosts(canvas: Canvas) {
        val positions = floatArrayOf(w * 0.315f, w * 0.685f)
        val scale = min(w, h)
        for (px in positions) {
            val baseY = h * 0.795f
            val topY = h * 0.625f
            paint.style = Paint.Style.FILL
            paint.color = 0xFF1B2838.toInt()
            canvas.drawRect(px - scale * 0.004f, topY, px + scale * 0.004f, baseY, paint)
            canvas.drawCircle(px, baseY, scale * 0.010f, paint)
            val lanternR = max(4f, scale * 0.013f)
            val glow = (150 + 100 * smoothEnergy).toInt().coerceIn(0, 255)
            drawRadialGlow(canvas, px, topY, lanternR * 7f, 0xFFFFC468.toInt(), (glow * 0.7f).toInt())
            paint.color = Color.argb(glow, 255, 224, 145)
            canvas.drawCircle(px, topY, lanternR, paint)
            paint.color = 0xFF243448.toInt()
            path.reset()
            path.moveTo(px - lanternR * 1.3f, topY - lanternR * 0.6f)
            path.lineTo(px, topY - lanternR * 2.1f)
            path.lineTo(px + lanternR * 1.3f, topY - lanternR * 0.6f)
            path.close()
            canvas.drawPath(path, paint)
        }
    }

    private fun drawSnowman(canvas: Canvas) {
        val cx = w * 0.095f
        val baseY = h * 0.915f
        val r = min(w, h) * 0.024f
        paint.style = Paint.Style.FILL
        paint.color = 0xFFF6FAFF.toInt()
        canvas.drawCircle(cx, baseY - r, r, paint)
        canvas.drawCircle(cx, baseY - r * 2.65f, r * 0.72f, paint)
        canvas.drawCircle(cx, baseY - r * 3.95f, r * 0.52f, paint)
        // Scarf
        paint.color = 0xFFE63950.toInt()
        canvas.drawRect(cx - r * 0.5f, baseY - r * 3.4f, cx + r * 0.5f, baseY - r * 3.05f, paint)
        canvas.drawRect(cx + r * 0.22f, baseY - r * 3.3f, cx + r * 0.48f, baseY - r * 2.1f, paint)
        // Carrot nose & eyes
        paint.color = 0xFFFF8C42.toInt()
        path.reset()
        path.moveTo(cx, baseY - r * 4.05f)
        path.lineTo(cx + r * 0.75f, baseY - r * 3.92f)
        path.lineTo(cx, baseY - r * 3.80f)
        path.close()
        canvas.drawPath(path, paint)
        paint.color = 0xFF222A36.toInt()
        canvas.drawCircle(cx - r * 0.18f, baseY - r * 4.18f, r * 0.06f, paint)
        canvas.drawCircle(cx + r * 0.18f, baseY - r * 4.18f, r * 0.06f, paint)
    }

    private fun drawPresents(canvas: Canvas) {
        val baseY = h * 0.885f
        val scale = min(w, h)
        val gifts = arrayOf(
            Gift(w * 0.41f, baseY, scale * 0.045f, scale * 0.038f, 0xFFE63950.toInt(), 0xFFFFD166.toInt()),
            Gift(w * 0.465f, baseY + scale * 0.012f, scale * 0.055f, scale * 0.048f, 0xFF2F9E76.toInt(), 0xFFFFFFFF.toInt()),
            Gift(w * 0.535f, baseY + scale * 0.010f, scale * 0.050f, scale * 0.044f, 0xFF6C63FF.toInt(), 0xFFFFD166.toInt()),
            Gift(w * 0.59f, baseY, scale * 0.042f, scale * 0.036f, 0xFFFF7A8A.toInt(), 0xFFFFFFFF.toInt())
        )
        for (g in gifts) {
            val x = g.x - g.w / 2f
            val y = g.y - g.h
            paint.style = Paint.Style.FILL
            paint.color = g.color
            canvas.drawRect(x, y, x + g.w, g.y, paint)
            paint.color = g.ribbon
            canvas.drawRect(x + g.w * 0.42f, y, x + g.w * 0.58f, g.y, paint)
            canvas.drawRect(x, y + g.h * 0.42f, x + g.w, y + g.h * 0.58f, paint)
            // Bow
            canvas.drawCircle(x + g.w * 0.36f, y, g.h * 0.18f, paint)
            canvas.drawCircle(x + g.w * 0.64f, y, g.h * 0.18f, paint)
            paint.color = 0x66FFFFFF.toInt()
            canvas.drawRect(x, y, x + g.w, y + g.h * 0.10f, paint)
        }
    }

    private fun drawSnow(canvas: Canvas) {
        paint.style = Paint.Style.FILL
        for (s in snow) {
            paint.color = Color.argb(s.alpha, 245, 250, 255)
            canvas.drawCircle(s.x, s.y, s.r, paint)
        }
    }

    private fun drawVignette(canvas: Canvas) {
        val radius = max(w, h) * 0.78f
        glowPaint.shader = RadialGradient(
            w * 0.5f, h * 0.5f, radius * 0.42f,
            intArrayOf(Color.argb(0, 0, 0, 0), Color.argb(95, 2, 6, 18)),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )
        glowPaint.style = Paint.Style.FILL
        glowPaint.alpha = 255
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), glowPaint)
        glowPaint.shader = null
    }

    private data class Gift(
        val x: Float, val y: Float, val w: Float, val h: Float,
        val color: Int, val ribbon: Int
    )
    private data class Star(val x: Float, val y: Float, val r: Float, val phase: Float, val speed: Float)
    private data class Snowflake(
        var x: Float,
        var y: Float,
        val r: Float,
        val speed: Float,
        val drift: Float,
        val phase: Float,
        val layer: Int,
        val alpha: Int
    )
    private data class Firework(
        val startX: Float,
        val startY: Float,
        val targetX: Float,
        val targetY: Float,
        val color: Int,
        var age: Float,
        val duration: Float
    )
    private data class Spark(
        var x: Float,
        var y: Float,
        var vx: Float,
        var vy: Float,
        val color: Int,
        val life: Float,
        var age: Float,
        val size: Float,
        val twinkle: Float
    )
}
