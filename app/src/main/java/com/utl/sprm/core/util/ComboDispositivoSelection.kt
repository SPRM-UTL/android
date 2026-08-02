package com.utl.sprm.core.util

import com.utl.sprm.feature.ai.domain.manager.Combo

fun aplicarSeleccionDispositivo(
    combo: Combo,
    nombreDispositivo: String,
    dispositivoId: Int,
    dispositivoTipo: String,
    accionTipo: Int,
    contactoOutlet: Int
): Combo {
    val esVentilador = TipoDispositivoUtils.esVentilador(dispositivoTipo)
    val esMultisocket = TipoDispositivoUtils.esMultisocket(dispositivoTipo)
    val esEncender = accionTipo == 0

    val outletInfo = if (esVentilador && esEncender) {
        " (Velocidad $contactoOutlet)"
    } else if (esVentilador) {
        ""
    } else if (esMultisocket && contactoOutlet > 1) {
        " Contacto $contactoOutlet"
    } else {
        ""
    }

    combo.aparatoId = dispositivoId
    combo.accionEncendido = when (accionTipo) {
        0 -> true
        1 -> false
        else -> null
    }
    combo.contactoOutlet = if (esMultisocket) contactoOutlet else null

    val verbo = if (esVentilador && esEncender) {
        "Velocidad $contactoOutlet"
    } else {
        when (accionTipo) {
            0 -> "Encender"
            1 -> "Apagar"
            else -> "Alternar"
        }
    }

    combo.accionVinculada = if (esVentilador && esEncender) {
        "$verbo · $nombreDispositivo"
    } else {
        "$verbo · $nombreDispositivo$outletInfo"
    }

    return combo
}
