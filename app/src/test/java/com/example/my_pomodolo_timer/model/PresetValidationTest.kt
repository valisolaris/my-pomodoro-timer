package com.example.my_pomodolo_timer.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PresetValidationTest {

    private fun validPreset() = Preset(
        id = "a",
        name = "A",
        steps = listOf(TimerStep(StepType.WORK, 60)),
        repeatCount = 1,
    )

    @Test
    fun validPreset_returnsNull() {
        assertNull(validPreset().validate())
    }

    @Test
    fun blankName_isError() {
        assertEquals(PresetError.BLANK_NAME, validPreset().copy(name = "   ").validate())
    }

    @Test
    fun noSteps_isError() {
        assertEquals(PresetError.NO_STEPS, validPreset().copy(steps = emptyList()).validate())
    }

    @Test
    fun tooManySteps_isError() {
        val steps = List(Preset.MAX_STEPS + 1) { TimerStep(StepType.WORK, 60) }
        assertEquals(PresetError.TOO_MANY_STEPS, validPreset().copy(steps = steps).validate())
    }

    @Test
    fun maxSteps_isValid() {
        val steps = List(Preset.MAX_STEPS) { TimerStep(StepType.WORK, 60) }
        assertNull(validPreset().copy(steps = steps).validate())
    }

    @Test
    fun nonPositiveDuration_isError() {
        assertEquals(
            PresetError.NON_POSITIVE_DURATION,
            validPreset().copy(steps = listOf(TimerStep(StepType.WORK, 0))).validate(),
        )
    }

    @Test
    fun repeatOutOfRange_isError() {
        assertEquals(PresetError.INVALID_REPEAT, validPreset().copy(repeatCount = 0).validate())
        assertEquals(PresetError.INVALID_REPEAT, validPreset().copy(repeatCount = 100).validate())
    }

    @Test
    fun defaultPresets_areValid() {
        DefaultPresets.forEach { assertNull(it.validate()) }
    }
}
