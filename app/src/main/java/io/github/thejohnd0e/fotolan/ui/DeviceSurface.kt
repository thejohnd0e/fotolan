package io.github.thejohnd0e.fotolan.ui

import android.content.res.Configuration

/** Which top-level interface the single APK presents. */
enum class DeviceSurface { TOUCH, TV }

/** Picks the interface from [Configuration.uiMode]; only the type bits matter, night mode is ignored. */
fun selectSurface(uiMode: Int): DeviceSurface =
    when (uiMode and Configuration.UI_MODE_TYPE_MASK) {
        Configuration.UI_MODE_TYPE_TELEVISION -> DeviceSurface.TV
        else -> DeviceSurface.TOUCH
    }
