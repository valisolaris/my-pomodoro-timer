package com.example.my_pomodolo_timer.model

import kotlinx.serialization.Serializable

/** ステップの種別。リング色などの表示の出し分けに使う(色の割り当てはUI層の責務)。 */
@Serializable
enum class StepType { WORK, BREAK }

/** タイマーの1ステップ。時間は秒単位(例: 0:30 → 30秒、90:00 → 5400秒)。 */
@Serializable
data class TimerStep(
    val type: StepType,
    val durationSeconds: Int,
)

/**
 * 「作業 / 休憩」ステップを並べたプリセット。全ステップを repeatCount 周繰り返す。
 *
 * @param id 永続化・並べ替え・編集で安定して識別するためのID(名前は重複・改名しうるため別に持つ)。
 * @param taskName タイマー上部に表示するタスク名(例: 資格の勉強)。プリセットごとに保持する。
 */
@Serializable
data class Preset(
    val id: String,
    val name: String,
    val taskName: String = "",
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

/** プリセットのバリデーション結果。保存時・編集時の制約違反を表す(UI層でメッセージへ変換する)。 */
enum class PresetError {
    BLANK_NAME,
    NO_STEPS,
    TOO_MANY_STEPS,
    NON_POSITIVE_DURATION,
    INVALID_REPEAT,
}

/** 「確定仕様」の制約と照合する。問題なければ null、違反があれば最初に見つかった [PresetError] を返す。 */
fun Preset.validate(): PresetError? = when {
    name.isBlank() -> PresetError.BLANK_NAME
    steps.isEmpty() -> PresetError.NO_STEPS
    steps.size > Preset.MAX_STEPS -> PresetError.TOO_MANY_STEPS
    // 0:00 のステップなど、時間が正でないものは不正
    steps.any { it.durationSeconds <= 0 } -> PresetError.NON_POSITIVE_DURATION
    repeatCount !in Preset.MIN_REPEAT..Preset.MAX_REPEAT -> PresetError.INVALID_REPEAT
    else -> null
}

/** 初回起動時に投入するデフォルトプリセット。固定IDにして投入を冪等にする。 */
val DefaultPresets: List<Preset> = listOf(
    Preset(
        id = "default-pomodoro",
        name = "ポモドーロ",
        steps = listOf(
            TimerStep(StepType.WORK, durationSeconds = 25 * 60),
            TimerStep(StepType.BREAK, durationSeconds = 5 * 60),
        ),
        repeatCount = 4,
    ),
)

/** 動作確認用サンプル。約1分で完走する(作業0:15 → 休憩0:05 を3周)。 */
val SamplePreset = Preset(
    id = "sample",
    name = "サンプル",
    steps = listOf(
        TimerStep(StepType.WORK, durationSeconds = 15),
        TimerStep(StepType.BREAK, durationSeconds = 5),
    ),
    repeatCount = 3,
)
