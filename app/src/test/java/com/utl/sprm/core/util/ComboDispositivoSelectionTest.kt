package com.utl.sprm.core.util

import com.utl.sprm.feature.ai.domain.manager.Combo
import org.junit.Assert.assertEquals
import org.junit.Test

class ComboDispositivoSelectionTest {

    @Test
    fun `al asignar un multisocket con nombre generico, el contacto NO se pierde`() {
        val combo = Combo(id = "1", name = "Test")
        val resultado = aplicarSeleccionDispositivo(
            combo = combo,
            nombreDispositivo = "Sala",
            dispositivoId = 42,
            dispositivoTipo = "MultiSocket",
            accionTipo = 0,
            contactoOutlet = 3
        )

        assertEquals(3, resultado.contactoOutlet)
        assertEquals(42, resultado.aparatoId)
        assertEquals(true, resultado.accionEncendido)
    }

    @Test
    fun `un dispositivo simple no guarda contactoOutlet`() {
        val combo = Combo(id = "1", name = "Test")
        val resultado = aplicarSeleccionDispositivo(
            combo = combo,
            nombreDispositivo = "Foco cocina",
            dispositivoId = 10,
            dispositivoTipo = "Foco",
            accionTipo = 0,
            contactoOutlet = 2
        )

        assertEquals(null, resultado.contactoOutlet)
    }
}
