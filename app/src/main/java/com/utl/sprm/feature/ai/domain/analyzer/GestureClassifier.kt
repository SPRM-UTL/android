package com.utl.sprm.feature.ai.domain.analyzer

import com.utl.sprm.feature.ai.domain.models.FingerState
import com.utl.sprm.feature.ai.domain.models.HandPose
import com.utl.sprm.feature.ai.domain.models.PalmState
import com.utl.sprm.feature.ai.domain.models.Vector3D

object GestureClassifier {

    /** Umbral angular (grados) para distinguir U (dedos juntos) de V/PAZ (separados). */
    private const val U_V_PAZ_ANGLE_THRESHOLD_DEG = 28f

    /** Componente Y mínima del vector pulgar (MCP→punta) para considerarlo apuntando arriba/abajo. */
    private const val THUMB_DIRECTION_Y_THRESHOLD = 0.35f

    private val THUMB_PATTERN = listOf(true, false, false, false, false)
    private val INDEX_MIDDLE_PATTERN = listOf(false, true, true, false, false)
    private val F_OK_PATTERN = listOf(false, false, true, true, true)

    private val SIMPLE_PATTERNS = mapOf(
        listOf(false, false, false, false, false) to HandPose.PUNO,
        listOf(false, true, false, false, false) to HandPose.D_UNO,
        listOf(false, true, true, true, false) to HandPose.W_TRES,
        listOf(false, true, true, true, true) to HandPose.B_CUATRO,
        listOf(true, true, true, true, true) to HandPose.CINCO_MANO_ABIERTA,
        listOf(false, true, false, false, true) to HandPose.ROCK,
        listOf(true, true, false, false, true) to HandPose.TE_AMO_ILY,
        listOf(true, true, false, false, false) to HandPose.L,
        listOf(false, false, false, false, true) to HandPose.I,
        listOf(true, false, false, false, true) to HandPose.Y,
    )

    /**
     * Clasifica un gesto basado en estados binarios de dedos y geometría espacial.
     *
     * @param localLandmarks landmarks normalizados opcionales; habilitan F_OK por proximidad real.
     */
    fun classify(
        fingers: List<FingerState>,
        palm: PalmState,
        localLandmarks: List<Vector3D>? = null
    ): HandPose {
        if (fingers.size < 5) return HandPose.DESCONOCIDO

        val thumb = fingers[0]
        val index = fingers[1]
        val middle = fingers[2]

        val booleanFingers = fingers.map { it.isExtended }

        if (isFOk(booleanFingers, localLandmarks)) {
            return HandPose.F_OK
        }

        if (booleanFingers == THUMB_PATTERN) {
            return classifyThumbDirection(thumb)
        }

        if (booleanFingers == INDEX_MIDDLE_PATTERN) {
            val angleBetween = index.direction.angleBetween(middle.direction)
            return if (angleBetween < U_V_PAZ_ANGLE_THRESHOLD_DEG) {
                HandPose.U
            } else {
                HandPose.V_PAZ
            }
        }

        SIMPLE_PATTERNS[booleanFingers]?.let { return it }

        return classifyWithHammingTolerance(booleanFingers)
    }

    private fun isFOk(booleanFingers: List<Boolean>, localLandmarks: List<Vector3D>?): Boolean {
        if (hammingDistance(booleanFingers, F_OK_PATTERN) > 1) return false

        val middleExtended = booleanFingers[2]
        val ringExtended = booleanFingers[3]
        val pinkyExtended = booleanFingers[4]
        if (!middleExtended || !ringExtended || !pinkyExtended) return false

        return if (localLandmarks != null && localLandmarks.size >= 21) {
            FingerAnalyzer.areThumbIndexTipsClose(localLandmarks)
        } else {
            !booleanFingers[0] && !booleanFingers[1]
        }
    }

    private fun classifyThumbDirection(thumb: FingerState): HandPose {
        val dirY = thumb.direction.normalize().y
        return if (dirY < -THUMB_DIRECTION_Y_THRESHOLD) {
            HandPose.A_PULGAR_ARRIBA
        } else {
            HandPose.A_PULGAR_ABAJO
        }
    }

    /**
     * Tolerancia a ruido: si ningún patrón coincide exactamente, acepta el único candidato
     * con distancia de Hamming = 1 (un solo dedo mal leído). Empates o distancia > 1 → DESCONOCIDO.
     */
    private fun classifyWithHammingTolerance(booleanFingers: List<Boolean>): HandPose {
        val candidates = SIMPLE_PATTERNS.mapNotNull { (pattern, pose) ->
            if (hammingDistance(booleanFingers, pattern) == 1) pose else null
        }
        return when (candidates.distinct().size) {
            1 -> candidates.first()
            else -> HandPose.DESCONOCIDO
        }
    }

    private fun hammingDistance(a: List<Boolean>, b: List<Boolean>): Int =
        a.zip(b).count { (left, right) -> left != right }
}
