package com.sovereign.storyweaver

import com.sovereign.storyweaver.ui.TapAction
import com.sovereign.storyweaver.ui.TapInvertMode
import com.sovereign.storyweaver.ui.TapNavigationMode
import com.sovereign.storyweaver.ui.TapRegionKind
import com.sovereign.storyweaver.ui.TapZoneMap
import com.sovereign.storyweaver.ui.TapZoneSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TapZoneMapTest {

    private fun settings(mode: TapNavigationMode, invert: TapInvertMode = TapInvertMode.NONE) =
        TapZoneSettings(mode, invert)

    @Test
    fun `default mode is a 3x3 grid with menu in the centre`() {
        val regions = TapZoneMap.regionsFor(TapNavigationMode.DEFAULT, TapInvertMode.NONE)
        assertEquals(5, regions.size)
        assertEquals(TapAction.MENU, TapZoneMap.actionAt(settings(TapNavigationMode.DEFAULT), false, 0.5f, 0.5f))
        assertEquals(TapAction.BACKWARD, TapZoneMap.actionAt(settings(TapNavigationMode.DEFAULT), false, 0.5f, 0.1f))
        assertEquals(TapAction.BACKWARD, TapZoneMap.actionAt(settings(TapNavigationMode.DEFAULT), false, 0.1f, 0.5f))
        assertEquals(TapAction.FORWARD, TapZoneMap.actionAt(settings(TapNavigationMode.DEFAULT), false, 0.9f, 0.5f))
        assertEquals(TapAction.FORWARD, TapZoneMap.actionAt(settings(TapNavigationMode.DEFAULT), false, 0.5f, 0.9f))
    }

    @Test
    fun `l-shaped mode has no menu region so gaps fall through to menu`() {
        val regions = TapZoneMap.regionsFor(TapNavigationMode.L_SHAPED, TapInvertMode.NONE)
        assertEquals(4, regions.size)
        assertEquals(TapAction.BACKWARD, TapZoneMap.actionAt(settings(TapNavigationMode.L_SHAPED), false, 0.1f, 0.5f))
        assertEquals(TapAction.FORWARD, TapZoneMap.actionAt(settings(TapNavigationMode.L_SHAPED), false, 0.9f, 0.5f))
        // Centre (0.5, 0.5) is covered by no L-shaped region -> MENU fallback.
        assertEquals(TapAction.MENU, TapZoneMap.actionAt(settings(TapNavigationMode.L_SHAPED), false, 0.5f, 0.5f))
    }

    @Test
    fun `kindlish mode splits the lower two thirds into prev and next`() {
        assertEquals(TapAction.FORWARD, TapZoneMap.actionAt(settings(TapNavigationMode.KINDLISH), false, 0.8f, 0.8f))
        assertEquals(TapAction.BACKWARD, TapZoneMap.actionAt(settings(TapNavigationMode.KINDLISH), false, 0.1f, 0.8f))
        // Top strip is uncovered -> MENU.
        assertEquals(TapAction.MENU, TapZoneMap.actionAt(settings(TapNavigationMode.KINDLISH), false, 0.5f, 0.1f))
    }

    @Test
    fun `edge mode turns on the left and right edges and back in the bottom centre`() {
        assertEquals(TapAction.FORWARD, TapZoneMap.actionAt(settings(TapNavigationMode.EDGE), false, 0.1f, 0.5f))
        assertEquals(TapAction.FORWARD, TapZoneMap.actionAt(settings(TapNavigationMode.EDGE), false, 0.9f, 0.5f))
        assertEquals(TapAction.BACKWARD, TapZoneMap.actionAt(settings(TapNavigationMode.EDGE), false, 0.5f, 0.9f))
        assertEquals(TapAction.MENU, TapZoneMap.actionAt(settings(TapNavigationMode.EDGE), false, 0.5f, 0.5f))
    }

    @Test
    fun `right-and-left mode flips left and right for RTL books`() {
        val s = settings(TapNavigationMode.RIGHT_AND_LEFT)
        assertEquals(TapAction.BACKWARD, TapZoneMap.actionAt(s, false, 0.1f, 0.5f))
        assertEquals(TapAction.FORWARD, TapZoneMap.actionAt(s, false, 0.9f, 0.5f))
        assertEquals(TapAction.FORWARD, TapZoneMap.actionAt(s, true, 0.1f, 0.5f))
        assertEquals(TapAction.BACKWARD, TapZoneMap.actionAt(s, true, 0.9f, 0.5f))
        assertEquals(TapAction.MENU, TapZoneMap.actionAt(s, false, 0.5f, 0.5f))
    }

    @Test
    fun `disabled mode always resolves to menu`() {
        val s = settings(TapNavigationMode.DISABLED)
        assertTrue(TapZoneMap.regionsFor(TapNavigationMode.DISABLED, TapInvertMode.NONE).isEmpty())
        assertEquals(TapAction.MENU, TapZoneMap.actionAt(s, false, 0.1f, 0.1f))
        assertEquals(TapAction.MENU, TapZoneMap.actionAt(s, false, 0.9f, 0.9f))
    }

    @Test
    fun `horizontal inversion mirrors left and right regions`() {
        val normal = TapZoneMap.regionsFor(TapNavigationMode.RIGHT_AND_LEFT, TapInvertMode.NONE)
        val inverted = TapZoneMap.regionsFor(TapNavigationMode.RIGHT_AND_LEFT, TapInvertMode.HORIZONTAL)
        val normalLeft = normal.first { it.kind == TapRegionKind.LEFT }
        val invertedLeft = inverted.first { it.kind == TapRegionKind.LEFT }
        assertEquals(1f - normalLeft.right, invertedLeft.left, 0.001f)
        assertEquals(1f - normalLeft.left, invertedLeft.right, 0.001f)
        // And the resolved action at the same screen point swaps sides.
        val s = settings(TapNavigationMode.RIGHT_AND_LEFT, TapInvertMode.HORIZONTAL)
        assertEquals(TapAction.FORWARD, TapZoneMap.actionAt(s, false, 0.1f, 0.5f))
    }

    @Test
    fun `vertical inversion mirrors top and bottom regions`() {
        val s = settings(TapNavigationMode.DEFAULT, TapInvertMode.VERTICAL)
        assertEquals(TapAction.FORWARD, TapZoneMap.actionAt(s, false, 0.5f, 0.1f))
        assertEquals(TapAction.BACKWARD, TapZoneMap.actionAt(s, false, 0.5f, 0.9f))
    }

    @Test
    fun `both inversion mirrors both axes`() {
        val s = settings(TapNavigationMode.DEFAULT, TapInvertMode.BOTH)
        assertEquals(TapAction.FORWARD, TapZoneMap.actionAt(s, false, 0.1f, 0.1f))
        assertEquals(TapAction.BACKWARD, TapZoneMap.actionAt(s, false, 0.9f, 0.9f))
    }

    @Test
    fun `navigation mode round-trips through its stored value`() {
        for (mode in TapNavigationMode.entries) {
            assertEquals(mode, TapNavigationMode.fromValue(mode.value))
        }
        assertEquals(TapNavigationMode.DEFAULT, TapNavigationMode.fromValue(99))
    }

    @Test
    fun `debug colors match Mihon NavigationRegion colors`() {
        assertEquals(0xCC95818DL, TapRegionKind.MENU.debugColorArgb)
        assertEquals(0xCCFF7733L, TapRegionKind.PREV.debugColorArgb)
        assertEquals(0xCC84E296L, TapRegionKind.NEXT.debugColorArgb)
        assertEquals(0xCC7D1128L, TapRegionKind.LEFT.debugColorArgb)
        assertEquals(0xCCA6CFD5L, TapRegionKind.RIGHT.debugColorArgb)
    }

    @Test
    fun `tap outside every region falls through to menu`() {
        // Kindlish leaves the whole top strip uncovered.
        assertEquals(TapAction.MENU, TapZoneMap.actionAt(settings(TapNavigationMode.KINDLISH), false, 0.0f, 0.0f))
    }
}
