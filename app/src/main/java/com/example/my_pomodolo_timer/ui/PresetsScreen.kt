package com.example.my_pomodolo_timer.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.my_pomodolo_timer.R
import com.example.my_pomodolo_timer.model.DefaultPresets
import com.example.my_pomodolo_timer.model.Preset
import com.example.my_pomodolo_timer.presets.PresetsViewModel
import com.example.my_pomodolo_timer.ui.theme.MypomodolotimerTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PresetsScreen(
    state: PresetsViewModel.UiState,
    onSelect: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.presets_title)) },
                navigationIcon = {
                    TextButton(onClick = onBack) { Text(stringResource(R.string.back_button)) }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(vertical = 8.dp),
        ) {
            items(state.presets, key = { it.id }) { preset ->
                PresetRow(
                    preset = preset,
                    selected = preset.id == state.selectedId,
                    onClick = { onSelect(preset.id) },
                )
            }
        }
    }
}

@Composable
private fun PresetRow(
    preset: Preset,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 選択状態を示すラジオ。行全体タップでも選択できるようonClickは行と共通
        RadioButton(selected = selected, onClick = onClick)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = preset.name,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = stringResource(R.string.preset_summary, preset.steps.size, preset.repeatCount),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Preview(showBackground = true, widthDp = 800, heightDp = 1280)
@Composable
private fun PresetsScreenPreview() {
    MypomodolotimerTheme {
        PresetsScreen(
            state = PresetsViewModel.UiState(
                presets = DefaultPresets,
                selectedId = DefaultPresets.first().id,
            ),
            onSelect = {},
            onBack = {},
        )
    }
}
