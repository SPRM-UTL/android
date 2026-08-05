package com.utl.sprm.feature.ai.presentation.fragments
import com.utl.sprm.feature.ai.domain.models.GestureAnalyzerConfig
import com.utl.sprm.feature.ai.domain.analyzer.GestureAnalyzer
import com.utl.sprm.feature.ai.presentation.adapters.CatalogoGestoAdapter
import com.utl.sprm.core.network.client.RetrofitClient

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.Toast
import androidx.appcompat.widget.SwitchCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton
import com.utl.sprm.R
import com.utl.sprm.core.db.init.AppDatabase
import com.utl.sprm.core.db.models.CatalogoGesto
import com.utl.sprm.core.db.models.GuardarConfiguracionGestosDto
import com.utl.sprm.feature.ai.data.local.PrefsManager
import com.utl.sprm.feature.ai.presentation.activities.ScheduleActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

class AIConfigFragment : Fragment() {

    private lateinit var rgCameraMode: RadioGroup
    private lateinit var rbCamFrontal: RadioButton
    private lateinit var rbCamTrasera: RadioButton
    private lateinit var rbCamWifi: RadioButton
    private lateinit var switchShowLandmarks: SwitchCompat
    private lateinit var switchShowAction: SwitchCompat
    private lateinit var btnHorario: Button
    private lateinit var btnResetWifi: Button

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        val view = inflater.inflate(R.layout.fragment_ai_config, container, false)
        
        rgCameraMode = view.findViewById(R.id.rgCameraMode)
        rbCamFrontal = view.findViewById(R.id.rbCamFrontal)
        rbCamTrasera = view.findViewById(R.id.rbCamTrasera)
        rbCamWifi = view.findViewById(R.id.rbCamWifi)
        switchShowLandmarks = view.findViewById(R.id.switchShowLandmarks)
        switchShowAction = view.findViewById(R.id.switchShowAction)
        btnHorario = view.findViewById(R.id.btnHorario)
        btnResetWifi = view.findViewById(R.id.btnResetWifi)

        setupUI()
        setupListeners()

        return view
    }

    override fun onResume() {
        super.onResume()
        btnHorario.text = PrefsManager.getScheduleString(requireContext())
        
        checkWifiCameraStatus()
    }

    private fun checkWifiCameraStatus() {
        rbCamWifi.text = "Cámara Wi-Fi IP (Buscando...)"
        rbCamWifi.isEnabled = false
        btnResetWifi.visibility = View.GONE

        viewLifecycleOwner.lifecycleScope.launch {
            var cameraExists = false
            var isOnline = false
            
            withContext(Dispatchers.IO) {
                val db = AppDatabase.getDatabase(requireContext())
                val prefs = requireContext().getSharedPreferences("EspConfigPrefs", android.content.Context.MODE_PRIVATE)
                var foundIp = prefs.getString("saved_device_ip", "") ?: ""
                
                val camerasInDb = db.dispositivoDao().getAllDispositivosOnce().filter {
                    val tipo = it.tipo?.lowercase() ?: ""
                    tipo.contains("cam") || tipo.contains("ámara") || tipo.contains("amara")
                }
                
                cameraExists = camerasInDb.isNotEmpty()
                
                if (foundIp.isEmpty()) {
                    foundIp = camerasInDb.firstOrNull { !it.ipAddress.isNullOrEmpty() }?.ipAddress ?: ""
                }
                
                // Si la IP sigue vacía, intentar obtenerla desde el servidor (API)
                if (foundIp.isEmpty()) {
                    try {
                        val sesionPrefs = requireContext().getSharedPreferences("SesionApp", android.content.Context.MODE_PRIVATE)
                        val token = sesionPrefs.getString("apiToken", "") ?: ""
                        if (token.isNotEmpty()) {
                            val response = com.utl.sprm.core.network.client.RetrofitClient.deviceService.getDispositivos("Bearer $token")
                            if (response.isSuccessful) {
                                val dispositivos = response.body()?.data ?: emptyList()
                                foundIp = dispositivos.filter {
                                    val tipo = it.tipo?.lowercase() ?: ""
                                    (tipo.contains("cam") || tipo.contains("ámara") || tipo.contains("amara")) && !it.ipAddress.isNullOrEmpty()
                                }.firstOrNull()?.ipAddress ?: ""
                                
                                if (foundIp.isNotEmpty()) {
                                    cameraExists = true
                                    db.dispositivoDao().insertAll(dispositivos)
                                }
                            }
                        }
                    } catch (e: Exception) {
                        android.util.Log.e("AIConfig", "Error al obtener IP de API", e)
                    }
                }
                
                if (foundIp.isNotEmpty()) {
                    try {
                        val url = java.net.URL("http://$foundIp/")
                        val urlConnection = url.openConnection() as java.net.HttpURLConnection
                        urlConnection.requestMethod = "GET"
                        urlConnection.connectTimeout = 1500
                        urlConnection.readTimeout = 1500
                        
                        if (urlConnection.responseCode == 200) {
                            isOnline = true
                        }
                        urlConnection.disconnect()
                    } catch (e: Exception) {
                        isOnline = false
                    }
                }
            }
            
            if (!cameraExists) {
                rbCamWifi.isEnabled = false
                rbCamWifi.text = "Cámara Wi-Fi IP (No configurada)"
                btnResetWifi.visibility = View.GONE
                
                if (rbCamWifi.isChecked) {
                    rbCamFrontal.isChecked = true
                    PrefsManager.setCameraMode(requireContext(), 0)
                }
            } else {
                rbCamWifi.isEnabled = true
                if (isOnline) {
                    rbCamWifi.text = "Cámara Wi-Fi IP"
                } else {
                    rbCamWifi.text = "Cámara Wi-Fi IP (Fuera de línea)"
                }
                btnResetWifi.visibility = View.VISIBLE
            }
        }
    }

    private fun setupUI() {
        val cameraMode = PrefsManager.getCameraMode(requireContext())
        when (cameraMode) {
            0 -> rbCamFrontal.isChecked = true
            1 -> rbCamTrasera.isChecked = true
            else -> rbCamWifi.isChecked = true
        }

        switchShowLandmarks.isChecked = PrefsManager.isShowLandmarks(requireContext())
        switchShowAction.isChecked = PrefsManager.isShowAction(requireContext())
        
        btnHorario.text = PrefsManager.getScheduleString(requireContext())
    }

    private fun setupListeners() {
        rgCameraMode.setOnCheckedChangeListener { _, checkedId ->
            val cameraMode = when (checkedId) {
                R.id.rbCamFrontal -> 0
                R.id.rbCamTrasera -> 1
                else -> 2
            }
            PrefsManager.setCameraMode(requireContext(), cameraMode)
        }

        switchShowLandmarks.setOnCheckedChangeListener { _, isChecked ->
            PrefsManager.setShowLandmarks(requireContext(), isChecked)
        }

        switchShowAction.setOnCheckedChangeListener { _, isChecked ->
            PrefsManager.setShowAction(requireContext(), isChecked)
        }

        btnHorario.setOnClickListener {
            val intent = Intent(requireContext(), ScheduleActivity::class.java)
            startActivity(intent)
        }

        btnResetWifi.setOnClickListener {
            showResetWifiDialog()
        }
    }

    private fun showResetWifiDialog() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Olvidar Red Wi-Fi")
            .setMessage("¿Estás seguro de que deseas olvidar la red Wi-Fi de la cámara?")
            .setPositiveButton("Borrar") { _, _ ->
                resetWifiCredentials()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun resetWifiCredentials() {
        viewLifecycleOwner.lifecycleScope.launch {
            val db = AppDatabase.getDatabase(requireContext())
            val prefs = requireContext().getSharedPreferences("EspConfigPrefs", android.content.Context.MODE_PRIVATE)
            var savedIp = prefs.getString("saved_device_ip", "")

            withContext(Dispatchers.IO) {
                if (savedIp.isNullOrEmpty()) {
                    savedIp = db.dispositivoDao().getIpCamaraDisponible() ?: ""
                }
                
                if (savedIp!!.isNotEmpty()) {
                    try {
                        val url = URL("http://$savedIp/reset-wifi")
                        val urlConnection = url.openConnection() as HttpURLConnection
                        urlConnection.requestMethod = "GET"
                        urlConnection.connectTimeout = 3000
                        urlConnection.readTimeout = 3000
                        urlConnection.responseCode
                        urlConnection.disconnect()
                    } catch (e: Exception) {
                    }
                }

                prefs.edit().remove("saved_device_ip").apply()
                
                val camerasInDb = db.dispositivoDao().getAllDispositivosOnce().filter {
                    val tipo = it.tipo?.lowercase() ?: ""
                    tipo.contains("cam") || tipo.contains("ámara") || tipo.contains("amara")
                }
                for (camera in camerasInDb) {
                    if (!camera.macBluetooth.isNullOrEmpty()) {
                        try {
                            RetrofitClient.deviceService.enviarComandoWebSocket("RESET_WIFI", camera.macBluetooth)
                        } catch (e: Exception) {
                        }
                    }
                    if (!camera.ipAddress.isNullOrEmpty()) {
                        db.dispositivoDao().insertDispositivo(camera.copy(ipAddress = ""))
                    }
                }
            }

            PrefsManager.setCameraMode(requireContext(), 0)
            rbCamFrontal.isChecked = true

            checkWifiCameraStatus()

            Toast.makeText(requireContext(), "Credenciales borradas de la cámara", Toast.LENGTH_LONG).show()
        }
    }
}
