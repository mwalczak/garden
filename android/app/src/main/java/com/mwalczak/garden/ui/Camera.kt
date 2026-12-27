package com.mwalczak.garden.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.mwalczak.garden.data.Draft
import com.mwalczak.garden.data.Pictures
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.dayAndMonth
import com.mwalczak.garden.data.of
import java.time.LocalDate

/**
 * Takes a photo, or picks old ones from the gallery. For a plant photographed before, its last photo shows through the
 * picture, so the next one can be taken from the same spot and the years compare well.
 */
@Composable
fun CameraScreen(snapshot: Snapshot, allPhotos: List<ShownPhoto>, screen: Screen.Camera) {
    val (subject, about, forSighting) = screen
    val ui = LocalUi.current
    val context = LocalContext.current
    fun allowed() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    var granted by remember { mutableStateOf(allowed()) }
    var asked by rememberSaveable { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it; asked = true }
    LaunchedEffect(Unit) { if (!granted && !asked) ask.launch(Manifest.permission.CAMERA) }

    var working by remember { mutableStateOf(false) }
    fun done(drafts: List<Draft>) {
        // Left before the picture was ready.
        if (ui.nav.current != screen) return
        if (forSighting) {
            ui.taken = drafts.first()
            ui.nav.back()
        } else {
            ui.nav.replace(Screen.Save(drafts, subject, about, screen.note))
        }
    }
    fun read(picked: List<Uri>) {
        if (picked.isEmpty()) return
        working = true
        val drafts = ArrayList<Draft>()
        ui.act({ done(drafts) }) {
            try {
                for (uri in picked) runCatching { Pictures.draft(context, uri) }.onSuccess { drafts += it }
                check(drafts.isNotEmpty()) { "Nie udało się odczytać tych zdjęć." }
            } finally {
                working = false
            }
            val unread = picked.size - drafts.size
            if (unread > 0) ui.say("Nie udało się odczytać części zdjęć: $unread.")
        }
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(50), ::read)
    val one = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { read(listOfNotNull(it)) }

    // Symptoms are compared with how they looked before, not with a photo of the whole plant; labels and work aren't.
    val last = remember(allPhotos, subject, about) {
        subject?.let { allPhotos.of(it, about).lastOrNull() }?.takeIf { about?.productId == null && about?.taskId == null && about?.eventId == null }
    }
    var ghost by rememberSaveable { mutableFloatStateOf(0.35f) }
    val owner = LocalLifecycleOwner.current
    val controller = remember {
        LifecycleCameraController(context).apply {
            cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
            setEnabledUseCases(CameraController.IMAGE_CAPTURE)
            imageCaptureMode = ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY
        }
    }
    if (granted) {
        DisposableEffect(owner) {
            controller.bindToLifecycle(owner)
            onDispose { controller.unbind() }
        }
    }
    fun take() {
        val file = Pictures.newFile(context)
        working = true
        controller.takePicture(
            ImageCapture.OutputFileOptions.Builder(file).build(), ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(result: ImageCapture.OutputFileResults) {
                    var draft: Draft? = null
                    ui.act({ draft?.let { done(listOf(it)) } }) {
                        try {
                            draft = Pictures.draft(context, file.toUri(), LocalDate.now())
                        } finally {
                            file.delete()
                            working = false
                        }
                    }
                }

                override fun onError(e: ImageCaptureException) {
                    working = false
                    ui.say("Nie udało się zrobić zdjęcia. Spróbuj ponownie.")
                }
            },
        )
    }

    CompositionLocalProvider(LocalContentColor provides Color.White) {
        Column(Modifier.fillMaxSize().background(Color.Black).systemBarsPadding(), Arrangement.SpaceBetween) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(ui.nav::back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Wstecz") }
                val species = subject?.let { snapshot.species[it.speciesId] }
                Text(about?.let(snapshot::nameOf) ?: species?.let { "${it.emoji} ${it.name}" } ?: if (forSighting) "Zdjęcie zwierzęcia" else "Zdjęcie rośliny", style = MaterialTheme.typography.titleMedium)
            }
            // The same shape as the photo, so what shows is what is taken.
            Box(Modifier.weight(1f, fill = false).align(Alignment.CenterHorizontally).aspectRatio(3 / 4f).clip(MaterialTheme.shapes.medium)) {
                if (granted) {
                    AndroidView(
                        { PreviewView(it).apply { this.controller = controller; implementationMode = PreviewView.ImplementationMode.COMPATIBLE } },
                        Modifier.fillMaxSize(),
                    )
                    if (last != null && ghost > 0f) PhotoImage(last, Modifier.fillMaxSize().alpha(ghost), small = false, description = null)
                } else if (asked) {
                    Column(Modifier.align(Alignment.Center).padding(24.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
                        Text("Aplikacja nie ma dostępu do aparatu. Możesz go włączyć w ustawieniach albo wybrać zdjęcie z galerii.", textAlign = TextAlign.Center)
                        Button({ context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())) }) { Text("Ustawienia") }
                    }
                }
                if (working) CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (granted && last != null) {
                    Text("Ustaw kadr jak ${last.photo.takenOn.dayAndMonth()} ${last.photo.takenOn.year}", style = MaterialTheme.typography.bodyMedium)
                    Slider(
                        ghost, { ghost = it }, Modifier.semantics { contentDescription = "Widoczność poprzedniego zdjęcia" }, valueRange = 0f..0.7f,
                        colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = Color.White.copy(alpha = 0.3f)),
                    )
                }
                Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    IconButton(
                        { (if (forSighting) one else gallery).launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        Modifier.size(56.dp).background(Color.White.copy(alpha = 0.15f), CircleShape), enabled = !working,
                    ) { Icon(Icons.Rounded.PhotoLibrary, "Dodaj z galerii") }
                    Box(
                        Modifier.size(76.dp).border(4.dp, Color.White, CircleShape).padding(8.dp).clip(CircleShape)
                            .background(if (granted && !working) Color.White else Color.Gray)
                            .clickable(granted && !working, "Zrób zdjęcie") { take() }.semantics { contentDescription = "Zrób zdjęcie" },
                    )
                    Box(Modifier.size(56.dp))
                }
            }
        }
        Box(Modifier.fillMaxSize().systemBarsPadding(), Alignment.TopCenter) { SnackbarHost(ui.snackbar) }
    }
}
