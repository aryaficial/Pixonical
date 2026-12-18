package com.mediastudio.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UiRulesTest {
    @Test fun cameraShotsAreRecognised() {
        assertTrue(DigicamNames.isShot("Pixonical_20261204_153000_ccd"))
        assertTrue(DigicamNames.isShot("Pixonical_20261204_153000_ccd (1)"))
        assertFalse(DigicamNames.isShot("Pixonical_poster"))
        assertFalse(DigicamNames.isShot("holiday"))
    }

    @Test fun cropBoxStaysInsideThePicture() {
        val box = floatArrayOf(0.1f, 0.1f, 0.9f, 0.9f)
        assertEquals(0, CropDrag.handle(box, 0.12f, 0.08f, 0.05f, 0.05f))
        assertEquals(3, CropDrag.handle(box, 0.9f, 0.9f, 0.05f, 0.05f))
        assertEquals(CropDrag.MOVE, CropDrag.handle(box, 0.5f, 0.5f, 0.05f, 0.05f))
        val moved = CropDrag.apply(box, CropDrag.MOVE, 1f, -1f)
        assertEquals(1f, moved[2], 1e-4f)
        assertEquals(0f, moved[1], 1e-4f)
        assertEquals(0.8f, moved[2] - moved[0], 1e-4f)
        val squeezed = CropDrag.apply(box, 0, 2f, 2f)
        assertEquals(0.05f, squeezed[2] - squeezed[0], 1e-4f)
        assertEquals(0.05f, squeezed[3] - squeezed[1], 1e-4f)
    }

    @Test fun panelDragMovesOneStepOrTwo() {
        assertEquals(PanelSnap.NORMAL, PanelSnap.target(PanelSnap.NORMAL, 10f))
        assertEquals(PanelSnap.EXPANDED, PanelSnap.target(PanelSnap.NORMAL, -60f))
        assertEquals(PanelSnap.EXPANDED, PanelSnap.target(PanelSnap.COLLAPSED, -200f))
        assertEquals(PanelSnap.COLLAPSED, PanelSnap.target(PanelSnap.NORMAL, 60f))
        assertEquals(PanelSnap.COLLAPSED, PanelSnap.target(PanelSnap.EXPANDED, 250f))
        assertEquals(PanelSnap.DISMISS, PanelSnap.target(PanelSnap.COLLAPSED, 60f))
    }
}
