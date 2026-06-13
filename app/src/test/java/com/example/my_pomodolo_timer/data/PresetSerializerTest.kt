package com.example.my_pomodolo_timer.data

import com.example.my_pomodolo_timer.model.Preset
import com.example.my_pomodolo_timer.model.StepType
import com.example.my_pomodolo_timer.model.TimerStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PresetSerializerTest {

    @Test
    fun roundTrip_preservesAllFields() {
        val presets = listOf(
            Preset(
                id = "a",
                name = "資格",
                taskName = "資格の勉強",
                steps = listOf(TimerStep(StepType.WORK, 1500), TimerStep(StepType.BREAK, 300)),
                repeatCount = 4,
            ),
            Preset(
                id = "b",
                name = "短時間",
                taskName = "",
                steps = listOf(TimerStep(StepType.WORK, 60)),
                repeatCount = 1,
            ),
        )
        val decoded = PresetSerializer.decode(PresetSerializer.encode(presets))
        assertEquals(presets, decoded)
    }

    @Test
    fun decode_invalidJson_returnsNull() {
        // パース失敗はnull。呼び出し側でデフォルトへ退避する(空リストでの上書きを防ぐ)
        assertNull(PresetSerializer.decode("not json"))
        assertNull(PresetSerializer.decode(""))
        assertNull(PresetSerializer.decode("{}"))
    }

    @Test
    fun decode_emptyArray_returnsEmptyList() {
        // 正規の空リストはパース失敗(null)と区別する
        assertEquals(emptyList<Preset>(), PresetSerializer.decode("[]"))
    }

    @Test
    fun encode_includesIdAndTaskName() {
        val json = PresetSerializer.encode(
            listOf(Preset(id = "x", name = "X", steps = listOf(TimerStep(StepType.WORK, 60)), repeatCount = 1)),
        )
        // encodeDefaults=true なので、デフォルト値のidやtaskNameも出力される
        assertTrue(json.contains("\"id\""))
        assertTrue(json.contains("\"taskName\""))
    }
}
