package com.utl.sprm
import com.utl.sprm.core.voice.TtsManager

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate

class ManordomoApp : Application() {

    override fun onCreate() {
        super.onCreate()

        // Cargar el modo oscuro de forma global para toda la app antes de las Activities
        val sharedPref = getSharedPreferences("SesionApp", MODE_PRIVATE)
        val darkHabilitado = sharedPref.getBoolean("darkModeEnabled", false)

        if (darkHabilitado) {
            AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)
        } else {
            AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO)
        }

        com.utl.sprm.core.voice.TtsManager.inicializar(this)
    }
}
