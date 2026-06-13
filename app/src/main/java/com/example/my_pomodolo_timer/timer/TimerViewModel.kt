package com.example.my_pomodolo_timer.timer

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.my_pomodolo_timer.model.Preset
import com.example.my_pomodolo_timer.model.SamplePreset
import com.example.my_pomodolo_timer.model.StepType
import com.example.my_pomodolo_timer.model.TimerStep
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class TimerPhase { IDLE, RUNNING, PAUSED, FINISHED }

data class TimerUiState(
    val phase: TimerPhase,
    val presetName: String,
    val stepType: StepType,
    /** 0始まりのステップ位置 */
    val stepIndex: Int,
    val stepCount: Int,
    /** 1始まりの周回数 */
    val currentRepeat: Int,
    val repeatCount: Int,
    /** 表示用の残り秒(切り上げ) */
    val remainingSeconds: Int,
    val stepDurationSeconds: Int,
    /** リング描画用の残り割合。1f=満タン / 0f=空。ステップ境界で1fへ戻るので逆方向補間が起きない */
    val progress: Float,
    /** 次のステップ予告。最終ステップではnull */
    val nextStep: TimerStep?,
)

class TimerViewModel : ViewModel() {

    private val preset: Preset = SamplePreset

    /** 経過時間はelapsedRealtime基準で計算し、tick累積によるドリフトを避ける */
    private val nowMillis: () -> Long = SystemClock::elapsedRealtime

    private val _uiState = MutableStateFlow(initialState())
    val uiState: StateFlow<TimerUiState> = _uiState.asStateFlow()

    private var tickJob: Job? = null

    /** IDLE/PAUSED中の残り時間。RUNNING中はendAtMillisが基準 */
    private var remainingMillis: Long = preset.steps.first().durationSeconds * 1000L
    private var endAtMillis: Long = 0L

    fun start() {
        if (_uiState.value.phase == TimerPhase.RUNNING) return
        if (_uiState.value.phase == TimerPhase.FINISHED) {
            resetInternal()
        }
        endAtMillis = nowMillis() + remainingMillis
        _uiState.update { it.copy(phase = TimerPhase.RUNNING) }
        tickJob = viewModelScope.launch {
            while (isActive) {
                val remaining = endAtMillis - nowMillis()
                if (remaining <= 0L) {
                    // 次ステップの終了時刻は前ステップの終了時刻起点で計算し、
                    // バックグラウンド復帰時は経過した分だけ複数ステップを一気に消化する
                    if (!advance(baseEndAt = endAtMillis)) break
                } else {
                    remainingMillis = remaining
                    publishRemaining(remaining)
                    delay(TICK_INTERVAL_MILLIS)
                }
            }
        }
    }

    fun pause() {
        if (_uiState.value.phase != TimerPhase.RUNNING) return
        stopTicking()
        remainingMillis = (endAtMillis - nowMillis()).coerceAtLeast(0L)
        // 残り秒・進捗も停止時点に揃える(秒境界直後の停止で表示が1秒ずれないように)
        _uiState.update {
            it.copy(
                phase = TimerPhase.PAUSED,
                remainingSeconds = toDisplaySeconds(remainingMillis),
                progress = progressOf(remainingMillis, it.stepDurationSeconds),
            )
        }
    }

    fun reset() {
        stopTicking()
        resetInternal()
    }

    fun skip() {
        if (_uiState.value.phase == TimerPhase.FINISHED) return
        advance(baseEndAt = nowMillis())
    }

    /**
     * 次のステップへ進める。全周回を消化していたら完了状態にしてfalseを返す。
     * baseEndAt: 次ステップの終了時刻の起点(自動進行時=前ステップの終了時刻、スキップ時=現在時刻)
     */
    private fun advance(baseEndAt: Long): Boolean {
        val state = _uiState.value
        var nextIndex = state.stepIndex + 1
        var nextRepeat = state.currentRepeat
        if (nextIndex >= preset.steps.size) {
            nextIndex = 0
            nextRepeat++
        }
        if (nextRepeat > preset.repeatCount) {
            finish()
            return false
        }
        val step = preset.steps[nextIndex]
        endAtMillis = baseEndAt + step.durationSeconds * 1000L
        remainingMillis = (endAtMillis - nowMillis()).coerceAtLeast(0L)
        _uiState.update {
            it.copy(
                stepType = step.type,
                stepIndex = nextIndex,
                currentRepeat = nextRepeat,
                remainingSeconds = toDisplaySeconds(remainingMillis),
                stepDurationSeconds = step.durationSeconds,
                progress = progressOf(remainingMillis, step.durationSeconds),
                nextStep = nextStepAfter(nextIndex, nextRepeat),
            )
        }
        return true
    }

    private fun finish() {
        stopTicking()
        remainingMillis = 0L
        _uiState.update {
            it.copy(phase = TimerPhase.FINISHED, remainingSeconds = 0, progress = 0f, nextStep = null)
        }
    }

    private fun stopTicking() {
        tickJob?.cancel()
        tickJob = null
    }

    private fun resetInternal() {
        remainingMillis = preset.steps.first().durationSeconds * 1000L
        _uiState.value = initialState()
    }

    private fun publishRemaining(remaining: Long) {
        _uiState.update {
            it.copy(
                remainingSeconds = toDisplaySeconds(remaining),
                progress = progressOf(remaining, it.stepDurationSeconds),
            )
        }
    }

    private fun toDisplaySeconds(millis: Long): Int = ((millis + 999L) / 1000L).toInt()

    /** 残りミリ秒をステップ長で割った割合(0f〜1f)。ステップ長0は0fとして扱う */
    private fun progressOf(remainingMs: Long, durationSeconds: Int): Float =
        if (durationSeconds <= 0) 0f else (remainingMs / (durationSeconds * 1000f)).coerceIn(0f, 1f)

    private fun nextStepAfter(stepIndex: Int, repeat: Int): TimerStep? {
        val nextIndex = stepIndex + 1
        return when {
            nextIndex < preset.steps.size -> preset.steps[nextIndex]
            repeat < preset.repeatCount -> preset.steps.first()
            else -> null
        }
    }

    private fun initialState(): TimerUiState {
        val first = preset.steps.first()
        return TimerUiState(
            phase = TimerPhase.IDLE,
            presetName = preset.name,
            stepType = first.type,
            stepIndex = 0,
            stepCount = preset.steps.size,
            currentRepeat = 1,
            repeatCount = preset.repeatCount,
            remainingSeconds = first.durationSeconds,
            stepDurationSeconds = first.durationSeconds,
            progress = 1f,
            nextStep = nextStepAfter(0, 1),
        )
    }

    companion object {
        private const val TICK_INTERVAL_MILLIS = 100L
    }
}
