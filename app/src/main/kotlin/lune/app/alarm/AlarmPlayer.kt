package lune.app.alarm

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import lune.app.R
import lune.core.alarm.Output
import lune.core.alarm.escalationAt

private val HEADSET_TYPES = setOf(
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
    AudioDeviceInfo.TYPE_WIRED_HEADSET,
    AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
    AudioDeviceInfo.TYPE_USB_HEADSET,
) + (if (Build.VERSION.SDK_INT >= 31) setOf(AudioDeviceInfo.TYPE_BLE_HEADSET) else emptySet())

/** Vibration (alarm class, through silent and Do Not Disturb), then sound, with earbuds routing. */
class AlarmPlayer(private val context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    @Suppress("DEPRECATION")
    private val vibrator: Vibrator =
        if (Build.VERSION.SDK_INT >= 31) context.getSystemService(VibratorManager::class.java).defaultVibrator
        else context.getSystemService(Vibrator::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var startedAt = 0L
    private var current: Output? = null
    private var player: MediaPlayer? = null
    private val savedVolumes = mutableMapOf<Int, Int>()
    var running = false
        private set

    fun headsetDevice(): AudioDeviceInfo? =
        audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { it.type in HEADSET_TYPES }

    private val loop = object : Runnable {
        override fun run() {
            if (!running) return
            val out = escalationAt(System.currentTimeMillis() - startedAt, headsetDevice() != null)
            if (out != current) apply(out)
            handler.postDelayed(this, 1_000)
        }
    }

    fun start() {
        if (running) return
        running = true
        startedAt = System.currentTimeMillis()
        current = null
        vibrate()
        handler.post(loop)
    }

    fun stop() {
        running = false
        handler.removeCallbacks(loop)
        vibrator.cancel()
        stopSound()
        restoreVolumes()
        current = null
    }

    private fun vibrate() {
        val effect = VibrationEffect.createWaveform(longArrayOf(0, 800, 400), 0)
        if (Build.VERSION.SDK_INT >= 33) {
            vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
        }
    }

    private fun apply(out: Output) {
        current = out
        stopSound()
        when (out) {
            Output.VIBRATE_ONLY -> Unit
            Output.VIBRATE_SPEAKER_SOUND -> {
                raiseVolume(AudioManager.STREAM_ALARM, 0.7f)
                play(AudioAttributes.USAGE_ALARM, null)
            }
            Output.VIBRATE_HEADSET_SOUND -> {
                raiseVolume(AudioManager.STREAM_MUSIC, 0.6f)
                play(AudioAttributes.USAGE_MEDIA, headsetDevice())
            }
        }
    }

    private fun play(usage: Int, device: AudioDeviceInfo?) {
        try {
            player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder().setUsage(usage).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
                )
                setDataSource(context, Uri.parse("android.resource://${context.packageName}/${R.raw.lune_alarm}"))
                isLooping = true
                setWakeMode(context, android.os.PowerManager.PARTIAL_WAKE_LOCK)
                if (device != null && Build.VERSION.SDK_INT >= 28) setPreferredDevice(device)
                prepare()
                start()
            }
        } catch (e: Exception) {
            player = null // vibration keeps going
        }
    }

    private fun stopSound() {
        player?.let { runCatching { it.stop() }; it.release() }
        player = null
    }

    private fun raiseVolume(stream: Int, fraction: Float) {
        try {
            val max = audio.getStreamMaxVolume(stream)
            val target = (max * fraction).toInt().coerceAtLeast(1)
            val now = audio.getStreamVolume(stream)
            if (now < target) {
                savedVolumes.putIfAbsent(stream, now)
                audio.setStreamVolume(stream, target, 0)
            }
        } catch (e: SecurityException) {
            // Not allowed in this Do Not Disturb mode; play at the current volume.
        }
    }

    private fun restoreVolumes() {
        savedVolumes.forEach { (stream, v) -> runCatching { audio.setStreamVolume(stream, v, 0) } }
        savedVolumes.clear()
    }
}
