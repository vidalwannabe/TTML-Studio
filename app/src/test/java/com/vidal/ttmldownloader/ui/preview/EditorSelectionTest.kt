package com.vidal.ttmldownloader.ui.preview

import com.vidal.ttmldownloader.lyrics.LyricsTimeline
import org.junit.Assert.*
import org.junit.Test

class EditorSelectionTest {
    private val models = LyricsTimeline.fromLrc("[00:01.00]A\n[bg: a]\n[00:02.00]\n[00:03.00]B\n[00:04.00]C")
        .map(LineModel::of)
    private val order = EditorSelection(models)
    private val a = LineTarget(0)
    private val bg = LineTarget(0, true)
    private val b = LineTarget(2)
    private val c = LineTarget(3)

    @Test fun reverseCrossesAnchorAndRestoresPreviousSelection() {
        assertEquals(-1, order.position(LineTarget(1)))
        val drag = order.Drag(setOf(c), order.position(bg))
        assertEquals(setOf(bg, b, c), drag.move(order.position(c)).finish())
        assertEquals(setOf(a, bg, c), drag.move(order.position(a)).finish())
        assertEquals(setOf(bg, c), drag.finish())
    }

    @Test fun subtractDoesNotTouchOutsideTargets() {
        val all = setOf(a, bg, b, c)
        val drag = order.Drag(all, order.position(b)).move(order.position(bg))
        assertEquals(setOf(a, c), drag.finish())
        assertTrue(a in drag)
        assertFalse(bg in drag)
        assertEquals(all, setOf(a, bg, b, c))
    }

    @Test fun speedIsSymmetricBoundedAndIndependentOfRefreshRate() {
        assertEquals(0f, edgeSpeed(30f, 100f))
        assertEquals(0f, edgeSpeed(100f, 100f))
        assertEquals(-edgeSpeed(-20f, 100f), edgeSpeed(120f, 100f))
        assertTrue(edgeSpeed(120f, 100f) < edgeSpeed(160f, 100f))
        assertEquals(640f, edgeSpeed(2000f, 100f))
        for (hz in listOf(60, 90, 120)) {
            val travel = (1..hz).sumOf { edgeSpeed(150f, 100f).toDouble() / hz }
            assertEquals(400.0, travel, 0.01)
        }
    }
}
