package com.utl.sprm.core.util

object TipoDispositivoUtils {

    fun esVentilador(tipo: String?): Boolean =
        tipo?.lowercase()?.contains("ventilador") == true

    fun esMultisocket(tipo: String?): Boolean =
        tipo?.lowercase()?.let {
            it.contains("multisocket") || it.contains("regleta") || 
            (it.contains("socket") && !it.contains("generico") && !it.contains("genérico"))
        } == true || esVentilador(tipo)
}
