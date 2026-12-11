package com.example.domain

/**
 * Reliable countdown math anchored primarily to [android.os.SystemClock.elapsedRealtime]
 * with automatic wall-clock fallback when a device reboot resets elapsedRealtime.
 */
object CountdownCalculator {

    fun computeRemainingSeconds(
        startElapsedMs: Long,
        startWallMs: Long,
        durationSec: Int,
        nowElapsedMs: Long,
        nowWallMs: Long
    ): Int {
        if (durationSec <= 0) return 0

        val elapsedMs = if (startElapsedMs > 0L && nowElapsedMs >= startElapsedMs) {
            val monotonicDelta = nowElapsedMs - startElapsedMs
            val wallDelta = (nowWallMs - startWallMs).coerceAtLeast(0L)
            // Detect reboot where monotonic clock restarted smaller than wall elapsed
            if (wallDelta > monotonicDelta + REBOOT_DRIFT_THRESHOLD_MS) {
                wallDelta
            } else {
                monotonicDelta
            }
        } else {
            // Monotonic clock reset (device rebooted) -> use persisted wall clock anchor
            (nowWallMs - startWallMs).coerceAtLeast(0L)
        }

        val elapsedSec = (elapsedMs / 1000L).toInt()
        return (durationSec - elapsedSec).coerceIn(0, durationSec)
    }

    fun formatMmSs(totalSeconds: Int): String {
        val safe = totalSeconds.coerceAtLeast(0)
        val mins = safe / 60
        val secs = safe % 60
        return "%02d:%02d".format(mins, secs)
    }

    private const val REBOOT_DRIFT_THRESHOLD_MS = 60_000L
}
