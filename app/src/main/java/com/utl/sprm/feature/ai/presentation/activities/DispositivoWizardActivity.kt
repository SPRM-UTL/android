package com.utl.sprm.feature.ai.presentation.activities

import com.utl.sprm.feature.ai.presentation.adapters.DispositivoWizardAdapter
import com.utl.sprm.feature.ai.presentation.adapters.DispositivoPagerAdapter
import com.utl.sprm.core.db.init.AppDatabase
import com.utl.sprm.core.util.TipoDispositivoUtils

// Importación a la pantalla de selección de tipo de dispositivo
import com.utl.sprm.feature.device.SelectTypeDevice

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.utl.sprm.R
import com.utl.sprm.core.db.models.Dispositivo
import kotlinx.coroutines.launch

class DispositivoWizardActivity : AppCompatActivity() {

    private lateinit var db: AppDatabase
    private lateinit var viewPager: ViewPager2
    private lateinit var btnFinalizar: Button
    private lateinit var tvWizardTitle: TextView
    private lateinit var mainWizardLayout: ConstraintLayout

    private var dispositivoSeleccionado: Dispositivo? = null
    private var accionSeleccionada: Int = 0 // 0 = Encender, 1 = Apagar, 2 = Alternar
    private var outletSeleccionado: Int = 1 // 1-4 para multisocket, 1 = default

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge()
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.navigationBarColor = Color.TRANSPARENT

        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightNavigationBars = true
            isAppearanceLightStatusBars = false
        }

        setContentView(R.layout.activity_dispositivo_wizard)

        db = AppDatabase.getDatabase(this)

        mainWizardLayout = findViewById(R.id.mainWizardLayout)
        viewPager = findViewById(R.id.viewPagerDispositivo)
        btnFinalizar = findViewById(R.id.btnFinalizarWizard)
        tvWizardTitle = findViewById(R.id.tvWizardTitle)

        ViewCompat.setOnApplyWindowInsetsListener(mainWizardLayout) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(systemBars.left, 0, systemBars.right, systemBars.bottom + ime.bottom)
            val cardBack = findViewById<com.google.android.material.card.MaterialCardView>(R.id.cardBack)
            cardBack?.getChildAt(0)?.setPadding(0, systemBars.top, 0, 0)
            insets
        }

        findViewById<ImageButton>(R.id.btnBack).setOnClickListener { handleBackNavigation() }

        // Configuración del carrusel de pasos bloqueando gestos manuales
        viewPager.isUserInputEnabled = false
        viewPager.adapter = DispositivoPagerAdapter { position, itemView ->
            when (position) {
                0 -> setupListaStep(itemView)
                1 -> setupAccionStep(itemView)
            }
        }

        updateToolbarAndButton(0)

        btnFinalizar.setOnClickListener {
            handleNextNavigation()
        }
    }

    private fun setupListaStep(view: View) {
        val rvDispositivos = view.findViewById<RecyclerView>(R.id.rvDispositivosWizardInner)
        rvDispositivos.layoutManager = LinearLayoutManager(this)

        lifecycleScope.launch {
            val listaDispositivos = db.dispositivoDao().getAllDispositivosOnce().filter {
                val tipo = it.tipo ?: ""
                !tipo.equals("Cámara", ignoreCase = true) &&
                !tipo.equals("Cámara ESP32", ignoreCase = true) &&
                !tipo.equals("Camara", ignoreCase = true) &&
                !tipo.equals("Camara ESP32", ignoreCase = true) &&
                !tipo.equals("ESP32-CAM", ignoreCase = true)
            }
            if (listaDispositivos.isEmpty()) {
                mostrarDialogoSinDispositivos()
            } else {
                rvDispositivos.adapter = DispositivoWizardAdapter(listaDispositivos) { dispositivo ->
                    dispositivoSeleccionado = dispositivo
                }
            }
        }
    }

    private fun mostrarDialogoSinDispositivos() {
        val dialogView = layoutInflater.inflate(R.layout.dialog_sin_dispositivos, null)

        val dialog = MaterialAlertDialogBuilder(this)
            .setView(dialogView)
            .setCancelable(false)
            .create()

        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        dialogView.findViewById<Button>(R.id.btnAgregarDispositivo).setOnClickListener {
            dialog.dismiss()

            // Abre SelectTypeDevice directamente igual que en el HomeFragment
            val intent = Intent(this, SelectTypeDevice::class.java)
            startActivity(intent)
            finish()
        }

        dialogView.findViewById<Button>(R.id.btnEntendido).setOnClickListener {
            dialog.dismiss()
            setResult(Activity.RESULT_CANCELED)
            finish()
        }

        dialog.show()
    }

    private fun setupAccionStep(view: View) {
        val cardEncender = view.findViewById<com.google.android.material.card.MaterialCardView>(R.id.cardEncender)
        val cardApagar = view.findViewById<com.google.android.material.card.MaterialCardView>(R.id.cardApagar)
        val cardAlternar = view.findViewById<com.google.android.material.card.MaterialCardView>(R.id.cardAlternar)

        val tvEncender = view.findViewById<TextView>(R.id.tvEncenderText)
        val tvApagar = view.findViewById<TextView>(R.id.tvApagarText)
        val tvAlternar = view.findViewById<TextView>(R.id.tvAlternarText)

        val ivEncender = view.findViewById<ImageView>(R.id.ivIconEncender)
        val ivApagar = view.findViewById<ImageView>(R.id.ivIconApagar)
        val ivAlternar = view.findViewById<ImageView>(R.id.ivIconAlternar)

        val llOutletSection = view.findViewById<LinearLayout>(R.id.llOutletSection)
        val cardOutlet1 = view.findViewById<com.google.android.material.card.MaterialCardView>(R.id.cardOutlet1)
        val cardOutlet2 = view.findViewById<com.google.android.material.card.MaterialCardView>(R.id.cardOutlet2)
        val cardOutlet3 = view.findViewById<com.google.android.material.card.MaterialCardView>(R.id.cardOutlet3)
        val cardOutlet4 = view.findViewById<com.google.android.material.card.MaterialCardView>(R.id.cardOutlet4)

        val disp = dispositivoSeleccionado
        val esVentilador = TipoDispositivoUtils.esVentilador(disp?.tipo)
        val esMultisocket = TipoDispositivoUtils.esMultisocket(disp?.tipo)

        if (esMultisocket) {
            llOutletSection.visibility = View.VISIBLE
            outletSeleccionado = 1
            if (esVentilador) {
                (llOutletSection.getChildAt(0) as? TextView)?.text = "Velocidad a controlar"
                cardOutlet4.visibility = View.GONE
            } else {
                (llOutletSection.getChildAt(0) as? TextView)?.text = "Contacto a controlar"
                cardOutlet4.visibility = View.VISIBLE
            }
        } else {
            llOutletSection.visibility = View.GONE
            outletSeleccionado = 1
        }

        fun actualizarOutlets() {
            val tealPrimary = ContextCompat.getColor(this, R.color.teal_primary)
            val blanco = Color.parseColor("#FFFFFF")
            val fondoSeleccionado = Color.parseColor("#E0F2F1")
            val textoGris = Color.parseColor("#073F4C")

            val cards = listOf(cardOutlet1, cardOutlet2, cardOutlet3, cardOutlet4)
            cards.forEachIndexed { index, card ->
                if (outletSeleccionado == index + 1) {
                    card.setCardBackgroundColor(fondoSeleccionado)
                    card.strokeColor = tealPrimary
                    card.strokeWidth = (1.5 * resources.displayMetrics.density).toInt()
                    card.cardElevation = (5 * resources.displayMetrics.density)
                    (card.getChildAt(0) as? TextView)?.setTextColor(tealPrimary)
                } else {
                    card.setCardBackgroundColor(blanco)
                    card.strokeWidth = 0
                    card.cardElevation = (2 * resources.displayMetrics.density)
                    (card.getChildAt(0) as? TextView)?.setTextColor(textoGris)
                }
            }
        }

        cardOutlet1.setOnClickListener { outletSeleccionado = 1; actualizarOutlets() }
        cardOutlet2.setOnClickListener { outletSeleccionado = 2; actualizarOutlets() }
        cardOutlet3.setOnClickListener { outletSeleccionado = 3; actualizarOutlets() }
        cardOutlet4.setOnClickListener { outletSeleccionado = 4; actualizarOutlets() }

        fun actualizarVisuals() {
            val tealPrimary = ContextCompat.getColor(this, R.color.teal_primary)
            val blanco = Color.parseColor("#FFFFFF")
            val fondoSeleccionado = Color.parseColor("#E0F2F1")
            val textoGris = Color.parseColor("#073F4C")

            // Refrescar tarjeta: Encender
            if (accionSeleccionada == 0) {
                cardEncender.setCardBackgroundColor(fondoSeleccionado)
                cardEncender.strokeColor = tealPrimary
                cardEncender.strokeWidth = (1.5 * resources.displayMetrics.density).toInt()
                cardEncender.cardElevation = (5 * resources.displayMetrics.density)
                tvEncender.setTextColor(tealPrimary)
                ivEncender.imageTintList = android.content.res.ColorStateList.valueOf(tealPrimary)
            } else {
                cardEncender.setCardBackgroundColor(blanco)
                cardEncender.strokeWidth = 0
                cardEncender.cardElevation = (2 * resources.displayMetrics.density)
                tvEncender.setTextColor(textoGris)
                ivEncender.imageTintList = android.content.res.ColorStateList.valueOf(textoGris)
            }

            // Refrescar tarjeta: Apagar
            if (accionSeleccionada == 1) {
                cardApagar.setCardBackgroundColor(fondoSeleccionado)
                cardApagar.strokeColor = tealPrimary
                cardApagar.strokeWidth = (1.5 * resources.displayMetrics.density).toInt()
                cardApagar.cardElevation = (5 * resources.displayMetrics.density)
                tvApagar.setTextColor(tealPrimary)
                ivApagar.imageTintList = android.content.res.ColorStateList.valueOf(tealPrimary)
            } else {
                cardApagar.setCardBackgroundColor(blanco)
                cardApagar.strokeWidth = 0
                cardApagar.cardElevation = (2 * resources.displayMetrics.density)
                tvApagar.setTextColor(textoGris)
                ivApagar.imageTintList = android.content.res.ColorStateList.valueOf(textoGris)
            }

            // Refrescar tarjeta: Alternar
            if (accionSeleccionada == 2) {
                cardAlternar.setCardBackgroundColor(fondoSeleccionado)
                cardAlternar.strokeColor = tealPrimary
                cardAlternar.strokeWidth = (1.5 * resources.displayMetrics.density).toInt()
                cardAlternar.cardElevation = (5 * resources.displayMetrics.density)
                tvAlternar.setTextColor(tealPrimary)
                ivAlternar.imageTintList = android.content.res.ColorStateList.valueOf(tealPrimary)
            } else {
                cardAlternar.setCardBackgroundColor(blanco)
                cardAlternar.strokeWidth = 0
                cardAlternar.cardElevation = (2 * resources.displayMetrics.density)
                tvAlternar.setTextColor(textoGris)
                ivAlternar.imageTintList = android.content.res.ColorStateList.valueOf(textoGris)
            }
        }

        actualizarVisuals()
        if (esMultisocket) actualizarOutlets()

        cardEncender.setOnClickListener {
            accionSeleccionada = 0
            actualizarVisuals()
        }

        cardApagar.setOnClickListener {
            accionSeleccionada = 1
            actualizarVisuals()
        }

        cardAlternar.setOnClickListener {
            accionSeleccionada = 2
            actualizarVisuals()
        }
    }

    private fun updateToolbarAndButton(pageIndex: Int) {
        when (pageIndex) {
            0 -> {
                tvWizardTitle.text = "Seleccionar Dispositivo (1/2)"
                btnFinalizar.text = "Siguiente"
            }
            1 -> {
                tvWizardTitle.text = "Acción a Ejecutar (2/2)"
                btnFinalizar.text = "Confirmar Selección"
            }
        }
    }

    private fun handleNextNavigation() {
        val current = viewPager.currentItem
        if (current == 0) {
            if (dispositivoSeleccionado == null) {
                Toast.makeText(this, "Por favor, selecciona un dispositivo", Toast.LENGTH_SHORT).show()
                return
            }
            viewPager.currentItem = 1
            updateToolbarAndButton(1)
        } else {
            val disp = dispositivoSeleccionado ?: return

            val resultIntent = Intent().apply {
                putExtra("DISPOSITIVO_ID", disp.id)
                putExtra("DISPOSITIVO_NOMBRE", disp.nombre ?: "Dispositivo ${disp.id}")
                putExtra("DISPOSITIVO_TIPO", disp.tipo ?: "")
                putExtra("ACCION_TIPO", accionSeleccionada)
                putExtra("CONTACTO_OUTLET", outletSeleccionado)
            }

            setResult(Activity.RESULT_OK, resultIntent)
            finish()
        }
    }

    private fun handleBackNavigation() {
        val current = viewPager.currentItem
        if (current > 0) {
            viewPager.currentItem = current - 1
            updateToolbarAndButton(current - 1)
        } else {
            finish()
        }
    }

    override fun onBackPressed() {
        val current = viewPager.currentItem
        if (current > 0) {
            viewPager.currentItem = current - 1
            updateToolbarAndButton(current - 1)
        } else {
            super.onBackPressed()
        }
    }
}