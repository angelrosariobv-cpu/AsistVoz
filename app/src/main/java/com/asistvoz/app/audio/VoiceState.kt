package com.asistvoz.app.audio

import com.asistvoz.app.data.GrammarStats
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class ListenerStatus {
    STOPPED,
    LOADING,
    LISTENING,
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
    val modelError: String? = null,
    val grammarStats: GrammarStats = GrammarStats(),
    val activeGrammarJson: String = "",
    val freeMode: Boolean = false,
    val aliasMatch: String = "",
    val noMatchMessage: String = "",
    val pushToTalkActive: Boolean = false,
    val isRepeating: Boolean = false,
    val lastVoiceSimilarityPercent: Int? = null,
    val wakeDiagnostic: String = ""
) {
    val isActive: Boolean
        get() = status == ListenerStatus.LOADING || status == ListenerStatus.LISTENING
}

object VoiceStateStore {

    private val _state = MutableStateFlow(VoiceState())
    val state: StateFlow<VoiceState> = _state.asStateFlow()

    private val _isScreenKeptOn = MutableStateFlow(false)
    val isScreenKeptOn: StateFlow<Boolean> = _isScreenKeptOn.asStateFlow()

    fun setScreenKeptOn(active: Boolean) {
        if (_isScreenKeptOn.value != active) {
            _isScreenKeptOn.value = active
        }
    }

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
        it.copy(
            status = ListenerStatus.LOADING,
            errorMessage = null,
            feedback = "",
            noMatchMessage = ""
        )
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

    fun setLastPhrase(text: String) = _state.update {
        if (it.lastPhrase == text) it else it.copy(lastPhrase = text)
    }

    fun setAliasMatch(text: String) = _state.update {
        if (it.aliasMatch == text) it else it.copy(aliasMatch = text)
    }

    fun setNoMatchMessage(text: String) = _state.update {
        if (it.noMatchMessage == text) it else it.copy(noMatchMessage = text)
    }

    fun setVoiceSimilarity(percent: Int?) = _state.update {
        if (it.lastVoiceSimilarityPercent == percent) {
            it
        } else {
            it.copy(lastVoiceSimilarityPercent = percent)
        }
    }

    fun setWakeDiagnostic(text: String) = _state.update {
        if (it.wakeDiagnostic == text) it else it.copy(wakeDiagnostic = text)
    }

    fun setFeedback(text: String) = _state.update {
        if (it.feedback == text) it else it.copy(feedback = text)
    }

    fun setGrammarStats(stats: GrammarStats) = _state.update {
        if (it.grammarStats == stats) it else it.copy(grammarStats = stats)
    }

    fun setActiveGrammar(
        grammarJson: String,
        stats: GrammarStats,
        freeMode: Boolean = false
    ) = _state.update {
        if (it.activeGrammarJson == grammarJson &&
            it.grammarStats == stats &&
            it.freeMode == freeMode
        ) {
            it
        } else {
            it.copy(
                activeGrammarJson = grammarJson,
                grammarStats = stats,
                freeMode = freeMode
            )
        }
    }

    fun setPushToTalkActive(active: Boolean) = _state.update {
        if (it.pushToTalkActive == active) it else it.copy(pushToTalkActive = active)
    }

    fun setRepeating(active: Boolean) = _state.update {
        if (it.isRepeating == active) it else it.copy(isRepeating = active)
    }

    // Alias usados por VoiceListenerService.
    fun markLoading() = setLoading()
    fun markListening() = setListening()
    fun markStopped() = setStopped()
    fun markError(message: String) = setError(message)
    fun setActionFeedback(text: String) = setFeedback(text)
}
