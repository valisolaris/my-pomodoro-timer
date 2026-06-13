package com.example.my_pomodolo_timer.presets

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.my_pomodolo_timer.data.PresetRepository
import com.example.my_pomodolo_timer.model.Preset
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/**
 * プリセット一覧の表示を担うViewModel(追加・編集・並べ替え・削除はステップ3bで追加)。
 * 選択の永続化は遷移で中断されないよう、Activityスコープの [TimerViewModel.selectPreset] で行う。
 */
class PresetsViewModel(repository: PresetRepository) : ViewModel() {

    data class UiState(
        val presets: List<Preset> = emptyList(),
        /** 一覧で選択中として強調するID。未設定/不明なら先頭(タイマー側のアクティブ解決と揃える)。 */
        val selectedId: String? = null,
    )

    val uiState: StateFlow<UiState> =
        combine(repository.presets, repository.selectedPresetId) { presets, selectedId ->
            val effectiveId = selectedId?.takeIf { id -> presets.any { it.id == id } }
                ?: presets.firstOrNull()?.id
            UiState(presets = presets, selectedId = effectiveId)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), UiState())

    companion object {
        private const val STOP_TIMEOUT_MILLIS = 5_000L

        fun factory(repository: PresetRepository) = viewModelFactory {
            initializer { PresetsViewModel(repository) }
        }
    }
}
