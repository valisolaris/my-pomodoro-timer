package com.example.my_pomodolo_timer.data

import com.example.my_pomodolo_timer.model.Preset
import com.example.my_pomodolo_timer.model.PresetError

/** プリセット保存の結果。 */
sealed interface PresetSaveResult {
    /** 追加または更新に成功した。 */
    data object Saved : PresetSaveResult
    /** プリセット数が上限([Preset.MAX_PRESETS])に達していて新規追加できない。 */
    data object TooMany : PresetSaveResult
    /** バリデーション違反で保存しなかった。 */
    data class Invalid(val error: PresetError) : PresetSaveResult
}

/**
 * [preset] を一覧へ反映した新リストと結果を返す(純粋関数。DataStoreには触れない)。
 * idが一致する要素があれば置換、なければ末尾に追加する。上限到達中の新規追加は [PresetSaveResult.TooMany]。
 */
fun upsertPreset(current: List<Preset>, preset: Preset): Pair<List<Preset>, PresetSaveResult> {
    val index = current.indexOfFirst { it.id == preset.id }
    return when {
        index >= 0 -> current.toMutableList().apply { this[index] = preset } to PresetSaveResult.Saved
        current.size >= Preset.MAX_PRESETS -> current to PresetSaveResult.TooMany
        else -> (current + preset) to PresetSaveResult.Saved
    }
}

/** idで1件削除した新リストを返す。 */
fun deletePreset(current: List<Preset>, id: String): List<Preset> =
    current.filterNot { it.id == id }

/**
 * [orderedIds] の順に並べ替える。orderedIdsに無いプリセットは元の相対順序で末尾に残す(取りこぼし防止)。
 * orderedIdsに重複IDがあっても要素は複製しない(最初の出現順を採用する)。
 */
fun reorderPresets(current: List<Preset>, orderedIds: List<String>): List<Preset> {
    val byId = current.associateBy { it.id }
    val distinctIds = orderedIds.distinct()
    val ordered = distinctIds.mapNotNull { byId[it] }
    val orderedSet = distinctIds.toSet()
    val rest = current.filterNot { it.id in orderedSet }
    return ordered + rest
}
