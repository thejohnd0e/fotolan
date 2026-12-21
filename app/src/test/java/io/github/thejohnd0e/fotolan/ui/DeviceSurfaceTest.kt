package io.github.thejohnd0e.fotolan.ui

import android.content.res.Configuration
import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceSurfaceTest {

    @Test
    fun televisionModeWithNightFlagSelectsTv() {
        val uiMode = Configuration.UI_MODE_TYPE_TELEVISION or Configuration.UI_MODE_NIGHT_YES
        assertEquals(DeviceSurface.TV, selectSurface(uiMode))
    }

    @Test
    fun normalModeSelectsTouch() {
        assertEquals(DeviceSurface.TOUCH, selectSurface(Configuration.UI_MODE_TYPE_NORMAL))
    }
}
