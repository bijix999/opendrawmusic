package com.opendrawmusic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SelectorNavigationTest {

    @Test
    fun `stepBackInstrumentPicker steps back from subcategory to root without dismissing`() {
        val (nextCategory, shouldDismiss) = stepBackInstrumentPicker("Piano")
        assertNull(nextCategory)
        assertFalse(shouldDismiss)
    }

    @Test
    fun `stepBackInstrumentPicker dismisses panel when already at root`() {
        val (nextCategory, shouldDismiss) = stepBackInstrumentPicker(null)
        assertNull(nextCategory)
        assertTrue(shouldDismiss)
    }

    @Test
    fun `stepBackInstrumentPicker handles blank category string safely`() {
        val (nextCategory, shouldDismiss) = stepBackInstrumentPicker("Guitar")
        assertEquals(null, nextCategory)
        assertFalse(shouldDismiss)
    }
}
