package com.utl.sprm.core.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TipoDispositivoUtilsTest {

    @Test
    fun `detecta multisocket por tipo aunque el nombre no lo mencione`() {
        assertTrue(TipoDispositivoUtils.esMultisocket("MultiSocket"))
    }

    @Test
    fun `detecta variantes de escritura del tipo`() {
        assertTrue(TipoDispositivoUtils.esMultisocket("Multi Socket"))
        assertTrue(TipoDispositivoUtils.esMultisocket("Regleta"))
        assertTrue(TipoDispositivoUtils.esMultisocket("Power Strip Socket"))
    }

    @Test
    fun `un ventilador tambien cuenta como multisocket (control por velocidad)`() {
        assertTrue(TipoDispositivoUtils.esMultisocket("Ventilador"))
        assertTrue(TipoDispositivoUtils.esVentilador("Ventilador Inteligente"))
    }

    @Test
    fun `un dispositivo simple NO es multisocket`() {
        assertFalse(TipoDispositivoUtils.esMultisocket("Foco"))
        assertFalse(TipoDispositivoUtils.esMultisocket("Enchufe Simple"))
        assertFalse(TipoDispositivoUtils.esMultisocket(null))
    }
}
