package com.eumeter.app.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eumeter.app.domain.repository.TagRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ManageTagsViewModel @Inject constructor(
    private val tagRepository: TagRepository,
) : ViewModel() {

    val tags: StateFlow<List<String>> = tagRepository.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun addTag(name: String) {
        viewModelScope.launch { tagRepository.insert(name) }
    }

    fun deleteTag(name: String) {
        viewModelScope.launch { tagRepository.deleteByName(name) }
    }

    fun renameTag(oldName: String, newName: String) {
        viewModelScope.launch { tagRepository.rename(oldName, newName) }
    }
}
