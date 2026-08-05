package com.utl.sprm.feature.ai.data.state
import com.utl.sprm.feature.ai.data.state.CameraSharedState
import com.utl.sprm.R

import android.graphics.Bitmap
import androidx.camera.core.Preview
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow


object CameraSharedState {
    @Volatile
    var isServiceRunning: Boolean = false

    @Volatile
    var latestBitmap: Bitmap? = null

    @Volatile
    var lastError: String? = null

    @Volatile
    var lastHandResult: HandLandmarkerResult? = null

    @Volatile
    var debugLog: String = ""

    fun appendLog(message: String) {
        val time = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())
        val logLine = "[$time] $message\n"
        debugLog += logLine
        if (debugLog.length > 5000) {
            debugLog = debugLog.substring(debugLog.length - 5000)
        }
        android.util.Log.d("ManordomoDebug", message)
    }
    @Volatile
    var currentAction: String = "Ninguno"

    @Volatile
    var currentGesture: String = "Ninguno"

    @Volatile
    var imageWidth: Int = 1

    @Volatile
    var imageHeight: Int = 1

    @Volatile
    var lastHandConfidence: Float = 0f

    // StateFlows para UI reactiva
    private val _uiBitmap = MutableStateFlow<Bitmap?>(null)
    val uiBitmap: StateFlow<Bitmap?> = _uiBitmap.asStateFlow()

    private val _uiGesture = MutableStateFlow("Ninguno")
    val uiGesture: StateFlow<String> = _uiGesture.asStateFlow()

    private val _uiServiceRunning = MutableStateFlow(false)
    val uiServiceRunning: StateFlow<Boolean> = _uiServiceRunning.asStateFlow()

    private val _uiConfidence = MutableStateFlow(0f)
    val uiConfidence: StateFlow<Float> = _uiConfidence.asStateFlow()

    private val _uiSurfaceProvider = MutableStateFlow<Preview.SurfaceProvider?>(null)
    val uiSurfaceProvider: StateFlow<Preview.SurfaceProvider?> = _uiSurfaceProvider.asStateFlow()

    fun setSurfaceProvider(provider: Preview.SurfaceProvider?) {
        _uiSurfaceProvider.value = provider
    }

    fun updateUiState() {
        _uiBitmap.value = latestBitmap
        _uiGesture.value = currentGesture
        _uiServiceRunning.value = isServiceRunning
        _uiConfidence.value = lastHandConfidence
    }
}
