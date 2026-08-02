package com.utl.sprm.feature.ai.domain.analyzer

import com.utl.sprm.feature.ai.domain.manager.Combo
import org.junit.Assert.assertEquals
import org.junit.Test

class RastreadorComboToleranceTest {

    private fun tracker(requiredFrames: Int = 5): RastreadorCombo {
        val combo = Combo(
            name = "Test",
            activador = PasoSecuencia("PUNO", ManoObjetivo.ANY, requiredFrames),
            pasos = mutableListOf(
                PasoSecuencia("D UNO", ManoObjetivo.ANY, requiredFrames)
            )
        )
        return RastreadorCombo(combo) {}
    }

    @Test
    fun `tolerancia permite hasta MAX_FRAMES_TOLERADOS fallos sin resetear`() {
        val t = tracker(requiredFrames = 5)
        val match = "PUNO [Frente]"
        val noMatch = ""

        repeat(3) { t.processPoses(noMatch, noMatch) }
        repeat(3) { t.processPoses(match, match) }

        assertEquals(3, t.framesHeld)
    }

    @Test
    fun `resetea framesHeld tras exceder MAX_FRAMES_TOLERADOS fallos consecutivos`() {
        val t = tracker(requiredFrames = 5)
        val match = "PUNO [Frente]"
        val noMatch = ""

        repeat(3) { t.processPoses(match, match) }
        repeat(RastreadorCombo.MAX_FRAMES_TOLERADOS + 1) { t.processPoses(noMatch, noMatch) }

        assertEquals(0, t.framesHeld)

        t.processPoses(match, match)
        assertEquals(1, t.framesHeld)
    }
}
