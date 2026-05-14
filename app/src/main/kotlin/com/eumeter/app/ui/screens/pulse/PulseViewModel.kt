package com.eumeter.app.ui.screens.pulse

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eumeter.app.data.local.SettingsDataStore
import com.eumeter.app.domain.usecase.LogPulseUseCase
import com.eumeter.app.domain.repository.PulseRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

data class PulseUiState(
    val lastLoggedId: Long? = null,
    val lastLoggedScore: Int? = null,
    val isLoading: Boolean = false,
    val error: String? = null,
)

@HiltViewModel
class PulseViewModel @Inject constructor(
    private val logPulseUseCase: LogPulseUseCase,
    private val pulseRepository: PulseRepository,
    private val settings: SettingsDataStore,
) : ViewModel() {

    private val _uiState = MutableStateFlow(PulseUiState())
    val uiState: StateFlow<PulseUiState> = _uiState.asStateFlow()

    fun logPulse(score: Int) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            try {
                val id = logPulseUseCase(score)
                _uiState.value = PulseUiState(lastLoggedId = id, lastLoggedScore = score)
            } catch (e: Exception) {
                _uiState.value = PulseUiState(error = e.message)
            }
        }
    }

    fun updateNote(pulseId: Long, note: String) {
        viewModelScope.launch {
            val pulse = pulseRepository.getById(pulseId) ?: return@launch
            if (pulse.editLockedAt != null) return@launch  // locked — no edit
            val graceMs = settings.pulseGraceMinutes.first().toLong() * 60_000L
            if (System.currentTimeMillis() - pulse.timestamp > graceMs) return@launch
            pulseRepository.update(pulse.copy(note = note))
        }
    }

    fun dismissPostPulseChip() {
        _uiState.value = _uiState.value.copy(lastLoggedId = null, lastLoggedScore = null)
    }
}
