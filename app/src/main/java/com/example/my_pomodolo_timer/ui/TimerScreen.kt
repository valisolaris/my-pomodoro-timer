package com.example.my_pomodolo_timer.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.my_pomodolo_timer.R
import com.example.my_pomodolo_timer.model.SamplePreset
import com.example.my_pomodolo_timer.model.StepType
import com.example.my_pomodolo_timer.model.TimerStep
import com.example.my_pomodolo_timer.timer.TimerPhase
import com.example.my_pomodolo_timer.timer.TimerUiState
import com.example.my_pomodolo_timer.ui.theme.MypomodolotimerTheme
import java.util.Locale

@Composable
fun TimerScreen(
    state: TimerUiState,
    onStart: () -> Unit,
    onPause: () -> Unit,
    onReset: () -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
    /** プリセット選択画面を開く */
    onOpenPresets: () -> Unit = {},
    /** ステップ切替・完了のたびにインクリメントされる値。変化を検知して画面を一瞬フラッシュさせる */
    flashSignal: Int = 0,
) {
    // 音を消していてもステップの切り替わりが一目でわかるよう、現在のステップ色で短く点滅させる
    val flashColor = when (state.stepType) {
        StepType.WORK -> MaterialTheme.colorScheme.primary
        StepType.BREAK -> MaterialTheme.colorScheme.secondary
    }
    val flashAlpha = remember { Animatable(0f) }
    // (再)コンポーズ時点のflashSignalを基準にし、この画面の表示中に実際に増えたときだけ光らせる。
    // プリセット画面から戻ってTimerScreenが再生成された際、過去イベントの値で誤フラッシュするのを防ぐ
    var lastFlashSignal by remember { mutableIntStateOf(flashSignal) }
    LaunchedEffect(flashSignal) {
        if (flashSignal != lastFlashSignal) {
            lastFlashSignal = flashSignal
            flashAlpha.snapTo(FLASH_PEAK_ALPHA)
            flashAlpha.animateTo(0f, animationSpec = tween(FLASH_DURATION_MILLIS))
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 32.dp),
        ) {
            // 横長(タブレット横向きなど)では左右2カラム、縦長では1カラムに切り替える。
            // Android 16の大画面では向き固定が無視されるため、どちらの向きでも崩れないようにする
            if (maxWidth > maxHeight) {
                LandscapeLayout(state, onStart, onPause, onReset, onSkip)
            } else {
                PortraitLayout(state, onStart, onPause, onReset, onSkip)
            }
        }
        // alphaはgraphicsLayer内(描画フェーズ)で読むので、アニメ中も画面全体は再コンポーズされない
        Box(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer { alpha = flashAlpha.value }
                .background(flashColor),
        )
        // プリセット選択への導線。中央レイアウトを崩さないよう右上に重ねる(フラッシュより前面)
        TextButton(
            onClick = onOpenPresets,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp),
        ) {
            Text(
                text = stringResource(R.string.open_presets_button),
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
}

@Composable
private fun PortraitLayout(
    state: TimerUiState,
    onStart: () -> Unit,
    onPause: () -> Unit,
    onReset: () -> Unit,
    onSkip: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // タスク名があれば優先表示、無ければプリセット名
        TitleText(state.taskName.ifBlank { state.presetName })
        Spacer(Modifier.weight(1f))
        TimerRingSection(state, Modifier.fillMaxWidth(0.78f))
        Spacer(Modifier.height(40.dp))
        StepIndicator(
            stepIndex = state.stepIndex,
            stepCount = state.stepCount,
            currentRepeat = state.currentRepeat,
            repeatCount = state.repeatCount,
            nextStep = state.nextStep,
        )
        Spacer(Modifier.weight(1f))
        ControlButtons(state.phase, onStart, onPause, onReset, onSkip)
    }
}

@Composable
private fun LandscapeLayout(
    state: TimerUiState,
    onStart: () -> Unit,
    onPause: () -> Unit,
    onReset: () -> Unit,
    onSkip: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxSize(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.Center,
        ) {
            // 横向きでは画面の高さを基準にリングを収める
            TimerRingSection(state, Modifier.fillMaxHeight(0.85f))
        }
        Column(
            modifier = Modifier.weight(1f),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            TitleText(state.taskName.ifBlank { state.presetName })
            Spacer(Modifier.height(24.dp))
            StepIndicator(
                stepIndex = state.stepIndex,
                stepCount = state.stepCount,
                currentRepeat = state.currentRepeat,
                repeatCount = state.repeatCount,
                nextStep = state.nextStep,
            )
            Spacer(Modifier.height(32.dp))
            ControlButtons(state.phase, onStart, onPause, onReset, onSkip)
        }
    }
}

@Composable
private fun TitleText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun TimerRingSection(state: TimerUiState, modifier: Modifier = Modifier) {
    // 作業=青(primary) / 休憩=暖色(secondary)でリング色を切り替える
    val ringColor = when (state.stepType) {
        StepType.WORK -> MaterialTheme.colorScheme.primary
        StepType.BREAK -> MaterialTheme.colorScheme.secondary
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.aspectRatio(1f),
    ) {
        TimerRing(
            // 進捗はViewModelが残り時間から算出済み(ステップ境界で1fへ戻る)。
            // 描画フェーズで読むことで、更新ごとの再コンポーズを避ける
            progress = { state.progress },
            ringColor = ringColor,
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxSize(),
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = when {
                    state.phase == TimerPhase.FINISHED -> stringResource(R.string.finished_label)
                    else -> stepTypeLabel(state.stepType)
                },
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = formatSeconds(state.remainingSeconds),
                fontSize = 96.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }
    }
}

@Composable
private fun TimerRing(
    progress: () -> Float,
    ringColor: Color,
    trackColor: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val strokeWidth = 20.dp.toPx()
        val inset = strokeWidth / 2
        val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)
        val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round)
        drawArc(
            color = trackColor,
            startAngle = -90f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = arcSize,
            style = stroke,
        )
        val sweep = 360f * progress().coerceIn(0f, 1f)
        if (sweep > 0f) {
            drawArc(
                color = ringColor,
                startAngle = -90f,
                // 負方向に描くことで、残り時間の消費が時計回りに進んで見える
                sweepAngle = -sweep,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = stroke,
            )
        }
    }
}

@Composable
private fun StepIndicator(
    stepIndex: Int,
    stepCount: Int,
    currentRepeat: Int,
    repeatCount: Int,
    nextStep: TimerStep?,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = stringResource(
                R.string.step_position,
                stepIndex + 1,
                stepCount,
                currentRepeat,
                repeatCount,
            ),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = if (nextStep != null) {
                stringResource(
                    R.string.next_step,
                    stepTypeLabel(nextStep.type),
                    formatSeconds(nextStep.durationSeconds),
                )
            } else {
                stringResource(R.string.last_step)
            },
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ControlButtons(
    phase: TimerPhase,
    onStart: () -> Unit,
    onPause: () -> Unit,
    onReset: () -> Unit,
    onSkip: () -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedButton(
            onClick = onReset,
            modifier = Modifier.height(56.dp),
        ) {
            Text(stringResource(R.string.reset_button), style = MaterialTheme.typography.titleMedium)
        }
        Button(
            onClick = if (phase == TimerPhase.RUNNING) onPause else onStart,
            modifier = Modifier
                .height(72.dp)
                .widthIn(min = 180.dp),
        ) {
            Text(
                text = stringResource(
                    if (phase == TimerPhase.RUNNING) R.string.pause_button else R.string.start_button
                ),
                style = MaterialTheme.typography.titleLarge,
            )
        }
        OutlinedButton(
            onClick = onSkip,
            enabled = phase != TimerPhase.FINISHED,
            modifier = Modifier.height(56.dp),
        ) {
            Text(stringResource(R.string.skip_button), style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun stepTypeLabel(type: StepType): String = stringResource(
    when (type) {
        StepType.WORK -> R.string.work_label
        StepType.BREAK -> R.string.break_label
    }
)

private fun formatSeconds(totalSeconds: Int): String =
    String.format(Locale.ROOT, "%d:%02d", totalSeconds / 60, totalSeconds % 60)

/** フラッシュの最大不透明度。常時表示で目障りにならない程度の薄さに抑える */
private const val FLASH_PEAK_ALPHA = 0.35f

/** フラッシュが消えるまでの時間(ミリ秒) */
private const val FLASH_DURATION_MILLIS = 450

private fun previewState() = TimerUiState(
    phase = TimerPhase.RUNNING,
    presetName = SamplePreset.name,
    taskName = "資格の勉強",
    stepType = StepType.WORK,
    stepIndex = 0,
    stepCount = 2,
    currentRepeat = 2,
    repeatCount = 3,
    remainingSeconds = 12,
    stepDurationSeconds = 15,
    progress = 0.8f,
    nextStep = TimerStep(StepType.BREAK, 5),
)

@Preview(showBackground = true, widthDp = 800, heightDp = 1280)
@Composable
private fun TimerScreenPortraitPreview() {
    MypomodolotimerTheme {
        TimerScreen(
            state = previewState(),
            onStart = {},
            onPause = {},
            onReset = {},
            onSkip = {},
        )
    }
}

@Preview(showBackground = true, widthDp = 1280, heightDp = 800)
@Composable
private fun TimerScreenLandscapePreview() {
    MypomodolotimerTheme {
        TimerScreen(
            state = previewState(),
            onStart = {},
            onPause = {},
            onReset = {},
            onSkip = {},
        )
    }
}
