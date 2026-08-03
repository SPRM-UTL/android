package com.utl.sprm.feature.home

import com.utl.sprm.core.ui.adapters.DeviceAdapter
import com.utl.sprm.feature.home.HomeTutorialHelper
import com.utl.sprm.core.ui.adapters.AddDeviceAdapter
import com.utl.sprm.feature.ai.domain.manager.SecuenciaConfigManager
import com.utl.sprm.feature.ai.presentation.activities.AIVisionActivity

import com.utl.sprm.R
import com.utl.sprm.BuildConfig

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.constraintlayout.motion.widget.MotionLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.utl.sprm.core.db.init.AppDatabase
import com.utl.sprm.core.network.api.ApiHandler
import com.utl.sprm.core.network.bluetooth.BluetoothController
import com.utl.sprm.core.network.client.RetrofitClient
import com.utl.sprm.core.network.client.SocketClient
import com.utl.sprm.core.view.Snackbars
import com.google.android.material.card.MaterialCardView
import com.google.android.material.snackbar.Snackbar
import coil.load
import coil.request.CachePolicy
import coil.transform.CircleCropTransformation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import com.utl.sprm.core.ui.dialogs.DeviceInfoDialog
import com.utl.sprm.core.ui.dialogs.DeleteDeviceDialog
import kotlinx.coroutines.withContext
import com.utl.sprm.feature.device.SelectTypeDevice
import com.utl.sprm.feature.profile.ProfileActivity
import com.utl.sprm.feature.network_config.EspConfigActivity

class HomeFragment : Fragment() {

    private lateinit var db: AppDatabase

    private lateinit var vistaRaiz: View
    private lateinit var mainHome: MotionLayout

    private lateinit var rvDispositivos: RecyclerView

    private lateinit var tvDeviceCount: TextView
    private lateinit var tvRedEstado: TextView
    private lateinit var iconWifiContainer: MaterialCardView
    private lateinit var iconWifi: ImageView
    private lateinit var tvUsuario: TextView
    private lateinit var ivProfile: ImageView

    private lateinit var btnConfigurarRed: View

    private lateinit var deviceAdapter: DeviceAdapter
    private lateinit var deviceInfoDialog: DeviceInfoDialog
    private lateinit var deleteDeviceDialog: DeleteDeviceDialog

    private var isLoggingOut = false
    private var pollingJob: kotlinx.coroutines.Job? = null
    private var pollCount = 0

    private var dispositivosJob: kotlinx.coroutines.Job? = null

    companion object {
        private const val REQUEST_CODE_PROFILE = 1001
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.fragment_home, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        db = AppDatabase.getDatabase(requireContext())
        inicializarVistas(view)
        inicializarAdapters()

        configurarUI()
        configurarEventos()
        cargarDatos()
    }

    override fun onResume() {
        super.onResume()
        iniciarPollingEstadoRed()
        cargarFotoPerfil()
    }

    private fun cargarFotoPerfil() {
        if (!isAdded) return

        val sharedPreferences = requireContext().getSharedPreferences("SesionApp", Context.MODE_PRIVATE)
        val rawUrl = sharedPreferences.getString("profileImageUrl", null)
        val fullUrl = resolverUrlImagen(rawUrl)

        if (!fullUrl.isNullOrBlank()) {
            ivProfile.load(fullUrl) {
                crossfade(true)
                placeholder(R.drawable.ic_manordomo_sin_fondo)
                error(R.drawable.ic_manordomo_sin_fondo)
                memoryCachePolicy(CachePolicy.DISABLED)
                diskCachePolicy(CachePolicy.DISABLED)
                transformations(CircleCropTransformation())
            }
        } else {
            ivProfile.setImageResource(R.drawable.ic_manordomo_sin_fondo)
        }

        val apiToken = sharedPreferences.getString("apiToken", "") ?: ""
        val userId = sharedPreferences.getInt("userId", -1)

        if (apiToken.isNotEmpty() && userId != -1) {
            viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
                try {
                    val authHeader = "Bearer $apiToken"
                    val response = RetrofitClient.apiService.getUsuario(authHeader, userId)
                    if (response.isSuccessful && response.body()?.success == true) {
                        val newRuta = response.body()?.data?.rutaImagen
                        val newResolvedUrl = resolverUrlImagen(newRuta)

                        if (!newResolvedUrl.isNullOrBlank() && newResolvedUrl != fullUrl) {
                            sharedPreferences.edit().putString("profileImageUrl", newResolvedUrl).apply()

                            withContext(Dispatchers.Main) {
                                if (isAdded) {
                                    ivProfile.load(newResolvedUrl) {
                                        crossfade(true)
                                        placeholder(R.drawable.ic_manordomo_sin_fondo)
                                        error(R.drawable.ic_manordomo_sin_fondo)
                                        memoryCachePolicy(CachePolicy.DISABLED)
                                        diskCachePolicy(CachePolicy.DISABLED)
                                        transformations(CircleCropTransformation())
                                    }
                                }
                            }
                        }
                    }
                } catch (_: Exception) { }
            }
        }
    }

    private fun resolverUrlImagen(rutaImagen: String?): String? {
        if (rutaImagen.isNullOrEmpty()) return null
        return if (rutaImagen.startsWith("http")) {
            rutaImagen
        } else {
            "${BuildConfig.BASE_URL.removeSuffix("/")}/${rutaImagen.removePrefix("/")}"
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_CODE_PROFILE && resultCode == Activity.RESULT_OK) {
            cargarFotoPerfil()
        }
    }

    override fun onPause() {
        super.onPause()
        pollingJob?.cancel()
    }

    private fun iniciarPollingEstadoRed() {
        pollingJob?.cancel()

        val cache = requireContext().getSharedPreferences("CameraStatusCache", Context.MODE_PRIVATE)
        val lastKnown = cache.getInt("camera_status", -1)
        when (lastKnown) {
            1 -> actualizarUiEstadoRed(true)
            0 -> actualizarUiEstadoRed(false)
            else -> tvRedEstado.text = "Comprobando conexión..."
        }

        pollingJob = viewLifecycleOwner.lifecycleScope.launch {
            while (true) {
                verificarEstadoDispositivos()
                delay(3000)
            }
        }
    }

    private suspend fun verificarEstadoDispositivos() {
        try {
            val response = RetrofitClient.deviceService.getWsStatusAll()
            if (response.isSuccessful) {
                val macs = response.body()?.connectedDevices ?: emptyList()
                val activeIdentifiers = macs.toMutableSet()

                val localDevices = deviceAdapter.currentList.filter { it.metodoVinculacion == "WIFI" || it.metodoVinculacion == "LAN" }
                val onlineIps = withContext(Dispatchers.IO) {
                    localDevices.mapNotNull { dev ->
                        val ip = dev.ipAddress
                        if (!ip.isNullOrBlank()) {
                            async {
                                try {
                                    val socket = java.net.Socket()
                                    socket.connect(java.net.InetSocketAddress(ip, 5577), 1500)
                                    socket.close()
                                    ip
                                } catch (e: Exception) { null }
                            }
                        } else null
                    }.awaitAll().filterNotNull()
                }
                activeIdentifiers.addAll(onlineIps)

                if (isAdded) {
                    deviceAdapter.actualizarEstados(activeIdentifiers)
                    actualizarDialogoInformacion(activeIdentifiers)

                    val sharedPref = requireContext().getSharedPreferences("EspConfigPrefs", Context.MODE_PRIVATE)
                    val savedMac = sharedPref.getString("saved_mac_address", "") ?: ""
                    if (savedMac.isNotBlank()) {
                        actualizarUiEstadoRed(activeIdentifiers.any { it.equals(savedMac, ignoreCase = true) })
                    } else {
                        actualizarUiEstadoRed(false)
                    }
                }

                pollCount++
                if (pollCount % 5 == 0) {
                    refrescarEstadosDesdeServidor()
                }
            } else {
                if (isAdded) {
                    deviceAdapter.actualizarEstados(emptySet())
                    actualizarDialogoInformacion(emptySet())
                    actualizarUiEstadoRed(false)
                }
            }
        } catch (e: Exception) {
            if (isAdded) {
                deviceAdapter.actualizarEstados(emptySet())
                actualizarDialogoInformacion(emptySet())
                actualizarUiEstadoRed(false)
            }
        }
    }

    private suspend fun refrescarEstadosDesdeServidor() {
        try {
            val sharedPref = requireContext().getSharedPreferences("SesionApp", Context.MODE_PRIVATE)
            val token = sharedPref.getString("apiToken", "") ?: return
            val response = RetrofitClient.deviceService.getDispositivos("Bearer $token")
            if (response.isSuccessful && isAdded) {
                val dispositivos = response.body()?.data ?: return
                withContext(Dispatchers.IO) {
                    dispositivos.forEach { db.dispositivoDao().insertDispositivo(it) }
                }
                deviceAdapter.sincronizarEstadosDesdeDispositivos(dispositivos)

                val espConfigPrefs = requireContext().getSharedPreferences("EspConfigPrefs", Context.MODE_PRIVATE)
                val savedMac = espConfigPrefs.getString("saved_mac_address", "") ?: ""
                if (savedMac.isBlank()) {
                    val camara = dispositivos.firstOrNull { d ->
                        d.tipo?.contains("cam", ignoreCase = true) == true ||
                                d.tipo?.equals("ESP32-CAM", ignoreCase = true) == true
                    }
                    val mac = camara?.macBluetooth
                    if (!mac.isNullOrBlank()) {
                        espConfigPrefs.edit().putString("saved_mac_address", mac).apply()
                    }
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun actualizarDialogoInformacion(connectedMacs: Set<String>) {
        if (::deviceInfoDialog.isInitialized) {
            deviceInfoDialog.updateConnectionStatus(connectedMacs)
        }
    }

    private fun inicializarVistas(view: View) {
        vistaRaiz          = view
        mainHome           = view.findViewById(R.id.mainHome)
        rvDispositivos     = view.findViewById(R.id.rvDispositivosHome)
        tvDeviceCount      = view.findViewById(R.id.tvDeviceCount)
        tvRedEstado        = view.findViewById(R.id.tvRedEstado)
        iconWifiContainer  = view.findViewById(R.id.iconWifiContainer)
        iconWifi           = view.findViewById(R.id.iconWifi)
        btnConfigurarRed   = view.findViewById(R.id.btnConfigurarRed)
        tvUsuario          = view.findViewById(R.id.tvUsuario)
        ivProfile          = view.findViewById(R.id.ivProfile)

        val redContainer = view.findViewById<View>(R.id.tvRedEstado)?.parent as? View
        redContainer?.setOnClickListener {
            val sharedPref = requireContext().getSharedPreferences("EspConfigPrefs", Context.MODE_PRIVATE)
            val savedMac = sharedPref.getString("saved_mac_address", "") ?: ""
            if (savedMac.isNotBlank()) {
                viewLifecycleOwner.lifecycleScope.launch {
                    val dispositivo = withContext(Dispatchers.IO) {
                        db.dispositivoDao().getAllDispositivosOnce().find { it.macBluetooth.equals(savedMac, ignoreCase = true) }
                    }
                    if (dispositivo != null && isAdded) {
                        val intent = Intent(requireContext(), AIVisionActivity::class.java).apply {
                            putExtra("dispositivo_id", dispositivo.id)
                        }
                        startActivity(intent)
                    } else if (isAdded) {
                        Snackbars.info(mainHome, "La cámara aún no se ha sincronizado", Snackbar.LENGTH_SHORT).show()
                    }
                }
            } else {
                Snackbars.info(mainHome, "Configura la red primero", Snackbar.LENGTH_SHORT).show()
            }
        }
    }

    private fun inicializarAdapters() {
        deviceInfoDialog = DeviceInfoDialog(
            fragment = this,
            isDeviceConnected = { mac ->
                mac != null && ::deviceAdapter.isInitialized && deviceAdapter.isDeviceConnected(mac)
            }
        )

        deleteDeviceDialog = DeleteDeviceDialog(
            fragment = this,
            onConfirm = { dispositivo ->
                eliminarDispositivoDeApi(dispositivo)
            }
        )

        deviceAdapter = DeviceAdapter(
            onEditClick = { dispositivo ->
                deviceInfoDialog.show(dispositivo)
            },
            onDeleteClick = { dispositivo ->
                deleteDeviceDialog.show(dispositivo)
            },
            onToggleClick = { dispositivo, isChecked ->
                when (dispositivo.metodoVinculacion) {
                    "WIFI", "LAN" -> toggleDispositivoTcp(dispositivo, isChecked)
                    "BLUETOOTH"   -> toggleDispositivoBt(dispositivo, isChecked)
                    else          -> toggleDispositivoEsp32Api(dispositivo, isChecked)
                }
            }
        )
    }

    private fun toggleDispositivoTcp(dispositivo: com.utl.sprm.core.db.models.Dispositivo, encendido: Boolean) {
        val ip = dispositivo.ipAddress
        if (ip.isNullOrEmpty()) {
            Snackbars.error(
                mainHome,
                "${dispositivo.nombre}: IP no configurada. Vuelve a agregar el dispositivo.",
                Snackbar.LENGTH_LONG
            ).show()
            return
        }
        val socketClient = SocketClient { }
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val command = if (encendido) {
                    byteArrayOf(0x71.toByte(), 0x23.toByte(), 0x0F.toByte(), 0xA3.toByte())
                } else {
                    byteArrayOf(0x71.toByte(), 0x24.toByte(), 0x0F.toByte(), 0xA4.toByte())
                }
                withContext(Dispatchers.IO) {
                    socketClient.sendTcpCommandBytes(ip, 5577, command)
                    db.dispositivoDao().updateEstadoEncendido(dispositivo.id, encendido)
                }
                if (isAdded) {
                    deviceAdapter.actualizarEstadoDispositivo(dispositivo.id, encendido)
                    try {
                        RetrofitClient.deviceService.toggleAparato(dispositivo.id, encendido)
                    } catch (_: Exception) { }
                    Snackbars.success(
                        mainHome,
                        "${dispositivo.nombre} ${if (encendido) "encendido" else "apagado"}",
                        Snackbar.LENGTH_SHORT
                    ).show()
                }
            } catch (e: Exception) {
                if (isAdded) {
                    deviceAdapter.actualizarEstadoDispositivo(dispositivo.id, !encendido)
                    Snackbars.error(
                        mainHome,
                        "${dispositivo.nombre}: no se pudo conectar. ¿Está encendido en la red?",
                        Snackbar.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    private fun toggleDispositivoBt(dispositivo: com.utl.sprm.core.db.models.Dispositivo, encendido: Boolean) {
        val mac = dispositivo.macBluetooth
        if (mac.isNullOrEmpty()) {
            Snackbars.error(mainHome, "${dispositivo.nombre}: MAC Bluetooth no configurada.", Snackbar.LENGTH_SHORT).show()
            return
        }
        val command = if (encendido) "BT_ON\n" else "BT_OFF\n"
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    BluetoothController.enviarComando(command)
                    db.dispositivoDao().updateEstadoEncendido(dispositivo.id, encendido)
                }
                if (isAdded) {
                    deviceAdapter.actualizarEstadoDispositivo(dispositivo.id, encendido)
                }
            } catch (e: Exception) {
                if (isAdded) {
                    deviceAdapter.actualizarEstadoDispositivo(dispositivo.id, !encendido)
                    Snackbars.error(mainHome, "Error Bluetooth: ${e.message}", Snackbar.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun toggleDispositivoEsp32Api(dispositivo: com.utl.sprm.core.db.models.Dispositivo, isChecked: Boolean) {
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val response = RetrofitClient.deviceService.toggleAparato(dispositivo.id, isChecked)
                if (response.isSuccessful && isAdded) {
                    val estadoConfirmado = response.body()?.estadoEncendido ?: isChecked
                    withContext(Dispatchers.IO) {
                        db.dispositivoDao().updateEstadoEncendido(dispositivo.id, estadoConfirmado)
                    }
                    deviceAdapter.actualizarEstadoDispositivo(dispositivo.id, estadoConfirmado)
                    Snackbars.success(
                        mainHome,
                        "${dispositivo.nombre} ${if (isChecked) "encendido" else "apagado"}",
                        Snackbar.LENGTH_SHORT
                    ).show()
                } else if (isAdded) {
                    deviceAdapter.actualizarEstadoDispositivo(dispositivo.id, !isChecked)
                    Snackbars.error(
                        mainHome,
                        "${dispositivo.nombre}: sin conexión al servidor. ¿Está el ESP32 conectado?",
                        Snackbar.LENGTH_LONG
                    ).show()
                }
            } catch (e: Exception) {
                if (isAdded) {
                    deviceAdapter.actualizarEstadoDispositivo(dispositivo.id, !isChecked)
                    Snackbars.error(
                        mainHome,
                        "Error de red al intentar controlar ${dispositivo.nombre}.",
                        Snackbar.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    private fun eliminarDispositivoDeApi(dispositivo: com.utl.sprm.core.db.models.Dispositivo) {
        val sharedPreferences = requireContext().getSharedPreferences("SesionApp", Context.MODE_PRIVATE)
        val token = sharedPreferences.getString("apiToken", null) ?: return

        viewLifecycleOwner.lifecycleScope.launch {
            ApiHandler.safeApiCall(
                activity = requireActivity(),
                showLoading = true,
                loadingTitle = "Eliminando",
                loadingMessage = "Borrando dispositivo...",
                apiCall = { RetrofitClient.deviceService.deleteDispositivo("Bearer $token", dispositivo.id) },
                onSuccess = {
                    viewLifecycleOwner.lifecycleScope.launch {
                        eliminarDispositivoLocal(dispositivo)
                        if (isAdded) {
                            Snackbars.success(mainHome, "Dispositivo eliminado con éxito", Snackbar.LENGTH_SHORT).show()
                        }
                    }
                },
                onError = { error ->
                    if (error == ApiHandler.RESOURCE_NOT_FOUND_MESSAGE) {
                        viewLifecycleOwner.lifecycleScope.launch {
                            eliminarDispositivoLocal(dispositivo)
                            if (isAdded) {
                                Snackbars.info(
                                    mainHome,
                                    "El dispositivo ya no existía en el servidor. Se limpió de tu lista.",
                                    Snackbar.LENGTH_LONG
                                ).show()
                            }
                        }
                    } else if (isAdded) {
                        Snackbars.error(mainHome, "Error al eliminar: $error", Snackbar.LENGTH_LONG).show()
                    }
                }
            )
        }
    }

    private suspend fun eliminarDispositivoLocal(dispositivo: com.utl.sprm.core.db.models.Dispositivo) {
        withContext(Dispatchers.IO) {
            db.dispositivoDao().deleteDispositivoById(dispositivo.id)
        }
    }

    private fun configurarUI() {
        configurarInsets()
        cargarIconos()

        val sharedPreferences = requireContext().getSharedPreferences("SesionApp", Context.MODE_PRIVATE)
        val nombreUsuario = sharedPreferences.getString("userName", "Mayordomo")
        if (!nombreUsuario.isNullOrBlank()) {
            tvUsuario.text = nombreUsuario
        }

        configurarAnimacionInicial()
        mostrarMensajeBienvenida()
    }

    private fun configurarInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(mainHome) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, 0, bars.right, 0)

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
            if (headerBg != null && view is MotionLayout) {
                val newHeight = bars.top + (165 * resources.displayMetrics.density).toInt()

                val startSet = view.getConstraintSet(R.id.start)
                startSet?.constrainHeight(R.id.headerBackground, newHeight)
                if (startSet != null) view.updateState(R.id.start, startSet)

                val endSet = view.getConstraintSet(R.id.end)
                endSet?.constrainHeight(R.id.headerBackground, newHeight)
                if (endSet != null) view.updateState(R.id.end, endSet)

                val bgParams = headerBg.layoutParams
                bgParams.height = newHeight
                headerBg.layoutParams = bgParams
            } else if (headerBg != null) {
                val bgParams = headerBg.layoutParams
                bgParams.height = bars.top + (165 * resources.displayMetrics.density).toInt()
                headerBg.layoutParams = bgParams
            }

            val scrollView = view.findViewById<androidx.core.widget.NestedScrollView>(R.id.scrollContainer)
            scrollView?.setPadding(
                scrollView.paddingLeft,
                scrollView.paddingTop,
                scrollView.paddingRight,
                bars.bottom + (90 * resources.displayMetrics.density).toInt()
            )
            insets
        }
    }

    private fun cargarIconos() {
        iconWifi.setImageResource(R.drawable.wifi)
        if (isAdded) {
            iconWifi.imageTintList = ColorStateList.valueOf(requireContext().getColor(R.color.white))
        }
    }

    private fun configurarAnimacionInicial() {
        val activityManager = requireContext().getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        if (!activityManager.isLowRamDevice) {
            mainHome.post { mainHome.transitionToEnd() }
        } else {
            mainHome.progress = 1f
        }
    }

    private fun mostrarMensajeBienvenida() {
        if (!isAdded) return

        val activity = activity ?: return
        if (activity.intent.getBooleanExtra("SHOW_WELCOME", false)) {

            activity.intent.removeExtra("SHOW_WELCOME")

            vistaRaiz.post {
                if (!isAdded) return@post

                val snackbar = Snackbars.info(mainHome, "Bienvenido", Snackbar.LENGTH_SHORT)

                val bottomBar = activity.findViewById<View>(R.id.bottom_bar_container)

                if (bottomBar != null) {
                    snackbar.setAnchorView(bottomBar)
                } else {
                    val bottomBarHeight = bottomBar?.height ?: 0
                    val params = snackbar.view.layoutParams as ViewGroup.MarginLayoutParams
                    params.bottomMargin = bottomBarHeight + (16 * resources.displayMetrics.density).toInt()
                    snackbar.view.layoutParams = params
                }

                snackbar.show()
            }
        }
    }

    private fun configurarEventos() {
        btnConfigurarRed.setOnClickListener {
            abrirConfiguracionRed()
        }

        vistaRaiz.findViewById<View>(R.id.profileCircle)?.setOnClickListener {
            val intent = Intent(requireContext(), ProfileActivity::class.java)
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQUEST_CODE_PROFILE)
        }

        vistaRaiz.findViewById<com.google.android.material.button.MaterialButton>(R.id.btnAdministrarLugares)?.setOnClickListener {
            val intent = Intent(requireContext(), com.utl.sprm.feature.home.LugaresActivity::class.java)
            startActivity(intent)
        }
    }

    private fun cargarDatos() {
        cargarRecycler()
        sincronizarDatosServidor()
        cargarDatosUsuario()
    }

    private fun cargarRecycler() {
        val addDeviceAdapter = AddDeviceAdapter {
            if (isAdded) {
                val intent = Intent(requireContext(), SelectTypeDevice::class.java)
                startActivity(intent)
            }
        }

        rvDispositivos.layoutManager = GridLayoutManager(requireContext(), 2)
        rvDispositivos.adapter = ConcatAdapter(addDeviceAdapter, deviceAdapter)

        observarDispositivos()
    }

    private fun observarDispositivos() {
        dispositivosJob?.cancel()
        dispositivosJob = viewLifecycleOwner.lifecycleScope.launch {
            val flow = db.dispositivoDao().getAllDispositivos()
            flow.collectLatest { dispositivos ->
                if (!isLoggingOut && isAdded) {
                    val dispositivosFiltrados = dispositivos.filter {
                        !it.tipo.equals("Cámara", ignoreCase = true) &&
                                !it.tipo.equals("Cámara ESP32", ignoreCase = true) &&
                                !it.tipo.equals("ESP32-CAM", ignoreCase = true)
                    }
                    deviceAdapter.sincronizarEstadosDesdeDispositivos(dispositivosFiltrados)
                    deviceAdapter.submitList(dispositivosFiltrados)
                    actualizarContadorDispositivos(dispositivosFiltrados.size)
                }
                actualizarNombreUsuario()
            }
        }
    }

    private fun actualizarNombreUsuario() {
        if (isAdded) {
            val sharedPref = requireContext().getSharedPreferences("SesionApp", Context.MODE_PRIVATE)
            tvUsuario.text = sharedPref.getString("userName", "Mayordomo")
        }
    }

    private fun cargarDatosUsuario() {
        val sharedPref = requireContext().getSharedPreferences("SesionApp", Context.MODE_PRIVATE)
        val token = sharedPref.getString("apiToken", "") ?: ""
        val userId = sharedPref.getInt("userId", -1)

        if (userId != -1 && token.isNotEmpty()) {
            viewLifecycleOwner.lifecycleScope.launch {
                try {
                    val response = RetrofitClient.apiService.getUsuario("Bearer $token", userId)
                    if (response.isSuccessful && response.body()?.data != null && isAdded) {
                        val nombre = response.body()?.data?.nombre ?: ""
                        val primerNombre = nombre.split(" ").firstOrNull() ?: "Mayordomo"
                        tvUsuario.text = "Hola, $primerNombre"
                        sharedPref.edit().putString("userName", primerNombre).apply()
                    }
                } catch (_: Exception) { }
            }
        }
    }

    private fun actualizarContadorDispositivos(totalDispositivos: Int) {
        tvDeviceCount.text = "$totalDispositivos ${
            if (totalDispositivos == 1) "dispositivo" else "dispositivos"
        } en funcionamiento"
    }

    private fun sincronizarDatosServidor() {
        viewLifecycleOwner.lifecycleScope.launch {
            ApiHandler.safeApiCall(
                activity = requireActivity(),
                showLoading = false,
                apiCall = {
                    val sharedPref = requireContext().getSharedPreferences("SesionApp", Context.MODE_PRIVATE)
                    val token = sharedPref.getString("apiToken", "") ?: ""
                    RetrofitClient.deviceService.getDispositivos("Bearer $token")
                },
                onSuccess = { dispositivosResponse ->
                    if (!isAdded) return@safeApiCall
                    val dispositivos = dispositivosResponse.data
                    deviceAdapter.sincronizarEstadosDesdeDispositivos(dispositivos)
                    viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
                        db.dispositivoDao().deleteAllDispositivos()
                        db.dispositivoDao().insertAll(dispositivos)
                    }

                    ApiHandler.safeApiCall(
                        activity = requireActivity(),
                        showLoading = false,
                        apiCall = {
                            val sharedPref = requireContext().getSharedPreferences("SesionApp", Context.MODE_PRIVATE)
                            val token = sharedPref.getString("apiToken", "") ?: ""
                            RetrofitClient.casaService.getCasas("Bearer $token")
                        },
                        onSuccess = { response ->
                            if (!isAdded) return@safeApiCall
                            val casas = response.data
                            viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
                                db.casaDao().deleteAllCasas()
                                if (casas != null) {
                                    db.casaDao().insertAll(casas)
                                    db.habitacionDao().deleteAllHabitaciones()
                                }
                            }

                            if (!casas.isNullOrEmpty()) {
                                val sharedPref = requireContext().getSharedPreferences("SesionApp", Context.MODE_PRIVATE)
                                val token = sharedPref.getString("apiToken", "") ?: ""

                                viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
                                    casas.forEach { casa ->
                                        try {
                                            val habResponse = RetrofitClient.habitacionService.getHabitacionesByCasa("Bearer $token", casa.id)
                                            if (habResponse.isSuccessful) {
                                                habResponse.body()?.data?.let {
                                                    db.habitacionDao().insertAll(it)
                                                }
                                            }
                                        } catch (_: Exception) {}
                                    }
                                }
                            }
                        }
                    )

                    ApiHandler.safeApiCall(
                        activity = requireActivity(),
                        showLoading = false,
                        apiCall = {
                            val sharedPref = requireContext().getSharedPreferences("SesionApp", Context.MODE_PRIVATE)
                            val token = sharedPref.getString("apiToken", "") ?: ""
                            RetrofitClient.gestureService.getGestos("Bearer $token")
                        },
                        onSuccess = { gestosResponse ->
                            if (!isAdded) return@safeApiCall
                            val gestos = gestosResponse.data
                            viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
                                db.gestoDao().deleteAllGestos()
                                db.gestoDao().insertAll(gestos)

                                val combosConvertidos = gestos.map { gesto ->
                                    SecuenciaConfigManager.gestoToCombo(gesto, dispositivos)
                                }

                                SecuenciaConfigManager.saveCombos(requireContext(), combosConvertidos)
                            }
                        }
                    )
                }
            )
        }
    }

    private fun abrirConfiguracionRed() {
        btnConfigurarRed.isEnabled = false
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                if (isAdded) {
                    startActivity(
                        Intent(requireContext(), EspConfigActivity::class.java).apply {
                            putExtra(EspConfigActivity.EXTRA_MODO_SOCKET, true)
                            putExtra(EspConfigActivity.EXTRA_TIPO_DISPOSITIVO, "ESP32-CAM")
                        }
                    )
                }
                delay(1000)
            } finally {
                if (isAdded) {
                    btnConfigurarRed.isEnabled = true
                }
            }
        }
    }

    private fun actualizarUiEstadoRed(isConnected: Boolean) {
        if (!isAdded) return
        requireContext().getSharedPreferences("CameraStatusCache", Context.MODE_PRIVATE)
            .edit().putInt("camera_status", if (isConnected) 1 else 0).apply()

        if (isConnected) {
            tvRedEstado.text = "Cámara en línea"
            tvRedEstado.setTextColor(requireContext().getColor(R.color.teal_primary))
            iconWifiContainer.setCardBackgroundColor(requireContext().getColor(R.color.teal_primary))
            iconWifi.imageTintList = ColorStateList.valueOf(requireContext().getColor(R.color.white))
        } else {
            tvRedEstado.text = "Cámara desconectada"
            tvRedEstado.setTextColor(requireContext().getColor(R.color.text_grey))
            iconWifi.imageTintList = ColorStateList.valueOf(requireContext().getColor(R.color.white))
            iconWifiContainer.setCardBackgroundColor(requireContext().getColor(R.color.text_grey))
        }
    }
}