package com.asistvoz.app.overlay

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Estado en proceso que comunica el punto elegido en el overlay con el
 * diálogo de crear/editar comando. Al ser StateFlow, si la Activity vuelve
 * del segundo plano el valor sigue disponible aunque el colector se haya
 * detenido mientras la app estaba minimizada.
 */
object ScreenPointPickerState {

    private val _pickedValue = MutableStateFlow<String?>(null)
    val pickedValue: StateFlow<String?> = _pickedValue.asStateFlow()

    fun publish(value: String) {
        _pickedValue.value = value
    }

    fun consume() {
        _pickedValue.value = null
    }
}
