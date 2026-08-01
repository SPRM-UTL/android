package com.utl.sprm.feature.gesture

import com.utl.sprm.feature.ai.presentation.activities.AIVisionActivity
import com.utl.sprm.feature.ai.domain.manager.SecuenciaConfigManager
import com.utl.sprm.feature.ai.domain.manager.Combo
import com.utl.sprm.feature.ai.presentation.activities.SecuenciaConfigActivity

import com.utl.sprm.R

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.utl.sprm.core.db.init.AppDatabase
import com.utl.sprm.core.network.client.RetrofitClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

import java.util.UUID
import com.utl.sprm.feature.profile.ProfileActivity
import kotlinx.coroutines.launch
import com.utl.sprm.core.ui.adapters.AddGestoAdapter
import com.utl.sprm.core.ui.adapters.GestosAdminAdapter

class GestosFragment : Fragment() {

    private lateinit var adapter: GestosAdminAdapter
    private lateinit var rvGestos: RecyclerView
    private lateinit var ivProfileGestos: ImageView
    private lateinit var tvVisionEstado: TextView
    private lateinit var iconVision: ImageView
    private lateinit var iconVisionContainer: MaterialCardView

    private var pollingJob: kotlinx.coroutines.Job? = null

    private val createGestoLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            viewLifecycleOwner.lifecycleScope.launch {
                val combos = SecuenciaConfigManager.loadCombos(requireContext())
                adapter.combos = combos.toMutableList()
                adapter.notifyDataSetChanged()
            }
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
        val view = inflater.inflate(R.layout.fragment_gestos, container, false)

        ivProfileGestos = view.findViewById(R.id.ivProfileGestos)
        tvVisionEstado = view.findViewById(R.id.tvVisionEstado)
        iconVision = view.findViewById(R.id.iconVision)
        iconVisionContainer = view.findViewById(R.id.iconVisionContainer)

        // Inicializar color de icono
        iconVision.imageTintList = ColorStateList.valueOf(requireContext().getColor(R.color.white))

        cargarFotoPerfil()

        view.findViewById<View>(R.id.profileCircle)?.setOnClickListener {
            val intent = Intent(requireContext(), ProfileActivity::class.java)
            startActivity(intent)
        }

        ViewCompat.setOnApplyWindowInsetsListener(view) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, 0, bars.right, bars.bottom + (90 * resources.displayMetrics.density).toInt())

            val cardSuperior = view.findViewById<View>(R.id.cardSuperior)
            if (cardSuperior != null) {
                cardSuperior.setPadding(
                    cardSuperior.paddingLeft,
                    bars.top + (4 * resources.displayMetrics.density).toInt(),
                    cardSuperior.paddingRight,
                    cardSuperior.paddingBottom
                )
            }

            val headerBg = view.findViewById<View>(R.id.headerBackground)
            if (headerBg != null) {
                val bgParams = headerBg.layoutParams as ViewGroup.LayoutParams
                bgParams.height = bars.top + (165 * resources.displayMetrics.density).toInt()
                headerBg.layoutParams = bgParams
            }
            insets
        }

        val btnMonitorIA = view.findViewById<MaterialCardView>(R.id.btnMonitorIA)
        btnMonitorIA.setOnClickListener {
            val intent = Intent(requireContext(), AIVisionActivity::class.java)
            startActivity(intent)
        }

        rvGestos = view.findViewById(R.id.rvGestos)
        rvGestos.layoutManager = GridLayoutManager(requireContext(), 2)

        adapter = GestosAdminAdapter(
            mutableListOf(),
            { combo ->
                val intent = Intent(requireContext(), SecuenciaConfigActivity::class.java).apply {
                    putExtra("COMBO_ID", combo.id)
                    putExtra("IS_NEW_COMBO", false)
                }
                createGestoLauncher.launch(intent)
            },
            { combo ->
                mostrarDialogoEliminarGesto(combo)
            }
        )

        val addGestoAdapter = AddGestoAdapter {
            val newComboId = UUID.randomUUID().toString()
            val intent = Intent(requireContext(), SecuenciaConfigActivity::class.java).apply {
                putExtra("COMBO_ID", newComboId)
                putExtra("IS_NEW_COMBO", true)
            }
            createGestoLauncher.launch(intent)
        }

        rvGestos.adapter = ConcatAdapter(addGestoAdapter, adapter)

        return view
    }

    private fun mostrarDialogoEliminarGesto(combo: Combo) {
        if (!isAdded || context == null) return

        MaterialAlertDialogBuilder(requireContext(), R.style.CustomAlertDialogTheme)
            .setTitle("Eliminar secuencia")
            .setMessage("¿Estás seguro de que deseas eliminar el gesto '${combo.name}'? Las automatizaciones vinculadas dejarán de ejecutarse.")
            .setPositiveButton("Eliminar") { dialog, _ ->
                val position = adapter.combos.indexOfFirst { it.id == combo.id }
                if (position != -1) {
                    adapter.combos.removeAt(position)
                    adapter.notifyItemRemoved(position)

                    viewLifecycleOwner.lifecycleScope.launch {
                        SecuenciaConfigManager.deleteComboFull(requireContext(), combo)
                    }

                    view?.let { v ->
                        Snackbar.make(v, "Gesto '${combo.name}' eliminado", Snackbar.LENGTH_SHORT).show()
                    }
                }
                dialog.dismiss()
            }
            .setNegativeButton("Cancelar") { dialog, _ ->
                dialog.dismiss()
            }
            .show()
    }

    override fun onResume() {
        super.onResume()
        cargarFotoPerfil()
        viewLifecycleOwner.lifecycleScope.launch {
            val combos = SecuenciaConfigManager.loadCombos(requireContext())
            adapter.combos = combos.toMutableList()
            adapter.notifyDataSetChanged()
        }
        iniciarPollingEstadoRed()
    }

    override fun onPause() {
        super.onPause()
        pollingJob?.cancel()
    }

    private fun iniciarPollingEstadoRed() {
        pollingJob?.cancel()

        // Mostrar último estado conocido de inmediato (sin texto de "Comprobando...")
        val cache = requireContext().getSharedPreferences("CameraStatusCache", Context.MODE_PRIVATE)
        val lastKnown = cache.getInt("camera_status", -1)
        when (lastKnown) {
            1 -> actualizarUiEstadoRed(true)
            0 -> actualizarUiEstadoRed(false)
            // Si es la primera vez, no mostramos nada extra; el poll lo actualizará
        }

        pollingJob = viewLifecycleOwner.lifecycleScope.launch {
            // Auto-recuperar MAC si no está guardada
            val espConfigPrefs = requireContext().getSharedPreferences("EspConfigPrefs", Context.MODE_PRIVATE)
            val savedMac = espConfigPrefs.getString("saved_mac_address", "") ?: ""
            if (savedMac.isBlank()) {
                try {
                    val sharedPref = requireContext().getSharedPreferences("SesionApp", Context.MODE_PRIVATE)
                    val token = sharedPref.getString("apiToken", "") ?: ""
                    val response = RetrofitClient.deviceService.getDispositivos("Bearer $token")
                    if (response.isSuccessful) {
                        val dispositivos = response.body()?.data ?: emptyList()
                        val camara = dispositivos.firstOrNull { d ->
                            d.tipo?.contains("cam", ignoreCase = true) == true ||
                            d.tipo?.equals("ESP32-CAM", ignoreCase = true) == true
                        }
                        val mac = camara?.macBluetooth
                        if (!mac.isNullOrBlank()) {
                            espConfigPrefs.edit().putString("saved_mac_address", mac).apply()
                        }
                    }
                } catch (_: Exception) { }
            }

            // Polling de estado
            while (true) {
                verificarEstadoRed()
                delay(5000)
            }
        }
    }

    private suspend fun verificarEstadoRed() {
        try {
            val response = RetrofitClient.deviceService.getWsStatusAll()
            if (response.isSuccessful) {
                val macs = response.body()?.connectedDevices ?: emptyList()
                val espConfigPrefs = requireContext().getSharedPreferences("EspConfigPrefs", Context.MODE_PRIVATE)
                val savedMac = espConfigPrefs.getString("saved_mac_address", "") ?: ""
                val isConnected = savedMac.isNotBlank() && macs.any { it.equals(savedMac, ignoreCase = true) }
                actualizarUiEstadoRed(isConnected)
            } else {
                actualizarUiEstadoRed(false)
            }
        } catch (_: Exception) {
            actualizarUiEstadoRed(false)
        }
    }

    private fun actualizarUiEstadoRed(isConnected: Boolean) {
        if (!isAdded) return
        // Guardar último estado conocido para mostrarlo instantáneamente en próximas visitas
        requireContext().getSharedPreferences("CameraStatusCache", Context.MODE_PRIVATE)
            .edit().putInt("camera_status", if (isConnected) 1 else 0).apply()

        if (isConnected) {
            tvVisionEstado.text = "Cámara en línea"
            tvVisionEstado.setTextColor(requireContext().getColor(R.color.teal_primary))
            iconVisionContainer.setCardBackgroundColor(requireContext().getColor(R.color.teal_primary))
        } else {
            tvVisionEstado.text = "Cámara desconectada"
            tvVisionEstado.setTextColor(requireContext().getColor(R.color.text_grey))
            iconVisionContainer.setCardBackgroundColor(requireContext().getColor(R.color.text_grey))
        }
    }

    private fun cargarFotoPerfil() {
        val sharedPreferences = requireContext().getSharedPreferences("SesionApp", Context.MODE_PRIVATE)
        val profileImageUrl = sharedPreferences.getString("profileImageUrl", null)

        if (!profileImageUrl.isNullOrBlank()) {
            ivProfileGestos.load(profileImageUrl) {
                placeholder(R.drawable.ic_manordomo_sin_fondo)
                error(R.drawable.ic_manordomo_sin_fondo)
                crossfade(true)
            }
        } else {
            ivProfileGestos.setImageResource(R.drawable.ic_manordomo_sin_fondo)
        }
    }
}