package app.orchard.tv.ui.home

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeLayoutTest {
    @Test fun fiveColumnBaselineMatchesDesignCoordinates() {
        val tileW = restTileWidth(960.dp, 5)
        assertEquals(147.2f, tileW.value, 0.01f)
        val tileH = tileW * 9f / 16f
        assertEquals(82.8f, tileH.value, 0.01f)
        val top = singleRowTopY(540.dp, tileH)
        assertEquals(359.2f, top.value, 0.05f)
        assertEquals(456f, singleRowNameTop(540.dp).value, 0.01f)
        // Left edges of the five columns: 56 + n * (tileW + 28).
        val lefts = (0..4).map { 56f + it * (tileW.value + 28f) }
        assertEquals(listOf(56f, 231.2f, 406.4f, 581.6f, 756.8f), lefts.map { Math.round(it * 10) / 10f })
    }

    @Test fun fourAndSixColumnsKeepTheirGaps() {
        assertEquals(34.dp, gridGap(4))
        assertEquals(28.dp, gridGap(5))
        assertEquals(24.dp, gridGap(6))
        // The name row stays where the design puts it; the tile top is derived from its height.
        assertEquals(456f, singleRowNameTop(540.dp).value, 0.01f)
        val four = restTileWidth(960.dp, 4)
        val six = restTileWidth(960.dp, 6)
        assertEquals((960 - 112 - 34 * 3) / 4f, four.value, 0.01f)
        assertEquals((960 - 112 - 24 * 5) / 6f, six.value, 0.01f)
        val fourTop = singleRowTopY(540.dp, four * 9f / 16f)
        val sixTop = singleRowTopY(540.dp, six * 9f / 16f)
        assertEquals(456f - 14f, (fourTop + four * 9f / 16f).value, 0.05f)
        assertEquals(456f - 14f, (sixTop + six * 9f / 16f).value, 0.05f)
    }
}
