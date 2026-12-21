package io.github.thejohnd0e.fotolan.viewer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure sizing rules of the photo loader; decoding itself is covered by AndroidPhotoLoaderTest. */
class PhotoLoaderTest {
    private fun plan(w: Int, h: Int, tw: Int, th: Int, transposed: Boolean = false) =
        DecodePlanner.plan(w, h, transposed, tw, th, maxEdge = 4096, maxDecodePixels = 16L * 1024 * 1024)

    @Test
    fun samplesByLargestPowerOfTwoThatStaysAboveTheOutput() {
        // 6000x4000 into 1920x1080: fit is 1620x1080, so 1/2 (3000x2000) is fine, 1/4 (1500x1000) too small.
        assertEquals(DecodePlan(sampleSize = 2, boxWidth = 1620, boxHeight = 1080), plan(6000, 4000, 1920, 1080))
    }

    @Test
    fun transposedOrientationSwapsDimensions() {
        // A 4000x2000 sensor image rotated 90° is 2000x4000 on screen: fit into 1000x1000 is 500x1000,
        // and 1/4 subsampling yields exactly that.
        assertEquals(DecodePlan(sampleSize = 4, boxWidth = 500, boxHeight = 1000), plan(4000, 2000, 1000, 1000, transposed = true))
    }

    @Test
    fun neverUpscalesSmallImages() {
        assertEquals(DecodePlan(sampleSize = 1, boxWidth = 640, boxHeight = 480), plan(640, 480, 3840, 2160))
    }

    @Test
    fun outputEdgeIsCappedAt4096() {
        val p = plan(8000, 2000, 10_000, 10_000)
        assertEquals(4096, p.boxWidth)
        assertEquals(1024, p.boxHeight)
    }

    @Test
    fun hugeImagesStayWithinThePixelBudget() {
        val p = plan(40_000, 40_000, 4096, 4096)
        val sampledPixels = (40_000L / p.sampleSize) * (40_000L / p.sampleSize)
        assertTrue("sample ${p.sampleSize} gives $sampledPixels px", sampledPixels <= 16L * 1024 * 1024)
    }

    @Test
    fun fitWithinKeepsAspectAndNeverUpscales() {
        assertEquals(Size(500, 1000), DecodePlanner.fitWithin(1000, 2000, 500, 1000))
        assertEquals(Size(500, 250), DecodePlanner.fitWithin(2000, 1000, 500, 1000))
        assertEquals(Size(300, 200), DecodePlanner.fitWithin(300, 200, 500, 1000))
        assertEquals(Size(1, 1), DecodePlanner.fitWithin(10_000, 1, 1, 1))
    }

    @Test
    fun aThumbnailFillsItsCellWithoutHugePanoramas() {
        assertEquals(Size(480, 360), DecodePlanner.coverBox(4000, 3000, shortEdge = 360))
        assertEquals(Size(360, 480), DecodePlanner.coverBox(3000, 4000, shortEdge = 360))
        assertEquals("long side at most three times the cell", Size(1080, 216), DecodePlanner.coverBox(10_000, 2_000, shortEdge = 360))
        assertEquals("never enlarged", Size(200, 100), DecodePlanner.coverBox(200, 100, shortEdge = 360))
    }

    @Test
    fun aCameraPreviewLosesTheBarsAroundAnotherShape() {
        assertEquals("16:9 in 4:3", Size(160, 90), DecodePlanner.cropToShape(160, 120, 4000, 2250))
        assertEquals("a portrait in 4:3", Size(90, 120), DecodePlanner.cropToShape(160, 120, 3000, 4000))
        assertEquals("the same shape", Size(160, 120), DecodePlanner.cropToShape(160, 120, 4000, 3000))
        assertEquals("a pixel off is rounding", Size(160, 107), DecodePlanner.cropToShape(160, 107, 6000, 4000))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsEmptyViewport() {
        plan(100, 100, 0, 100)
    }
}
