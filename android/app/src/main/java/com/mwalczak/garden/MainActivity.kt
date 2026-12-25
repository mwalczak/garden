package com.mwalczak.garden

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.mwalczak.garden.ui.GardenTheme
import com.mwalczak.garden.ui.Root
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val app get() = application as GardenApp

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val light = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, 0x66000000)
        enableEdgeToEdge(light, light)
        setContent { GardenTheme { Root(app) } }
        // Also while the app stays open, so an update shows up without leaving it.
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.STARTED) { app.updater.watch() } }
    }

    /** Others may have changed the garden in the meantime, and there may be a signal again. */
    override fun onStart() {
        super.onStart()
        app.sendPhotos()
        lifecycleScope.launch { app.gardens.refresh() }
    }
}
