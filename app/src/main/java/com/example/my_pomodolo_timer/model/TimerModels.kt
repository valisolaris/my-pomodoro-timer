package com.example.my_pomodolo_timer.model

/** ステップの種別。リング色などの表示の出し分けに使う(色の割り当てはUI層の責務)。 */
enum class StepType { WORK, BREAK }

/** タイマーの1ステップ。時間は秒単位(例: 0:30 → 30秒、90:00 → 5400秒)。 */
data class TimerStep(
    val type: StepType,
    val durationSeconds: Int,
)

/** 「作業 / 休憩」ステップを並べたプリセット。全ステップを repeatCount 周繰り返す。 */
data class Preset(
    val name: String,
    val steps: List<TimerStep>,
    val repeatCount: Int,
) {
    companion object {
        const val MAX_PRESETS = 20
        const val MAX_STEPS = 30
        const val MIN_REPEAT = 1
        const val MAX_REPEAT = 99
    }
}

/** ステップ1の動作確認用サンプル。約1分で完走する(作業0:15 → 休憩0:05 を3周)。 */
val SamplePreset = Preset(
    name = "サンプル",
    steps = listOf(
        TimerStep(StepType.WORK, durationSeconds = 15),
        TimerStep(StepType.BREAK, durationSeconds = 5),
    ),
    repeatCount = 3,
)
