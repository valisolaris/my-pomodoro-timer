package com.example.my_pomodolo_timer.data

import com.example.my_pomodolo_timer.model.Preset
import com.example.my_pomodolo_timer.model.StepType
import com.example.my_pomodolo_timer.model.TimerStep
import org.junit.Assert.assertEquals
import org.junit.Test

class PresetMutationsTest {

    private fun preset(id: String) = Preset(
        id = id,
        name = id,
        steps = listOf(TimerStep(StepType.WORK, 60)),
        repeatCount = 1,
    )

    @Test
    fun upsert_addsNewAtEnd() {
        val (list, result) = upsertPreset(listOf(preset("a")), preset("b"))
        assertEquals(PresetSaveResult.Saved, result)
        assertEquals(listOf("a", "b"), list.map { it.id })
    }

    @Test
    fun upsert_replacesExistingById() {
        val updated = preset("a").copy(name = "renamed")
        val (list, result) = upsertPreset(listOf(preset("a"), preset("b")), updated)
        assertEquals(PresetSaveResult.Saved, result)
        assertEquals(2, list.size)
        assertEquals("renamed", list.first { it.id == "a" }.name)
    }

    @Test
    fun upsert_atLimit_rejectsNew() {
        val current = (1..Preset.MAX_PRESETS).map { preset("p$it") }
        val (list, result) = upsertPreset(current, preset("new"))
        assertEquals(PresetSaveResult.TooMany, result)
        assertEquals(current, list)
    }

    @Test
    fun upsert_atLimit_stillAllowsReplace() {
        val current = (1..Preset.MAX_PRESETS).map { preset("p$it") }
        val (list, result) = upsertPreset(current, preset("p1").copy(name = "x"))
        assertEquals(PresetSaveResult.Saved, result)
        assertEquals(Preset.MAX_PRESETS, list.size)
        assertEquals("x", list.first { it.id == "p1" }.name)
    }

    @Test
    fun delete_removesById() {
        val list = deletePreset(listOf(preset("a"), preset("b")), "a")
        assertEquals(listOf("b"), list.map { it.id })
    }

    @Test
    fun reorder_appliesGivenOrder() {
        val list = reorderPresets(listOf(preset("a"), preset("b"), preset("c")), listOf("c", "a", "b"))
        assertEquals(listOf("c", "a", "b"), list.map { it.id })
    }

    @Test
    fun reorder_keepsUnlistedAtEnd() {
        val list = reorderPresets(listOf(preset("a"), preset("b"), preset("c")), listOf("c"))
        assertEquals(listOf("c", "a", "b"), list.map { it.id })
    }

    @Test
    fun reorder_ignoresDuplicateIds() {
        // 重複IDを渡しても要素は複製しない(最初の出現順を採用)
        val list = reorderPresets(listOf(preset("a"), preset("b")), listOf("a", "a", "b"))
        assertEquals(listOf("a", "b"), list.map { it.id })
    }

    @Test
    fun reorder_ignoresUnknownIds() {
        val list = reorderPresets(listOf(preset("a"), preset("b")), listOf("zzz", "b", "a"))
        assertEquals(listOf("b", "a"), list.map { it.id })
    }
}
