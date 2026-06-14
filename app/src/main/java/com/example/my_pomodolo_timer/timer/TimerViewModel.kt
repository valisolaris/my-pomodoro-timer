package com.example.my_pomodolo_timer.timer

import android.os.SystemClock
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.my_pomodolo_timer.data.PresetRepository
import com.example.my_pomodolo_timer.data.PresetSerializer
import com.example.my_pomodolo_timer.model.DefaultPresets
import com.example.my_pomodolo_timer.model.Preset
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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class TimerPhase { IDLE, RUNNING, PAUSED, FINISHED }

/** 音・画面フラッシュのトリガとなるワンショットイベント。いずれも時間切れによる自動遷移でのみ発行する。 */
sealed interface TimerEvent {
    /** 作業ステップ終了の5秒前からの毎秒カウントダウン */
    data object Countdown : TimerEvent
    /** 作業の時間切れ(→休憩) */
    data object WorkFinished : TimerEvent
    /** 休憩の時間切れ=作業開始(→作業)。「ピーン」 */
    data object BreakFinished : TimerEvent
    /** 全ステップ×周回を消化して完了した */
    data object Finished : TimerEvent
}

data class TimerUiState(
    val phase: TimerPhase,
    val presetName: String,
    /** タイマー上部に表示するタスク名。空ならpresetNameを表示する(UI層で解決)。 */
    val taskName: String,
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

class TimerViewModel(
    private val savedState: SavedStateHandle,
    private val repository: PresetRepository,
) : ViewModel() {

    /** 現在駆動しているプリセット。リポジトリの選択状態に追従して差し替わる(差し替え時は先頭へリセット)。 */
    private var preset: Preset = DefaultPresets.first()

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

    /** 直近でカウントダウン音を鳴らした残り秒。同じ秒での重複発行を防ぐ(pause/resume・復帰をまたいでも保持) */
    private var lastCountdownSecond: Int = -1

    /** リポジトリからアクティブプリセットを一度でも解決したか。解決前の開始操作を無視するために使う。 */
    private var presetResolved: Boolean = false

    init {
        // プロセス死からの復元。アクティブプリセットのスナップショットを先に戻し、
        // 以降のタイマー位置復元がこのpresetを基準にできるようにする(リポジトリは非同期のため待たない)
        savedState.get<String>(KEY_PRESET_JSON)
            ?.let { PresetSerializer.decode(it)?.firstOrNull() }
            ?.let { preset = it }
        restore()
        // 選択中プリセットの解決を購読する。別プリセットへ切り替わったら先頭へリセットする
        viewModelScope.launch {
            activePresetFlow().collect(::onActivePresetResolved)
        }
    }

    /** リポジトリの一覧と選択IDから「いま動かすべきプリセット」を解決する(未選択や不明IDは先頭)。 */
    private fun activePresetFlow() =
        combine(repository.presets, repository.selectedPresetId) { presets, selectedId ->
            presets.firstOrNull { it.id == selectedId }
                ?: presets.firstOrNull()
                ?: DefaultPresets.first()
        }

    /**
     * 解決されたアクティブプリセットを反映する。
     * 同一IDなら参照だけ更新し、復元済み/動作中のタイマー状態は維持。別IDなら新プリセットの先頭へリセット。
     */
    private fun onActivePresetResolved(resolved: Preset) {
        presetResolved = true
        val prev = preset
        // 別プリセットへの切替、または同一プリセットでもステップ/繰り返し(タイマー機構)が変わった編集は、
        // 現在位置が無効になるので新内容の先頭へリセットする
        val mechanicsChanged = resolved.steps != prev.steps || resolved.repeatCount != prev.repeatCount
        if (resolved.id != prev.id || mechanicsChanged) {
            switchTo(resolved)
        } else {
            // 同一ID・機構同一(名前/タスク名だけの変更、または不変)。タイマー位置は維持し表示だけ更新
            preset = resolved
            refreshDisplayFromPreset()
            persist()
        }
    }

    /** プリセットの名前/タスク名の変更を表示へ反映する(タイマーの進行状態は変えない)。 */
    private fun refreshDisplayFromPreset() {
        _uiState.update { it.copy(presetName = preset.name, taskName = preset.taskName) }
    }

    /** プリセット選択画面からの選択を永続化する。viewModelScopeはActivityスコープで遷移・構成変更でも中断されない。 */
    fun selectPreset(id: String) {
        viewModelScope.launch { repository.select(id) }
    }

    /** プリセットを差し替え、新プリセットの先頭(IDLE)へリセットする。 */
    private fun switchTo(newPreset: Preset) {
        preset = newPreset
        stopTicking()
        resetInternal()
    }

    fun start() {
        // アクティブプリセットの初回解決前は、誤って旧(デフォルト)プリセットで開始しないよう無視する。
        // 解決はinit直後にDataStoreから即時に行われるため、待たされるのはコールド起動直後のごく短時間のみ
        if (!presetResolved) return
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
            // 起動直後に既に時間切れのステップ(=背面中に経過した分)は鳴らさない。
            // 過ぎた境界の通知はノイズで、購読確立前のemit取りこぼし(レース)も招くため、
            // 購読中のリアルタイムな境界だけを鳴らす。
            var catchingUp = true
            while (isActive) {
                val remaining = endAtMillis - nowMillis()
                if (remaining <= 0L) {
                    // 終了するステップの種別で鳴らす音を出し分ける(作業終了 / 休憩終了=作業開始)
                    val endedType = _uiState.value.stepType
                    // 次ステップの終了時刻は前ステップの終了時刻起点で計算し、
                    // バックグラウンド復帰時は経過した分だけ複数ステップを一気に消化する
                    if (!advance(baseEndAt = endAtMillis)) {
                        if (!catchingUp) _events.tryEmit(TimerEvent.Finished)
                        break
                    }
                    // 着地ステップ(残り>0)へ来たらcatch-up終了。以後のリアルタイムな境界のみ鳴らす
                    if (endAtMillis - nowMillis() > 0L) {
                        if (!catchingUp) {
                            _events.tryEmit(
                                if (endedType == StepType.WORK) TimerEvent.WorkFinished
                                else TimerEvent.BreakFinished
                            )
                        }
                        catchingUp = false
                    }
                } else {
                    catchingUp = false
                    remainingMillis = remaining
                    publishRemaining(remaining)
                    // 作業ステップ(カウントダウン秒数より長いもの)の残り5..1秒で毎秒カウントダウン音。
                    // 短い作業ステップを除外することで、遷移音(ピーン等)との衝突やskip直後の発音を防ぐ
                    val state = _uiState.value
                    val sec = toDisplaySeconds(remaining)
                    if (state.stepType == StepType.WORK &&
                        state.stepDurationSeconds > COUNTDOWN_FROM_SECONDS &&
                        sec in 1..COUNTDOWN_FROM_SECONDS
                    ) {
                        if (sec != lastCountdownSecond) {
                            lastCountdownSecond = sec
                            _events.tryEmit(TimerEvent.Countdown)
                        }
                    } else {
                        lastCountdownSecond = -1
                    }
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
        // ステップが変わったらカウントダウン追跡をリセット(新ステップで5..1秒を改めて鳴らす)
        lastCountdownSecond = -1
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
        lastCountdownSecond = -1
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
            taskName = preset.taskName,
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
        // アクティブプリセットのスナップショット。復元をリポジトリの非同期読み出しに依存させない
        savedState[KEY_PRESET_JSON] = PresetSerializer.encode(listOf(preset))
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
            taskName = preset.taskName,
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

        /** 作業終了の何秒前からカウントダウン音を鳴らすか */
        private const val COUNTDOWN_FROM_SECONDS = 5

        private const val KEY_PHASE = "timer_phase"
        private const val KEY_STEP_INDEX = "timer_step_index"
        private const val KEY_REPEAT = "timer_repeat"
        private const val KEY_END_AT = "timer_end_at"
        private const val KEY_REMAINING = "timer_remaining"
        private const val KEY_PRESET_JSON = "timer_preset_json"

        /** [repository] を注入しつつ SavedStateHandle を受け取るための ViewModel ファクトリ。 */
        fun factory(repository: PresetRepository) = viewModelFactory {
            initializer { TimerViewModel(createSavedStateHandle(), repository) }
        }
    }
}
