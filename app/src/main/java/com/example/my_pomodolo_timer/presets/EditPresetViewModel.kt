package com.example.my_pomodolo_timer.presets

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.my_pomodolo_timer.data.PresetRepository
import com.example.my_pomodolo_timer.data.PresetSaveResult
import com.example.my_pomodolo_timer.model.Preset
import com.example.my_pomodolo_timer.model.PresetError
import com.example.my_pomodolo_timer.model.StepType
import com.example.my_pomodolo_timer.model.TimerStep
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID

/**
 * プリセットの新規作成・編集のドラフト状態を保持するViewModel。
 * 時間は「分/秒」の文字列で持ち、保存時に [Preset] へ変換して [PresetRepository.upsert] する。
 */
class EditPresetViewModel(
    savedState: SavedStateHandle,
    private val repository: PresetRepository,
) : ViewModel() {

    /** 1ステップの編集用ドラフト。分・秒は入力途中の文字列のまま保持する。 */
    data class StepDraft(
        val type: StepType,
        val minutes: String,
        val seconds: String,
        /** LazyColumnのkey用。編集中に安定で、並べ替え・削除でUI状態が別ステップへ移らないようにする。 */
        val key: String = UUID.randomUUID().toString(),
    )

    data class Draft(
        /** 確定済みのプリセットID。新規でも生成時に一度だけ決め、保存を冪等にする(多重保存で重複しない)。 */
        val id: String,
        val name: String = "",
        val taskName: String = "",
        val repeat: String = "1",
        val steps: List<StepDraft> = listOf(StepDraft(StepType.WORK, "25", "00")),
        /** 直近の保存で弾かれた理由(UI層でメッセージへ変換)。入力で解消される。 */
        val error: PresetError? = null,
        /** プリセット数上限で保存できなかった。 */
        val tooMany: Boolean = false,
        /** 保存処理中。再入(連打)を防ぎ、編集・戻る・保存を抑止する。 */
        val isSaving: Boolean = false,
        /** 書き込み例外などで保存に失敗した(再試行可能)。 */
        val saveFailed: Boolean = false,
    )

    sealed interface EditUiState {
        /** 既存プリセットをリポジトリから読み込み中。 */
        data object Loading : EditUiState
        data class Editing(val draft: Draft) : EditUiState
        /** 保存完了、または編集対象が見つからず閉じる。画面はこれを見て前画面へ戻る。 */
        data object Done : EditUiState
    }

    private val presetId: String? = savedState.get<String>(ARG_PRESET_ID)?.takeIf { it.isNotBlank() }

    /** 新規作成かどうか(画面タイトルの出し分けに使う)。 */
    val isNew: Boolean = presetId == null

    private val _uiState = MutableStateFlow<EditUiState>(
        if (presetId == null) {
            EditUiState.Editing(Draft(id = UUID.randomUUID().toString()))
        } else {
            EditUiState.Loading
        },
    )
    val uiState: StateFlow<EditUiState> = _uiState.asStateFlow()

    init {
        if (presetId != null) {
            viewModelScope.launch {
                val existing = repository.presets.first().firstOrNull { it.id == presetId }
                // 編集対象が見つからない(削除済み・古いバックスタック等)場合は無言で再作成せず閉じる
                _uiState.value = existing?.let { EditUiState.Editing(it.toDraft()) } ?: EditUiState.Done
            }
        }
    }

    private inline fun updateDraft(block: (Draft) -> Draft) {
        val cur = _uiState.value
        // 保存処理中の編集は弾く(保存に使ったDraftと食い違い、成功時のDone遷移で失われるのを防ぐ)
        if (cur is EditUiState.Editing && !cur.draft.isSaving) _uiState.value = EditUiState.Editing(block(cur.draft))
    }

    fun setName(value: String) = updateDraft { it.copy(name = value, error = null, tooMany = false, saveFailed = false) }

    fun setTaskName(value: String) = updateDraft { it.copy(taskName = value) }

    fun setRepeat(value: String) =
        // 3桁まで許容し、範囲外(例: 100)は保存時のvalidateでエラー表示する(黙って切り詰めない)
        updateDraft { it.copy(repeat = value.filter(Char::isDigit).take(3), error = null) }

    fun setStepType(index: Int, type: StepType) =
        updateDraft { d -> d.copy(steps = d.steps.mapAt(index) { it.copy(type = type) }) }

    fun setStepMinutes(index: Int, value: String) =
        updateDraft { d -> d.copy(steps = d.steps.mapAt(index) { it.copy(minutes = value.filter(Char::isDigit).take(3)) }, error = null) }

    fun setStepSeconds(index: Int, value: String) =
        updateDraft { d -> d.copy(steps = d.steps.mapAt(index) { it.copy(seconds = clampSeconds(value)) }, error = null) }

    fun addStep() = updateDraft { d ->
        if (d.steps.size >= Preset.MAX_STEPS) d
        else d.copy(steps = d.steps + StepDraft(StepType.BREAK, "5", "00"), error = null)
    }

    fun removeStep(index: Int) = updateDraft { d ->
        // 最低1ステップは残す(0ステップは不正)
        if (d.steps.size <= 1) d else d.copy(steps = d.steps.filterIndexed { i, _ -> i != index }, error = null)
    }

    fun moveStepUp(index: Int) = updateDraft { d ->
        if (index <= 0) d else d.copy(steps = d.steps.swapped(index, index - 1))
    }

    fun moveStepDown(index: Int) = updateDraft { d ->
        if (index >= d.steps.lastIndex) d else d.copy(steps = d.steps.swapped(index, index + 1))
    }

    fun save() {
        val cur = _uiState.value
        if (cur !is EditUiState.Editing || cur.draft.isSaving) return
        val draft = cur.draft
        _uiState.value = EditUiState.Editing(draft.copy(isSaving = true, error = null, tooMany = false, saveFailed = false))
        viewModelScope.launch {
            // 失敗時の状態は保存前のdraft基準で直接組み立てる(保存中updateDraftは弾かれるため)
            val next = try {
                when (val result = repository.upsert(draft.toPreset())) {
                    PresetSaveResult.Saved -> EditUiState.Done
                    PresetSaveResult.TooMany -> EditUiState.Editing(draft.copy(isSaving = false, tooMany = true))
                    is PresetSaveResult.Invalid -> EditUiState.Editing(draft.copy(isSaving = false, error = result.error))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 書き込み失敗。再試行できるよう保存中フラグを解いて失敗表示へ
                EditUiState.Editing(draft.copy(isSaving = false, saveFailed = true))
            }
            _uiState.value = next
        }
    }

    private fun Draft.toPreset(): Preset = Preset(
        id = id,
        name = name.trim(),
        taskName = taskName.trim(),
        steps = steps.map {
            TimerStep(it.type, (it.minutes.toIntOrNull() ?: 0) * 60 + (it.seconds.toIntOrNull() ?: 0))
        },
        repeatCount = repeat.toIntOrNull() ?: 0,
    )

    private fun Preset.toDraft(): Draft = Draft(
        id = id,
        name = name,
        taskName = taskName,
        repeat = repeatCount.toString(),
        steps = steps.map {
            StepDraft(
                type = it.type,
                minutes = (it.durationSeconds / 60).toString(),
                seconds = String.format(Locale.ROOT, "%02d", it.durationSeconds % 60),
            )
        },
    )

    /** 秒は0〜59に収める(数字のみ・最大2桁、超過は59へ)。空は途中入力として許容。 */
    private fun clampSeconds(value: String): String {
        val digits = value.filter(Char::isDigit).take(2)
        val n = digits.toIntOrNull() ?: return ""
        return if (n > 59) "59" else digits
    }

    private inline fun <T> List<T>.mapAt(index: Int, transform: (T) -> T): List<T> =
        mapIndexed { i, item -> if (i == index) transform(item) else item }

    private fun <T> List<T>.swapped(i: Int, j: Int): List<T> =
        toMutableList().also { val tmp = it[i]; it[i] = it[j]; it[j] = tmp }

    companion object {
        const val ARG_PRESET_ID = "presetId"

        fun factory(repository: PresetRepository) = viewModelFactory {
            initializer { EditPresetViewModel(createSavedStateHandle(), repository) }
        }
    }
}
