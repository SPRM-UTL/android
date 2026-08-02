package com.utl.sprm.feature.ai.domain.analyzer

import com.utl.sprm.feature.ai.domain.models.FingerState
import com.utl.sprm.feature.ai.domain.models.HandPose
import com.utl.sprm.feature.ai.domain.models.PalmState
import com.utl.sprm.feature.ai.domain.models.Vector3D
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GestureClassifierTest {

    private val dummyPalm = PalmState(isFacingCamera = true, normal = Vector3D(0f, 0f, 1f), rotationZ = 0f)

    private fun finger(
        name: String,
        extended: Boolean,
        direction: Vector3D = Vector3D(0f, -1f, 0f)
    ) = FingerState(name, extended, 160f, direction)

    private fun fingersFromBooleans(vararg extended: Boolean): List<FingerState> {
        val names = listOf("THUMB", "INDEX", "MIDDLE", "RING", "PINKY")
        return extended.mapIndexed { index, isExtended ->
            val direction = when {
                index == 0 && isExtended -> Vector3D(0f, -1f, 0f)
                index == 0 -> Vector3D(0f, 1f, 0f)
                else -> Vector3D(0f, -1f, 0f)
            }
            finger(names[index], isExtended, direction)
        }
    }

    @Test
    fun `coincidencia exacta de patron simple`() {
        val fingers = fingersFromBooleans(false, true, false, false, false)
        assertEquals(HandPose.D_UNO, GestureClassifier.classify(fingers, dummyPalm))
    }

    @Test
    fun `tolerancia Hamming acepta un dedo mal leido`() {
        // D UNO = [F,T,F,F,F]; anular mal leído como extendido → distancia Hamming 1, candidato único
        val fingers = fingersFromBooleans(false, true, false, true, false)
        assertEquals(HandPose.D_UNO, GestureClassifier.classify(fingers, dummyPalm))
    }

    @Test
    fun `tolerancia Hamming rechaza empate a distancia 1`() {
        // W_TRES y B_CUATRO empatan a distancia 1 desde [F,T,T,F,T]
        val fingers = fingersFromBooleans(false, true, true, false, true)
        assertEquals(HandPose.DESCONOCIDO, GestureClassifier.classify(fingers, dummyPalm))
    }

    @Test
    fun `pulgar arriba usa direccion del vector del pulgar`() {
        val thumbUp = finger("THUMB", true, Vector3D(0f, -1f, 0f))
        val fingers = listOf(
            thumbUp,
            finger("INDEX", false),
            finger("MIDDLE", false),
            finger("RING", false),
            finger("PINKY", false)
        )
        assertEquals(HandPose.A_PULGAR_ARRIBA, GestureClassifier.classify(fingers, dummyPalm))
    }

    @Test
    fun `pulgar abajo usa direccion del vector del pulgar`() {
        val thumbDown = finger("THUMB", true, Vector3D(0f, 1f, 0f))
        val fingers = listOf(
            thumbDown,
            finger("INDEX", false),
            finger("MIDDLE", false),
            finger("RING", false),
            finger("PINKY", false)
        )
        assertEquals(HandPose.A_PULGAR_ABAJO, GestureClassifier.classify(fingers, dummyPalm))
    }

    @Test
    fun `U vs V_PAZ usa umbral angular relajado`() {
        val index = finger("INDEX", true, Vector3D(-0.2f, -1f, 0f))
        val middle = finger("MIDDLE", true, Vector3D(0.2f, -1f, 0f))
        val fingers = listOf(
            finger("THUMB", false),
            index,
            middle,
            finger("RING", false),
            finger("PINKY", false)
        )
        val angle = index.direction.angleBetween(middle.direction)
        assertTrue("Ángulo de prueba debe estar entre 10° y 28°", angle in 12f..26f)

        assertEquals(HandPose.V_PAZ, GestureClassifier.classify(fingers, dummyPalm))
    }

    @Test
    fun `F_OK requiere proximidad real entre pulgar e indice`() {
        val landmarks = buildFOkLandmarks(pinchDistance = 0.1f)
        val fingers = FingerAnalyzer.analyzeFingers(landmarks)
        assertEquals(HandPose.F_OK, GestureClassifier.classify(fingers, dummyPalm, landmarks))
    }

    @Test
    fun `F_OK rechaza cuando pulgar e indice estan lejos`() {
        val landmarks = buildFOkLandmarks(pinchDistance = 0.8f)
        val fingers = FingerAnalyzer.analyzeFingers(landmarks)
        val result = GestureClassifier.classify(fingers, dummyPalm, landmarks)
        assertTrue(result != HandPose.F_OK)
    }

    private fun buildFOkLandmarks(pinchDistance: Float): List<Vector3D> {
        val wrist = Vector3D(0f, 0f, 0f)
        val middleMcp = Vector3D(0f, 0.5f, 0f)
        val handScale = (middleMcp - wrist).magnitude()

        val thumbTip = Vector3D(pinchDistance * handScale, 0.3f, 0f)
        val indexTip = Vector3D(0f, 0.3f, 0f)

        return List(21) { Vector3D(0f, 0f, 0f) }.toMutableList().apply {
            this[0] = wrist
            this[2] = Vector3D(-0.05f, 0.15f, 0f)
            this[3] = Vector3D(-0.03f, 0.22f, 0f)
            this[4] = thumbTip
            this[5] = Vector3D(0.05f, 0.15f, 0f)
            this[6] = Vector3D(0.04f, 0.22f, 0f)
            this[8] = indexTip
            this[9] = middleMcp
            this[10] = Vector3D(0f, 0.65f, 0f)
            this[12] = Vector3D(0f, 0.9f, 0f)
            this[13] = Vector3D(0.08f, 0.5f, 0f)
            this[14] = Vector3D(0.08f, 0.65f, 0f)
            this[16] = Vector3D(0.08f, 0.9f, 0f)
            this[17] = Vector3D(0.12f, 0.48f, 0f)
            this[18] = Vector3D(0.12f, 0.63f, 0f)
            this[20] = Vector3D(0.12f, 0.88f, 0f)
        }
    }
}
