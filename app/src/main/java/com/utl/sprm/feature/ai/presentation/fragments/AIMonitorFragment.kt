package com.utl.sprm.feature.ai.presentation.fragments
import com.utl.sprm.feature.ai.data.local.PrefsManager
import com.utl.sprm.feature.ai.data.service.BackgroundCameraService
import com.utl.sprm.feature.ai.presentation.activities.AIVisionActivity
import com.utl.sprm.feature.ai.domain.manager.SecuenciaConfigManager
import com.utl.sprm.feature.ai.data.state.CameraSharedState
import com.utl.sprm.feature.ai.domain.manager.Combo
import com.utl.sprm.feature.ai.presentation.views.OverlayView
import com.utl.sprm.feature.ai.presentation.activities.ScheduleActivity
import com.utl.sprm.feature.ai.presentation.activities.SecuenciaConfigActivity
import com.utl.sprm.feature.ai.presentation.fragments.AIMonitorFragment

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.utl.sprm.R
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton
import com.google.android.material.snackbar.Snackbar
import java.util.UUID
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.utl.sprm.core.db.init.AppDatabase
import com.utl.sprm.core.network.client.RetrofitClient

class AIMonitorFragment : Fragment() {

    private var cameraMode = 0 // 0: Frontal, 1: Trasera, 2: Wi-Fi IP
    private var ipCameraUrl = ""

    private lateinit var previewView: androidx.camera.view.PreviewView
    private lateinit var viewFinder: ImageView
    private lateinit var overlayView: OverlayView
    private lateinit var switchService: SwitchCompat
    private lateinit var btnInfo: ImageButton
    private lateinit var tvNoCameraInfo: TextView
    private lateinit var btnGuardarAccion: ExtendedFloatingActionButton

    // Dirty-flag: evitar setImageBitmap si el bitmap no cambió
    private var lastShownBitmap: android.graphics.Bitmap? = null

    private val requestCameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted: Boolean ->
        if (isGranted) {
            proceedStartCamera()
        } else {
            switchService.isChecked = false
        }
    }

    private val uiHandler = Handler(Looper.getMainLooper())
    private val updateRunnable = object : Runnable {
        override fun run() {
            if (!isAdded) return

            if (CameraSharedState.isServiceRunning) {
                if (cameraMode == 2) {
                    CameraSharedState.latestBitmap?.let { bmp ->
                        if (bmp !== lastShownBitmap) {
                            lastShownBitmap = bmp
                            viewFinder.setImageBitmap(bmp)
                        } else {
                            viewFinder.invalidate()
                        }
                    }
                }

                overlayView.setMirror(cameraMode == 0)
                overlayView.updateResults(
                    CameraSharedState.lastHandResult,
                    CameraSharedState.imageWidth,
                    CameraSharedState.imageHeight
                )

                overlayView.updateAction(CameraSharedState.currentGesture)
                tvNoCameraInfo.visibility = View.GONE
                if (cameraMode != 2) {
                    previewView.visibility = View.VISIBLE
                }
            } else {
                if (lastShownBitmap != null) {
                    lastShownBitmap = null
                    viewFinder.setImageBitmap(null)
                }
                if (cameraMode != 2) {
                    previewView.visibility = View.INVISIBLE
                }
                overlayView.updateResults(null, 1, 1)
                
                tvNoCameraInfo.text = "Sin señal de cámara"
                tvNoCameraInfo.setTextColor(android.graphics.Color.WHITE)
                tvNoCameraInfo.visibility = View.VISIBLE
            }
            uiHandler.postDelayed(this, 33) // ~30 fps
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
        val view = inflater.inflate(R.layout.fragment_ai_monitor, container, false)
        cameraMode = PrefsManager.getCameraMode(requireContext())

        previewView = view.findViewById(R.id.previewView)
        viewFinder = view.findViewById(R.id.viewFinder)
        overlayView = view.findViewById(R.id.overlayView)
        switchService = view.findViewById(R.id.switchService)
        btnInfo = view.findViewById(R.id.btnInfo)
        tvNoCameraInfo = view.findViewById(R.id.tvNoCameraInfo)
        btnGuardarAccion = view.findViewById(R.id.btnGuardarAccion)

        btnInfo.setOnClickListener {
            val activity = requireActivity()
            if (activity is AIVisionActivity) {
                val viewPager = activity.findViewById<androidx.viewpager2.widget.ViewPager2>(R.id.viewPagerAIVision)
                viewPager?.currentItem = 1
            }
        }

        btnGuardarAccion.setOnClickListener {
            guardarAccionActual()
        }

        switchService.setOnCheckedChangeListener { _, isChecked ->
            switchService.text = if (isChecked) "Encendido" else "Apagado"
            if (isChecked) {
                checkAndStartCamera()
            } else {
                stopCameraService()
            }
        }

        return view
    }

    private fun guardarAccionActual() {
        if (!CameraSharedState.isServiceRunning) {
            Snackbar.make(requireView(), "Activa el servicio para detectar un gesto", Snackbar.LENGTH_SHORT).show()
            return
        }

        val accionActual = CameraSharedState.currentGesture

        if (accionActual.isNullOrEmpty() || accionActual == "Ninguno") {
            Snackbar.make(requireView(), "No se detectó ningún gesto todavía", Snackbar.LENGTH_SHORT).show()
            return
        }

        val nuevoCombo = Combo(
            id = UUID.randomUUID().toString(),
            name = "Combo: $accionActual"
        )

        viewLifecycleOwner.lifecycleScope.launch {
            val combosActuales = SecuenciaConfigManager.loadCombos(requireContext()).toMutableList()
            combosActuales.add(nuevoCombo)
            SecuenciaConfigManager.saveCombos(requireContext(), combosActuales)
            
            withContext(Dispatchers.Main) {
                Snackbar.make(requireView(), "Acción '$accionActual' guardada como combo", Snackbar.LENGTH_SHORT).show()
            }
        }

        val activity = requireActivity() as? AIVisionActivity
    }

    private fun checkAndStartCamera() {
        if (ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            proceedStartCamera()
        } else {
            requestCameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun proceedStartCamera() {
        if (cameraMode == 2 && ipCameraUrl.isEmpty()) {
            checkEspCamera()
        } else {
            startCameraService()
        }
    }

    private fun checkEspCamera() {
        val prefs = requireContext().getSharedPreferences("EspConfigPrefs", Context.MODE_PRIVATE)

        val savedIp = prefs.getString("saved_device_ip", "")
        android.util.Log.d("AIMonitor", "[checkEspCamera] saved_device_ip en prefs: '$savedIp'")
        if (!savedIp.isNullOrEmpty()) {
            ipCameraUrl = "http://$savedIp/stream"
            android.util.Log.d("AIMonitor", "[checkEspCamera] Conectando desde caché: $ipCameraUrl")
            switchService.isChecked = true
            startCameraService()
            return
        }

        viewLifecycleOwner.lifecycleScope.launch {
            var ipEncontrada: String? = null

            try {
                val sesionPrefs = requireContext().getSharedPreferences("SesionApp", Context.MODE_PRIVATE)
                val token = sesionPrefs.getString("apiToken", "") ?: ""
                if (token.isNotEmpty()) {
                    val response = withContext(Dispatchers.IO) {
                        RetrofitClient.deviceService.getDispositivos("Bearer $token")
                    }
                    android.util.Log.d("AIMonitor", "[checkEspCamera] API response code: ${response.code()}")
                    if (response.isSuccessful) {
                        val dispositivos = response.body()?.data ?: emptyList()
                        android.util.Log.d("AIMonitor", "[checkEspCamera] Total dispositivos: ${dispositivos.size}")
                        dispositivos.forEach { d ->
                            android.util.Log.d("AIMonitor", "  -> nombre=${d.nombre}, tipo=${d.tipo}, ip=${d.ipAddress}")
                        }
                        ipEncontrada = dispositivos
                            .filter { d ->
                                val tipo = d.tipo?.lowercase() ?: ""
                                (tipo.contains("cam") || tipo.contains("ámara") || tipo.contains("amara"))
                                    && !d.ipAddress.isNullOrEmpty()
                            }
                            .firstOrNull()?.ipAddress
                        android.util.Log.d("AIMonitor", "[checkEspCamera] IP hallada (cámara): $ipEncontrada")

                        if (ipEncontrada == null) {
                            ipEncontrada = dispositivos
                                .firstOrNull { !it.ipAddress.isNullOrEmpty() }
                                ?.ipAddress
                        }
                    }
                }
            } catch (e: Exception) {
                android.util.Log.w("AIMonitor", "No se pudo obtener IP desde API: ${e.message}")
            }

            if (ipEncontrada == null) {
                try {
                    val db = AppDatabase.getDatabase(requireContext())
                    ipEncontrada = withContext(Dispatchers.IO) {
                        db.dispositivoDao().getIpCamaraDisponible()
                            ?: db.dispositivoDao().getAllDispositivosOnce()
                                .firstOrNull { !it.ipAddress.isNullOrEmpty() }
                                ?.ipAddress
                    }
                } catch (e: Exception) {
                    android.util.Log.w("AIMonitor", "No se pudo obtener IP desde Room: ${e.message}")
                }
            }

            if (!ipEncontrada.isNullOrEmpty()) {
                prefs.edit().putString("saved_device_ip", ipEncontrada).apply()
                ipCameraUrl = "http://$ipEncontrada/stream"
                switchService.isChecked = true
                startCameraService()
            } else {
                showIpCameraDialog()
            }
        }
    }

    private fun showIpCameraDialog() {
        val input = android.widget.EditText(requireContext())
        input.hint = "http://192.168.1.100:81/stream"
        input.setText(ipCameraUrl)

        AlertDialog.Builder(requireContext())
            .setTitle("URL de Cámara Wi-Fi")
            .setMessage("No se encontró una cámara registrada. Ingresa la URL del stream manualmente.")
            .setView(input)
            .setPositiveButton("Conectar") { _, _ ->
                val urlIngresada = input.text.toString().trim()
                if (urlIngresada.isNotEmpty()) {
                    ipCameraUrl = urlIngresada
                    val ipRegex = Regex("http://([^:/]+)")
                    val match = ipRegex.find(urlIngresada)
                    if (match != null) {
                        val ip = match.groupValues[1]
                        requireContext().getSharedPreferences("EspConfigPrefs", Context.MODE_PRIVATE)
                            .edit().putString("saved_device_ip", ip).apply()
                    }
                    switchService.isChecked = true
                    startCameraService()
                }
            }
            .setNegativeButton("Cancelar") { _, _ ->
                if (!CameraSharedState.isServiceRunning) {
                    switchService.isChecked = false
                }
            }
            .show()
    }

    private fun startCameraService() {
        val intent = Intent(requireContext(), BackgroundCameraService::class.java).apply {
            action = BackgroundCameraService.ACTION_START
            putExtra(BackgroundCameraService.EXTRA_CAMERA_MODE, cameraMode)
            putExtra(BackgroundCameraService.EXTRA_IP_URL, ipCameraUrl)
        }
        androidx.core.content.ContextCompat.startForegroundService(requireContext(), intent)
    }

    private fun stopCameraService() {
        val intent = Intent(requireContext(), BackgroundCameraService::class.java).apply {
            action = BackgroundCameraService.ACTION_STOP
        }
        requireContext().startService(intent)
    }

    override fun onResume() {
        super.onResume()
        
        val previousMode = cameraMode
        cameraMode = PrefsManager.getCameraMode(requireContext())

        switchService.setOnCheckedChangeListener(null)
        switchService.isChecked = CameraSharedState.isServiceRunning
        switchService.text = if (switchService.isChecked) "Encendido" else "Apagado"
        switchService.setOnCheckedChangeListener { _, isChecked ->
            switchService.text = if (isChecked) "Encendido" else "Apagado"
            if (isChecked) {
                checkAndStartCamera()
            } else {
                stopCameraService()
            }
        }

        if (cameraMode == 2) {
            previewView.visibility = View.GONE
            viewFinder.visibility = View.VISIBLE
        } else {
            previewView.visibility = View.VISIBLE
            viewFinder.visibility = View.GONE
            CameraSharedState.setSurfaceProvider(previewView.surfaceProvider)
        }

        if (CameraSharedState.isServiceRunning) {
            if (previousMode != cameraMode) {
                stopCameraService()
                uiHandler.postDelayed({
                    if (cameraMode == 2) {
                        CameraSharedState.setSurfaceProvider(null)
                        checkEspCamera()
                    } else {
                        CameraSharedState.setSurfaceProvider(previewView.surfaceProvider)
                        startCameraService()
                    }
                }, 500)
            } else {
                val intent = Intent(requireContext(), BackgroundCameraService::class.java).apply {
                    action = BackgroundCameraService.ACTION_RELOAD_COMBOS
                }
                requireContext().startService(intent)
            }
        }
        uiHandler.post(updateRunnable)
        
        // Recoger StateFlows para actualizaciones reactivas
        viewLifecycleOwner.lifecycleScope.launch {
            CameraSharedState.uiBitmap.collectLatest { bitmap ->
                if (cameraMode == 2) {
                    bitmap?.let {
                        if (it !== lastShownBitmap) {
                            lastShownBitmap = it
                            viewFinder.setImageBitmap(it)
                        }
                    }
                }
            }
        }
        
        viewLifecycleOwner.lifecycleScope.launch {
            CameraSharedState.uiGesture.collectLatest { gesture ->
                overlayView.updateAction(gesture)
            }
        }
        
        viewLifecycleOwner.lifecycleScope.launch {
            CameraSharedState.uiServiceRunning.collectLatest { running ->
                if (running) {
                    tvNoCameraInfo.visibility = View.GONE
                } else {
                    if (lastShownBitmap != null) {
                        lastShownBitmap = null
                        viewFinder.setImageBitmap(null)
                    }
                    overlayView.updateResults(null, 1, 1)
                    tvNoCameraInfo.visibility = View.VISIBLE
                }
            }
        }
        
        viewLifecycleOwner.lifecycleScope.launch {
            CameraSharedState.uiConfidence.collectLatest { confidence ->
                overlayView.updateConfidence(confidence)
            }
        }
    }

    override fun onPause() {
        super.onPause()
        uiHandler.removeCallbacks(updateRunnable)
        CameraSharedState.setSurfaceProvider(null)
    }
}
