package com.example.hardware

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import android.util.Log
import java.util.Locale

/**
 * Dedicated audible alarm tone + voice + vibration controller for Medicine Reminders.
 * Kept separate from [EmergencyAlarmController] so emergency fall alarms and daily
 * medicine announcements have independent audio lifecycles and never accidentally cancel each other.
 */
class MedicineVoiceController(private val context: Context) {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pendingSpokenText: String? = null
    private var alarmPlayer: MediaPlayer? = null
    private var stopAlarmRunnable: Runnable? = null
    private var delayedSpeakRunnable: Runnable? = null
    private var wakeLock: PowerManager.WakeLock? = null

    fun ensureInitialized() {
        if (tts != null) return
        tts = TextToSpeech(appContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val res = tts?.setLanguage(Locale.getDefault())
                if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts?.setLanguage(Locale.US)
                }
                tts?.setSpeechRate(0.88f)
                tts?.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                ttsReady = true
                pendingSpokenText?.let { queued ->
                    pendingSpokenText = null
                    speakInternal(queued)
                }
            } else {
                Log.w(TAG, "Medicine TextToSpeech initialization failed with status=$status")
            }
        }
    }

    fun announce(
        spokenText: String,
        playChime: Boolean = true,
        vibrate: Boolean = true
    ) {
        acquireWakeLock()
        ensureInitialized()
        cancelScheduledRunnables()

        if (vibrate) {
            pulseVibration()
        }

        if (playChime) {
            val startedAlarm = playNoticeableAlarmTone()
            if (startedAlarm) {
                // Play a clear 3.6-second alarm tone first, then pause it cleanly to speak the medicine name
                val speakTask = Runnable {
                    stopAlarmTone()
                    deliverSpeech(spokenText)
                }
                delayedSpeakRunnable = speakTask
                mainHandler.postDelayed(speakTask, ALARM_BURST_DURATION_MS)
                return
            }
        }
        deliverSpeech(spokenText)
    }

    fun stopAll() {
        cancelScheduledRunnables()
        pendingSpokenText = null
        try {
            tts?.stop()
        } catch (_: Exception) {
        }
        stopAlarmTone()
        stopVibration()
        releaseWakeLock()
    }

    fun release() {
        stopAll()
        try {
            tts?.shutdown()
        } catch (_: Exception) {
        }
        tts = null
        ttsReady = false
    }

    private fun deliverSpeech(spokenText: String) {
        if (ttsReady) {
            speakInternal(spokenText)
        } else {
            pendingSpokenText = spokenText
        }
    }

    private fun speakInternal(text: String) {
        try {
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "elderguard_med_voice")
        } catch (e: Exception) {
            Log.w(TAG, "Medicine TTS speak failed: ${e.message}")
        }
    }

    private fun playNoticeableAlarmTone(): Boolean {
        stopAlarmTone()
        return try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ?: return false
            val player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(appContext, uri)
                isLooping = true
                setVolume(1.0f, 1.0f)
                prepare()
                start()
            }
            alarmPlayer = player
            val autoStop = Runnable { stopAlarmTone() }
            stopAlarmRunnable = autoStop
            mainHandler.postDelayed(autoStop, ALARM_BURST_DURATION_MS + 200L)
            true
        } catch (e: Exception) {
            Log.w(TAG, "Medicine alarm tone playback failed: ${e.message}")
            false
        }
    }

    private fun stopAlarmTone() {
        stopAlarmRunnable?.let { mainHandler.removeCallbacks(it) }
        stopAlarmRunnable = null
        try {
            alarmPlayer?.let {
                if (it.isPlaying) it.stop()
                it.release()
            }
        } catch (_: Exception) {
        }
        alarmPlayer = null
    }

    private fun cancelScheduledRunnables() {
        stopAlarmRunnable?.let { mainHandler.removeCallbacks(it) }
        stopAlarmRunnable = null
        delayedSpeakRunnable?.let { mainHandler.removeCallbacks(it) }
        delayedSpeakRunnable = null
    }

    private fun pulseVibration() {
        try {
            val vibrator = getVibrator() ?: return
            if (!vibrator.hasVibrator()) return
            val pattern = longArrayOf(0L, 450L, 250L, 450L, 250L, 450L)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createWaveform(pattern, -1))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(pattern, -1)
            }
        } catch (_: Exception) {
        }
    }

    private fun stopVibration() {
        try {
            getVibrator()?.cancel()
        } catch (_: Exception) {
        }
    }

    private fun getVibrator(): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }

    private fun acquireWakeLock() {
        try {
            if (wakeLock?.isHeld == true) return
            val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            wakeLock = pm.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "ElderGuard:MedicineReminderWakeLock"
            ).apply {
                setReferenceCounted(false)
                acquire(35 * 60 * 1000L) // Safety ceiling: 35 minutes
            }
        } catch (_: Exception) {
        }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        } catch (_: Exception) {
        }
        wakeLock = null
    }

    companion object {
        private const val TAG = "MedicineVoiceController"
        private const val ALARM_BURST_DURATION_MS = 3_600L
    }
}
