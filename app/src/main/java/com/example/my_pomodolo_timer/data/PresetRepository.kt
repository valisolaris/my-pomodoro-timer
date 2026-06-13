package com.example.my_pomodolo_timer.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.my_pomodolo_timer.model.DefaultPresets
import com.example.my_pomodolo_timer.model.Preset
import com.example.my_pomodolo_timer.model.validate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

/** アプリ単一のDataStore(プロセス内で1インスタンスに限定される)。 */
private val Context.presetDataStore: DataStore<Preferences> by preferencesDataStore(name = "presets")

/**
 * プリセットと選択状態の永続化を担うリポジトリ。一覧はJSON文字列1件としてDataStoreへ保存する。
 * 未保存(初回)の読み出しは [DefaultPresets] を返し、最初の書き込みで実体化する。
 */
class PresetRepository(private val dataStore: DataStore<Preferences>) {

    constructor(context: Context) : this(context.applicationContext.presetDataStore)

    /** 読み込み中のIOExceptionで購読が終了しないよう、空Preferencesへ退避する(公式推奨)。 */
    private val data: Flow<Preferences> = dataStore.data.catch { e ->
        if (e is IOException) emit(emptyPreferences()) else throw e
    }

    val presets: Flow<List<Preset>> = data.map { prefs ->
        // 未保存(キー無し)・破損(decode失敗→null)はどちらもデフォルトへ退避する
        prefs[KEY_PRESETS]?.let { PresetSerializer.decode(it) } ?: DefaultPresets
    }

    /** 選択中プリセットのID。未選択ならnull(先頭を選ぶなどの解決はViewModel側の責務)。 */
    val selectedPresetId: Flow<String?> = data.map { prefs -> prefs[KEY_SELECTED] }

    /** バリデーション→上限チェックの順に判定し、問題なければ追加/更新する。 */
    suspend fun upsert(preset: Preset): PresetSaveResult {
        preset.validate()?.let { return PresetSaveResult.Invalid(it) }
        var result: PresetSaveResult = PresetSaveResult.Saved
        dataStore.edit { prefs ->
            val current = prefs.presetsOrDefault()
            val (updated, r) = upsertPreset(current, preset)
            result = r
            if (r is PresetSaveResult.Saved) {
                prefs[KEY_PRESETS] = PresetSerializer.encode(updated)
            }
        }
        return result
    }

    suspend fun delete(id: String) {
        dataStore.edit { prefs ->
            prefs[KEY_PRESETS] = PresetSerializer.encode(deletePreset(prefs.presetsOrDefault(), id))
            // 選択中を消したら選択も解除する
            if (prefs[KEY_SELECTED] == id) prefs.remove(KEY_SELECTED)
        }
    }

    suspend fun reorder(orderedIds: List<String>) {
        dataStore.edit { prefs ->
            prefs[KEY_PRESETS] = PresetSerializer.encode(reorderPresets(prefs.presetsOrDefault(), orderedIds))
        }
    }

    suspend fun select(id: String) {
        dataStore.edit { prefs ->
            // 存在しないID(削除済みなど)は選択しない。danglingな選択状態を残さない
            if (prefs.presetsOrDefault().any { it.id == id }) prefs[KEY_SELECTED] = id
        }
    }

    private fun Preferences.presetsOrDefault(): List<Preset> =
        this[KEY_PRESETS]?.let { PresetSerializer.decode(it) } ?: DefaultPresets

    companion object {
        private val KEY_PRESETS = stringPreferencesKey("presets_json")
        private val KEY_SELECTED = stringPreferencesKey("selected_preset_id")
    }
}
