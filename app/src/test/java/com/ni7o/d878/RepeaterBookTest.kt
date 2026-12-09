package com.ni7o.d878

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RepeaterBookTest {
    @Test
    fun usesTheProviderTransmitFrequencyAndAcceptsFmOnMixedModeRepeaters() {
        assertEquals(
            FmMemoryPreset("W1TEST", 14694000, 14634000, 1000),
            RepeaterBook.fmPreset("W1TEST", "146.940", "146.33999999999997", "FM, DMR", "100.0", "0"),
        )
    }

    @Test
    fun rejectsDigitalOnlyRowsAndAccessSettingsTheFmEditorCannotProgram() {
        assertNull(RepeaterBook.fmPreset(null, "443.5", "448.5", "DMR", null, null))
        assertNull(RepeaterBook.fmPreset(null, "443.5", "448.5", "FM", null, "023"))
        assertNull(RepeaterBook.fmPreset(null, "443.5", null, "FM", null, null))
        assertNull(RepeaterBook.fmPreset(null, "443.5", "448.5", "FM", "unknown", null))
    }
}
