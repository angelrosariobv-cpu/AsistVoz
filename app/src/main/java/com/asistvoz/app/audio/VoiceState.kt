package com.asistvoz.app.audio

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class ListenerStatus {
    STOPPED,
    LOADING,
    LISTENING,
    PAUSED,
    ERROR
}

/**
 * Estado observable de la app (servicio + preparación del modelo).
 * Vive en un singleton de proceso para que MainActivity y el servicio
 * compartan estado sin necesidad de binds ni broadcasts.
 */
data class VoiceState(
    val status: ListenerStatus = ListenerStatus.STOPPED,
    val lastPhrase: String = "",
    val feedback: String = "",
    val errorMessage: String? = null,
    val isPreparingModel: Boolean = false,
    val modelReady: Boolean = false,
    val modelError: String? = null
) {
    val isActive: Boolean
        get() = status == ListenerStatus.LOADING || status == ListenerStatus.LISTENING
}

object VoiceStateStore {

    private val _state = MutableStateFlow(VoiceState())
    val state: StateFlow<VoiceState> = _state.asStateFlow()

    fun setModelPreparing() = _state.update {
        it.copy(isPreparingModel = true, modelError = null)
    }

    fun setModelReady() = _state.update {
        it.copy(isPreparingModel = false, modelReady = true, modelError = null)
    }

    fun setModelError(message: String) = _state.update {
        it.copy(isPreparingModel = false, modelReady = false, modelError = message)
    }

    fun setLoading() = _state.update {
        it.copy(status = ListenerStatus.LOADING, errorMessage = null, feedback = "")
    }

    fun setListening() = _state.update {
        // Solo pasamos a LISTENING si seguimos en LOADING (evita pisar un STOPPED).
        if (it.status == ListenerStatus.LOADING) {
            it.copy(status = ListenerStatus.LISTENING, errorMessage = null)
        } else {
            it
        }
    }

    fun setStopped() = _state.update {
        if (it.status == ListenerStatus.ERROR) it else it.copy(status = ListenerStatus.STOPPED)
    }

    fun setError(message: String) = _state.update {
        it.copy(status = ListenerStatus.ERROR, errorMessage = message)
    }

    fun setPaused() = _state.update {
        if (it.status == ListenerStatus.LISTENING || it.status == ListenerStatus.LOADING) {
            it.copy(
                status = ListenerStatus.PAUSED,
                errorMessage = null,
                feedback = "Escucha pausada para la llamada. Micrófono liberado."
            )
        } else {
            it
        }
    }

    fun setLastPhrase(text: String) = _state.update {
        if (it.lastPhrase == text) it else it.copy(lastPhrase = text)
    }

    fun setFeedback(text: String) = _state.update {
        if (it.feedback == text) it else it.copy(feedback = text)
    }

    // Alias usados por VoiceListenerService.
    fun markLoading() = setLoading()
    fun markListening() = setListening()
    fun markPaused() = setPaused()
    fun markStopped() = setStopped()
    fun markError(message: String) = setError(message)
    fun setActionFeedback(text: String) = setFeedback(text)
}
