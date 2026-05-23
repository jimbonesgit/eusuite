package com.eumeter.app.ui.components.colour

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eumeter.app.data.local.SettingsDataStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Hilt-injectable VM exposing the user's saved favourite colours.
 * Used by any colour-picking surface — see [FavouriteColoursRow].
 */
@HiltViewModel
class FavouriteColoursViewModel @Inject constructor(
    private val settings: SettingsDataStore,
) : ViewModel() {

    val favourites: StateFlow<List<String>> = settings.favouriteColours
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun save(hex: String) {
        viewModelScope.launch { settings.addFavouriteColour(hex) }
    }

    fun remove(hex: String) {
        viewModelScope.launch { settings.removeFavouriteColour(hex) }
    }
}
