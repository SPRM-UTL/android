package com.utl.sprm.core.actions
import com.utl.sprm.feature.ai.domain.manager.Combo
import com.utl.sprm.core.db.models.Gesto

import android.content.Context
import android.util.Log
import com.utl.sprm.core.db.init.AppDatabase
import com.utl.sprm.core.network.client.RetrofitClient
import com.utl.sprm.core.voice.TtsManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object GestureActionExecutor {

    private const val TAG = "GestureActionExecutor"

    suspend fun executeComboAction(context: Context, combo: Combo): Boolean {
        val aparatoId = combo.aparatoId
        if (aparatoId == null || aparatoId <= 0) {
            Log.w(TAG, "Combo '${combo.name}' completado sin dispositivo vinculado.")
            return false
        }

        val encendido = resolveTargetState(aparatoId, combo.accionEncendido, combo.contactoOutlet)
        return withContext(Dispatchers.IO) {
            try {
                val db = AppDatabase.getDatabase(context)
                val dispositivo = db.dispositivoDao().getDispositivoById(aparatoId)
                var estadoConfirmado = encendido

                if (dispositivo != null && (dispositivo.metodoVinculacion == "WIFI" || dispositivo.metodoVinculacion == "LAN") && !dispositivo.ipAddress.isNullOrEmpty()) {
                    Log.i(TAG, "Combo '${combo.name}' → dispositivo WIFI/LAN local, enviando TCP a ${dispositivo.ipAddress}:5577")
                    val socketClient = com.utl.sprm.core.network.client.SocketClient { }
                    val command = if (encendido) {
                        byteArrayOf(0x71.toByte(), 0x23.toByte(), 0x0f.toByte(), 0x33.toByte())
                    } else {
                        byteArrayOf(0x71.toByte(), 0x24.toByte(), 0x0f.toByte(), 0x34.toByte())
                    }
                    socketClient.sendTcpCommandBytes(dispositivo.ipAddress, 5577, command)
                    
                    val prefs = context.getSharedPreferences("SesionApp", Context.MODE_PRIVATE)
                    val token = prefs.getString("apiToken", "") ?: ""
                    val request = com.utl.sprm.core.network.api.EstadoLocalRequest(encendido)
                    try {
                        RetrofitClient.deviceService.setEstadoLocal("Bearer $token", aparatoId, request)
                    } catch (e: Exception) {
                        Log.e(TAG, "Error reportando estado WIFI al backend", e)
                    }
                } else {
                    val response = if (combo.contactoOutlet != null && combo.contactoOutlet!! >= 1 && combo.contactoOutlet!! <= 4) {
                        val contactoFisico = when (combo.contactoOutlet) {
                            3 -> 4
                            4 -> 3
                            else -> combo.contactoOutlet!!
                        }
                        Log.i(TAG, "Combo '${combo.name}' → multisocket outlet ${combo.contactoOutlet} (físico $contactoFisico)")
                        RetrofitClient.deviceService.toggleAparatoContacto(aparatoId, contactoFisico, !encendido)
                    } else {
                        RetrofitClient.deviceService.toggleAparato(aparatoId, encendido, combo.backendGestoId)
                    }

                    if (!response.isSuccessful) {
                        Log.w(TAG, "Toggle falló (${response.code()}) para aparato $aparatoId")
                        return@withContext false
                    }
                    estadoConfirmado = response.body()?.estadoEncendido ?: encendido
                }

                actualizarEstadoLocal(context, aparatoId, estadoConfirmado)
                
                val nombreDispositivo = obtenerNombreDispositivo(context, aparatoId)
                val outlet = if (combo.contactoOutlet != null) " contacto ${combo.contactoOutlet}" else ""
                val mensaje = if (estadoConfirmado) "Encendí $nombreDispositivo$outlet" else "Apagué $nombreDispositivo$outlet"
                TtsManager.anunciar(mensaje)

                Log.i(TAG, "Combo '${combo.name}' → aparato $aparatoId ${if (estadoConfirmado) "ON" else "OFF"}$outlet")
                true
            } catch (e: Exception) {
                Log.e(TAG, "Error ejecutando acción del combo '${combo.name}'", e)
                false
            }
        }
    }

    private suspend fun resolveTargetState(aparatoId: Int, accionEncendido: Boolean?, contactoOutlet: Int? = null): Boolean {
        if (accionEncendido != null) return accionEncendido

        return try {
            val response = RetrofitClient.deviceService.getAparatoEstado(aparatoId)
            if (response.isSuccessful) {
                val body = response.body()
                if (contactoOutlet != null && body != null) {
                    val isCurrentlyOn = when (contactoOutlet) {
                        1 -> !(body.estadoEncendido ?: false)
                        2 -> !(body.estadoEncendido2 ?: false)
                        3 -> !(body.estadoEncendido4 ?: false)
                        4 -> !(body.estadoEncendido3 ?: false)
                        else -> !(body.estadoEncendido ?: false)
                    }
                    !isCurrentlyOn
                } else {
                    !(body?.estadoEncendido ?: false)
                }
            } else {
                true
            }
        } catch (_: Exception) {
            true
        }
    }

    private suspend fun actualizarEstadoLocal(context: Context, aparatoId: Int, encendido: Boolean) {
        try {
            val db = AppDatabase.getDatabase(context)
            val dispositivo = db.dispositivoDao().getDispositivoById(aparatoId) ?: return
            db.dispositivoDao().insertDispositivo(dispositivo.copy(estadoEncendido = encendido))
        } catch (e: Exception) {
            Log.w(TAG, "No se pudo actualizar estado local del dispositivo $aparatoId", e)
        }
    }

    private suspend fun obtenerNombreDispositivo(context: Context, aparatoId: Int): String {
        return try {
            val db = AppDatabase.getDatabase(context)
            db.dispositivoDao().getDispositivoById(aparatoId)?.nombre ?: "el dispositivo"
        } catch (e: Exception) {
            "el dispositivo"
        }
    }

    suspend fun executeVoiceAction(context: Context, gesto: com.utl.sprm.core.db.models.Gesto): Boolean {
        val aparatoId = gesto.aparatoId
        if (aparatoId == null || aparatoId <= 0) {
            Log.w(TAG, "Gesto de voz '${gesto.nombre}' sin dispositivo vinculado.")
            return false
        }

        val encendido = resolveTargetState(aparatoId, null)
        return withContext(Dispatchers.IO) {
            try {
                val db = AppDatabase.getDatabase(context)
                val dispositivo = db.dispositivoDao().getDispositivoById(aparatoId)
                var estadoConfirmado = encendido

                if (dispositivo != null && (dispositivo.metodoVinculacion == "WIFI" || dispositivo.metodoVinculacion == "LAN") && !dispositivo.ipAddress.isNullOrEmpty()) {
                    Log.i(TAG, "Gesto de voz '${gesto.nombre}' → dispositivo WIFI/LAN local, enviando TCP a ${dispositivo.ipAddress}:5577")
                    val socketClient = com.utl.sprm.core.network.client.SocketClient { }
                    val command = if (encendido) {
                        byteArrayOf(0x71.toByte(), 0x23.toByte(), 0x0f.toByte(), 0x33.toByte())
                    } else {
                        byteArrayOf(0x71.toByte(), 0x24.toByte(), 0x0f.toByte(), 0x34.toByte())
                    }
                    socketClient.sendTcpCommandBytes(dispositivo.ipAddress, 5577, command)

                    val prefs = context.getSharedPreferences("SesionApp", Context.MODE_PRIVATE)
                    val token = prefs.getString("apiToken", "") ?: ""
                    val request = com.utl.sprm.core.network.api.EstadoLocalRequest(encendido)
                    try {
                        RetrofitClient.deviceService.setEstadoLocal("Bearer $token", aparatoId, request)
                    } catch (e: Exception) {
                        Log.e(TAG, "Error reportando estado WIFI al backend", e)
                    }
                } else {
                    val response = RetrofitClient.deviceService.toggleAparato(aparatoId, encendido, gesto.id)
                    if (!response.isSuccessful) {
                        Log.w(TAG, "Toggle por voz falló (${response.code()}) para aparato $aparatoId")
                        return@withContext false
                    }
                    estadoConfirmado = response.body()?.estadoEncendido ?: encendido
                }

                actualizarEstadoLocal(context, aparatoId, estadoConfirmado)

                val nombreDispositivo = obtenerNombreDispositivo(context, aparatoId)
                val mensaje = if (estadoConfirmado) "Encendí $nombreDispositivo" else "Apagué $nombreDispositivo"
                TtsManager.anunciar(mensaje)

                Log.i(TAG, "Gesto de voz '${gesto.nombre}' → aparato $aparatoId ${if (estadoConfirmado) "ON" else "OFF"}")
                true
            } catch (e: Exception) {
                Log.e(TAG, "Error ejecutando acción por voz '${gesto.nombre}'", e)
                false
            }
        }
    }
}
