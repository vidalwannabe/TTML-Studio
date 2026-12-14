package com.vidal.ttmldownloader.ui.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PreviewLayoutTest {
    private fun positions(vararg sizes: Int) = wrapPreviewPills(300, 120, 4, sizes.size) { sizes[it] }

    @Test fun noPillsRequiresNoRow() {
        assertTrue(positions().isEmpty())
    }

    @Test fun exactFitKeepsBothPillsBesideCover() {
        assertEquals(listOf(PillPosition(120, 0), PillPosition(224, 0)), positions(100, 76))
    }

    @Test fun onePixelOverflowContinuesAtTitleMargin() {
        assertEquals(
            listOf(PillPosition(120, 0), PillPosition(120, 1), PillPosition(201, 1), PillPosition(120, 2)),
            positions(100, 77, 99, 16),
        )
    }

    @Test fun fullWidthFormatKeepsNextRowAligned() {
        assertEquals(listOf(PillPosition(120, 0), PillPosition(120, 1)), positions(180, 110))
    }

    @Test fun narrowAndWideHeadersNeverOverlapOrLoseAPill() {
        for (width in 100..900) {
            val sizes = listOf(28, 220, 60, 28, 106).map { it.coerceAtMost(width - width / 3) }
            val places = wrapPreviewPills(width, width / 3, 4, sizes.size) { sizes[it] }
            assertEquals(sizes.size, places.size)
            places.forEachIndexed { i, pos ->
                assertTrue(pos.x >= width / 3)
                assertTrue(pos.x + sizes[i] <= width)
                if (i > 0) {
                    val prev = places[i - 1]
                    if (pos.row == prev.row) assertTrue(pos.x >= prev.x + sizes[i - 1] + 4)
                    else {
                        assertEquals(prev.row + 1, pos.row)
                        assertEquals(width / 3, pos.x)
                    }
                }
            }
        }
    }
}
