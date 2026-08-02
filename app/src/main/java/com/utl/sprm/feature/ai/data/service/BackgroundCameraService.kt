package com.utl.sprm.feature.ai.data.service
import com.utl.sprm.feature.ai.data.local.PrefsManager
import com.utl.sprm.feature.ai.data.service.BackgroundCameraService
import com.utl.sprm.feature.ai.domain.manager.SecuenciaConfigManager
import com.utl.sprm.feature.ai.data.state.CameraSharedState
import com.utl.sprm.feature.ai.domain.manager.Combo
import com.utl.sprm.feature.ai.domain.analyzer.GestureAnalyzer
import com.utl.sprm.feature.home.HomeActivity
import com.utl.sprm.core.db.models.Gesto
import com.utl.sprm.core.actions.GestureActionExecutor
import com.utl.sprm.R

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Matrix
import com.google.mediapipe.tasks.vision.core.ImageProcessingOptions
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import com.utl.sprm.core.network.stream.MjpegStreamReader
import com.utl.sprm.feature.ai.domain.utils.GesturePerfLogger

class BackgroundCameraService : LifecycleService() {

    private lateinit var cameraExecutor: ExecutorService

    private var handLandmarker: HandLandmarker? = null
    private val gestureAnalyzer = GestureAnalyzer()

    private var cameraMode = 0 // 0: Frontal, 1: Trasera, 2: Wi-Fi IP
    private var ipCameraUrl = ""
    private var mjpegStreamReader: MjpegStreamReader? = null
    private var isCameraActuallyRunning = false
    private var isProcessingFrame = false
    private var lastTimestampMs = -1L
    private var detectAsyncStartNs = 0L
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    // Bitmap buffer reutilizable para evitar allocación por frame
    private var bitmapBuffer: Bitmap? = null

    private val scheduleHandler = Handler(Looper.getMainLooper())
    private val scheduleRunnable = object : Runnable {
        override fun run() {
            checkSchedule()
            scheduleHandler.postDelayed(this, 30000) // Check every 30 seconds
        }
    }

    companion object {
        const val CHANNEL_ID = "CameraServiceChannel"
        const val ACTION_START = "ACTION_START"
        const val ACTION_STOP = "ACTION_STOP"
        const val ACTION_RELOAD_COMBOS = "ACTION_RELOAD_COMBOS"
        const val ACTION_UPDATE_SCHEDULE = "ACTION_UPDATE_SCHEDULE"
        const val EXTRA_CAMERA_MODE = "EXTRA_CAMERA_MODE"
        const val EXTRA_IP_URL = "EXTRA_IP_URL"
        const val MEDIAPIPE_MAX_WIDTH = 320
        const val MEDIAPIPE_MAX_HEIGHT = 240
    }

    override fun onCreate() {
        super.onCreate()
        cameraExecutor = Executors.newSingleThreadExecutor()
        setupMediaPipe()
        setupGestureAnalyzerCallback()
        loadCombos()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        
        when (intent?.action) {
            ACTION_START -> {
                val oldCameraMode = cameraMode
                val oldUrl = ipCameraUrl
                
                cameraMode = intent.getIntExtra(EXTRA_CAMERA_MODE, cameraMode)
                val newUrl = intent.getStringExtra(EXTRA_IP_URL)
                if (newUrl != null) ipCameraUrl = newUrl
                
                CameraSharedState.isServiceRunning = true
                startForegroundService("Iniciando...")
                
                val modeChanged = (oldCameraMode != cameraMode) || (oldUrl != ipCameraUrl)
                if (modeChanged && isCameraActuallyRunning) {
                    stopCamera()
                }

                scheduleHandler.removeCallbacks(scheduleRunnable)
                scheduleHandler.post(scheduleRunnable)
            }
            ACTION_STOP -> {
                scheduleHandler.removeCallbacks(scheduleRunnable)
                stopCamera()
                stopForeground(true)
                stopSelf()
                CameraSharedState.isServiceRunning = false
            }
            ACTION_RELOAD_COMBOS -> {
                loadCombos()
            }
            ACTION_UPDATE_SCHEDULE -> {
                checkSchedule()
            }
        }
        return START_STICKY
    }

    private fun checkSchedule() {
        val enabled = PrefsManager.isScheduleEnabled(this)
        Log.d("BackgroundCameraService", "checkSchedule() called. enabled=$enabled, isCameraActuallyRunning=$isCameraActuallyRunning")
        if (!enabled) {
            if (!isCameraActuallyRunning) {
                Log.d("BackgroundCameraService", "Schedule disabled. Starting camera 24/7.")
                startCamera()
                updateNotification("IA Gestos Activa", "Analizando cámara 24/7...")
            }
            return
        }

        val startH = PrefsManager.getStartHour(this)
        val startM = PrefsManager.getStartMinute(this)
        val endH = PrefsManager.getEndHour(this)
        val endM = PrefsManager.getEndMinute(this)

        val cal = Calendar.getInstance()
        val currentH = cal.get(Calendar.HOUR_OF_DAY)
        val currentM = cal.get(Calendar.MINUTE)

        val currentTotalMins = currentH * 60 + currentM
        val startTotalMins = startH * 60 + startM
        val endTotalMins = endH * 60 + endM

        val isWithinSchedule = if (startTotalMins <= endTotalMins) {
            currentTotalMins in startTotalMins..endTotalMins
        } else {
            // Horario cruzado de medianoche (ej. 22:00 a 06:00)
            currentTotalMins >= startTotalMins || currentTotalMins <= endTotalMins
        }

        if (isWithinSchedule) {
            if (!isCameraActuallyRunning) {
                startCamera()
                updateNotification("IA Gestos Activa", "Analizando dentro de horario...")
            }
        } else {
            if (isCameraActuallyRunning) {
                stopCamera()
                updateNotification("IA Gestos en Reposo", "Fuera de horario de funcionamiento.")
                CameraSharedState.latestBitmap = null
            }
        }
    }

    private fun loadCombos() {
        serviceScope.launch {
            val combos = SecuenciaConfigManager.loadCombos(this@BackgroundCameraService)
            gestureAnalyzer.sequenceDetector.updateCombos(combos)
            gestureAnalyzer.minHandednessScore = PrefsManager.getMinHandednessScore(this@BackgroundCameraService)
        }
    }

    private fun startForegroundService(text: String) {
        createNotificationChannel()
        
        val notificationIntent = Intent(this, com.utl.sprm.feature.home.HomeActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this, 0, notificationIntent, PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID).setContentTitle("IA Gestos").setContentText(text).setSmallIcon(R.mipmap.ic_launcher).setContentIntent(pendingIntent).setOngoing(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(1, builder.build(), android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA)
        } else {
            startForeground(1, builder.build())
        }
    }

    private fun updateNotification(title: String, text: String) {
        val notificationIntent = Intent(this, com.utl.sprm.feature.home.HomeActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this, 0, notificationIntent, PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID).setContentTitle(title).setContentText(text).setSmallIcon(R.mipmap.ic_launcher).setContentIntent(pendingIntent).setOngoing(true)
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(1, builder.build())
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val serviceChannel = NotificationChannel(
                CHANNEL_ID,
                "Camera Service Channel",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(serviceChannel)
        }
    }

    private fun setupMediaPipe() {
        val handBaseOptions = BaseOptions.builder()
            .setModelAssetPath("hand_landmarker.task")
            .setDelegate(com.google.mediapipe.tasks.core.Delegate.GPU)
            .build()
        val handOptions = HandLandmarker.HandLandmarkerOptions.builder()
            .setBaseOptions(handBaseOptions)
            .setRunningMode(RunningMode.LIVE_STREAM)
            .setNumHands(2)
            .setMinHandDetectionConfidence(PrefsManager.getHandDetectionConfidence(this))
            .setMinHandPresenceConfidence(PrefsManager.getHandPresenceConfidence(this))
            .setMinTrackingConfidence(PrefsManager.getTrackingConfidence(this))
            .setResultListener { result, _ ->
                isProcessingFrame = false
                if (detectAsyncStartNs > 0L) {
                    GesturePerfLogger.onDetectAsyncFinished(detectAsyncStartNs)
                    GesturePerfLogger.evaluateFrameSkipInterval()?.let { skip ->
                        gestureAnalyzer.applyPerfTuning(skip)
                    }
                }
                CameraSharedState.lastHandResult = result
                analyzeGestures()
            }
            .setErrorListener { error ->
                isProcessingFrame = false
                Log.e("MediaPipe", "Error in hand: ${error.message}")
            }
            .build()
        handLandmarker = HandLandmarker.createFromOptions(this, handOptions)
    }

    private fun setupGestureAnalyzerCallback() {
        gestureAnalyzer.onComboCompleted = { combo ->
            try {
                val toneGen = android.media.ToneGenerator(android.media.AudioManager.STREAM_NOTIFICATION, 100)
                toneGen.startTone(android.media.ToneGenerator.TONE_PROP_BEEP, 500)
            } catch (e: Exception) {
                Log.e("Audio", "Error al reproducir sonido", e)
            }

            serviceScope.launch {
                val ejecutado = GestureActionExecutor.executeComboAction(this@BackgroundCameraService, combo)
                val accion = combo.accionVinculada ?: "Sin acción"
                if (ejecutado) {
                    Log.i("Manordomo AI", "Combo '${combo.name}' ejecutó: $accion")
                    updateNotification("Gesto detectado", "Acción ejecutada: $accion")
                } else if (combo.aparatoId != null) {
                    Log.w("Manordomo AI", "Combo '${combo.name}' detectado pero falló la acción: $accion")
                    updateNotification("Gesto detectado", "No se pudo ejecutar: $accion")
                } else {
                    Log.i("Manordomo AI", "Combo '${combo.name}' completado sin dispositivo vinculado.")
                }
            }

            Handler(Looper.getMainLooper()).postDelayed({
                gestureAnalyzer.sequenceDetector.resetAll()
            }, 1200L)
        }
    }

    private fun analyzeGestures() {
        val isFrontCamera = cameraMode == 0
        val action = gestureAnalyzer.analyze(CameraSharedState.lastHandResult, isFrontCamera)
        CameraSharedState.currentAction = action
    }

    private fun startCamera() {
        Log.d("BackgroundCameraService", "startCamera() called. cameraMode=$cameraMode, ipCameraUrl=$ipCameraUrl")
        isCameraActuallyRunning = true
        mjpegStreamReader?.stop()
        mjpegStreamReader = null

        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)

        cameraProviderFuture.addListener({
            Log.d("BackgroundCameraService", "cameraProviderFuture listener executing.")
            val cameraProvider: ProcessCameraProvider = cameraProviderFuture.get()
            cameraProvider.unbindAll()

            if (cameraMode == 2) {
                Log.d("BackgroundCameraService", "Using Wi-Fi Camera mode. URL: $ipCameraUrl")
                if (ipCameraUrl.isNotEmpty()) {
                    CameraSharedState.latestBitmap = null
                    CameraSharedState.lastError = null
                    mjpegStreamReader = MjpegStreamReader(
                        ipCameraUrl,
                        onFrameReceived = { bitmap ->
                            CameraSharedState.lastError = null
                            processBitmap(bitmap)
                        },
                        onError = { errorMsg ->
                            val prefs = getSharedPreferences("EspConfigPrefs", android.content.Context.MODE_PRIVATE)
                            prefs.edit().remove("saved_device_ip").apply()
                            
                            CameraSharedState.lastError = errorMsg
                            updateNotification("Error Cámara Wi-Fi", errorMsg)
                            Log.e("BackgroundCameraService", "Stream Error: $errorMsg")
                        }
                    )
                    mjpegStreamReader?.start()
                }
                return@addListener
            }

            val resolutionSelector = androidx.camera.core.resolutionselector.ResolutionSelector.Builder()
                .setResolutionStrategy(
                    androidx.camera.core.resolutionselector.ResolutionStrategy(
                        android.util.Size(480, 640),
                        androidx.camera.core.resolutionselector.ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                    )
                )
                .build()

            val imageAnalyzer = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .setResolutionSelector(resolutionSelector)
                .build()
                .also {
                    it.setAnalyzer(cameraExecutor) { imageProxy ->
                        processImageProxy(imageProxy)
                    }
                }

            val preview = androidx.camera.core.Preview.Builder()
                .setResolutionSelector(resolutionSelector)
                .build()
            
            serviceScope.launch {
                com.utl.sprm.feature.ai.data.state.CameraSharedState.uiSurfaceProvider.collect { surfaceProvider ->
                    preview.setSurfaceProvider(surfaceProvider)
                }
            }

            val cameraSelector = if (cameraMode == 0) {
                CameraSelector.DEFAULT_FRONT_CAMERA
            } else {
                CameraSelector.DEFAULT_BACK_CAMERA
            }

            try {
                Log.d("BackgroundCameraService", "Binding CameraX to lifecycle... cameraSelector=${if(cameraMode==0) "Front" else "Back"}")
                cameraProvider.bindToLifecycle(
                    this, cameraSelector, preview, imageAnalyzer
                )
                Log.d("BackgroundCameraService", "CameraX bound successfully.")
            } catch (exc: Exception) {
                Log.e("CameraX", "Fallo al vincular casos de uso", exc)
            }

        }, ContextCompat.getMainExecutor(this))
    }

    private fun stopCamera() {
        isCameraActuallyRunning = false
        mjpegStreamReader?.stop()
        mjpegStreamReader = null
        try {
            val cameraProvider = ProcessCameraProvider.getInstance(this).get()
            cameraProvider.unbindAll()
        } catch (e: Exception) {
            Log.e("CameraService", "Error stopping camera", e)
        }
    }

    private fun processImageProxy(imageProxy: ImageProxy) {
        try {
            val bitmap = imageProxy.toBitmap()
            bitmap.setHasAlpha(false) // Ignorar el canal alpha por si es 0 (transparente)
            processBitmap(bitmap, imageProxy.imageInfo.rotationDegrees)
        } catch (e: Exception) {
            Log.e("BackgroundCameraService", "Error extracting bitmap from ImageProxy", e)
        } finally {
            imageProxy.close()
        }
    }

    private fun processBitmap(bitmap: Bitmap, rotationDegrees: Int = 0) {
        // 1) Crear el bitmap final para mostrar (rotado y espejo si es frontal)
        val displayBitmap = if (rotationDegrees != 0 || cameraMode == 0) {
            val matrix = Matrix().apply {
                postRotate(rotationDegrees.toFloat())
                if (cameraMode == 0) postScale(-1f, 1f) // Mirror DESPUÉS de rotar para invertir horizontalmente
            }
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, false)
        } else {
            bitmap
        }

        // 2) Downsample para MediaPipe: reducir a 320x240 para inferencia más rápida
        val mediaPipeBitmap = if (displayBitmap.width > MEDIAPIPE_MAX_WIDTH || displayBitmap.height > MEDIAPIPE_MAX_HEIGHT) {
            val scale = minOf(
                MEDIAPIPE_MAX_WIDTH.toFloat() / displayBitmap.width,
                MEDIAPIPE_MAX_HEIGHT.toFloat() / displayBitmap.height
            )
            val newWidth = (displayBitmap.width * scale).toInt()
            val newHeight = (displayBitmap.height * scale).toInt()
            Bitmap.createScaledBitmap(displayBitmap, newWidth, newHeight, true)
        } else {
            displayBitmap
        }

        // 3) Pasar el displayBitmap a MediaPipe. 
        // Ya está rotado (y en espejo), así que las coordenadas de los landmarks 
        // coincidirán perfectamente con la vista, y el handedness será el esperado.
        val mpImage = BitmapImageBuilder(mediaPipeBitmap).build()
        var timestamp = System.currentTimeMillis()
        if (timestamp <= lastTimestampMs) {
            timestamp = lastTimestampMs + 1
        }
        lastTimestampMs = timestamp
        val processingOptions = ImageProcessingOptions.builder().build() // Sin rotación adicional
        
        CameraSharedState.imageWidth = displayBitmap.width
        CameraSharedState.imageHeight = displayBitmap.height
        CameraSharedState.latestBitmap = displayBitmap
        CameraSharedState.updateUiState()

        if (isProcessingFrame) return
        isProcessingFrame = true
        
        try {
            detectAsyncStartNs = System.nanoTime()
            handLandmarker?.detectAsync(mpImage, processingOptions, timestamp)
        } catch (e: Exception) {
            isProcessingFrame = false
            Log.e("MediaPipe", "Error al procesar bitmap: ${e.message}")
        }
    }

    override fun onDestroy() {
        GesturePerfLogger.logSummary("service destroy", gestureAnalyzer.currentFrameSkipInterval())
        super.onDestroy()
        scheduleHandler.removeCallbacks(scheduleRunnable)
        stopCamera()
        cameraExecutor.shutdown()

        handLandmarker?.close()
        CameraSharedState.isServiceRunning = false
    }
}
