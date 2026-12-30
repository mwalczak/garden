package com.mwalczak.garden

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.mwalczak.garden.data.sharedPhotos
import com.mwalczak.garden.notices.Notifier
import com.mwalczak.garden.ui.GardenTheme
import com.mwalczak.garden.ui.OUTDOOR_SCALE
import com.mwalczak.garden.ui.Root
import com.mwalczak.garden.ui.outdoor
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val app get() = application as GardenApp

    /** In the garden mode everything is larger, also in sheets and dialogs, which take their size from the activity. */
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        outdoor = (base.applicationContext as GardenApp).session.outdoor
        if (!outdoor) return
        val now = base.resources.configuration
        applyOverrideConfiguration(
            Configuration().apply {
                // Left as it is.
                fontScale = 0f
                densityDpi = (now.densityDpi * OUTDOOR_SCALE).roundToInt()
                screenWidthDp = (now.screenWidthDp / OUTDOOR_SCALE).roundToInt()
                screenHeightDp = (now.screenHeightDp / OUTDOOR_SCALE).roundToInt()
                smallestScreenWidthDp = (now.smallestScreenWidthDp / OUTDOOR_SCALE).roundToInt()
            },
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val light = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, 0x66000000)
        enableEdgeToEdge(light, light)
        // Made anew, e.g. after turning the garden mode on, it has taken them already.
        if (savedInstanceState == null) take(intent)
        setContent { GardenTheme { Root(app) } }
        // Also while the app stays open, so an update shows up without leaving it.
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.STARTED) { app.updater.watch() } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        take(intent)
    }

    private fun take(intent: Intent) {
        intent.getStringExtra(Notifier.NOTICE)?.let { app.touched.value = it }
        val photos = sharedPhotos(intent, packageName)
        if (photos.isNotEmpty()) app.shared.value = photos
    }

    /** Others may have changed the garden in the meantime, and there may be a signal again. */
    override fun onStart() {
        super.onStart()
        app.sendWaiting()
        lifecycleScope.launch { app.gardens.refresh() }
    }
}
