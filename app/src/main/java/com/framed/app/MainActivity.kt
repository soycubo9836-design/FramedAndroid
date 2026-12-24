package com.framed.app

import android.animation.ValueAnimator
import android.net.Uri
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

class MainActivity : AppCompatActivity() {

    private lateinit var parkView: ChristmasParkView
    private lateinit var introOverlay: LinearLayout
    private lateinit var giftOverlay: FrameLayout
    private lateinit var giftButton: TextView
    private lateinit var playButton: TextView
    private lateinit var songButton: TextView
    private lateinit var fireworksButton: TextView
    private lateinit var songLabel: TextView
    private lateinit var music: MusicEngine
    private lateinit var songPicker: ActivityResultLauncher<String>
    private var pulseAnimator: ValueAnimator? = null
    private var opened = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView)
            .hide(WindowInsetsCompat.Type.systemBars())
        setContentView(R.layout.activity_main)

        parkView = findViewById(R.id.parkView)
        introOverlay = findViewById(R.id.introOverlay)
        giftOverlay = findViewById(R.id.giftOverlay)
        giftButton = findViewById(R.id.giftButton)
        playButton = findViewById(R.id.playButton)
        songButton = findViewById(R.id.songButton)
        fireworksButton = findViewById(R.id.fireworksButton)
        songLabel = findViewById(R.id.songLabel)

        music = MusicEngine(
            context = this,
            onBeat = { strength -> parkView.onBeat(strength) },
            onStateChange = { playing ->
                playButton.text = if (playing) "⏸  Pausar" else "▶  Música"
            },
            onError = { message ->
                Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
            }
        )

        songPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
            if (uri != null) {
                music.startFile(uri)
                songLabel.text = "♪ Te lo prometo"
                Toast.makeText(this, "Sonando tu canción ✨", Toast.LENGTH_SHORT).show()
            }
        }

        giftButton.setOnClickListener { openGift() }

        playButton.setOnClickListener {
            val playing = music.togglePause()
            parkView.setMusicPlaying(playing)
        }

        songButton.setOnClickListener {
            songPicker.launch("audio/*")
        }

        fireworksButton.setOnClickListener {
            parkView.celebrate()
        }

        parkView.setOnTouchListener { _, event ->
            if (opened && event.action == MotionEvent.ACTION_UP) {
                parkView.launchFirework(event.x)
                parkView.onBeat(1.1f)
            }
            false
        }

        startPulse()
    }

    private fun startPulse() {
        pulseAnimator = ValueAnimator.ofFloat(1f, 1.065f).apply {
            duration = 1100L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            addUpdateListener { anim ->
                val scale = anim.animatedValue as Float
                giftButton.scaleX = scale
                giftButton.scaleY = scale
            }
            start()
        }
    }

    private fun openGift() {
        if (opened) return
        opened = true
        pulseAnimator?.cancel()

        parkView.open()
        parkView.celebrate()

        // If the user put te_lo_prometo.mp3 in app/src/main/res/raw/, play it automatically.
        val rawId = resources.getIdentifier("te_lo_prometo", "raw", packageName)
        if (rawId != 0) {
            music.startFile(Uri.parse("android.resource://$packageName/$rawId"))
            songLabel.text = "♪ Te lo prometo"
        } else {
            music.startOriginal()
            songLabel.text = "♪ Instrumental navideño · carga tu canción"
        }

        introOverlay.animate()
            .alpha(0f)
            .scaleX(1.18f)
            .scaleY(1.18f)
            .setDuration(700L)
            .withEndAction { introOverlay.visibility = View.GONE }
            .start()

        giftOverlay.visibility = View.VISIBLE
        giftOverlay.alpha = 0f
        giftOverlay.animate()
            .alpha(1f)
            .setStartDelay(450L)
            .setDuration(900L)
            .start()

        Toast.makeText(
            this,
            "Toca la pantalla para más fuegos artificiales ✨",
            Toast.LENGTH_LONG
        ).show()
    }

    override fun onDestroy() {
        pulseAnimator?.cancel()
        music.stop()
        super.onDestroy()
    }
}
