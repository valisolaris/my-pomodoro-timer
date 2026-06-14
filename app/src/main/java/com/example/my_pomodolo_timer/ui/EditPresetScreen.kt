package com.example.my_pomodolo_timer.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.my_pomodolo_timer.R
import com.example.my_pomodolo_timer.model.Preset
import com.example.my_pomodolo_timer.model.PresetError
import com.example.my_pomodolo_timer.model.StepType
import com.example.my_pomodolo_timer.presets.EditPresetViewModel
import com.example.my_pomodolo_timer.presets.EditPresetViewModel.Draft
import com.example.my_pomodolo_timer.presets.EditPresetViewModel.EditUiState
import com.example.my_pomodolo_timer.presets.EditPresetViewModel.StepDraft
import com.example.my_pomodolo_timer.ui.theme.MypomodolotimerTheme

@Composable
fun EditPresetScreen(
    viewModel: EditPresetViewModel,
    onDone: () -> Unit,
    onBack: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    // 保存完了/対象なしで前画面へ戻る。Done状態はStateFlowなので回転をまたいでも失われない
    LaunchedEffect(state) {
        if (state is EditUiState.Done) onDone()
    }
    EditPresetContent(
        state = state,
        isNew = viewModel.isNew,
        onBack = onBack,
        onSave = viewModel::save,
        onName = viewModel::setName,
        onTaskName = viewModel::setTaskName,
        onRepeat = viewModel::setRepeat,
        onStepType = viewModel::setStepType,
        onStepMinutes = viewModel::setStepMinutes,
        onStepSeconds = viewModel::setStepSeconds,
        onAddStep = viewModel::addStep,
        onRemoveStep = viewModel::removeStep,
        onMoveUp = viewModel::moveStepUp,
        onMoveDown = viewModel::moveStepDown,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditPresetContent(
    state: EditUiState,
    isNew: Boolean,
    onBack: () -> Unit,
    onSave: () -> Unit,
    onName: (String) -> Unit,
    onTaskName: (String) -> Unit,
    onRepeat: (String) -> Unit,
    onStepType: (Int, StepType) -> Unit,
    onStepMinutes: (Int, String) -> Unit,
    onStepSeconds: (Int, String) -> Unit,
    onAddStep: () -> Unit,
    onRemoveStep: (Int) -> Unit,
    onMoveUp: (Int) -> Unit,
    onMoveDown: (Int) -> Unit,
) {
    // 保存中はVMが破棄されてupsertがキャンセルされないよう、戻る操作(上部・システムBack)を抑止する
    val isSaving = (state as? EditUiState.Editing)?.draft?.isSaving == true
    BackHandler(enabled = isSaving) { /* 保存完了まで戻るを飲み込む */ }
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Text(stringResource(if (isNew) R.string.new_preset_title else R.string.edit_preset_title))
                },
                navigationIcon = {
                    TextButton(onClick = onBack, enabled = !isSaving) {
                        Text(stringResource(R.string.back_button))
                    }
                },
                actions = {
                    val editing = state as? EditUiState.Editing
                    if (editing != null) {
                        TextButton(onClick = onSave, enabled = !editing.draft.isSaving) {
                            Text(stringResource(R.string.save_button))
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        when (state) {
            EditUiState.Loading -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }

            is EditUiState.Editing -> EditForm(
                draft = state.draft,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .imePadding(),
                onName = onName,
                onTaskName = onTaskName,
                onRepeat = onRepeat,
                onStepType = onStepType,
                onStepMinutes = onStepMinutes,
                onStepSeconds = onStepSeconds,
                onAddStep = onAddStep,
                onRemoveStep = onRemoveStep,
                onMoveUp = onMoveUp,
                onMoveDown = onMoveDown,
            )

            // 戻る処理中の一瞬だけ表示される(LaunchedEffectがonDoneを呼ぶ)
            EditUiState.Done -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            )
        }
    }
}

@Composable
private fun EditForm(
    draft: Draft,
    modifier: Modifier = Modifier,
    onName: (String) -> Unit,
    onTaskName: (String) -> Unit,
    onRepeat: (String) -> Unit,
    onStepType: (Int, StepType) -> Unit,
    onStepMinutes: (Int, String) -> Unit,
    onStepSeconds: (Int, String) -> Unit,
    onAddStep: () -> Unit,
    onRemoveStep: (Int) -> Unit,
    onMoveUp: (Int) -> Unit,
    onMoveDown: (Int) -> Unit,
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            OutlinedTextField(
                value = draft.name,
                onValueChange = onName,
                label = { Text(stringResource(R.string.preset_name_label)) },
                singleLine = true,
                isError = draft.error == PresetError.BLANK_NAME,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        item {
            OutlinedTextField(
                value = draft.taskName,
                onValueChange = onTaskName,
                label = { Text(stringResource(R.string.preset_taskname_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        item {
            OutlinedTextField(
                value = draft.repeat,
                onValueChange = onRepeat,
                label = { Text(stringResource(R.string.preset_repeat_label)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                isError = draft.error == PresetError.INVALID_REPEAT,
                modifier = Modifier.width(160.dp),
            )
        }
        item {
            Text(
                text = stringResource(R.string.steps_header),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        itemsIndexed(draft.steps, key = { _, step -> step.key }) { index, step ->
            HorizontalDivider()
            StepEditor(
                step = step,
                isFirst = index == 0,
                isLast = index == draft.steps.lastIndex,
                canDelete = draft.steps.size > 1,
                onTypeChange = { onStepType(index, it) },
                onMinutesChange = { onStepMinutes(index, it) },
                onSecondsChange = { onStepSeconds(index, it) },
                onMoveUp = { onMoveUp(index) },
                onMoveDown = { onMoveDown(index) },
                onRemove = { onRemoveStep(index) },
            )
        }
        item {
            HorizontalDivider()
            OutlinedButton(
                onClick = onAddStep,
                enabled = draft.steps.size < Preset.MAX_STEPS,
                modifier = Modifier.padding(top = 8.dp),
            ) {
                Text(stringResource(R.string.add_step_button))
            }
        }
        val error = draft.error
        if (error != null || draft.tooMany || draft.saveFailed) {
            item {
                Text(
                    text = when {
                        draft.saveFailed -> stringResource(R.string.error_save_failed)
                        draft.tooMany -> stringResource(R.string.error_too_many_presets, Preset.MAX_PRESETS)
                        else -> errorMessage(error!!)
                    },
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun StepEditor(
    step: StepDraft,
    isFirst: Boolean,
    isLast: Boolean,
    canDelete: Boolean,
    onTypeChange: (StepType) -> Unit,
    onMinutesChange: (String) -> Unit,
    onSecondsChange: (String) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = step.type == StepType.WORK,
                    onClick = { onTypeChange(StepType.WORK) },
                    label = { Text(stringResource(R.string.work_label)) },
                )
                FilterChip(
                    selected = step.type == StepType.BREAK,
                    onClick = { onTypeChange(StepType.BREAK) },
                    label = { Text(stringResource(R.string.break_label)) },
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                DurationField(value = step.minutes, onValueChange = onMinutesChange)
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.step_minutes_unit))
                Spacer(Modifier.width(12.dp))
                DurationField(value = step.seconds, onValueChange = onSecondsChange)
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.step_seconds_unit))
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            TextButton(onClick = onMoveUp, enabled = !isFirst) {
                Text(stringResource(R.string.move_up_button))
            }
            TextButton(onClick = onMoveDown, enabled = !isLast) {
                Text(stringResource(R.string.move_down_button))
            }
            TextButton(onClick = onRemove, enabled = canDelete) {
                Text(stringResource(R.string.delete_step_button))
            }
        }
    }
}

@Composable
private fun DurationField(value: String, onValueChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.width(88.dp),
    )
}

@Composable
private fun errorMessage(error: PresetError): String = when (error) {
    PresetError.BLANK_NAME -> stringResource(R.string.error_blank_name)
    PresetError.NO_STEPS -> stringResource(R.string.error_no_steps)
    PresetError.TOO_MANY_STEPS -> stringResource(R.string.error_too_many_steps, Preset.MAX_STEPS)
    PresetError.NON_POSITIVE_DURATION -> stringResource(R.string.error_non_positive_duration)
    PresetError.INVALID_REPEAT ->
        stringResource(R.string.error_invalid_repeat, Preset.MIN_REPEAT, Preset.MAX_REPEAT)
}

@Preview(showBackground = true, widthDp = 800, heightDp = 1280)
@Composable
private fun EditPresetPreview() {
    MypomodolotimerTheme {
        EditPresetContent(
            state = EditUiState.Editing(
                Draft(
                    id = "preview",
                    name = "資格",
                    taskName = "資格の勉強",
                    repeat = "4",
                    steps = listOf(
                        StepDraft(StepType.WORK, "25", "00"),
                        StepDraft(StepType.BREAK, "05", "00"),
                    ),
                ),
            ),
            isNew = true,
            onBack = {},
            onSave = {},
            onName = {},
            onTaskName = {},
            onRepeat = {},
            onStepType = { _, _ -> },
            onStepMinutes = { _, _ -> },
            onStepSeconds = { _, _ -> },
            onAddStep = {},
            onRemoveStep = {},
            onMoveUp = {},
            onMoveDown = {},
        )
    }
}
