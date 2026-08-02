package com.utl.sprm.feature.ai.domain.analyzer
import com.utl.sprm.feature.ai.domain.analyzer.PasoSecuencia
import com.utl.sprm.feature.ai.domain.analyzer.ManoObjetivo
import com.utl.sprm.feature.ai.domain.analyzer.SecuenciaDetector
import com.utl.sprm.feature.ai.domain.manager.Combo
import com.utl.sprm.R

enum class ManoObjetivo {
    LEFT, RIGHT, ANY
}

data class PasoSecuencia(
    val nombreGesto: String,
    val manoObjetivo: ManoObjetivo,
    val cuadrosRequeridos: Int = 10
)

enum class SequenceState {
    WAITING_ACTIVATOR,
    IN_SEQUENCE,
    COMPLETED
}

class RastreadorCombo(val combo: Combo, private val onComboCompleted: (Combo) -> Unit) {

    companion object {
        /** Frames consecutivos sin match tolerados antes de resetear framesHeld. */
        const val MAX_FRAMES_TOLERADOS = 3
        /** Adelanto de framesHeld al pasar al siguiente paso si la pose ya coincide. */
        const val STEP_TRANSITION_FRAME_ADVANCE = 2
    }

    var currentState = if (combo.activador != null) SequenceState.WAITING_ACTIVATOR else SequenceState.IN_SEQUENCE
        private set
    var currentStepIndex = 0
        private set
    var framesHeld = 0
        private set
    var feedbackText = "Esperando..."
        private set

    private var consecutiveFailures = 0

    init {
        updateFeedback()
    }

    fun reset() {
        currentState = if (combo.activador != null) SequenceState.WAITING_ACTIVATOR else SequenceState.IN_SEQUENCE
        currentStepIndex = 0
        framesHeld = 0
        consecutiveFailures = 0
        updateFeedback()
    }

    fun processPoses(leftPose: String, rightPose: String) {
        if (combo.pasos.isEmpty() && combo.activador == null) {
            feedbackText = "${combo.name}: No tiene pasos configurados."
            return
        }

        if (currentState == SequenceState.COMPLETED) {
            return
        }

        when (currentState) {
            SequenceState.WAITING_ACTIVATOR -> {
                val activador = combo.activador ?: return
                if (isPoseMatching(leftPose, rightPose, activador)) {
                    consecutiveFailures = 0
                    framesHeld++
                    val percentage = (framesHeld.toFloat() / activador.cuadrosRequeridos) * 100
                    feedbackText = "${combo.name} - Validando Activador (${activador.nombreGesto}): ${percentage.toInt().coerceAtMost(100)}%"

                    if (framesHeld >= activador.cuadrosRequeridos) {
                        currentState = SequenceState.IN_SEQUENCE
                        framesHeld = 0
                        consecutiveFailures = 0
                        // Si no hay pasos, se completó solo con el activador.
                        if (combo.pasos.isEmpty()) {
                            completeCombo()
                        } else {
                            updateFeedback()
                        }
                    }
                } else {
                    registerFrameFailure()
                }
            }
            SequenceState.IN_SEQUENCE -> {
                if (combo.pasos.isEmpty()) {
                    completeCombo()
                    return
                }

                val currentStep = combo.pasos[currentStepIndex]
                if (isPoseMatching(leftPose, rightPose, currentStep)) {
                    consecutiveFailures = 0
                    framesHeld++
                    val percentage = (framesHeld.toFloat() / currentStep.cuadrosRequeridos) * 100
                    feedbackText = "${combo.name} - Validando Paso ${currentStepIndex + 1}/${combo.pasos.size} (${currentStep.nombreGesto}): ${percentage.toInt().coerceAtMost(100)}%"

                    if (framesHeld >= currentStep.cuadrosRequeridos) {
                        currentStepIndex++
                        consecutiveFailures = 0
                        if (currentStepIndex >= combo.pasos.size) {
                            framesHeld = 0
                            completeCombo()
                        } else {
                            val nextStep = combo.pasos[currentStepIndex]
                            framesHeld = if (isPoseMatching(leftPose, rightPose, nextStep)) {
                                STEP_TRANSITION_FRAME_ADVANCE
                            } else {
                                0
                            }
                            updateFeedback()
                        }
                    }
                } else {
                    registerFrameFailure()
                }
            }
            SequenceState.COMPLETED -> {}
        }
    }

    private fun registerFrameFailure() {
        consecutiveFailures++
        if (consecutiveFailures > MAX_FRAMES_TOLERADOS) {
            framesHeld = 0
            consecutiveFailures = 0
        }
        updateFeedback()
    }

    private fun completeCombo() {
        currentState = SequenceState.COMPLETED
        feedbackText = "¡${combo.name.uppercase()} COMPLETADO!"
        onComboCompleted(combo)
    }

    private fun updateFeedback() {
        if (currentState == SequenceState.WAITING_ACTIVATOR) {
            feedbackText = "${combo.name}: Esperando Activador (${combo.activador?.nombreGesto})"
        } else if (currentState == SequenceState.IN_SEQUENCE) {
            val step = combo.pasos.getOrNull(currentStepIndex)
            feedbackText = if (step != null) {
                "${combo.name}: Esperando ${step.nombreGesto}"
            } else {
                "${combo.name}: Secuencia completada..."
            }
        } else if (currentState == SequenceState.COMPLETED) {
            feedbackText = "¡${combo.name.uppercase()} COMPLETADO!"
        }
    }

    private fun isPoseMatching(leftPose: String, rightPose: String, expected: PasoSecuencia): Boolean {
        val leftMatch = HandGestureMatcher.matches(leftPose, expected.nombreGesto)
        val rightMatch = HandGestureMatcher.matches(rightPose, expected.nombreGesto)

        return when (expected.manoObjetivo) {
            ManoObjetivo.LEFT -> leftMatch
            ManoObjetivo.RIGHT -> rightMatch
            ManoObjetivo.ANY -> leftMatch || rightMatch
        }
    }
}

class SecuenciaDetector(private val onComboCompleted: (Combo) -> Unit) {

    private val trackers = mutableListOf<RastreadorCombo>()

    fun updateCombos(newCombos: List<Combo>) {
        trackers.clear()
        for (combo in newCombos) {
            trackers.add(RastreadorCombo(combo) { completedCombo ->
                onComboCompleted(completedCombo)
            })
        }
    }

    fun resetAll() {
        trackers.forEach { it.reset() }
    }

    fun processPoses(leftPose: String, rightPose: String) {
        trackers.forEach { it.processPoses(leftPose, rightPose) }
    }

    val feedbackText: String
        get() {
            if (trackers.isEmpty()) return "No hay combos configurados."
            return trackers.joinToString("\n") { it.feedbackText }
        }
}
