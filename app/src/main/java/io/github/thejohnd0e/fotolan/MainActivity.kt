package io.github.thejohnd0e.fotolan

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import io.github.thejohnd0e.fotolan.ui.DeviceSurface
import io.github.thejohnd0e.fotolan.ui.selectSurface
import io.github.thejohnd0e.fotolan.ui.startInstall
import io.github.thejohnd0e.fotolan.ui.touch.TouchRoot
import io.github.thejohnd0e.fotolan.ui.tv.TvRoot
import io.github.thejohnd0e.fotolan.update.canInstallUpdates
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val updater get() = (application as FotoLanApplication).container.updater

    override fun onStart() {
        super.onStart()
        updater.onAppShown()
    }

    override fun onResume() {
        super.onResume()
        // Back from the setting that lets FotoLAN install apps: the update goes on by itself.
        lifecycleScope.launch {
            updater.resumeInstall(canInstallUpdates(this@MainActivity))?.let { startInstall(this@MainActivity, updater, it) }
        }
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
