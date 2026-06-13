package com.example.my_pomodolo_timer.timer

import android.os.SystemClock
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.my_pomodolo_timer.model.Preset
import com.example.my_pomodolo_timer.model.SamplePreset
import com.example.my_pomodolo_timer.model.StepType
import com.example.my_pomodolo_timer.model.TimerStep
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class TimerPhase { IDLE, RUNNING, PAUSED, FINISHED }

/** ステップ切替・完了を一度だけ知らせるワンショットイベント(アラーム音・画面フラッシュのトリガ)。 */
sealed interface TimerEvent {
    /** 時間切れで自動的に次ステップへ進んだ */
    data object StepChanged : TimerEvent
    /** 全ステップ×周回を消化して完了した */
    data object Finished : TimerEvent
}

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

class TimerViewModel(private val savedState: SavedStateHandle) : ViewModel() {

    private val preset: Preset = SamplePreset

    /** 経過時間はelapsedRealtime基準で計算し、tick累積によるドリフトを避ける */
    private val nowMillis: () -> Long = SystemClock::elapsedRealtime

    private val _uiState = MutableStateFlow(initialState())
    val uiState: StateFlow<TimerUiState> = _uiState.asStateFlow()

    /** replay=0。停止中(STOPPED)に発行されたイベントは購読者がいないので破棄され、復帰時に過去のアラームが鳴らない */
    private val _events = MutableSharedFlow<TimerEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<TimerEvent> = _events.asSharedFlow()

    private var tickJob: Job? = null

    /** IDLE/PAUSED中の残り時間。RUNNING中はendAtMillisが基準 */
    private var remainingMillis: Long = preset.steps.first().durationSeconds * 1000L
    private var endAtMillis: Long = 0L

    init {
        // プロセス死からの復元(同一ブート内ならelapsedRealtime基準のendAtMillisがそのまま使える)
        restore()
    }

    fun start() {
        val phase = _uiState.value.phase
        if (phase == TimerPhase.RUNNING) return
        if (phase == TimerPhase.FINISHED) {
            resetInternal()
        }
        endAtMillis = nowMillis() + remainingMillis
        _uiState.update { it.copy(phase = TimerPhase.RUNNING) }
        persist()
        launchTick()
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
        persist()
    }

    fun reset() {
        stopTicking()
        resetInternal()
    }

    fun skip() {
        if (_uiState.value.phase == TimerPhase.FINISHED) return
        // 手動スキップは(完了に達した場合も含め)鳴らさない。通知するのは時間切れによる自動遷移のみ
        advance(baseEndAt = nowMillis())
    }

    /** Activityが前面に戻ったとき。動作中ならtickを再開し、非表示中に経過した分を消化する。 */
    fun onForeground() {
        if (_uiState.value.phase == TimerPhase.RUNNING) {
            launchTick()
        }
    }

    /** Activityが背面に回ったとき。動作中はUI更新(tick)を止める。残り時間はendAtMillisで論理的に保持される。 */
    fun onBackground() {
        if (_uiState.value.phase == TimerPhase.RUNNING) {
            stopTicking()
            remainingMillis = (endAtMillis - nowMillis()).coerceAtLeast(0L)
            persist()
        }
    }

    /** 既存のendAtMillisを基準にtickループを開始する。多重起動はしない。 */
    private fun launchTick() {
        if (tickJob?.isActive == true) return
        tickJob = viewModelScope.launch {
            // 起動直後に既に時間切れのステップ(=背面中に経過した分)はアラームを鳴らさない。
            // 過ぎた境界の通知はノイズで、購読確立前のemit取りこぼし(レース)も招くため、
            // 購読中のリアルタイムな境界だけを鳴らす。
            var catchingUp = true
            while (isActive) {
                val remaining = endAtMillis - nowMillis()
                if (remaining <= 0L) {
                    // 次ステップの終了時刻は前ステップの終了時刻起点で計算し、
                    // バックグラウンド復帰時は経過した分だけ複数ステップを一気に消化する
                    if (!advance(baseEndAt = endAtMillis)) {
                        if (!catchingUp) _events.tryEmit(TimerEvent.Finished)
                        break
                    }
                    // 着地ステップ(残り>0)へ来たらcatch-up終了。以後のリアルタイムな境界のみ鳴らす
                    if (endAtMillis - nowMillis() > 0L) {
                        if (!catchingUp) _events.tryEmit(TimerEvent.StepChanged)
                        catchingUp = false
                    }
                } else {
                    catchingUp = false
                    remainingMillis = remaining
                    publishRemaining(remaining)
                    delay(TICK_INTERVAL_MILLIS)
                }
            }
        }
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
        persist()
        return true
    }

    private fun finish() {
        stopTicking()
        remainingMillis = 0L
        _uiState.update {
            it.copy(phase = TimerPhase.FINISHED, remainingSeconds = 0, progress = 0f, nextStep = null)
        }
        persist()
    }

    private fun stopTicking() {
        tickJob?.cancel()
        tickJob = null
    }

    private fun resetInternal() {
        remainingMillis = preset.steps.first().durationSeconds * 1000L
        endAtMillis = 0L
        _uiState.value = initialState()
        persist()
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

    /** 現在の論理状態をSavedStateHandleへ書き出す(プロセス死に備える)。 */
    private fun persist() {
        val state = _uiState.value
        savedState[KEY_PHASE] = state.phase.name
        savedState[KEY_STEP_INDEX] = state.stepIndex
        savedState[KEY_REPEAT] = state.currentRepeat
        savedState[KEY_END_AT] = endAtMillis
        savedState[KEY_REMAINING] = remainingMillis
    }

    /** SavedStateHandleから状態を復元する。保存がなければ初期状態のまま。 */
    private fun restore() {
        val phase = savedState.get<String>(KEY_PHASE)
            ?.let { runCatching { TimerPhase.valueOf(it) }.getOrNull() }
            ?: return
        val stepIndex = (savedState.get<Int>(KEY_STEP_INDEX) ?: 0)
            .coerceIn(0, preset.steps.lastIndex)
        val repeat = (savedState.get<Int>(KEY_REPEAT) ?: 1)
            .coerceIn(1, preset.repeatCount)
        val step = preset.steps[stepIndex]

        when (phase) {
            TimerPhase.RUNNING -> {
                // endAtMillisは同一ブート内ならそのまま有効。動作中はここから残りを再計算する。
                // tickはActivityのonStart→onForeground()で再開される
                endAtMillis = savedState.get<Long>(KEY_END_AT) ?: nowMillis()
                remainingMillis = (endAtMillis - nowMillis()).coerceAtLeast(0L)
            }
            else -> {
                remainingMillis = (savedState.get<Long>(KEY_REMAINING) ?: (step.durationSeconds * 1000L))
                    .coerceAtLeast(0L)
            }
        }

        val finished = phase == TimerPhase.FINISHED
        _uiState.value = TimerUiState(
            phase = phase,
            presetName = preset.name,
            stepType = step.type,
            stepIndex = stepIndex,
            stepCount = preset.steps.size,
            currentRepeat = repeat,
            repeatCount = preset.repeatCount,
            remainingSeconds = if (finished) 0 else toDisplaySeconds(remainingMillis),
            stepDurationSeconds = step.durationSeconds,
            progress = if (finished) 0f else progressOf(remainingMillis, step.durationSeconds),
            nextStep = if (finished) null else nextStepAfter(stepIndex, repeat),
        )
    }

    companion object {
        private const val TICK_INTERVAL_MILLIS = 100L

        private const val KEY_PHASE = "timer_phase"
        private const val KEY_STEP_INDEX = "timer_step_index"
        private const val KEY_REPEAT = "timer_repeat"
        private const val KEY_END_AT = "timer_end_at"
        private const val KEY_REMAINING = "timer_remaining"
    }
}
