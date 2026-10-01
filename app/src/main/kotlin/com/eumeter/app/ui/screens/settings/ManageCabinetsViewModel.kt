package com.eumeter.app.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eumeter.app.data.local.dao.DrawerDao
import com.eumeter.app.data.local.entity.DrawerEntity
import com.eumeter.app.domain.usecase.DrawerAdminUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ManageCabinetsViewModel @Inject constructor(
    drawerDao: DrawerDao,
    private val admin: DrawerAdminUseCase,
) : ViewModel() {
    /** Every live drawer, the empty ones included. */
    val drawers: StateFlow<List<DrawerEntity>> = drawerDao.observeLive()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun rename(uid: String, name: String) { viewModelScope.launch { admin.rename(uid, name) } }
    fun delete(uid: String) { viewModelScope.launch { admin.delete(uid) } }
    suspend fun contents(uid: String): Int = admin.contents(uid)
}
