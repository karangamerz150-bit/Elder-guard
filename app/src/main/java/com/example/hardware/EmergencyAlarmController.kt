package com.example.hardware

import android.content.Context
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import android.util.Log
import java.util.Locale

/**
 * Controls audible emergency alarm tone, Text-to-Speech voice prompt, and rhythmic vibration
 * during the 2-minute emergency countdown, even when the screen is locked.
 */
class EmergencyAlarmController(private val context: Context) {

    private val appContext = context.applicationContext
    private var ringtone: Ringtone? = null
    private var tts: TextToSpeech? = null
    private var ttsReady: Boolean = false
    private var pendingVoicePrompt: String? = null
    private var isActive: Boolean = false

    fun startEmergencyFeedback(
        alarmSoundEnabled: Boolean,
        voicePromptEnabled: Boolean,
        vibrationEnabled: Boolean,
        voiceMessage: String
    ) {
        stop()
        isActive = true

        if (alarmSoundEnabled) {
            startAlarmTone()
        }
        if (vibrationEnabled) {
            startVibration()
        }
        if (voicePromptEnabled) {
            speakPrompt(voiceMessage)
        }
    }

    fun speakCountdownReminder(secondsRemaining: Int) {
        if (!isActive || !ttsReady) return
        val reminder = when (secondsRemaining) {
            90 -> "One minute and thirty seconds remaining. Press I am okay if you do not need help."
            60 -> "One minute remaining before ElderGuard alerts your emergency contact."
            30 -> "Thirty seconds remaining. Press I am okay to cancel."
            10 -> "Ten seconds remaining."
            else -> return
        }
        try {
            tts?.speak(reminder, TextToSpeech.QUEUE_FLUSH, null, "elderguard_reminder_$secondsRemaining")
        } catch (e: Exception) {
            Log.w(TAG, "TTS reminder failed: ${e.message}")
        }
    }

    fun stop() {
        isActive = false
        pendingVoicePrompt = null
        try {
            ringtone?.stop()
        } catch (_: Exception) {
        }
        ringtone = null

        try {
            getVibrator()?.cancel()
        } catch (_: Exception) {
        }

        try {
            tts?.stop()
        } catch (_: Exception) {
        }
    }

    fun release() {
        stop()
        try {
            tts?.shutdown()
        } catch (_: Exception) {
        }
        tts = null
        ttsReady = false
    }

    private fun startAlarmTone() {
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            val rt = RingtoneManager.getRingtone(appContext, uri)
            rt?.audioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                rt?.isLooping = true
            }
            rt?.play()
            ringtone = rt
        } catch (e: Exception) {
            Log.w(TAG, "Alarm ringtone playback unavailable: ${e.message}")
        }
    }

    private fun startVibration() {
        try {
            val vibrator = getVibrator() ?: return
            if (!vibrator.hasVibrator()) return
            val pattern = longArrayOf(0L, 600L, 400L, 600L, 800L)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createWaveform(pattern, 0))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(pattern, 0)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Vibration unavailable: ${e.message}")
        }
    }

    private fun speakPrompt(message: String) {
        pendingVoicePrompt = message
        if (tts == null) {
            try {
                tts = TextToSpeech(appContext) { status ->
                    if (status == TextToSpeech.SUCCESS) {
                        tts?.language = Locale.getDefault()
                        tts?.setSpeechRate(0.92f) // Slightly slower, clearer cadence for elderly listeners
                        ttsReady = true
                        val toSpeak = pendingVoicePrompt
                        if (isActive && !toSpeak.isNullOrBlank()) {
                            tts?.speak(toSpeak, TextToSpeech.QUEUE_FLUSH, null, "elderguard_fall_prompt")
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "TextToSpeech init failed: ${e.message}")
            }
        } else if (ttsReady) {
            try {
                tts?.speak(message, TextToSpeech.QUEUE_FLUSH, null, "elderguard_fall_prompt")
            } catch (e: Exception) {
                Log.w(TAG, "TextToSpeech speak failed: ${e.message}")
            }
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

    companion object {
        private const val TAG = "EmergencyAlarmCtrl"
    }
}
