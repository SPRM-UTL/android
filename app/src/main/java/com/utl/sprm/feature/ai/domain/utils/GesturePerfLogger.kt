package com.utl.sprm.feature.ai.domain.utils

import android.util.Log
import com.utl.sprm.BuildConfig

/**
 * Diagnóstico temporal de latencia del pipeline de gestos.
 * Solo activo en builds DEBUG; eliminar o dejar desactivado en release.
 */
object GesturePerfLogger {
    private const val TAG = "GESTURE_PERF"
    private const val REPORT_EVERY = 30

    private var lastAnalyzeNs = 0L
    private var analyzeIntervalCount = 0
    private var analyzeIntervalSumMs = 0.0

    private var detectAsyncCount = 0
    private var detectAsyncSumMs = 0.0

    private val enabled: Boolean get() = BuildConfig.DEBUG

    fun onAnalyzeInvoked() {
        if (!enabled) return
        val now = System.nanoTime()
        if (lastAnalyzeNs > 0L) {
            val intervalMs = (now - lastAnalyzeNs) / 1_000_000.0
            analyzeIntervalCount++
            analyzeIntervalSumMs += intervalMs
            if (analyzeIntervalCount % REPORT_EVERY == 0) {
                val avg = analyzeIntervalSumMs / analyzeIntervalCount
                val effectiveFps = if (avg > 0) 1000.0 / avg else 0.0
                Log.d(TAG, "analyze() interval avg=${"%.1f".format(avg)}ms (~${"%.1f".format(effectiveFps)} fps effective, n=$analyzeIntervalCount)")
            }
        }
        lastAnalyzeNs = now
    }

    fun onDetectAsyncFinished(startNs: Long) {
        if (!enabled) return
        val latencyMs = (System.nanoTime() - startNs) / 1_000_000.0
        detectAsyncCount++
        detectAsyncSumMs += latencyMs
        if (detectAsyncCount % REPORT_EVERY == 0) {
            val avg = detectAsyncSumMs / detectAsyncCount
            Log.d(TAG, "detectAsync() latency avg=${"%.1f".format(avg)}ms (n=$detectAsyncCount)")
        }
    }

    fun evaluateFrameSkipInterval(): Int? {
        if (!enabled || detectAsyncCount < REPORT_EVERY) return null
        val avg = detectAsyncSumMs / detectAsyncCount
        val recommended = if (avg < 33.0) 1 else 2
        if (detectAsyncCount == REPORT_EVERY || detectAsyncCount % (REPORT_EVERY * 4) == 0) {
            Log.d(
                TAG,
                "FRAME_SKIP recommendation=$recommended (detectAsync avg=${"%.1f".format(avg)}ms, threshold=33ms, n=$detectAsyncCount)"
            )
        }
        return recommended
    }

    fun getAnalyzeIntervalAvgMs(): Double =
        if (analyzeIntervalCount > 0) analyzeIntervalSumMs / analyzeIntervalCount else 0.0

    fun getDetectAsyncAvgMs(): Double =
        if (detectAsyncCount > 0) detectAsyncSumMs / detectAsyncCount else 0.0

    fun logSummary(reason: String, frameSkipInterval: Int = 2) {
        if (!enabled) return
        val analyzeAvg = getAnalyzeIntervalAvgMs()
        val detectAvg = getDetectAsyncAvgMs()
        val effectiveFps = if (analyzeAvg > 0) 1000.0 / analyzeAvg else 0.0
        Log.d(
            TAG,
            "SUMMARY ($reason): analyzeInterval avg=${"%.1f".format(analyzeAvg)}ms (~${"%.1f".format(effectiveFps)} fps), " +
                "detectAsync avg=${"%.1f".format(detectAvg)}ms, frameSkip=$frameSkipInterval " +
                "(samples: analyze=$analyzeIntervalCount, detect=$detectAsyncCount)"
        )
    }

    fun reset() {
        lastAnalyzeNs = 0L
        analyzeIntervalCount = 0
        analyzeIntervalSumMs = 0.0
        detectAsyncCount = 0
        detectAsyncSumMs = 0.0
    }
}
