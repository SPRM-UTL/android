package com.utl.sprm.feature.auth

import com.utl.sprm.R

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.utl.sprm.core.db.init.AppDatabase
import com.utl.sprm.core.db.models.Casa
import com.utl.sprm.core.db.models.Habitacion
import com.utl.sprm.core.network.api.ApiHandler
import com.utl.sprm.core.network.client.RetrofitClient
import com.utl.sprm.core.view.Snackbars
import com.google.android.material.button.MaterialButton
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.textfield.TextInputEditText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.utl.sprm.feature.home.HomeActivity

class InitialSetupActivity : AppCompatActivity() {

    private lateinit var layoutStep1: LinearLayout
    private lateinit var layoutStep2: LinearLayout
    private lateinit var etNombreCasa: TextInputEditText
    private lateinit var etNombreHabitacion: TextInputEditText
    private lateinit var btnAnterior: MaterialButton
    private lateinit var btnSiguiente: MaterialButton
    private lateinit var loadingOverlay: FrameLayout
    private lateinit var db: AppDatabase

    private var currentStep = 1
    private var nombreCasa = ""
    private var nombreHabitacion = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 1. Dibujar Edge-to-Edge para cubrir la barra de estado
        WindowCompat.setDecorFitsSystemWindows(window, false)

        // 2. Transparencias para permitir ver el header teal detrás
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT

        // 3. Estilo de íconos de la barra de estado: BLANCOS
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = true
        }

        setContentView(R.layout.activity_initial_setup)

        db = AppDatabase.getDatabase(this)

        val root = findViewById<View>(R.id.rootInitialSetup)

        // 4. Insets: paddingTop en 0 para no empujar el header azul
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())

            v.setPadding(systemBars.left, 0, systemBars.right, systemBars.bottom + ime.bottom)
            insets
        }

        layoutStep1 = findViewById(R.id.layoutStep1)
        layoutStep2 = findViewById(R.id.layoutStep2)
        etNombreCasa = findViewById(R.id.etNombreCasa)
        etNombreCasa.setText("Mi Casa")
        etNombreHabitacion = findViewById(R.id.etNombreHabitacion)
        etNombreHabitacion.setText("Sala de estar")
        btnAnterior = findViewById(R.id.btnAnterior)
        btnSiguiente = findViewById(R.id.btnSiguiente)
        loadingOverlay = findViewById(R.id.loadingOverlay)

        updateUI()

        btnSiguiente.setOnClickListener {
            if (currentStep == 1) {
                nombreCasa = etNombreCasa.text.toString().trim()
                if (nombreCasa.isEmpty()) {
                    etNombreCasa.error = "Ingresa un nombre"
                    return@setOnClickListener
                }
                currentStep = 2
                updateUI()
            } else if (currentStep == 2) {
                nombreHabitacion = etNombreHabitacion.text.toString().trim()
                if (nombreHabitacion.isEmpty()) {
                    etNombreHabitacion.error = "Ingresa un nombre"
                    return@setOnClickListener
                }
                crearCasaYHabitacion()
            }
        }

        btnAnterior.setOnClickListener {
            if (currentStep == 2) {
                currentStep = 1
                updateUI()
            }
        }
    }

    private fun updateUI() {
        if (currentStep == 1) {
            layoutStep1.visibility = View.VISIBLE
            layoutStep2.visibility = View.GONE
            // Reservamos el espacio visual para evitar desajustes verticales
            btnAnterior.visibility = View.INVISIBLE
            btnSiguiente.text = "Siguiente"
        } else {
            layoutStep1.visibility = View.GONE
            layoutStep2.visibility = View.VISIBLE
            btnAnterior.visibility = View.VISIBLE
            btnSiguiente.text = "Finalizar"
        }
    }

    private fun crearCasaYHabitacion() {
        loadingOverlay.visibility = View.VISIBLE
        btnAnterior.isEnabled = false
        btnSiguiente.isEnabled = false

        val sharedPref = getSharedPreferences("SesionApp", Context.MODE_PRIVATE)
        val token = sharedPref.getString("apiToken", "") ?: ""
        val userId = sharedPref.getInt("userId", 0)

        lifecycleScope.launch {
            // 1. Crear Casa
            val nuevaCasa = Casa(id = 0, nombre = nombreCasa, skUsuarioId = userId)

            ApiHandler.safeApiCall(
                activity = this@InitialSetupActivity,
                showLoading = true,
                loadingTitle = "Creando Casa",
                loadingMessage = "Configurando tu nuevo hogar...",
                apiCall = { RetrofitClient.casaService.createCasa("Bearer $token", nuevaCasa) },
                onSuccess = { casaResponse ->
                    if (casaResponse.data != null) {
                        val casaCreada = casaResponse.data

                        withContext(Dispatchers.IO) {
                            db.casaDao().insertAll(listOf(casaCreada))
                        }

                        // 2. Crear Habitación
                        val nuevaHab = Habitacion(id = 0, nombre = nombreHabitacion, skCasaId = casaCreada.id)

                        ApiHandler.safeApiCall(
                            activity = this@InitialSetupActivity,
                            showLoading = true,
                            loadingTitle = "Creando Habitación",
                            loadingMessage = "Configurando tu primera habitación...",
                            apiCall = { RetrofitClient.habitacionService.createHabitacion("Bearer $token", nuevaHab) },
                            onSuccess = { habResponse ->
                                if (habResponse.data != null) {
                                    withContext(Dispatchers.IO) {
                                        db.habitacionDao().insertAll(listOf(habResponse.data))
                                    }

                                    loadingOverlay.visibility = View.GONE
                                    val intent = Intent(this@InitialSetupActivity, HomeActivity::class.java)
                                    intent.putExtra("SHOW_WELCOME", true)
                                    startActivity(intent)
                                    finish()
                                } else {
                                    mostrarError("Error al crear la habitación: Respuesta vacía")
                                }
                            },
                            onError = { errorMsg ->
                                mostrarError("Error al crear la habitación: $errorMsg")
                            }
                        )
                    } else {
                        mostrarError("Error al crear la casa: Respuesta vacía")
                    }
                },
                onError = { errorMsg ->
                    mostrarError("Error al crear la casa: $errorMsg")
                }
            )
        }
    }

    private fun mostrarError(mensaje: String) {
        loadingOverlay.visibility = View.GONE
        btnAnterior.isEnabled = true
        btnSiguiente.isEnabled = true
        Snackbars.error(findViewById(R.id.rootInitialSetup), mensaje, Snackbar.LENGTH_LONG).show()
    }
}