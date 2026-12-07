package com.sovereign.storyweaver

import com.sovereign.storyweaver.ui.DimmingOverlaySettings
import com.sovereign.storyweaver.ui.dimmingAlpha
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderDimmingTest {

    @Test
    fun `negative brightness dims proportionally`() {
        assertEquals(1f, dimmingAlpha(-100), 0.001f)
        assertEquals(0.5f, dimmingAlpha(-50), 0.001f)
        assertEquals(0.01f, dimmingAlpha(-1), 0.001f)
        assertEquals(0.25f, dimmingAlpha(-25), 0.001f)
    }

    @Test
    fun `zero or positive brightness does not dim`() {
        assertEquals(0f, dimmingAlpha(0), 0.001f)
        assertEquals(0f, dimmingAlpha(50), 0.001f)
        assertEquals(0f, dimmingAlpha(100), 0.001f)
    }

    @Test
    fun `out-of-range brightness clamps instead of producing an invalid alpha`() {
        assertEquals(1f, dimmingAlpha(-150), 0.001f)
        assertEquals(1f, dimmingAlpha(Int.MIN_VALUE), 0.001f)
        assertEquals(0f, dimmingAlpha(150), 0.001f)
    }

    @Test
    fun `overlay is active for dimming or a color, inactive otherwise`() {
        assertFalse(DimmingOverlaySettings().isActive)
        assertFalse(DimmingOverlaySettings(brightness = 50).isActive)
        assertTrue(DimmingOverlaySettings(brightness = -1).isActive)
        assertTrue(DimmingOverlaySettings(colorArgb = 0xFFFF0000L).isActive)
        assertTrue(DimmingOverlaySettings(brightness = -30, colorArgb = 0xFFFF0000L).isActive)
    }
}
