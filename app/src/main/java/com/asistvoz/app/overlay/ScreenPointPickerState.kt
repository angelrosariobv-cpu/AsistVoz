package com.asistvoz.app.overlay

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong

/** Punto elegido en el overlay junto al identificador de la petición que lo abrió. */
data class PickedScreenPoint(
    val requestId: Long,
    val value: String
)

/**
 * Estado en proceso que comunica el punto elegido en el overlay con el
 * composable [com.asistvoz.app.ui.ActionValueInput] que abrió el selector.
 * El requestId evita que un resultado se aplique a varios pasos de una macro
 * que tengan CLICK_PANTALLA al mismo tiempo. Al ser StateFlow, si la Activity
 * vuelve del segundo plano el valor sigue disponible.
 */
object ScreenPointPickerState {

    private val requestCounter = AtomicLong(0L)
    private val _picked = MutableStateFlow<PickedScreenPoint?>(null)
    val picked: StateFlow<PickedScreenPoint?> = _picked.asStateFlow()

    fun nextRequestId(): Long = requestCounter.incrementAndGet()

    fun publish(requestId: Long, value: String) {
        _picked.value = PickedScreenPoint(requestId = requestId, value = value)
    }

    fun consume() {
        _picked.value = null
    }
}
