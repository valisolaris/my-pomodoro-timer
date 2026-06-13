package com.example.my_pomodolo_timer.data

import com.example.my_pomodolo_timer.model.Preset
import kotlinx.serialization.json.Json

/** プリセット一覧 ⇔ JSON文字列。DataStoreへ1キーでまとめて保存するために使う。 */
object PresetSerializer {
    private val json = Json {
        // 将来フィールドを追加・削除しても、旧バージョンのJSONで落ちないようにする(前方互換)
        ignoreUnknownKeys = true
        // id/taskName などデフォルト値を持つフィールドも必ず書き出す(idを保存しないと識別できない)
        encodeDefaults = true
    }

    fun encode(presets: List<Preset>): String = json.encodeToString(presets)

    /**
     * デコード失敗時は null を返す(壊れた保存データでクラッシュさせない)。
     * 正規の空リスト("[]" → emptyList)とパース失敗を区別し、呼び出し側が破損時に
     * デフォルトへ退避できるようにする(空リストで実データを上書きしないため)。
     */
    fun decode(text: String): List<Preset>? =
        runCatching { json.decodeFromString<List<Preset>>(text) }.getOrNull()
}
