package com.framed.app

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaPlayer
import android.media.audiofx.Visualizer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Plays an original romantic, cinematic Christmas instrumental synthesized on the device,
 * emitting beat events that drive the lights and fireworks.
 *
 * It can also play a user-provided audio file (e.g. their own copy of "Te lo prometo")
 * and react to its live amplitude using AudioFx.Visualizer, with a rhythmic fallback.
 */
class MusicEngine(
    private val context: Context,
    private val onBeat: (Float) -> Unit,
    private val onStateChange: (Boolean) -> Unit,
    private val onError: (String) -> Unit = {}
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioAttrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    private var synthThread: Thread? = null
    private var mediaPlayer: MediaPlayer? = null
    private var currentAfd: AssetFileDescriptor? = null
    private var visualizer: Visualizer? = null
    @Volatile private var playing = false
    @Volatile private var paused = false

    private var lastBeatMs = 0L
    private var prevLevel = 0f

    val isPlaying: Boolean get() = playing && !paused

    fun startOriginal() {
        stop()
        playing = true
        paused = false
        onStateChange(true)
        val t = Thread({
            val track = createTrack()
            if (track == null) {
                playing = false
                mainHandler.post { onStateChange(false) }
                return@Thread
            }
            try {
                val (song, beats) = renderOriginalSong()
                val stereo = toStereo(song)
                val chunkFrames = 2048
                var framesWritten = 0L
                var loopIndex = 0
                var eventIdx = 0
                val loopDuration = song.size / SAMPLE_RATE.toDouble()

                track.play()
                while (playing) {
                    while (paused && playing) Thread.sleep(30)
                    if (!playing) break
                    val written = track.write(stereo, 0, chunkFrames * 2)
                    if (written <= 0) break
                    framesWritten += written / 2
                    val nowSec = framesWritten / SAMPLE_RATE.toDouble()
                    while (eventIdx < beats.size &&
                        loopIndex * loopDuration + beats[eventIdx].timeSec <= nowSec + 0.04
                    ) {
                        val strength = beats[eventIdx].strength
                        eventIdx++
                        mainHandler.post { onBeat(strength) }
                    }
                    if (eventIdx >= beats.size) {
                        eventIdx = 0
                        loopIndex++
                    }
                }
            } catch (_: Exception) {
                // Track may be interrupted while stopping
            } finally {
                // Always stop/release on this thread, never concurrently with write()
                try { track.stop() } catch (_: Exception) {}
                try { track.release() } catch (_: Exception) {}
            }
        }, "MusicSynthThread")
        synthThread = t
        t.start()
    }

    fun startFile(uri: Uri) {
        stop()
        val afd = try {
            context.contentResolver.openAssetFileDescriptor(uri, "r")
        } catch (_: Exception) {
            null
        }
        if (afd == null) {
            mainHandler.post { onError("No se pudo abrir el audio") }
            startOriginal()
            return
        }
        currentAfd = afd
        val mp = MediaPlayer()
        try {
            mp.setAudioAttributes(audioAttrs)
            // Pass offset and length so content:// providers and phone storage both work,
            // and keep the AssetFileDescriptor open until MediaPlayer is released.
            mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            mp.isLooping = true
            mp.setOnPreparedListener {
                if (!playing) return@setOnPreparedListener
                try {
                    mp.start()
                    attachVisualizer(mp)
                    mainHandler.post { onStateChange(true) }
                } catch (_: Exception) {
                    mainHandler.post {
                        onError("No se pudo reproducir este formato")
                        startOriginal()
                    }
                }
            }
            mp.setOnErrorListener { _, _, _ ->
                mainHandler.post {
                    onError("Formato de audio no compatible")
                    startOriginal()
                }
                true
            }
            mp.prepareAsync()
            mediaPlayer = mp
            playing = true
            paused = false
            onStateChange(false)
        } catch (_: Exception) {
            try { mp.release() } catch (_: Exception) {}
            releaseAfd()
            mainHandler.post { onError("No se pudo reproducir este formato") }
            startOriginal()
        }
    }

    private fun attachVisualizer(mp: MediaPlayer) {
        try {
            val vis = Visualizer(mp.audioSessionId)
            vis.setCaptureSize(Visualizer.getCaptureSizeRange()[0])
            vis.setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
                override fun onWaveFormDataCapture(
                    visualizer: Visualizer?,
                    waveform: ByteArray?,
                    samplingRate: Int
                ) {
                    if (waveform == null || waveform.isEmpty()) return
                    var sum = 0
                    for (b in waveform) sum += abs(b.toInt() - 128)
                    val level = sum.toFloat() / waveform.size / 128f
                    val now = System.currentTimeMillis()
                    val isOnset = level > 0.10f && (level > prevLevel * 1.18f || level > 0.34f)
                    prevLevel = level
                    if (isOnset && now - lastBeatMs > 230) {
                        lastBeatMs = now
                        val strength = (0.35f + level * 3.2f).coerceIn(0.3f, 1.5f)
                        mainHandler.post { onBeat(strength) }
                    }
                }

                override fun onFftDataCapture(
                    visualizer: Visualizer?,
                    fft: ByteArray?,
                    samplingRate: Int
                ) {
                }
            }, Visualizer.getMaxCaptureRate() / 2, true, false)
            vis.enabled = true
            visualizer = vis
        } catch (_: Exception) {
            startFallbackTicker()
        }
    }

    private fun startFallbackTicker() {
        val t = Thread({
            while (playing) {
                while (paused && playing) Thread.sleep(30)
                if (!playing) break
                mainHandler.post { onBeat(0.85f) }
                Thread.sleep(652L)
            }
        }, "MusicBeatTicker")
        synthThread = t
        t.start()
    }

    fun togglePause(): Boolean {
        if (!playing) return false
        paused = !paused
        if (paused) {
            try { mediaPlayer?.pause() } catch (_: Exception) {}
            try { visualizer?.enabled = false } catch (_: Exception) {}
        } else {
            try { mediaPlayer?.start() } catch (_: Exception) {}
            try { visualizer?.enabled = true } catch (_: Exception) {}
        }
        onStateChange(!paused)
        return !paused
    }

    fun stop() {
        playing = false
        paused = false
        synthThread?.let { t ->
            try { t.interrupt() } catch (_: Exception) {}
            try { t.join(1000L) } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
        synthThread = null
        try { visualizer?.release() } catch (_: Exception) {}
        visualizer = null
        try { mediaPlayer?.stop() } catch (_: Exception) {}
        try { mediaPlayer?.release() } catch (_: Exception) {}
        mediaPlayer = null
        releaseAfd()
        onStateChange(false)
    }

    private fun releaseAfd() {
        try { currentAfd?.close() } catch (_: Exception) {}
        currentAfd = null
    }

    private fun createTrack(): AudioTrack? {
        val minBuf = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) return null
        return try {
            AudioTrack(
                audioAttrs,
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build(),
                max(minBuf, SAMPLE_RATE * 2),
                AudioTrack.MODE_STREAM,
                AudioManager.AUDIO_SESSION_ID_GENERATE
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun toStereo(mono: FloatArray): ShortArray {
        val out = ShortArray(mono.size * 2)
        val spread = (SAMPLE_RATE * 0.013).toInt()
        for (i in mono.indices) {
            val l = tanh(mono[i] * 1.35) * 0.88
            val rSample = if (i >= spread) mono[i - spread] else mono[i]
            val r = tanh(rSample * 1.35) * 0.88
            out[i * 2] = (l * 32767).toInt().toShort()
            out[i * 2 + 1] = (r * 32767).toInt().toShort()
        }
        return out
    }

    private data class Beat(val timeSec: Double, val strength: Float)

    /** Original romantic piano/music-box ballad (F major, 92 BPM, 8-bar loop). */
    private fun renderOriginalSong(): Pair<FloatArray, List<Beat>> {
        val beat = 60.0 / BPM
        val bar = beat * 4.0
        val totalSec = bar * BARS
        val n = (totalSec * SAMPLE_RATE).toInt()
        val buf = FloatArray(n)
        val beats = mutableListOf<Beat>()

        val chords = arrayOf(
            intArrayOf(53, 57, 60, 64), // Fmaj7
            intArrayOf(52, 55, 60, 64), // C/E
            intArrayOf(50, 53, 57, 60), // Dm7
            intArrayOf(46, 50, 53, 57), // Bbmaj7
            intArrayOf(43, 46, 50, 53), // Gm7
            intArrayOf(48, 53, 55, 58), // C7sus
            intArrayOf(53, 57, 60, 64), // Fmaj7
            intArrayOf(52, 55, 60, 64)  // C/E
        )
        val bassRoots = intArrayOf(41, 40, 38, 34, 43, 36, 41, 40)

        for (b in 0 until BARS) {
            val t0 = b * bar
            val chord = chords[b]

            for (m in chord) {
                addPad(buf, t0 + 0.02, m, bar * 0.98, 0.042)
            }
            addBass(buf, t0, bassRoots[b], beat * 1.8, 0.15)
            addBass(buf, t0 + beat * 2, bassRoots[b] + 7, beat * 1.6, 0.10)

            val arpPattern = intArrayOf(0, 1, 2, 3, 2, 1, 3, 2)
            for (e in 0 until 8) {
                val m = chord[arpPattern[e] % chord.size] + 12
                addPiano(buf, t0 + e * beat * 0.5, m, beat * 1.15, 0.048)
            }

            addKick(buf, t0, 0.16)
            addKick(buf, t0 + beat * 2, 0.12)
            for (e in 0 until 8) {
                addShaker(buf, t0 + e * beat * 0.5, if (e % 2 == 0) 0.022 else 0.014)
            }
            addRim(buf, t0 + beat, 0.035)
            addRim(buf, t0 + beat * 3, 0.035)

            for (q in 0 until 4) {
                beats.add(Beat(t0 + q * beat, if (q == 0) 1.05f else 0.62f))
            }
            if (b % 2 == 0) {
                addBell(buf, t0 + beat * 2.5, chord[3] + 24, 0.055)
            }
        }

        val melody = arrayOf(
            intArrayOf(0, 69, 3), intArrayOf(3, 72, 1), intArrayOf(4, 76, 4),
            intArrayOf(8, 74, 2), intArrayOf(10, 72, 2), intArrayOf(12, 69, 4),
            intArrayOf(16, 72, 2), intArrayOf(18, 69, 2), intArrayOf(20, 65, 3), intArrayOf(23, 69, 1),
            intArrayOf(24, 70, 4), intArrayOf(28, 69, 2), intArrayOf(30, 65, 2),
            intArrayOf(32, 67, 2), intArrayOf(34, 70, 2), intArrayOf(36, 74, 4),
            intArrayOf(40, 76, 3), intArrayOf(43, 74, 1), intArrayOf(44, 72, 4),
            intArrayOf(48, 69, 2), intArrayOf(50, 72, 2), intArrayOf(52, 77, 4),
            intArrayOf(56, 76, 2), intArrayOf(58, 74, 2), intArrayOf(60, 72, 4)
        )
        for (m in melody) {
            val startSec = m[0] * beat
            val lenSec = m[2] * beat * 0.95
            addPiano(buf, startSec, m[1], lenSec, 0.105)
            beats.add(Beat(startSec, 0.78f))
        }

        val d1 = (beat * 0.75 * SAMPLE_RATE).toInt()
        val d2 = (beat * 1.5 * SAMPLE_RATE).toInt()
        for (i in d2 until n) {
            buf[i] += 0.20f * buf[i - d1] + 0.10f * buf[i - d2]
        }

        beats.sortBy { it.timeSec }
        return buf to beats
    }

    private fun freq(midi: Int): Double = 440.0 * 2.0.pow((midi - 69) / 12.0)

    private fun addPiano(buf: FloatArray, startSec: Double, midi: Int, dur: Double, gain: Double) {
        val f = freq(midi)
        val start = (startSec * SAMPLE_RATE).toInt()
        val len = min((dur * SAMPLE_RATE).toInt(), buf.size - start)
        if (start < 0 || len <= 0) return
        val w = 2.0 * Math.PI * f / SAMPLE_RATE
        for (i in 0 until len) {
            val t = i / SAMPLE_RATE.toDouble()
            val attack = min(1.0, t / 0.008)
            val env = attack * exp(-2.5 * t / max(0.25, dur))
            val s = sin(w * i) + 0.42 * sin(2.0 * w * i) * exp(-3.0 * t) +
                0.18 * sin(3.0 * w * i) * exp(-5.0 * t) +
                0.08 * sin(4.0 * w * i) * exp(-8.0 * t)
            buf[start + i] += (s * env * gain).toFloat()
        }
    }

    private fun addPad(buf: FloatArray, startSec: Double, midi: Int, dur: Double, gain: Double) {
        val f = freq(midi)
        val start = (startSec * SAMPLE_RATE).toInt()
        val len = min((dur * SAMPLE_RATE).toInt(), buf.size - start)
        if (start < 0 || len <= 0) return
        val w = 2.0 * Math.PI * f / SAMPLE_RATE
        val w2 = 2.0 * Math.PI * (f * 1.002) / SAMPLE_RATE
        for (i in 0 until len) {
            val t = i / SAMPLE_RATE.toDouble()
            val attack = min(1.0, t / 0.28)
            val release = min(1.0, (dur - t) / 0.45)
            val env = attack * max(0.0, release)
            val s = sin(w * i) + 0.55 * sin(w2 * i) + 0.16 * sin(2.0 * w * i)
            buf[start + i] += (s * env * gain).toFloat()
        }
    }

    private fun addBass(buf: FloatArray, startSec: Double, midi: Int, dur: Double, gain: Double) {
        val f = freq(midi)
        val start = (startSec * SAMPLE_RATE).toInt()
        val len = min((dur * SAMPLE_RATE).toInt(), buf.size - start)
        if (start < 0 || len <= 0) return
        val w = 2.0 * Math.PI * f / SAMPLE_RATE
        for (i in 0 until len) {
            val t = i / SAMPLE_RATE.toDouble()
            val env = min(1.0, t / 0.015) * exp(-2.2 * t / max(0.2, dur))
            buf[start + i] += ((sin(w * i) + 0.25 * sin(2.0 * w * i)) * env * gain).toFloat()
        }
    }

    private fun addBell(buf: FloatArray, startSec: Double, midi: Int, gain: Double) {
        val f = freq(midi)
        val start = (startSec * SAMPLE_RATE).toInt()
        val len = min((1.6 * SAMPLE_RATE).toInt(), buf.size - start)
        if (start < 0 || len <= 0) return
        val w = 2.0 * Math.PI * f / SAMPLE_RATE
        for (i in 0 until len) {
            val t = i / SAMPLE_RATE.toDouble()
            val env = min(1.0, t / 0.004) * exp(-3.2 * t)
            buf[start + i] += ((sin(w * i) + 0.32 * sin(2.76 * w * i)) * env * gain).toFloat()
        }
    }

    private fun addKick(buf: FloatArray, startSec: Double, gain: Double) {
        val start = (startSec * SAMPLE_RATE).toInt()
        val len = min((0.22 * SAMPLE_RATE).toInt(), buf.size - start)
        if (start < 0 || len <= 0) return
        var phase = 0.0
        for (i in 0 until len) {
            val t = i / SAMPLE_RATE.toDouble()
            val f = 46.0 + 75.0 * exp(-28.0 * t)
            phase += 2.0 * Math.PI * f / SAMPLE_RATE
            buf[start + i] += (sin(phase) * exp(-16.0 * t) * gain).toFloat()
        }
    }

    private fun addShaker(buf: FloatArray, startSec: Double, gain: Double) {
        val start = (startSec * SAMPLE_RATE).toInt()
        val len = min((0.055 * SAMPLE_RATE).toInt(), buf.size - start)
        if (start < 0 || len <= 0) return
        var seed = 1337
        for (i in 0 until len) {
            seed = seed * 1103515245 + 12345
            val noise = (((seed ushr 16) % 2000) / 1000.0) - 1.0
            val t = i / SAMPLE_RATE.toDouble()
            buf[start + i] += (noise * exp(-65.0 * t) * gain).toFloat()
        }
    }

    private fun addRim(buf: FloatArray, startSec: Double, gain: Double) {
        val start = (startSec * SAMPLE_RATE).toInt()
        val len = min((0.08 * SAMPLE_RATE).toInt(), buf.size - start)
        if (start < 0 || len <= 0) return
        for (i in 0 until len) {
            val t = i / SAMPLE_RATE.toDouble()
            val s = sin(2.0 * Math.PI * 920.0 * t) + 0.5 * sin(2.0 * Math.PI * 1470.0 * t)
            buf[start + i] += (s * exp(-45.0 * t) * gain).toFloat()
        }
    }

    companion object {
        private const val SAMPLE_RATE = 44100
        private const val BPM = 92.0
        private const val BARS = 8
    }
}
