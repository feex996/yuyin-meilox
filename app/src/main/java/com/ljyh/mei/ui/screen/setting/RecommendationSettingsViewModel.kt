package com.ljyh.mei.ui.screen.setting

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ljyh.mei.data.repository.RecommendationPreferences
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class RecommendationSettingsViewModel @Inject constructor(
    private val preferences: RecommendationPreferences,
) : ViewModel() {
    val hiddenTrackCount = preferences.hiddenTrackRefs.map { it.size }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), preferences.hiddenTrackRefs.value.size)

    fun reset() = preferences.reset()
}
