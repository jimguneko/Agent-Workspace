package com.bubu.agentworkspace.ui.agent

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bubu.agentworkspace.domain.model.AgentDetail
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Agent Detail (docs/04 §5). The detail is loaded by the caller through
 * [load]; this ViewModel holds UI state only and never holds a Bearer
 * token value — a newly issued token is delivered once via [newTokenOnce]
 * and the caller must show it once and then drop it.
 */
sealed interface AgentDetailUiState {
    data object Loading : AgentDetailUiState
    data class Ready(val detail: AgentDetail) : AgentDetailUiState
    data class Error(val message: String) : AgentDetailUiState
}

@HiltViewModel
class AgentDetailViewModel @Inject constructor() : ViewModel() {
    private val _state = MutableStateFlow<AgentDetailUiState>(AgentDetailUiState.Loading)
    val state: StateFlow<AgentDetailUiState> = _state.asStateFlow()

    /** Shown-once token from POST /agents/{id}/token. Null after consumed. */
    private val _newTokenOnce = MutableStateFlow<String?>(null)
    val newTokenOnce: StateFlow<String?> = _newTokenOnce.asStateFlow()

    fun load(detail: AgentDetail) {
        _state.value = AgentDetailUiState.Ready(detail)
    }

    fun loadError(message: String) {
        _state.value = AgentDetailUiState.Error(message)
    }

    /** Caller passes the token text received from the server exactly once. */
    fun consumeIssuedToken(token: String) {
        _newTokenOnce.value = token
    }

    fun clearIssuedToken() {
        _newTokenOnce.value = null
    }

    /** Online = last seen < 5 min (docs/04 §5). */
    fun isOnline(lastSeenAtMillis: Long?, nowMillis: Long = System.currentTimeMillis()): Boolean {
        if (lastSeenAtMillis == null) return false
        return nowMillis - lastSeenAtMillis < 5 * 60 * 1000L
    }

    fun revokeToken(agentId: String, onRevoke: suspend (String) -> Unit) {
        viewModelScope.launch {
            onRevoke(agentId)
            _newTokenOnce.value = null
        }
    }
}
