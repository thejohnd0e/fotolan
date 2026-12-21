package io.github.thejohnd0e.fotolan

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.thejohnd0e.fotolan.ui.DeviceSurface
import io.github.thejohnd0e.fotolan.ui.selectSurface
import io.github.thejohnd0e.fotolan.ui.touch.TouchRoot
import io.github.thejohnd0e.fotolan.ui.tv.TvRoot

class MainActivity : ComponentActivity() {
    private val updater get() = (application as FotoLanApplication).container.updater

    override fun onStart() {
        super.onStart()
        updater.onAppShown()
    }

    override fun onStop() {
        updater.onAppHidden()
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val deps = (application as FotoLanApplication).container
        val surface = selectSurface(resources.configuration.uiMode)
        if (surface == DeviceSurface.TOUCH) enableEdgeToEdge()
        setContent {
            when (surface) {
                DeviceSurface.TOUCH -> TouchRoot(deps)
                DeviceSurface.TV -> TvRoot(deps, freshLaunch = savedInstanceState == null)
            }
        }
    }
}
