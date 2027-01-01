package com.mwalczak.garden

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.os.Looper
import android.view.MotionEvent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteractionCollection
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasAnySibling
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.core.view.drawToBitmap
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.Lifecycle
import androidx.work.Configuration
import coil3.imageDecoderEnabled
import coil3.request.crossfade
import com.mwalczak.garden.data.Bed
import com.mwalczak.garden.data.Candidate
import com.mwalczak.garden.data.Change
import com.mwalczak.garden.data.Crop
import com.mwalczak.garden.data.CropSize
import com.mwalczak.garden.data.DocumentKind
import com.mwalczak.garden.data.Documents
import com.mwalczak.garden.data.Draft
import com.mwalczak.garden.data.Equipment
import com.mwalczak.garden.data.EquipmentCategory
import com.mwalczak.garden.data.GardenEvent
import com.mwalczak.garden.data.GardenStore
import com.mwalczak.garden.data.GardenSummary
import com.mwalczak.garden.data.GrowAgain
import com.mwalczak.garden.data.Harvest
import com.mwalczak.garden.data.HomeDevices
import com.mwalczak.garden.data.Icon
import com.mwalczak.garden.data.IconCatalogue
import com.mwalczak.garden.data.IconStore
import com.mwalczak.garden.data.ImportState
import com.mwalczak.garden.data.LinePoint
import com.mwalczak.garden.data.Location
import com.mwalczak.garden.data.Marked
import com.mwalczak.garden.data.MonthWork
import com.mwalczak.garden.data.MonthWorks
import com.mwalczak.garden.data.MoonPhase
import com.mwalczak.garden.data.PendingPhoto
import com.mwalczak.garden.data.Photo
import com.mwalczak.garden.data.PhotoFilter
import com.mwalczak.garden.data.PictureLetter
import com.mwalczak.garden.data.PlanContent
import com.mwalczak.garden.data.PlanVersion
import com.mwalczak.garden.data.PlanView
import com.mwalczak.garden.data.Plant
import com.mwalczak.garden.data.PlantCount
import com.mwalczak.garden.data.PlantKind
import com.mwalczak.garden.data.Purchase
import com.mwalczak.garden.data.PurchaseCategory
import com.mwalczak.garden.data.SavedPlan
import com.mwalczak.garden.data.SeedPacket
import com.mwalczak.garden.data.SeedStock
import com.mwalczak.garden.data.Session
import com.mwalczak.garden.data.Species
import com.mwalczak.garden.data.Stage
import com.mwalczak.garden.data.StartLayout
import com.mwalczak.garden.data.StartPart
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.Tag
import com.mwalczak.garden.data.Task
import com.mwalczak.garden.data.TaskKind
import com.mwalczak.garden.data.TrashItem
import com.mwalczak.garden.data.TrashKind
import com.mwalczak.garden.data.User
import com.mwalczak.garden.data.Utilities
import com.mwalczak.garden.data.UtilityChanges
import com.mwalczak.garden.data.UtilityKind
import com.mwalczak.garden.data.UtilityPoint
import com.mwalczak.garden.data.WaterCircuit
import com.mwalczak.garden.data.WaterLine
import com.mwalczak.garden.data.WaterLineKind
import com.mwalczak.garden.data.YearlyDate
import com.mwalczak.garden.data.at
import com.mwalczak.garden.data.body
import com.mwalczak.garden.data.costs
import com.mwalczak.garden.data.full
import com.mwalczak.garden.data.json
import com.mwalczak.garden.data.long
import com.mwalczak.garden.data.money
import com.mwalczak.garden.data.season
import com.mwalczak.garden.data.seasonYear
import com.mwalczak.garden.data.sharedPhotos
import com.mwalczak.garden.data.short
import com.mwalczak.garden.data.shownPhotos
import com.mwalczak.garden.data.skyOf
import com.mwalczak.garden.data.sum
import com.mwalczak.garden.data.title
import com.mwalczak.garden.data.withYear
import com.mwalczak.garden.data.withoutReminders
import com.mwalczak.garden.data.withoutSky
import com.mwalczak.garden.notices.Choice
import com.mwalczak.garden.notices.Mode
import com.mwalczak.garden.notices.NoticeKind
import com.mwalczak.garden.notices.Repeat
import com.mwalczak.garden.ui.CalendarView
import com.mwalczak.garden.ui.CompareScreen
import com.mwalczak.garden.ui.DayButton
import com.mwalczak.garden.ui.GardenTheme
import com.mwalczak.garden.ui.GrowthScreen
import com.mwalczak.garden.ui.LocalUi
import com.mwalczak.garden.ui.Nav
import com.mwalczak.garden.ui.PlanCamera
import com.mwalczak.garden.ui.PlanCanvas
import com.mwalczak.garden.ui.SaveScreen
import com.mwalczak.garden.ui.Screen
import com.mwalczak.garden.ui.Ui
import com.mwalczak.garden.ui.ViewerScreen
import com.mwalczak.garden.ui.outdoor
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Duration
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.concurrent.CopyOnWriteArrayList
import java.util.zip.ZipFile
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

/** Answers like the API, from the sample garden. */
object FakeServer : Dispatcher() {
    val requests = CopyOnWriteArrayList<String>()
    val bodies = CopyOnWriteArrayList<String>()
    /** What PATCH and PUT requests asked for. */
    val changes = CopyOnWriteArrayList<String>()
    var photos = SAMPLE.photos
    @Volatile var garden = SAMPLE.garden
    @Volatile var latestBuild = 1
    @Volatile var trash = TRASH
    @Volatile var equipment = SAMPLE.equipment
    @Volatile var utilities = Utilities()
    @Volatile var months = SAMPLE.months
    @Volatile var beds = SAMPLE.beds
    @Volatile var tasks = SAMPLE.tasks
    @Volatile var seeds = emptyList<SeedPacket>()
    @Volatile var harvests = emptyList<Harvest>()
    @Volatile var purchases = emptyList<Purchase>()

    /** Something of each, as a gardener would have. */
    fun keep() {
        val today = LocalDate.now()
        seeds = listOf(
            SeedPacket("s1", "tomato-s", "Malinowy Ożarowski", expiresOn = today.plusYears(2), photos = listOf(Photo("s1-front", takenOn = today, notes = "Przód opakowania", seedId = "s1"))),
            SeedPacket("s2", "lavender-s", stock = SeedStock.Low, own = true, notes = "Zebrane przy tarasie."), SeedPacket("s3", "tomato-s", "Koralik", SeedStock.Opened, expiresOn = today.minusDays(40)),
        )
        harvests = listOf(
            Harvest("h2", "tomato-s", "tomato", "Koralik", harvestedOn = today.minusDays(4), taste = 5, cropSize = CropSize.Abundant, growAgain = GrowAgain.Yes, weightKg = 1.5, notes = "Słodkie, prosto z krzaka."),
            Harvest("h1", "tomato-s", "tomato", "Koralik", harvestedOn = today.minusDays(100), taste = 3, cropSize = CropSize.Small, growAgain = GrowAgain.Maybe),
            Harvest("h3", "apple-s", "apple", harvestedOn = today.minusDays(20), pieces = 40),
        )
        purchases = listOf(
            Purchase("x1", "Ziemia do pomidorów", today, 45.5, PurchaseCategory.Soil, "tomato-s", photos = listOf(Photo("x1-receipt", takenOn = today, expenseId = "x1"))),
            Purchase("x2", "Nasiona sałaty", today.withDayOfYear(1), 6.0, PurchaseCategory.Plants),
        )
    }
    @Volatile var icons = IconCatalogue("1")
    /** Whether pictures of icons can be fetched. */
    @Volatile var drawing = true
    private val TRASH get() = listOf(
        TrashItem("t-rose", TrashKind.Plant, "Róża", "🌹", "Przed domem", notes = "Od babci.", deletedAt = LocalDate.now(), goneAt = LocalDate.now().plusDays(30)),
        TrashItem("p2", TrashKind.Photo, "Jabłoń", "🍎", takenOn = LocalDate.of(2025, 6, 1), deletedAt = LocalDate.now().minusDays(3), goneAt = LocalDate.now().plusDays(27)),
    )
    private val VERSIONS = LocalDate.now().let { listOf(PlanVersion("v2", it, automatic = true, plants = 5), PlanVersion("v1", it.minusYears(1), "Przed sadzeniem", plants = 4)) }
    /** Without some lavender, with a tomato elsewhere and a smaller section. */
    private val OLD_PLAN = PlanContent(
        SAMPLE.garden.areas, listOf(SAMPLE.garden.sections[0].let { s -> s.copy(places = s.places.map { it.copy(cells = it.cells.drop(4)) }) }),
        SAMPLE.garden.plants.filter { it.id != "l3" }.map { if (it.id == "apple") it.copy(x = 7.0) else it } + Plant("old", "front", "rose-s", 15.0, 3.0, 2.0), SAMPLE.garden.species,
    )
    val url: String by lazy { MockWebServer().also { it.dispatcher = this; it.start() }.url("/").toString().removeSuffix("/") }

    /** A leaf with a flower, in colours that depend on the hash. */
    private fun iconOf(hash: String): ByteArray {
        val bitmap = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2F7D43.toInt() }
        canvas.drawOval(20f, 90f, 172f, 180f, paint)
        paint.color = Color.HSVToColor(floatArrayOf(hash.hashCode().mod(360).toFloat(), 0.8f, 0.9f))
        canvas.drawCircle(96f, 70f, 58f, paint)
        return java.io.ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    val drawings by lazy { listOf("c1", "j1", "k1", "k2", "l1", "p1", "p2", "new").associateWith(::iconOf) }

    fun resetTrash() {
        trash = TRASH
    }

    private fun Utilities.after(changes: UtilityChanges): Utilities {
        val left = changes.delete.fold(this) { all, id -> all.without(id) }
        return changes.lines.fold(changes.points.fold(changes.circuits.fold(left) { all, one -> all.with(one) }) { all, one -> all.with(one) }) { all, one -> all.with(one) }
    }

    private fun answer(body: String, code: Int = 200) =
        MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build()

    override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.url.encodedPath
        // As on GitHub, which gets no token of ours.
        if (path.startsWith("/news/")) return answer("""[{"id":1,"date":"2026-01-01","title":"Dawno","items":["a"]},{"id":9001,"date":"${LocalDate.now()}","title":"Widok z lotu ptaka","items":["Plan można obejrzeć z góry.","Ikony są większe."]}]""")
        if (path == "/latest") {
            assertNull(request.headers["Authorization"])
            return answer("""{"tag_name":"build-$latestBuild","assets":[{"name":"garden.apk","browser_download_url":"$url/garden.apk","size":9}]}""")
        }
        if (offline) return MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build()
        requests += "${request.method} $path"
        if ((request.method == "POST" || "/beds/" in path) && !path.endsWith("/photos")) bodies += request.body?.utf8().orEmpty()
        if (request.method in setOf("PATCH", "PUT")) changes += request.body?.utf8().orEmpty()
        assertEquals("Bearer t", request.headers["Authorization"])
        return when {
            path == "/v1/gardens" -> answer(json.encodeToString(listOf(GardenSummary("g1", SAMPLE.garden.name, "owner", plants = 5))))
            path == "/v1/gardens/g1" && request.method == "PATCH" -> answer("", 204)
            path == "/v1/gardens/g1/export" -> answer("""{"exported_at":"2026-12-27T10:00:00Z","files":[{"name":"rosliny.csv","content":"Róża;żółta"}],"pictures":[{"name":"zdjecia/a.jpg","path":"/v1/copied/a"},{"name":"zdjecia/b.jpg","path":"/v1/copied/b"},{"name":"zdjecia/c.jpg","path":"/v1/copied/c"}]}""")
            path == "/v1/copied/a" -> answer("a")
            path == "/v1/copied/b" -> answer("", 404)
            path == "/v1/copied/c" -> if (copyFails) answer("", 502) else answer("c")
            path == "/v1/places" -> answer("""[{"name":"Piaseczno","region":"Województwo mazowieckie, Powiat piaseczyński","country":"Polska","latitude":52.08,"longitude":21.02,"time_zone":"Europe/Warsaw"},{"name":"Reykjavík","country":"Islandia","latitude":64.14,"longitude":-21.9,"time_zone":"Atlantic/Reykjavik"}]""")
            path == "/v1/gardens/g1" -> answer(json.encodeToString(garden))
            path.endsWith("/areas/front/sections") || path.endsWith("/photos/batch") -> answer("", 204)
            path.endsWith("/sections") -> answer(request.body!!.utf8(), 201)
            "/sections/" in path -> if (request.method == "DELETE") answer("", 204) else answer(json.encodeToString(SAMPLE.garden.sections[1].copy(name = "Rabata", places = emptyList())))
            path.endsWith("/tasks") && request.method == "POST" -> answer(request.body!!.utf8().replaceFirst("{", """{"id":"new-task","""), 201)
            path.endsWith("/tasks") -> answer(json.encodeToString(tasks))
            "/photos/" in path && request.method == "PATCH" -> if ("harvest_id" in changes.last()) {
                val harvest = json.parseToJsonElement(changes.last()).jsonObject["harvest_id"]?.jsonPrimitive?.contentOrNull
                photos = photos.map { if (it.id == path.substringAfterLast('/')) it.copy(harvestId = harvest) else it }
                answer(json.encodeToString(photos.first { it.id == path.substringAfterLast('/') }))
            } else answer(json.encodeToString(photos.first { it.id in path }.copy(speciesId = "", plantId = null)))
            "/tasks/" in path && request.method == "PATCH" -> answer(json.encodeToString(SAMPLE.tasks.first { it.id in path }.copy(notes = "Kompost")))
            path.endsWith("/events") -> if (request.method == "POST") answer(request.body!!.utf8(), 201) else answer(json.encodeToString(SAMPLE.events))
            "/events/" in path -> if (request.method == "DELETE") answer("", 204) else answer(json.encodeToString(SAMPLE.events.first().copy(name = "Przymrozek")))
            path.endsWith("/beds") -> if (request.method == "POST") answer(request.body!!.utf8(), 201) else answer(json.encodeToString(beds))
            path.endsWith("/crops") -> answer(request.body!!.utf8().replaceFirst("{", """{"bed_id":"b1","""), 201)
            "/beds/" in path -> answer(json.encodeToString(SAMPLE.beds[1].copy(place = Bed.Place(4.0, 3.0, 1.2, 2.0))))
            "/crops/" in path -> if (request.method == "DELETE") answer("", 204) else answer(request.body!!.utf8().replaceFirst("{", """{"bed_id":"b1","id":"${path.substringAfterLast('/')}","""))
            "/yearly-dates" in path -> if (request.method == "DELETE") answer("", 204) else answer(request.body!!.utf8().replaceFirst("{", """{"id":"${if (request.method == "POST") "d2" else "d1"}","""))
            path.endsWith("/season-notes") -> if (request.method == "POST") answer(request.body!!.utf8(), 201) else answer(json.encodeToString(SAMPLE.seasonNotes))
            "/season-notes/" in path -> if (request.method == "DELETE") answer("", 204) else answer(json.encodeToString(SAMPLE.seasonNotes.first().copy(text = if ("pinned\":true" in request.body!!.utf8()) SAMPLE.seasonNotes.first().text else "Siać w marcu", pinned = "pinned\":true" in request.body!!.utf8())))
            path.endsWith("/weather/forecast") -> if (weatherGone) answer("", 502) else answer("""{"source":"Open-Meteo.com","forecast":{"now":{"temperature":-1.4,"conditions":"snow"},"days":[{"day":"${LocalDate.now()}","temp_min":-4.6,"temp_max":1.2,"precipitation":3.4,"precipitation_chance":80,"conditions":"snow","wind":18.4,"gusts":41},{"day":"${LocalDate.now().plusDays(1)}","temp_min":0.4,"temp_max":3.6,"precipitation":0,"precipitation_chance":5,"conditions":"clear"}]}}""")
            path.endsWith("/weather") -> {
                val from = LocalDate.parse(request.url.queryParameter("from"))
                answer("""{"source":"Open-Meteo.com","days":[{"day":"$from","temp_min":-3.2,"temp_max":4.0,"precipitation":2.4,"snow_depth":12},{"day":"${from.plusDays(1)}","temp_min":null,"temp_max":null,"precipitation":0.0,"snow_depth":null}]}""")
            }
            path.endsWith("/weather/years") -> {
                val from = LocalDate.parse(request.url.queryParameter("from"))
                val years = List(request.url.queryParameter("years")!!.toInt()) { """{"from":"${from.minusYears(it.toLong())}","to":"${from.minusYears(it.toLong()).plusDays(if (it == 0) 9 else 30)}","temp_min":-12.3,"temp_max":9.1,"temp_mean":0.4,"precipitation":${if (it == 2) "null" else "31.5"},"frost_days":14,"snow_days":0}""" }
                answer("""{"source":"Open-Meteo.com","periods":$years}""")
            }
            path.endsWith("/seeds") && request.method == "GET" -> answer(json.encodeToString(seeds))
            path.endsWith("/harvests") && request.method == "GET" -> answer(json.encodeToString(harvests))
            path.endsWith("/expenses") && request.method == "GET" -> answer(json.encodeToString(purchases))
            path.endsWith("/seeds") -> {
                seeds = seeds + json.decodeFromString<SeedPacket>(bodies.last().replaceFirst("{", """{"id":"s9","""))
                answer("""{"id":"s9"}""", 201)
            }
            path.endsWith("/harvests") -> {
                val sent = JsonObject(json.parseToJsonElement(bodies.last()).jsonObject.let { all -> if ("species_id" in all) all else all + ("species_id" to kotlinx.serialization.json.JsonPrimitive(garden.plants.first { it.id == all["plant_id"]!!.jsonPrimitive.content }.speciesId)) })
                harvests = harvests + json.decodeFromJsonElement<Harvest>(sent)
                answer(sent.toString(), 201)
            }
            path.endsWith("/expenses") -> {
                purchases = purchases + json.decodeFromString<Purchase>(bodies.last().replaceFirst("{", """{"id":"x9","""))
                answer("""{"id":"x9"}""", 201)
            }
            "/seeds/" in path || "/harvests/" in path || "/expenses/" in path -> if (request.method == "DELETE") answer("", 204) else {
                val change = json.parseToJsonElement(changes.last()).jsonObject
                change["stock"]?.let { stock -> seeds = seeds.map { if (it.id in path) it.copy(stock = json.decodeFromJsonElement(stock)) else it } }
                change["amount"]?.let { amount -> purchases = purchases.map { if (it.id in path) it.copy(amount = amount.jsonPrimitive.content.toDouble()) else it } }
                answer("{}")
            }
            path.endsWith("/health") -> answer(json.encodeToString(SAMPLE.health))
            path.endsWith("/utilities") -> {
                if (request.method == "PATCH") utilities = utilities.after(json.decodeFromString(changes.last()))
                answer(json.encodeToString(utilities))
            }
            path.endsWith("/equipment") && request.method == "GET" -> answer(json.encodeToString(equipment))
            path.endsWith("/equipment") -> {
                equipment = equipment + json.decodeFromString<Equipment>(bodies.last().replaceFirst("{", """{"id":"q9","""))
                answer("""{"id":"q9"}""", 201)
            }
            "/equipment/" in path && request.method == "PATCH" -> answer("{}")
            path.endsWith("/equipment-entries") || path.endsWith("/equipment-documents") -> answer("""{"id":"w9"}""", 201)
            path.endsWith("/equipment-documents/d1/file") -> MockResponse.Builder().addHeader("Content-Type", "application/pdf").body("%PDF-1.7 paragon").build()
            path.endsWith("/shopping-items") -> if (request.method == "POST") answer(request.body!!.utf8().replaceFirst("{", """{"id":"i9","""), 201) else answer(json.encodeToString(SAMPLE.shopping))
            "/shopping-items/" in path -> if (request.method == "DELETE") answer("", 204) else answer(json.encodeToString(SAMPLE.shopping.first { it.id in path }.copy(boughtOn = LocalDate.now().takeIf { "null" !in changes.last() })))
            path.endsWith("/products") || path.endsWith("/product-batches") || path.endsWith("/treatments") -> answer("""{"id":"nettle"}""", 201)
            "/occurrences/" in path || "/products/" in path || "/treatments/" in path -> answer("{}")
            path.endsWith("/checks") || path.endsWith("/occurrences") || path.endsWith("/problems") -> answer("""{"id":"o2"}""", 201)
            "/sightings" in path && request.method != "GET" -> if (request.method == "DELETE" && !path.endsWith("/photo")) answer("", 204) else answer(json.encodeToString(SAMPLE.sightings[1]))
            path.endsWith("/trash") -> if (request.method == "DELETE") answer("", 204) else answer(json.encodeToString(trash))
            "/trash/" in path -> {
                trash = trash.filter { it.id !in path }
                answer("", 204)
            }
            path.endsWith("/plan-versions") -> if (request.method == "POST") answer(json.encodeToString(VERSIONS[0]), 201) else answer(json.encodeToString(VERSIONS))
            "/plan-versions/" in path -> if (request.method == "DELETE") answer("", 204) else answer(json.encodeToString(SavedPlan(OLD_PLAN)))
            "/plants/" in path && request.method == "DELETE" -> answer("", 204)
            "/plants/" in path && request.method == "PATCH" -> {
                val change = json.parseToJsonElement(changes.last()).jsonObject
                fun text(name: String) = change[name]?.jsonPrimitive?.contentOrNull
                val plant = garden.plants.first { it.id in path }.let { it.copy(speciesId = text("species_id") ?: it.speciesId, toIdentify = text("to_identify").toBoolean(), temporaryName = text("temporary_name") ?: it.temporaryName, variety = text("variety"), plantCount = text("plant_count")?.toInt()) }
                garden = garden.copy(plants = garden.plants.map { if (it.id == plant.id) plant else it })
                answer(json.encodeToString(plant))
            }
            path.endsWith("/plants") && "to_identify" in bodies.last() -> {
                val plant = json.decodeFromString<Plant>(bodies.last().replaceFirst("{", """{"id":"unknown","species_id":"unknown-s","""))
                garden = garden.copy(plants = garden.plants + plant, species = garden.species + Species("unknown-s", "Nieznana roślina", "❓", PlantKind.Flower))
                answer(json.encodeToString(plant), 201)
            }
            path.endsWith("/plants") -> answer(request.body!!.utf8().replaceFirst("{", """{"id":"new${requests.size}","""), 201)
            path.endsWith("/favourites") -> if (request.method == "PUT") {
                val sent = json.parseToJsonElement(changes.last()).jsonObject
                val one = json.decodeFromJsonElement<Marked>(sent)
                favourites = favourites - one + listOf(one).filter { sent["favourite"]!!.jsonPrimitive.boolean }
                answer("", 204)
            } else answer(json.encodeToString(favourites))
            path.endsWith("/tagged") -> {
                val sent = json.parseToJsonElement(changes.last()).jsonObject
                val one = json.decodeFromJsonElement<Marked>(sent)
                val names = sent["tags"]!!.jsonArray.map { it.jsonPrimitive.content }
                val known = tags + names.filter { n -> tags.none { it.name == n } }.map { Tag("tag-$it", it) }
                tags = known.map { it.copy(on = it.on - one + listOf(one).filter { _ -> it.name in names }) }.sortedBy { it.name }
                answer(json.encodeToString(tags))
            }
            path.endsWith("/tags") -> answer(json.encodeToString(tags))
            path.endsWith("/icons/preview") && "<script" in bodies.last() -> answer("""{"message":"<script> is not allowed"}""", 400)
            path.endsWith("/icons/preview") || "/icons/" in path && drawing -> MockResponse.Builder().addHeader("Content-Type", "image/png")
                .body(okio.Buffer().write(drawings.getValue(if (path.endsWith("/preview")) "new" else icons.icons.first { "/${it.key}/" in path }.hash))).build()
            "/icons/" in path -> answer("", 503)
            path.endsWith("/icons") && request.method == "POST" -> {
                val sent = json.parseToJsonElement(bodies.last()).jsonObject
                val icon = Icon("own-new", sent["name"]!!.jsonPrimitive.content, json.decodeFromJsonElement(sent["kind"]!!), hash = "new", own = true)
                icons = IconCatalogue("${icons.version}n", icons.icons + icon)
                answer(json.encodeToString(icon), 201)
            }
            path.endsWith("/icons") -> answer(json.encodeToString(icons))
            "/tags/" in path -> answer("", 204)
            "/species/" in path && "section_ids" in changes.lastOrNull().orEmpty() -> answer(json.encodeToString(SAMPLE.garden.species.first { it.id in path }.copy(sectionIds = json.parseToJsonElement(changes.last()).jsonObject["section_ids"]!!.jsonArray.map { it.jsonPrimitive.content })))
            "/species/" in path && "plant_counts" in changes.lastOrNull().orEmpty() -> {
                val counts = json.decodeFromJsonElement<List<PlantCount>>(json.parseToJsonElement(changes.last()).jsonObject["plant_counts"]!!)
                answer(json.encodeToString(SAMPLE.garden.species.first { it.id in path }.copy(sectionIds = counts.map { it.sectionId }, plantCounts = counts)))
            }
            "/species/" in path && request.method == "PATCH" && "emoji" in changes.last() -> {
                val sent = json.parseToJsonElement(changes.last()).jsonObject
                answer(json.encodeToString(garden.species.first { it.id in path }.copy(name = sent["name"]!!.jsonPrimitive.content, emoji = sent["emoji"]!!.jsonPrimitive.content, kind = json.decodeFromJsonElement(sent["kind"]!!), iconKey = sent["icon_key"]?.jsonPrimitive?.contentOrNull)))
            }
            path.endsWith("/species") -> answer(request.body!!.utf8().replaceFirst("{", """{"id":"new-s","""), 201)
            path.endsWith("/plants/batch") || "/species/" in path -> answer("{}")
            "/months/" in path -> {
                val number = path.substringAfter("/months/").substringBefore('/').toInt()
                val sent = request.body?.utf8()?.ifEmpty { null }?.let { json.parseToJsonElement(it).jsonObject }.orEmpty()
                val id = path.substringAfter("/works/", "").ifEmpty { sent["id"]?.jsonPrimitive?.content }
                fun yearly() = sent["yearly"]!!.jsonPrimitive.boolean
                val old = months.firstOrNull { it.month == number }?.entries.orEmpty()
                val new = if (request.method == "POST") {
                    val year = sent["year"]!!.jsonPrimitive.int
                    old + MonthWork("n${old.size}", sent["work"]!!.jsonPrimitive.content, year, if (yearly()) null else year)
                } else old.mapNotNull { work ->
                    if (work.id != id) return@mapNotNull work
                    when (request.method) {
                        "PATCH" -> work.copy(work = sent["work"]!!.jsonPrimitive.content, untilYear = if (yearly()) null else work.untilYear)
                        "PUT" -> sent["year"]!!.jsonPrimitive.int.let { work.copy(done = if (sent["done"]!!.jsonPrimitive.boolean) work.done + it else work.done - it) }
                        else -> request.url.queryParameter("year")!!.toInt().let { year ->
                            when (request.url.queryParameter("years")) {
                                "one" -> work.copy(skipped = work.skipped + year)
                                "following" -> work.copy(untilYear = year - 1)
                                else -> null
                            }
                        }
                    }
                }
                months = months.filter { it.month != number } + MonthWorks(number, new)
                answer(json.encodeToString(MonthWorks(number, new)), if (request.method == "POST") 201 else 200)
            }
            path.endsWith("/months") -> answer(json.encodeToString(months))
            path.endsWith("/sightings") -> answer(json.encodeToString(SAMPLE.sightings))
            path.endsWith("/forecasts/accept") -> answer(json.encodeToString(SAMPLE.tasks.first()), 201)
            path.endsWith("/reopen") -> answer(json.encodeToString(SAMPLE.tasks.first { it.id in path }))
            path.endsWith("/complete") -> {
                val task = SAMPLE.tasks.first { it.id in path }.copy(doneOn = LocalDate.now())
                answer("""{"task":${json.encodeToString(task)},"next":null}""")
            }
            path.endsWith("/photos") && request.method == "POST" -> {
                val photo = Photo("new", "basil-s", null, LocalDate.now())
                photos = photos + photo
                answer(json.encodeToString(photo), 201)
            }
            path.endsWith("/photos") -> answer(json.encodeToString(photos))
            path.endsWith("/image") -> {
                val index = SAMPLE.photos.indexOfFirst { it.id in path }.coerceAtLeast(0)
                MockResponse.Builder().addHeader("Content-Type", "image/jpeg").body(Buffer().write(pictures[index])).build()
            }
            else -> answer("""{"error":"not_found","message":"no $path"}""", 404)
        }
    }

    var favourites = emptyList<Marked>()
    var weatherGone = false
    var offline = false
    var copyFails = false
    var tags = emptyList<Tag>()

    /** Drawn before the screens start, and not by the server's threads: Robolectric's graphics need one thread. */
    val pictures by lazy { SAMPLE.photos.indices.map(::draw) }

    /** A tree that grows from photo to photo. */
    private fun draw(index: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(600, 800, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        Canvas(bitmap).apply {
            drawColor(Color.rgb(170, 205 - index * 6, 235))
            paint.color = Color.rgb(120, 160, 80)
            drawRect(0f, 620f, 600f, 800f, paint)
            paint.color = Color.rgb(110, 75, 50)
            drawRect(290f - index * 3, 620f - 90 - index * 55, 310f + index * 3, 640f, paint)
            paint.color = Color.rgb(50 + index * 12, 125, 60)
            drawCircle(300f, 530f - index * 60, 45f + index * 32, paint)
        }
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
    }
}

class TestApp : GardenApp(), Configuration.Provider {
    /** Robolectric does not run the initializer that starts WorkManager in the app. */
    override val workManagerConfiguration get() = Configuration.Builder().build()

    override val apiUrl get() = FakeServer.url
    override val build get() = 1
    override val latestReleaseUrl get() = "${FakeServer.url}/latest"
    override fun newsUrl(build: Int) = "${FakeServer.url}/news/$build"

    /** The phone's secure storage isn't there in tests. */
    override fun homeDevices() = object : HomeDevices(this, { HOME_WIFI.takeIf { atHome } }, { SecretKeySpec(ByteArray(32) { 7 }, "AES") }) {
        override suspend fun findGateways() = gateways
    }
    @Volatile var gateways = emptyList<String>()
    var atHome = true

    /** Robolectric's ImageDecoder breaks when several threads use it, as they do for photos. */
    override fun newImageLoader(context: Context) = super.newImageLoader(context).newBuilder()
        .imageDecoderEnabled(false)
        // A picture is taken before a fade ends.
        .crossfade(false)
        .build()

    override fun onCreate() {
        FakeServer.pictures
        FakeServer.drawings
        FakeServer.photos = SAMPLE.photos
        FakeServer.garden = SAMPLE.garden
        FakeServer.favourites = emptyList()
        FakeServer.tags = emptyList()
        FakeServer.weatherGone = false
        FakeServer.offline = false
        FakeServer.latestBuild = 1
        FakeServer.resetTrash()
        FakeServer.equipment = SAMPLE.equipment
        FakeServer.utilities = Utilities()
        FakeServer.months = SAMPLE.months
        FakeServer.beds = SAMPLE.beds
        FakeServer.tasks = SAMPLE.tasks
        FakeServer.seeds = emptyList()
        FakeServer.harvests = emptyList()
        FakeServer.purchases = emptyList()
        FakeServer.icons = IconCatalogue("1")
        FakeServer.drawing = true
        FakeServer.requests.clear()
        FakeServer.bodies.clear()
        FakeServer.changes.clear()
        super.onCreate()
        session.start("t", User("u1", "ola@example.com", "Ola"))
        session.gardenId = "g1"
    }
}

@RunWith(RobolectricTestRunner::class)
class ScreensTest {
    @get:Rule
    val screen = createAndroidComposeRule<MainActivity>()

    private fun await(text: String) = screen.waitUntil(10_000) { screen.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    /** Takes in what was changed on the server. */
    private fun refresh() {
        await("Podlewanie")
        runBlocking { (screen.activity.application as GardenApp).gardens.refresh() }
    }
    private fun awaitIcon(description: String) = screen.waitUntil(10_000) { screen.onAllNodesWithContentDescription(description).fetchSemanticsNodes().isNotEmpty() }
    private fun tap(text: String) = ready(screen.onAllNodesWithText(text, substring = true)) { it.first() }.onFirst().performClick()
    private fun tapLast(text: String) = ready(screen.onAllNodesWithText(text, substring = true)) { it.last() }.onLast().performClick()

    /** The button of a form, not "Zapisz zbiór" of what is under it. */
    private fun save() = ready(screen.onAllNodes(hasText("Zapisz") and hasClickAction())) { it.last() }.onLast().performClick()

    /** Buttons can't be used for a moment while something is being saved, which a finger is too slow to notice. */
    private fun ready(nodes: SemanticsNodeInteractionCollection, which: (List<SemanticsNode>) -> SemanticsNode) = nodes.also {
        runCatching { screen.waitUntil(3_000) { nodes.fetchSemanticsNodes().let { it.isNotEmpty() && SemanticsProperties.Disabled !in which(it).config } } }
    }
    private fun tapIcon(description: String) = ready(screen.onAllNodesWithContentDescription(description, substring = true)) { it.first() }.onFirst().performClick()

    private fun back() {
        screen.waitForIdle()
        screen.runOnUiThread { screen.activity.onBackPressedDispatcher.onBackPressed() }
        screen.waitForIdle()
    }

    /** A folded part of a plant's card. */
    /** By its name in the list: in the middle of the card is the timeline, where a touch plans a crop. */
    private fun openBed(name: String) = screen.onAllNodesWithText(name, substring = true, useUnmergedTree = true).onFirst().performClick()

    private fun openPart(title: String) {
        screen.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(title) and hasClickAction())
        screen.onNode(hasText(title) and hasClickAction()).performClick()
        screen.waitForIdle()
    }

    /** One of the tools of the plan that are in its menu. */
    private fun planTool(name: String) {
        tapIcon("Więcej narzędzi planu")
        tapLast(name)
        screen.waitForIdle()
    }

    /** A page from the tab "Więcej". */
    private fun openMore(page: String) {
        tapLast("Więcej")
        screen.waitForIdle()
        screen.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText(page))
        screen.onNode(hasText(page) and hasClickAction()).performClick()
    }

    /** What can be done with many photos, from the menu of the gallery. */
    private fun openPhotoActions(action: String) {
        tapIcon("Więcej działań")
        await(action)
        tapLast(action)
    }

    private fun openFilters(title: String = "Filtry zdjęć") {
        tap("Filtry")
        await(title)
    }
    private fun closeFilters() {
        tap("Pokaż wyniki")
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Filtry zdjęć").fetchSemanticsNodes().isEmpty() }
    }

    /** Saves the screen, or the sheet with the given text. */
    private fun picture(name: String, sheet: String? = null) {
        // Photos come from other threads.
        repeat(20) { screen.waitForIdle(); Thread.sleep(50) }
        val file = File("build/screenshots/$name.png").apply { parentFile!!.mkdirs() }
        val shot = if (sheet == null) {
            screen.onAllNodes(isRoot()).onFirst().captureToImage().asAndroidBitmap()
        } else {
            // A sheet is a window of its own, which captureToImage does not see.
            val root = screen.onNode(isRoot() and hasAnyDescendant(hasText(sheet))).fetchSemanticsNode().root as ViewRootForTest
            root.view.rootView.drawToBitmap()
        }
        file.outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun pass(minutes: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(minutes))
    private fun updateOffered() = screen.onAllNodesWithText("Jest nowa wersja aplikacji.").fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `the garden at a glance`() {
        FakeServer.garden = SAMPLE.garden.copy(location = Location("Piaseczno", 52.08, 21.02, "Europe/Warsaw"))
        runBlocking { (screen.activity.application as GardenApp).gardens.refresh() }
        await("Podlewanie")
        await("−1 °C śnieg")
        await("Dziś od −5 do 1 °C · śnieg 3,4 mm, szansa 80% · możliwy przymrozek")
        picture("start")
        // In one row, of one size.
        val (photo, plant, problem) = listOf("📷 Zdjęcie", "🌱 Roślina", "🐛 Problem").map { screen.onNodeWithText(it).getBoundsInRoot() }
        assertEquals(listOf(photo.top, photo.top, photo.bottom, photo.bottom), listOf(plant.top, problem.top, plant.bottom, problem.bottom))
        assertTrue(photo.right < plant.left && plant.right < problem.left && photo.bottom - photo.top >= 48.dp)
        val list = screen.onAllNodes(hasScrollToNodeAction()).onFirst()
        list.performScrollToNode(hasText("Ostatnie zdjęcia"))
        picture("start-photos")
        list.performScrollToNode(hasContentDescription("Aktywne problemy: 1"))
        awaitIcon("Prace na dziś: 3, w tym zaległe: 1")
        tapIcon("Prace na dziś")
        await("Do zrobienia")
        list.performScrollToNode(hasContentDescription("Aktywne problemy: 1"))
        tapIcon("Aktywne problemy: 1")
        await("Historia zdrowia")
        await("Mszyce")
        assertEquals(0, screen.onAllNodesWithText("maj 2023", substring = true).fetchSemanticsNodes().size)
        tapIcon("Wstecz")
        awaitIcon("Aktywne problemy: 1")
        tap("🐛 Problem")
        await("Szkodnik lub choroba")
        screen.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        screen.waitForIdle()
    }

    @Test
    @Config(qualifiers = "w360dp-h720dp-420dpi")
    fun `the garden mode for full sun`() {
        await("Podlewanie")
        val app = screen.activity.application as GardenApp
        val usual = screen.onNodeWithText("Start").fetchSemanticsNode().size.height
        // The bar at the top has no switch for it.
        assertEquals(0, screen.onAllNodesWithContentDescription("tryb ogrodowy", substring = true).fetchSemanticsNodes().size)
        tap("Więcej")
        await("Mój ogród")
        screen.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Tryb ogrodowy: wyłączony"))
        tap("Tryb ogrodowy: wyłączony")
        screen.waitUntil(10_000) { app.session.outdoor }
        // Everything is larger now, so the switch may have moved below the screen.
        screen.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Tryb ogrodowy: włączony"))
        tapLast("Start")
        await("Dodaj")
        assertTrue(screen.onNodeWithText("Start").fetchSemanticsNode().size.height > usual)
        picture("outdoor-start")
        // The name is whole on the narrowest screen, and so are the buttons beside it.
        val drawn = ArrayList<TextLayoutResult>()
        screen.onNodeWithText("Zielony", substring = true, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(drawn) }
        assertFalse(drawn.single().hasVisualOverflow)
        screen.onNodeWithContentDescription("Zrób zdjęcie rośliny").assertIsDisplayed()
        tap("Kalendarz")
        await("Prace na ")
        picture("outdoor-calendar")
        tap("Lista")
        tap("Rośliny")
        await("Moje rośliny")
        picture("outdoor-plants")
        tap("Plan")
        awaitIcon("Więcej narzędzi planu")
        picture("outdoor-plan")
        tap("Galeria")
        await("Szukaj")
        picture("outdoor-gallery")
        tap("Więcej")
        // Left as it was, scrolled down.
        await("Tryb ogrodowy: włączony")
        picture("outdoor-more")
        screen.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Zdrowie"))
        tap("Zdrowie")
        await("Warto sprawdzić wcześniej")
        tap("Środki")
        await("Szare mydło")
        picture("outdoor-products")
        tap("Szare mydło")
        await("Zapisz użycie")
        tap("Zapisz użycie")
        await("Ile zostało")
        picture("outdoor-form", "Ile zostało")
        // Remembered: the next start of the app begins with it.
        screen.activityRule.scenario.recreate()
        await("Szare mydło")
        assertTrue(outdoor)
    }

    @Test
    fun `a plant is added from the start`() {
        await("🌱 Roślina")
        tap("🌱 Roślina")
        await("Co dodajesz na plan?")
    }

    @Test
    fun `the garden's journal`() {
        await("Podlewanie")
        // Next to the camera, on its left.
        fun left(icon: String) = screen.onNodeWithContentDescription(icon, useUnmergedTree = true).fetchSemanticsNode().positionInRoot.x
        assertTrue(left("Zmień ogród") < left("Dziennik ogrodu") && left("Dziennik ogrodu") < left("Zrób zdjęcie rośliny"))
        tapIcon("Dziennik ogrodu")
        await("Gnojówka z pokrzywy: użyto")
        picture("journal")
        tap("Filtry")
        await("Filtry dziennika")
        tap("Dowolna strefa")
        await("1. Warzywnik")
        tapLast("Strefa 2")
        await("Strefa 2")
        picture("journal-filters", "Filtry dziennika")
        tap("Pokaż wyniki")
        await("Posadzono: Lawenda")
        assertEquals(0, screen.onAllNodesWithText("Gnojówka", substring = true).fetchSemanticsNodes().size)
        tapIcon("Usuń filtr: Strefa 2")
        await("Gnojówka z pokrzywy: użyto")
        // A season of every year, then of one.
        val then = LocalDate.now().minusYears(1)
        tap("Filtry")
        await("Filtry dziennika")
        tapLast(then.season.label)
        tap(then.season.every)
        tapLast(then.season.dated(then.seasonYear))
        tap("Pokaż wyniki")
        await("Filtry (1)")
        await("Pień owinięty")
        picture("journal-season")
        screen.onNode(hasSetTextAction()).performTextInput("nic takiego")
        await("Nic nie pasuje do wyszukiwania i filtrów.")
        screen.onNodeWithText("Wyczyść filtry").performClick()
        await("Wszystkie: ")
        screen.onNode(hasSetTextAction()).performTextInput("pien")
        await("Wyniki: 1 dzień")
        tap("Pień owinięty")
        await("Zmień pracę")
    }

    @Test
    @Config(qualifiers = "w360dp-h720dp-420dpi")
    fun `a plant nobody recognises waits for its species`() {
        await("Podlewanie")
        openMore("Do identyfikacji")
        await("Nic nie czeka na rozpoznanie.")
        tapIcon("Dodaj nieznaną roślinę")
        await("Nazwa tymczasowa")
        screen.onNode(hasSetTextAction()).performTextInput("Różowe przy płocie")
        tap("Wskaż miejsce na planie")
        await("Rośnie tutaj")
        picture("unknown-place")
        tap("Rośnie tutaj")
        await("Nadaj nazwę")
        assertEquals(0, screen.onAllNodesWithText("nieznana", substring = true).fetchSemanticsNodes().size)
        val sent = json.parseToJsonElement(FakeServer.bodies.last()).jsonObject
        assertTrue(sent["to_identify"]!!.jsonPrimitive.boolean)
        assertEquals("Różowe przy płocie", sent["temporary_name"]!!.jsonPrimitive.content)
        assertNull(sent["species_id"])
        picture("unknown-panel")
        // The same way it is found later.
        tap("Rośliny")
        await("❓ Do identyfikacji: 1")
        tap("❓ Do identyfikacji: 1")
        await("Zostało: 1 okaz")
        picture("unknown-list")
        // In the middle there is a button.
        screen.onNode(hasText("Różowe przy płocie") and hasClickAction()).performTouchInput { click(Offset(centerX, 10f)) }
        await("❓ Do identyfikacji: Roślina")
        picture("unknown-plant")
        tap("Nadaj nazwę")
        await("Nazwa rośliny")
        // There is none after it.
        assertEquals(0, screen.onAllNodesWithText("Zapisz i przejdź dalej").fetchSemanticsNodes().size)
        tapLast("Zapisz")
        await("Podaj nazwę.")
        screen.onNode(hasSetTextAction() and hasText("Nazwa rośliny")).performTextInput("lawen")
        await("Tej nazwy nie ma na liście. Jeśli to nowa, wybierz rodzaj:")
        picture("unknown-name", "Nazwa rośliny")
        tap("🪻 Lawenda")
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Tej nazwy nie ma", substring = true).fetchSemanticsNodes().isEmpty() }
        tapLast("Zapisz")
        await("Przed rozpoznaniem: Różowe przy płocie")
        val change = json.parseToJsonElement(FakeServer.changes.last()).jsonObject
        assertEquals(listOf("lavender-s", "false"), listOf("species_id", "to_identify").map { change[it]!!.jsonPrimitive.content })
        assertEquals("PATCH /v1/gardens/g1/plants/unknown", FakeServer.requests.last { it.startsWith("PATCH") })
        assertEquals(0, screen.onAllNodesWithText("Nadaj nazwę").fetchSemanticsNodes().size)
        // The page stays that of the plant when it is taken back.
        tap("Cofnij")
        await("Nadaj nazwę")
        assertTrue(FakeServer.changes.last().let { "\"to_identify\":true" in it && "\"variety\":null" in it })
    }

    @Test
    @Config(qualifiers = "w360dp-h720dp-420dpi")
    fun `plants alike are named one after another on the plan`() {
        val trees = listOf(1.0, 3.0, 5.0).mapIndexed { i, x -> Plant("t${i + 1}", "back", "apple-s", x, 5.0, 1.0, toIdentify = true, temporaryName = "Drzewo owocowe", identifyNumber = i + 3) }
        fun closed() = screen.waitUntil(10_000) { screen.onAllNodesWithText("Nazwa rośliny").fetchSemanticsNodes().isEmpty() }
        FakeServer.garden = SAMPLE.garden.copy(plants = SAMPLE.garden.plants + trees)
        refresh()
        openMore("Do identyfikacji")
        await("Zostało: 3 okazy")
        await("Drzewko 03")
        picture("waiting-list")
        tapIcon("Pokaż na planie: Drzewko 04")
        await("Dodaj zdjęcie")
        await("Drzewko 04")
        picture("waiting-plan")
        // The choice is kept in both views.
        tap("Lista")
        await("Drzewko 05")
        tap("Plan")
        await("Drzewko 04")
        tap("Nadaj nazwę")
        screen.onNode(hasSetTextAction() and hasText("Nazwa rośliny")).performTextInput("Grusza")
        screen.onNode(hasSetTextAction() and hasText("Odmiana (opcjonalnie)")).performTextInput("Konferencja")
        picture("waiting-name", "Nazwa rośliny")
        tap("Zapisz i przejdź dalej")
        closed()
        await("Zostało: 2 okazy")
        await("Drzewko 05")
        assertTrue(FakeServer.bodies.last().let { "\"name\":\"Grusza\"" in it && "\"kind\":\"tree\"" in it })
        assertEquals("""{"species_id":"new-s","to_identify":false,"variety":"Konferencja"}""", FakeServer.changes.last())
        // After the last one it goes on with those left out before it.
        tap("Nadaj nazwę")
        screen.onNode(hasSetTextAction() and hasText("Nazwa rośliny")).performTextInput("Jabłoń")
        tap("Zapisz i przejdź dalej")
        closed()
        await("Zostało: 1 okaz")
        await("Drzewko 03")
        tap("Nadaj nazwę")
        assertEquals(0, screen.onAllNodesWithText("Zapisz i przejdź dalej").fetchSemanticsNodes().size)
        screen.onNode(hasSetTextAction() and hasText("Nazwa rośliny")).performTextInput("Jabłoń")
        tapLast("Zapisz")
        await("Nic nie czeka na rozpoznanie.")
        assertTrue(FakeServer.changes.all { "\"x\"" !in it && "temporary_name" !in it })
    }

    @Test
    @Config(qualifiers = "w360dp-h720dp-420dpi")
    fun `deleted plants and photos come back from the trash`() {
        await("Podlewanie")
        openMore("Kosz")
        await("Od babci.")
        await("Zdjęcie z 1 cze 2025, Jabłoń")
        await("Zniknie na zawsze ${LocalDate.now().plusDays(30).short()}")
        picture("trash")
        tap("Przywróć")
        await("Przywrócono na plan: ")
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Od babci.", substring = true).fetchSemanticsNodes().isEmpty() }
        assertTrue("POST /v1/gardens/g1/trash/t-rose/restore" in FakeServer.requests)
        // Emptying asks first.
        tap("Opróżnij")
        await("Tego nie da się cofnąć.")
        assertFalse("DELETE /v1/gardens/g1/trash" in FakeServer.requests)
        tap("Anuluj")
        screen.waitForIdle()
        assertFalse("DELETE /v1/gardens/g1/trash" in FakeServer.requests)
        tap("Opróżnij")
        await("Tego nie da się cofnąć.")
        tapLast("Opróżnij")
        screen.waitUntil(10_000) { "DELETE /v1/gardens/g1/trash" in FakeServer.requests }
    }

    @Test
    @Config(qualifiers = "w360dp-h720dp-420dpi")
    fun `the plan of two years side by side`() {
        await("Podlewanie")
        openMore("Historia planu")
        await("4 znaczniki · zapisany ręcznie")
        picture("plan-history")
        tap("Porównaj lata")
        // The year before is compared with today by itself.
        await("Przybyło: 🪻 Lawenda")
        await("Ubyło: 🌹 Róża")
        await("Inne miejsce lub rozmiar: 🍎 Jabłoń")
        await("inny kształt: 1. Warzywnik")
        picture("plan-compare")
        tap("Wyróżnij zmienione rośliny")
        picture("plan-compare-changes")
        tapLast("Dzisiaj")
        tapLast("Przed sadzeniem")
        await("nic się nie zmieniło")
        assertTrue(FakeServer.requests.none { !it.startsWith("GET") })
    }

    @Test
    fun `an update shows up while the app is open`() {
        await("Podlewanie")
        // The first check is answered before the new build is out.
        Thread.sleep(500)
        assertFalse(updateOffered())
        FakeServer.latestBuild = 2
        pass(5)
        await("Jest nowa wersja aplikacji.")
        picture("update")
    }

    @Test
    fun `an update shows up after coming back to the app`() {
        await("Podlewanie")
        Thread.sleep(500)
        screen.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        FakeServer.latestBuild = 2
        pass(2)
        screen.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        await("Jest nowa wersja aplikacji.")
    }

    @Test
    fun `work for today is ticked off`() {
        await("Podlewanie")
        picture("today")
        val list = screen.onAllNodes(hasScrollToNodeAction()).onFirst()
        list.performScrollToNode(hasText("O tej porze"))
        list.performScrollToNode(hasContentDescription("Następny dzień"))
        val moon = skyOf(LocalDate.now(), SAMPLE.garden).quarter!!
        // What the day is good for is told in a bubble, until something is touched.
        val height = screen.onNodeWithText("Szczegóły dnia").getBoundsInRoot().top
        screen.onNodeWithText(moon.name).performClick()
        await(moon.about)
        picture("quarter", moon.about)
        assertEquals(height, screen.onNodeWithText("Szczegóły dnia").getBoundsInRoot().top)
        // Another day begins without it.
        for (way in listOf("Następny dzień", "Poprzedni dzień")) {
            screen.onNodeWithContentDescription(way).performSemanticsAction(SemanticsActions.OnClick)
            screen.waitUntil(10_000) { screen.onAllNodesWithText("Czas na ", substring = true).fetchSemanticsNodes().isEmpty() }
        }
        tap("Szczegóły dnia")
        // Only the other signs of the day are among its details.
        await("Zimny ogrodnik.")
        assertEquals(1, screen.onAllNodesWithText(moon.name).fetchSemanticsNodes().size)
        tap("Wybierz miejscowość")
        await("Dni odpoczynku")
        screen.onNode(hasSetTextAction()).performTextInput("Piasec")
        tap("Szukaj")
        await("Powiat piaseczyński")
        picture("place", "Słońce i Księżyc")
        tap("Powiat piaseczyński")
        await("miejscowość ogrodu")
        // The day in the garden's town, and the settings, which open when asked for.
        await("Wschody i zachody")
        await("Dni odpoczynku: nów, pełnia")
        screen.onNodeWithText("Ustawienia kalendarza księżycowego", substring = true).performScrollTo().performClick()
        screen.onNode(hasText("🌓 Pierwsza kwadra") and hasClickAction()).performScrollTo().performClick()
        screen.waitUntil(10_000) { FakeServer.requests.count { it == "PATCH /v1/gardens/g1" } == 2 }
        screen.onNodeWithContentDescription("Zamknij").performClick()
        screen.waitUntil(10_000) { screen.onAllNodesWithContentDescription("Słońce: wschód", substring = true).fetchSemanticsNodes().isNotEmpty() }
        await("pobrano ")
        picture("today-sky")
        tapIcon("Prognoza na 7 dni")
        await("💨 wiatr do 18 km/h, w porywach 41 km/h")
        await("Wiatr: brak danych")
        await("Możliwy przymrozek")
        assertEquals(5, screen.onAllNodesWithText("Brak prognozy na ten dzień.").fetchSemanticsNodes().size)
        picture("forecast", "Prognoza na 7 dni")
        screen.onNodeWithContentDescription("Zamknij arkusz").performSemanticsAction(SemanticsActions.OnClick)
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Możliwy przymrozek", substring = true).fetchSemanticsNodes().isEmpty() }
        // What is known stays when a newer forecast can't be got.
        FakeServer.weatherGone = true
        tap("Odśwież")
        await("Nie udało się pobrać nowszej prognozy.")
        await("pobrano ")
        await("−1 °C")
        FakeServer.weatherGone = false
        val asked = FakeServer.requests.count { it.endsWith("/weather/forecast") }
        tap("Odśwież")
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Nie udało się pobrać nowszej prognozy.").fetchSemanticsNodes().isEmpty() }
        assertEquals(asked + 1, FakeServer.requests.count { it.endsWith("/weather/forecast") })
        tap("Ukryj szczegóły dnia")
        tapIcon("Oznacz jako zrobione: Przycinanie")
        screen.waitUntil(10_000) { screen.onAllNodesWithContentDescription("Cofnij wykonanie: Przycinanie").fetchSemanticsNodes().isNotEmpty() }
        // It stays in its place, so no message covers the list.
        assertEquals(0, screen.onAllNodesWithText("Cofnij").fetchSemanticsNodes().size)
        assertTrue("POST /v1/gardens/g1/tasks/t2/complete" in FakeServer.requests)
        screen.onAllNodesWithContentDescription("Oznacz jako zrobione: Przycinanie").fetchSemanticsNodes().let { assertEquals(0, it.size) }
        // New work: what and when are enough, and the kind follows from the words.
        tap("Praca")
        await("Zaplanuj pracę")
        picture("task", "Zaplanuj pracę")
        tapLast("Zapisz")
        await("Napisz, co jest do zrobienia")
        screen.onNode(hasSetTextAction()).performTextInput("Podlać trawnik")
        screen.onNode(hasText("💧 Podlewanie") and isSelected()).assertExists()
        tap("Jutro")
        tap("Więcej opcji")
        tapLast("Cały ogród")
        tapLast("1. Warzywnik")
        screen.onNodeWithText("co tydzień").performScrollTo().performClick()
        picture("task-more", "Zaplanuj pracę")
        screen.onNodeWithText("Zapisz").performScrollTo().performClick()
        screen.waitUntil(10_000) { "POST /v1/gardens/g1/tasks" in FakeServer.requests }
        val sent = FakeServer.bodies.last()
        for (part in listOf("\"kind\":\"watering\"", "\"due_on\":\"${LocalDate.now().plusDays(1)}\"", "\"notes\":\"Podlać trawnik\"", "\"repeat_days\":7", "\"section_id\":\"z1\"")) assertTrue("$part in $sent", part in sent)
    }

    @Test
    fun `work without a signal waits and is sent later`() {
        await("Podlewanie")
        val gardens = (screen.activity.application as GardenApp).gardens
        FakeServer.offline = true
        tapIcon("Oznacz jako zrobione: Przycinanie")
        // It shows as done at once, and says that it isn't on the server yet.
        screen.waitUntil(10_000) { screen.onAllNodesWithContentDescription("Cofnij wykonanie: Przycinanie").fetchSemanticsNodes().isNotEmpty() }
        await("Do wysłania: 1 zmiana.")
        await("Bez połączenia. Ogród z")
        picture("offline")
        tap("Pokaż")
        await("Wykonano · Przycinanie")
        picture("offline-waiting", "Do wysłania")
        assertTrue("POST /v1/gardens/g1/tasks/t2/complete" !in FakeServer.requests)
        FakeServer.offline = false
        tap("Wyślij teraz")
        await("Wszystko jest już na serwerze.")
        assertEquals(1, FakeServer.requests.count { it == "POST /v1/gardens/g1/tasks/t2/complete" })
        assertEquals(emptyList<Change>(), gardens.changes.waiting.value)
    }

    @Test
    fun `work done by someone else on another day is decided about`() {
        await("Podlewanie")
        val app = screen.activity.application as GardenApp
        val task = SAMPLE.tasks.first { it.id == "t2" }
        val change = Change("t2", "g1", Change.Kind.Done, body("done_on" to LocalDate.now()), System.currentTimeMillis(), task, "Ta praca ma już na serwerze inną datę wykonania.", LocalDate.now().minusDays(2))
        runBlocking { app.gardens.changes.add(change) }
        await("Czeka na Twoją decyzję: 1 zmiana.")
        tap("Pokaż")
        await("Wpisz moją datę")
        picture("offline-conflict", "Do wysłania")
        tap("Wpisz moją datę")
        await("Wszystko jest już na serwerze.")
        assertEquals(listOf("reopen", "complete"), FakeServer.requests.filter { "/tasks/t2/" in it }.map { it.substringAfterLast("/") })
    }

    @Test
    fun `work in the calendar`() {
        await("Podlewanie")
        tap("Kalendarz")
        await(YearMonth.now().title())
        // Today is chosen, as in the list.
        awaitIcon("Następny dzień")
        val list = screen.onNode(hasScrollToNodeAction() and hasAnyDescendant(hasContentDescription("Następny dzień")))
        list.performScrollToNode(hasText("Przycinanie", substring = true))
        screen.onNodeWithText("Przycinanie", substring = true).assertIsDisplayed()
        screen.onNodeWithText(skyOf(LocalDate.now(), SAMPLE.garden).phase.name, substring = true).assertIsDisplayed()
        picture("calendar")
        tapIcon("Oznacz jako zrobione: Przycinanie")
        await("zrobione dzisiaj")
        assertTrue("POST /v1/gardens/g1/tasks/t2/complete" in FakeServer.requests)
        picture("calendar-done")
        tapIcon("Cofnij wykonanie: Przycinanie")
        screen.waitUntil(10_000) { screen.onAllNodesWithContentDescription("Oznacz jako zrobione: Przycinanie").fetchSemanticsNodes().isNotEmpty() }
        assertTrue("POST /v1/gardens/g1/tasks/t2/reopen" in FakeServer.requests)
        list.performScrollToNode(hasContentDescription("Następny miesiąc"))
        tapIcon("Następny miesiąc")
        await(YearMonth.now().plusMonths(1).title())
        // The choice is remembered.
        assertTrue((screen.activity.application as GardenApp).session.calendar)
        tap("Lista")
        await("Warto sprawdzić wcześniej")
    }

    @Test
    fun `photos of work that is done`() {
        await("Podlewanie")
        val app = screen.activity.application as GardenApp
        val done = SAMPLE.tasks.first { it.id == "t4" }
        app.uploads.add(PendingPhoto("p1", "g1", "", null, done.doneOn!!, null, problem = "nie", taskId = "t4"), File(app.cacheDir, "p1.jpg").apply { writeBytes(FakeServer.pictures[1]) })
        tap("Kalendarz")
        await("Więcej")
        repeat(ChronoUnit.MONTHS.between(YearMonth.from(done.dueOn), YearMonth.now()).toInt()) { tapIcon("Poprzedni miesiąc"); screen.waitForIdle() }
        await(YearMonth.from(done.dueOn).title())
        tapIcon(done.dueOn.long())
        awaitIcon("Następny dzień")
        val list = screen.onNode(hasScrollToNodeAction() and hasAnyDescendant(hasContentDescription("Następny dzień")))
        list.performScrollToNode(hasContentDescription("2 zdjęcia"))
        picture("calendar-photos")
        tap("Nawożenie")
        await("Zrobione ")
        picture("task-photos", "Zmień pracę")
        screen.onNode(hasSetTextAction()).performTextInput("Kompost")
        tap("Dodaj zdjęcie")
        await("Nawożenie")
        screen.waitUntil(10_000) { screen.onAllNodesWithContentDescription("Dodaj z galerii").fetchSemanticsNodes().isNotEmpty() }
        assertTrue("PATCH /v1/gardens/g1/tasks/t4" in FakeServer.requests)
        assertTrue("\"notes\":\"Kompost\"" in FakeServer.changes.single())
        tapIcon("Wstecz")
        await("Kalendarz")
    }

    @Test
    @Config(qualifiers = "w320dp-h720dp-420dpi")
    fun `arrows of months stay in place`() {
        await("Lista")
        tap("Kalendarz")
        await(YearMonth.now().title())
        fun arrow(name: String) = screen.onNodeWithContentDescription("$name miesiąc").fetchSemanticsNode().boundsInRoot
        val places = List(12) {
            (arrow("Poprzedni") to arrow("Następny")).also { tapIcon("Następny miesiąc"); screen.waitForIdle() }
        }
        assertEquals(1, places.toSet().size)
        assertEquals(places[0].first.size, places[0].second.size)
        // The longest name.
        repeat((10 + 12 - YearMonth.now().monthValue) % 12) { tapIcon("Następny miesiąc"); screen.waitForIdle() }
        picture("calendar-narrow")
        // So do those of days.
        tapIcon("15 października")
        val list = screen.onAllNodes(hasScrollToNodeAction()).onFirst()
        list.performScrollToNode(hasContentDescription("Następny dzień"))
        fun day(name: String) = screen.onNodeWithContentDescription("$name dzień").fetchSemanticsNode().boundsInRoot
        val days = List(9) {
            (day("Poprzedni").let { it.left to it.size } to day("Następny").let { it.left to it.size }).also { tapIcon("Następny dzień"); screen.waitForIdle() }
        }
        assertEquals(1, days.toSet().size)
        picture("day-narrow")
    }

    @Test
    fun `the first screen as the user wants it`() {
        FakeServer.garden = SAMPLE.garden.copy(location = Location("Piaseczno", 52.08, 21.02, "Europe/Warsaw"))
        runBlocking { (screen.activity.application as GardenApp).gardens.refresh() }
        await("−1 °C śnieg")
        val session = (screen.activity.application as GardenApp).session
        val list = screen.onAllNodes(hasScrollToNodeAction()).onFirst()
        // The week in earlier years, with the year of everything, and without what a year ago has said.
        list.performScrollToNode(hasText("Ten tydzień w poprzednich latach"))
        list.performScrollToNode(hasText("3 lata temu"))
        await(LocalDate.now().minusYears(3).plusDays(3).withYear())
        picture("start-weeks")
        // One touch opens a photo of that week, and closing it comes back to the same place of the list.
        for (day in listOf(LocalDate.now().minusYears(1).minusDays(3), LocalDate.now().minusYears(3).plusDays(3))) {
            val photo = screen.onAllNodes(hasContentDescription("Zdjęcie: ", substring = true) and hasAnySibling(hasText(day.withYear()))).onLast()
            // The older ones are below the screen.
            if (day.isBefore(LocalDate.now().minusYears(2))) list.performTouchInput { swipeUp() }
            screen.waitForIdle()
            val before = photo.getBoundsInRoot()
            photo.performClick()
            awaitIcon("Wstecz")
            await(day.withYear())
            picture("start-weeks-photo")
            assertEquals(0, screen.onAllNodesWithText("Ten tydzień w poprzednich latach").fetchSemanticsNodes().size)
            back()
            await("3 lata temu")
            assertEquals(before, photo.getBoundsInRoot())
        }
        list.performScrollToNode(hasText("Dostosuj widok Start"))
        tap("Dostosuj widok Start")
        await("Przywróć domyślny układ")
        picture("start-arranging", "Przywróć domyślny układ")
        tap("Słońce i Księżyc")
        tap("Prace na dziś")
        screen.onNode(isToggleable() and hasText("Ten tydzień w poprzednich latach", substring = true)).performClick()
        repeat(3) { tapIcon("Wyżej: Aktywne problemy") }
        assertEquals(listOf(StartPart.Problems, StartPart.Weather, StartPart.Sky, StartPart.Today), session.start.value.order.take(4))
        screen.onNodeWithContentDescription("Zamknij").performClick()
        list.performScrollToNode(hasContentDescription("Następny dzień"))
        awaitIcon("Aktywne problemy: 1")
        assertEquals(0, screen.onAllNodesWithContentDescription("Słońce: ", substring = true).fetchSemanticsNodes().size + screen.onAllNodesWithText("Do zrobienia").fetchSemanticsNodes().size)
        assertTrue(screen.onNodeWithContentDescription("Aktywne problemy: 1").getBoundsInRoot().top < screen.onNodeWithText("−1 °C śnieg", substring = true).getBoundsInRoot().top)
        picture("start-arranged")
        // Kept for this user, also after signing out, and not for another one.
        val user = session.user.value!!
        val token = session.token!!
        screen.runOnUiThread { session.start(token, user.copy(id = "other")) }
        assertEquals(StartLayout(), session.start.value)
        screen.runOnUiThread { session.start(token, user) }
        assertEquals(setOf(StartPart.Sky, StartPart.Today, StartPart.Week), session.start.value.hidden)
        list.performScrollToNode(hasText("Dostosuj widok Start"))
        assertEquals(0, screen.onAllNodesWithText("Ten tydzień w poprzednich latach").fetchSemanticsNodes().size)
        tap("Dostosuj widok Start")
        await("Przywróć domyślny układ")
        tap("Przywróć domyślny układ")
        assertEquals(StartLayout(), session.start.value)
    }

    @Test
    fun `day after day`() {
        await("Podlewanie")
        val today = LocalDate.now()
        fun heading(day: LocalDate) = day.long().replaceFirstChar { it.uppercase() }
        fun scroll(to: String) = screen.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText(to, substring = true))
        scroll("Pokaż więcej")
        picture("last-year")
        tap("Pokaż więcej (1)")
        await("Naprawa płotu")
        tap("Pień owinięty")
        await("Zmień pracę")
        picture("last-year-task", "Zmień pracę")
        screen.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        scroll(heading(today))
        tapIcon("Następny dzień")
        await(heading(today.plusDays(1)))
        await("Podlewanie")
        tapIcon("Następny dzień")
        await(heading(today.plusDays(2)))
        await("Brak prac na ten dzień.")
        assertEquals(0, screen.onAllNodesWithText("Rok temu w ogrodzie").fetchSemanticsNodes().size)
        val list = screen.onNode(hasScrollToNodeAction() and hasAnyDescendant(hasText("Dzisiaj")))
        repeat(4) { list.performTouchInput { swipeLeft() }; screen.waitForIdle() }
        await(heading(today.plusDays(6)))
        await("Pielenie")
        picture("other-day")
        list.performTouchInput { swipeRight() }
        await(heading(today.plusDays(5)))
        tap("Dzisiaj")
        await(heading(today))
        scroll("O tej porze")
        tap("Kalendarz")
        awaitIcon("Następny dzień")
        // Into the next month, still with a day chosen.
        val next = YearMonth.from(today).plusMonths(1).atDay(1)
        repeat(ChronoUnit.DAYS.between(today, next).toInt()) { tapIcon("Następny dzień"); screen.waitForIdle() }
        await(heading(next))
        await(YearMonth.from(next).title())
        awaitIcon("Następny dzień")
        picture("calendar-next-month")
        tapIcon("Poprzedni dzień")
        await(heading(next.minusDays(1)))
        await(YearMonth.from(today).title())
    }

    @Test
    fun `an event with photos`() {
        await("Podlewanie")
        val day = SAMPLE.events.first().day
        tap("Kalendarz")
        await("Więcej")
        repeat(ChronoUnit.MONTHS.between(YearMonth.from(day), YearMonth.now()).toInt()) { tapIcon("Poprzedni miesiąc"); screen.waitForIdle() }
        await(YearMonth.from(day).title())
        picture("photo-days")
        screen.onAllNodesWithContentDescription("${day.long()}", substring = true).onFirst().assertContentDescriptionContains("są zdjęcia", substring = true)
        tapIcon(day.long())
        awaitIcon("Następny dzień")
        picture("photo-day-chosen")
        val list = screen.onNode(hasScrollToNodeAction() and hasAnyDescendant(hasContentDescription("Następny dzień")))
        list.performScrollToNode(hasText("Pierwszy przymrozek", substring = true))
        await("Minus 3 stopnie")
        await("Szron na trawie")
        // Its photos are with it, not once more below.
        assertEquals(0, screen.onAllNodesWithText("Zdjęcia").fetchSemanticsNodes().size)
        picture("event-day")
        tap("Pierwszy przymrozek")
        await("Nazwa wydarzenia")
        picture("event", "Nazwa wydarzenia")
        screen.onAllNodes(hasSetTextAction()).onFirst().performTextInput("Przymrozek")
        save()
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Nazwa wydarzenia").fetchSemanticsNodes().isEmpty() }
        assertTrue("PATCH /v1/gardens/g1/events/e1" in FakeServer.requests)
        tap("Przymrozek")
        await("Nazwa wydarzenia")
        tap("Usuń")
        await("Usunąć wydarzenie?")
        screen.onAllNodesWithText("Usuń").onLast().performClick()
        // Its photos stay, on the day they were taken.
        await("Następna: ")
        screen.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText("Zdjęcia"))
        await("Szron na trawie")
        await("Zdjęcia")
        assertTrue("DELETE /v1/gardens/g1/events/e1" in FakeServer.requests)
        picture("photos-of-day")
    }

    @Test
    fun `dates of every year`() {
        await("Podlewanie")
        tap("Kalendarz")
        await(YearMonth.now().title())
        val today = LocalDate.now()
        screen.onAllNodesWithContentDescription(today.long(), substring = true).onFirst().assertContentDescriptionContains("Pankracy", substring = true)
        awaitIcon("Następny dzień")
        val list = screen.onNode(hasScrollToNodeAction() and hasAnyDescendant(hasContentDescription("Następny dzień")))
        list.performScrollToNode(hasText("Dodaj coroczną datę"))
        picture("yearly-dates")
        tap("Dodaj coroczną datę")
        await("Nowa coroczna data")
        screen.onAllNodes(hasSetTextAction())[1].performTextInput("Imieniny ogrodu")
        picture("yearly-date", "Nowa coroczna data")
        save()
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Nowa coroczna data").fetchSemanticsNodes().isEmpty() }
        assertTrue("POST /v1/gardens/g1/yearly-dates" in FakeServer.requests)
        awaitIcon("Imieniny ogrodu")
        list.performScrollToNode(hasContentDescription("Następny dzień"))
        // Its name tells what it is.
        screen.onNodeWithText("Pankracy").performScrollTo().performClick()
        await("Zimny ogrodnik.")
        picture("yearly-date-about", "Zimny ogrodnik.")
        // As with the quarter, touching anything closes it.
        val bubble = screen.onNode(isRoot() and hasAnyDescendant(hasText("Zimny ogrodnik."))).fetchSemanticsNode().root as ViewRootForTest
        screen.runOnUiThread { bubble.view.rootView.dispatchTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_OUTSIDE, 0f, 0f, 0)) }
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Zimny ogrodnik.").fetchSemanticsNodes().isEmpty() }
        screen.onNodeWithText("Szczegóły dnia").performScrollTo().performClick()
        screen.onAllNodesWithText("Pankracy").onLast().performScrollTo().performClick()
        await("Coroczna data")
        // Not the note "Usuń suche gałęzie." behind the sheet.
        screen.onNodeWithText("Usuń").performClick()
        await("Usunąć tę datę?")
        screen.onAllNodesWithText("Usuń").onLast().performClick()
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Pankracy").fetchSemanticsNodes().isEmpty() }
        assertTrue("DELETE /v1/gardens/g1/yearly-dates/d1" in FakeServer.requests)
    }

    @Test
    fun `short works of a month`() {
        await("Podlewanie")
        tap("Kalendarz")
        await("Więcej")
        picture("month-works")
        tap("Więcej")
        await("Naostrz sekator")
        tap("Naostrz sekator")
        await("1/3")
        picture("month-works-done")
        assertEquals("""{"year":${YearMonth.now().year},"id":"m3","work":"Naostrz sekator","done":true}""", FakeServer.changes.single())
        tap("Naostrz sekator")
        await("0/3")
        FakeServer.changes.clear()
        val next = YearMonth.now().plusMonths(1)
        tapIcon("Następny miesiąc")
        await(next.title())
        // The only button for new work: of a day, or of the month looked at.
        assertEquals(0, screen.onAllNodesWithText("Prace bez", substring = true).fetchSemanticsNodes().size)
        tap("Praca")
        await("W miesiącu: ${next.title().lowercase()}")
        await("Wskazówka na cały miesiąc.")
        screen.onNode(hasSetTextAction()).performTextInput("Bielenie pni\n\nPrzegląd narzędzi")
        picture("month-works-edit", "Co chcesz zrobić?")
        tapLast("Zapisz")
        await("0/2")
        screen.onNodeWithText("Bielenie pni").assertIsDisplayed()
        assertEquals(2, FakeServer.requests.count { it == "POST /v1/gardens/g1/months/${next.monthValue}/works" })
        assertEquals("""{"work":"Bielenie pni","year":${next.year},"yearly":false}""", FakeServer.bodies.first())
        // Only in that year.
        val month = FakeServer.months.first { it.month == next.monthValue }
        assertEquals(listOf(true, false, false), listOf(0, 1, -1).map { month.entries[0].isFor(next.year + it) })
    }

    @Test
    fun `a work of a month that comes back is deleted from one year, from later ones or from all`() {
        val now = YearMonth.now()
        FakeServer.months = listOf(MonthWorks(now.monthValue, listOf(MonthWork("w1", "Bielenie pni", now.year - 2, done = listOf(now.year - 1)), MonthWork("w2", "Naostrz sekator", now.year, now.year))))
        refresh()
        tap("Kalendarz")
        await("Bielenie pni")
        fun work() = FakeServer.months.first { it.month == now.monthValue }.entries.first { it.id == "w1" }
        fun change(name: String) { tapIcon("Zmień: $name"); await("Zmień pracę miesiąca"); screen.waitForIdle() }
        change("Bielenie pni")
        await("Co roku od ${now.year - 2}")
        tapLast("Usuń")
        await("Co usunąć?")
        for (choice in listOf("Tylko ten wpis", "Ten i kolejne", "Cała seria")) screen.onNodeWithText(choice).assertIsDisplayed()
        picture("month-work-delete", "Co usunąć?")
        // The least is chosen first.
        tapLast("Usuń")
        await("Usunięto.")
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Bielenie pni").fetchSemanticsNodes().isEmpty() }
        assertEquals(listOf(true, false, true), listOf(-1, 0, 1).map { work().isFor(now.year + it) })
        assertEquals(listOf(now.year - 1), work().done)
        // The year before still has it, ticked off.
        repeat(12) { tapIcon("Poprzedni miesiąc"); screen.waitForIdle() }
        await("Bielenie pni")
        await("1/1")
        change("Bielenie pni")
        tapLast("Usuń")
        await("Co usunąć?")
        tap("Ten i kolejne")
        tapLast("Usuń")
        screen.waitUntil(10_000) { work().untilYear == now.year - 2 }
        // One of a single year is only asked about, and can be made to come back.
        repeat(12) { tapIcon("Następny miesiąc"); screen.waitForIdle() }
        await("Naostrz sekator")
        change("Naostrz sekator")
        picture("month-work-once", "Zmień pracę miesiąca")
        tap("Co roku od")
        tapLast("Zapisz")
        screen.waitUntil(10_000) { FakeServer.months.single().entries.last().untilYear == null }
        assertEquals("""{"work":"Naostrz sekator","yearly":true}""", FakeServer.changes.last())
    }

    @Test
    fun `the calendar from January 2022`() {
        await("Podlewanie")
        tap("Kalendarz")
        await(YearMonth.now().title())
        screen.onNodeWithContentDescription("Wybierz miesiąc i rok", substring = true, useUnmergedTree = true).performClick()
        await("Wybierz miesiąc")
        screen.waitForIdle()
        picture("calendar-months", "Wybierz miesiąc")
        screen.onNode(hasScrollToNodeAction() and hasAnyDescendant(hasText("${LocalDate.now().year}")) and hasAnyAncestor(isDialog())).performScrollToNode(hasText("2022"))
        screen.onNodeWithText("2022").performClick()
        // In January the calendar under it has the word too.
        tapLast("sty")
        await("Styczeń 2022")
        tapIcon("15 stycznia")
        val list = screen.onAllNodes(hasScrollToNodeAction()).onFirst()
        list.performScrollToNode(hasText("Dodaj wydarzenie"))
        picture("calendar-2022")
        tap("Praca")
        await("Co chcesz zrobić?")
        screen.onNode(hasSetTextAction()).performTextInput("Bielenie pni")
        tapLast("Zapisz")
        screen.waitUntil(10_000) { FakeServer.bodies.any { "\"due_on\":\"2022-01-15\"" in it } }
    }

    @Test
    fun `how many plants a mark stands for, and another one like it`() {
        val groups = mapOf("l1" to 3, "l2" to 7)
        FakeServer.garden = SAMPLE.garden.copy(plants = SAMPLE.garden.plants.map { it.copy(plantCount = groups[it.id], variety = if (it.id == "apple") "Szampion" else null) })
        refresh()
        tap("Plan")
        await("Przed domem")
        screen.waitForIdle()
        picture("plan-counts")
        fun plan() = screen.onNodeWithContentDescription("Plan: Przed domem", substring = true)
        plan().performTouchInput {
            val scale = minOf(width / 12f, height / 24f) * 0.96f
            click(Offset((width - 12 * scale) / 2 + (12 - 10.5f) * scale, (height - 24 * scale) / 2 + 2.5f * scale))
        }
        await("roślin w tej grupie: 3")
        picture("plan-chosen")
        tap("Edytuj dane")
        await("(opcjonalnie)")
        val count = screen.onNode(hasSetTextAction() and hasText("Liczba roślin", substring = true))
        count.performTextReplacement("0")
        tapLast("Zapisz")
        await("Wpisz liczbę od 1")
        count.performTextReplacement("12")
        picture("plan-describe", "🪻 Lawenda")
        // Another species, of this one only.
        tap("Gatunek")
        await("Jaki to gatunek?")
        screen.waitForIdle()
        tapLast("Bazylia")
        await("Zmieni się tylko ten znacznik")
        tapLast("Zapisz")
        // Back on the same plan, with the same one chosen.
        await("roślin w tej grupie: 12")
        await("Bazylia")
        val change = json.parseToJsonElement(FakeServer.changes.single()).jsonObject
        assertEquals(listOf("basil-s", "12"), listOf("species_id", "plant_count").map { change[it]!!.jsonPrimitive.content })
        assertFalse("spread" in change)
        assertEquals(listOf("l2", "l3"), FakeServer.garden.plants.filter { it.speciesId == "lavender-s" }.map { it.id })
        tap("Edytuj znacznik")
        await("Usuń z planu")
        picture("plan-mark")
        tap("Usuń z planu")
        await("Usunąć roślinę z planu?")
        tapLast("Anuluj")
        assertTrue(FakeServer.requests.none { "DELETE" in it })
        tap("Duplikuj")
        await("Kopia: ")
        // The number is of the first one only.
        await("Nie podano")
        picture("plan-copy")
        tap("Dane kopii")
        await("Data posadzenia")
        screen.onAllNodes(hasSetTextAction()).onLast().performTextReplacement("5")
        picture("plan-copy-details", "Data posadzenia")
        tapLast("Gotowe")
        await("roślin: 5")
        tap("Zapisz i dodaj kolejną")
        await("Dodano kopię.")
        val copy = json.parseToJsonElement(FakeServer.bodies.single()).jsonObject
        assertEquals(listOf("basil-s", "3.5", "10.5", "1.0", "5", "null", "null"), listOf("species_id", "x", "y", "spread", "plant_count", "planted_on", "variety").map { copy[it]?.jsonPrimitive?.content ?: "null" })
        assertFalse("notes" in copy)
        await("Kopia: ")
        await("Nie podano")
        // Given up, nothing more is added.
        tap("Anuluj")
        await("Usuń z planu")
        assertEquals(1, FakeServer.bodies.size)
        tap("Przesuń")
        await("Przeciągnij znacznik")
        picture("plan-move")
        // What was chosen is chosen again.
        tap("Anuluj")
        await("Usuń z planu")
    }

    @Test
    fun `a month with only works without a day isn't empty`() {
        await("Podlewanie")
        val app = screen.activity.application as GardenApp
        val month = YearMonth.of(2027, 3)
        val only = SAMPLE.copy(tasks = emptyList(), equipment = emptyList(), events = emptyList())
        var shown by mutableStateOf(only.copy(months = listOf(MonthWorks(3, listOf(MonthWork("w", "Bielenie pni", 2026))))))
        var day by mutableStateOf<LocalDate?>(null)
        screen.runOnUiThread {
            screen.activity.setContent {
                val ui = Ui(app, remember { Nav() }, remember { SnackbarHostState() }, rememberCoroutineScope())
                GardenTheme { CompositionLocalProvider(LocalUi provides ui) { CalendarView(shown, month.atDay(5), day, { day = it }, month) {} } }
            }
        }
        fun texts(text: String) = screen.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().size
        await("Prace na ")
        assertEquals(0, texts("Brak "))
        await("Prace na marzec")
        picture("month-works-only")
        // Folded, only the title stays, also in other months.
        tapIcon("Zwiń prace miesiąca")
        screen.waitUntil(10_000) { texts("Bielenie pni") == 0 }
        await("0/1")
        picture("month-works-folded")
        assertTrue(app.session.worksFolded)
        tapIcon("Rozwiń prace miesiąca")
        await("Bielenie pni")
        // The next month has none at all.
        tapIcon("Następny miesiąc")
        await("Brak zaplanowanych prac w tym miesiącu.")
        assertEquals(0, texts("Prace na "))
        tapIcon("Poprzedni miesiąc")
        await("Prace na ")
        screen.waitUntil(10_000) { texts("Brak ") == 0 }
        // The last one deleted, and one with a day added.
        shown = only
        await("Brak zaplanowanych prac w tym miesiącu.")
        shown = only.copy(tasks = listOf(Task("m", TaskKind.Pruning, dueOn = month.atDay(9))))
        await("Przycinanie")
        assertEquals(0, texts("Brak "))
        day = month.atDay(10)
        await("Brak prac na ten dzień.")
    }

    @Test
    fun `an ice saint in the calendar`() {
        await("Podlewanie")
        val app = screen.activity.application as GardenApp
        val day = LocalDate.of(2026, 5, 13)
        val dates = listOf(YearlyDate("d", 5, 13, "Serwacy", "❄️", "Zimny ogrodnik."), YearlyDate("e", 5, 14, "Bonifacy", "❄️"))
        val tasks = List(3) { Task("may$it", TaskKind.Protecting, dueOn = day.plusDays(it / 2 * 7L)) } +
            List(4) { Task("more$it", TaskKind.Watering, dueOn = day.plusDays(5)) } +
            Task("saint", TaskKind.Protecting, "Zimni ogrodnicy – Bonifacy. Zabierz rozsadę na noc do domu.", dueOn = day.plusDays(1))
        screen.runOnUiThread {
            screen.activity.setContent {
                val ui = Ui(app, remember { Nav() }, remember { SnackbarHostState() }, rememberCoroutineScope())
                GardenTheme { CompositionLocalProvider(LocalUi provides ui) { CalendarView(SAMPLE.copy(garden = SAMPLE.garden.copy(location = Location("Piaseczno", 52.08, 21.02, "Europe/Warsaw"), yearlyDates = dates), tasks = tasks).withoutReminders(), day, day, {}) {} } }
            }
        }
        await("Serwacy")
        screen.onNodeWithText("Środa, 13 maja", substring = true).assertIsDisplayed()
        screen.onNodeWithText("Uprawa").assertIsDisplayed()
        picture("calendar-may")
        // What the marks mean, only when asked.
        assertEquals(0, screen.onAllNodesWithText("Informacja sezonowa").fetchSemanticsNodes().size)
        screen.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText("Oznaczenia"))
        tap("Oznaczenia")
        await("Informacja sezonowa")
        picture("calendar-signs", "Informacja sezonowa")
    }

    @Test
    fun `the same chosen day in the list and in the calendar`() {
        FakeServer.garden = SAMPLE.garden.copy(location = Location("Piaseczno", 52.08, 21.02, "Europe/Warsaw"))
        runBlocking { (screen.activity.application as GardenApp).gardens.refresh() }
        await("Podlewanie")
        val today = LocalDate.now()
        fun heading(day: LocalDate) = day.long().replaceFirstChar { it.uppercase() }
        await("−1 °C śnieg")
        await("Dziś od −5 do 1 °C")
        picture("day-list")
        tapIcon("Następny dzień")
        await(heading(today.plusDays(1)))
        await("Jutro od 0 do 4 °C")
        assertEquals(0, screen.onAllNodesWithText("−1 °C", substring = true).fetchSemanticsNodes().size)
        tapIcon("Następny dzień")
        await("Brak prognozy na ten dzień.")
        val day = today.plusDays(2)
        tap("Kalendarz")
        await(YearMonth.from(day).title())
        await(heading(day))
        await("Brak prognozy na ten dzień.")
        picture("day-calendar")
        screen.onNode(hasContentDescription(day.long(), substring = true) and isSelected()).assertExists()
        // New work is for that day.
        tap("Praca")
        await("Zaplanuj pracę")
        await(day.short())
        tap("Anuluj")
        tapIcon("Następny dzień")
        tap("Lista")
        await(heading(day.plusDays(1)))
        tap("Dzisiaj")
        await(heading(today))
    }

    @Test
    @Config(qualifiers = "w360dp-h720dp-420dpi", fontScale = 1.5f)
    fun `the chosen day and a form in large letters`() {
        FakeServer.garden = SAMPLE.garden.copy(location = Location("Piaseczno", 52.08, 21.02, "Europe/Warsaw"))
        runBlocking { (screen.activity.application as GardenApp).gardens.refresh() }
        await("−1 °C śnieg")
        screen.onNodeWithContentDescription("Następny dzień").assertIsDisplayed()
        picture("day-large")
        tapIcon("Następny dzień")
        await("Jutro od 0 do 4 °C")
        tap("Dzisiaj")
        screen.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText("🐛 Problem"))
        picture("shortcuts-large")
        tap("Praca")
        await("Zaplanuj pracę")
        screen.onNodeWithText("Anuluj").performScrollTo().assertIsDisplayed()
        screen.onNodeWithText("Zapisz").assertIsDisplayed()
        picture("task-large", "Zaplanuj pracę")
    }

    @Test
    fun `a form asks before it gives up what was typed`() {
        await("Podlewanie")
        tap("Praca")
        await("Zaplanuj pracę")
        // Nothing was typed.
        tap("Anuluj")
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Zaplanuj pracę").fetchSemanticsNodes().isEmpty() }
        tap("Praca")
        await("Zaplanuj pracę")
        screen.onNode(hasSetTextAction()).performTextInput("Kompost")
        tap("Anuluj")
        await("Porzucić zmiany?")
        picture("leaving", "Porzucić zmiany?")
        tap("Wróć do formularza")
        screen.onNode(hasSetTextAction()).assertTextContains("Kompost")
        // Touching beside the form asks too.
        screen.onNodeWithContentDescription("Zamknij arkusz").performSemanticsAction(SemanticsActions.OnClick)
        await("Porzucić zmiany?")
        tap("Porzuć")
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Zaplanuj pracę").fetchSemanticsNodes().isEmpty() }
        assertTrue(FakeServer.bodies.isEmpty())
    }

    @Test
    fun `another town is looked at for a while, and kept among favourites`() {
        FakeServer.garden = SAMPLE.garden.copy(location = Location("Piaseczno", 52.08, 21.02, "Europe/Warsaw"))
        runBlocking { (screen.activity.application as GardenApp).gardens.refresh() }
        await("pobrano ")
        val changes = FakeServer.requests.count { it == "PATCH /v1/gardens/g1" }
        fun sun() = screen.onNode(hasContentDescription("Słońce: wschód", substring = true)).fetchSemanticsNode().config[SemanticsProperties.ContentDescription].first()
        tapIcon("Następny dzień")
        val here = sun()
        tap("Piaseczno")
        await("Miejscowość i ulubione")
        screen.onNode(hasSetTextAction()).performTextInput("Rey")
        tap("Szukaj")
        await("Islandia")
        tapIcon("Dodaj do ulubionych: Reykjavík")
        picture("places", "Słońce i Księżyc")
        tap("Islandia")
        await("Reykjavík (podgląd)")
        await("Wróć do: Piaseczno")
        screen.waitUntil(10_000) { "GET /v1/places/weather/forecast" in FakeServer.requests }
        await("Jutro od 0 do 4 °C")
        val there = sun()
        assertNotEquals(here, there)
        picture("elsewhere")
        // The same under the calendar, on the same day.
        tap("Kalendarz")
        await("Wróć do: Piaseczno")
        screen.onNodeWithText("Wróć do: Piaseczno").performSemanticsAction(SemanticsActions.OnClick)
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Reykjavík", substring = true).fetchSemanticsNodes().isEmpty() }
        await("Jutro od 0 do 4 °C")
        assertEquals(here, sun())
        assertEquals(changes, FakeServer.requests.count { it == "PATCH /v1/gardens/g1" })

        // Only a button of its own moves the garden, and its former town stays at hand.
        tap("Lista")
        tap("Piaseczno")
        await("Miejscowość i ulubione")
        tap("Reykjavík")
        await("Reykjavík (podgląd)")
        tap("Reykjavík")
        await("Oglądasz teraz: Reykjavík")
        picture("place-for-good", "Słońce i Księżyc")
        tap("Ustaw na stałe dla ogrodu")
        await("miejscowość ogrodu")
        awaitIcon("Usuń z ulubionych: Piaseczno")
        assertEquals(changes + 1, FakeServer.requests.count { it == "PATCH /v1/gardens/g1" })
    }

    @Test
    fun `a copy of the garden goes on after an error`() {
        await("Podlewanie")
        openMore("Kopia ogrodu")
        await("Wybierz miejsce i zapisz")
        picture("copy")
        val app = screen.activity.application as GardenApp
        val file = File.createTempFile("copy", ".zip")
        FakeServer.copyFails = true
        app.copy.start("g1", Uri.fromFile(file), true)
        await("Nie udało się zrobić kopii.")
        picture("copy-stopped")
        FakeServer.copyFails = false
        tap("Ponów")
        await("Kopia gotowa, zapisana w wybranym miejscu. Pominięte pliki, których już nie ma w ogrodzie: 1.")
        assertEquals(1, FakeServer.requests.count { it == "GET /v1/copied/a" })
        val kept = ZipFile(file).use { zip -> zip.entries().toList().associate { it.name to zip.getInputStream(it).readBytes().decodeToString() } }
        assertEquals(mapOf("rosliny.csv" to "Róża;żółta", "zdjecia/a.jpg" to "a", "zdjecia/c.jpg" to "c"), kept)
    }

    @Test
    fun `the weather of a past day`() {
        await("Podlewanie")
        val app = screen.activity.application as GardenApp
        val day = LocalDate.of(2025, 12, 1)
        screen.runOnUiThread {
            screen.activity.setContent {
                val ui = Ui(app, remember { Nav() }, remember { SnackbarHostState() }, rememberCoroutineScope())
                var shown by remember { mutableStateOf<LocalDate?>(day) }
                GardenTheme { CompositionLocalProvider(LocalUi provides ui) { CalendarView(SAMPLE.copy(garden = SAMPLE.garden.copy(location = Location("Piaseczno", 52.08, 21.02, "Europe/Warsaw"))), LocalDate.of(2026, 1, 2), shown, { shown = it }) {} } }
            }
        }
        await("🌡️ od −3,2 do 4 °C · 🥶 przymrozek · 🌧️ 2,4 mm · ❄️ śnieg 12 cm")
        picture("weather")
        tapIcon("Następny dzień")
        // Not known is not 0.
        await("brak danych o temperaturze · bez opadów · brak danych o śniegu")
        screen.onNodeWithText("Szczegóły dnia").performScrollTo().performClick()
        screen.onNodeWithText("Pogoda w innych latach").performScrollTo().performClick()
        await("2021")
        await("brak")
        picture("weather-years", "10 lat")
        tap("10 lat")
        await("2016")
    }

    @Test
    fun `the phases of the moon are pinned to the days or taken off`() {
        await("Podlewanie")
        val app = screen.activity.application as GardenApp
        val garden = SAMPLE.garden.copy(location = Location("Piaseczno", 52.08, 21.02, "Europe/Warsaw"), restPhases = listOf(MoonPhase.FullMoon))
        screen.runOnUiThread {
            screen.activity.setContent {
                val ui = Ui(app, remember { Nav() }, remember { SnackbarHostState() }, rememberCoroutineScope())
                var shown by remember { mutableStateOf<LocalDate?>(LocalDate.of(2026, 1, 3)) }
                GardenTheme { CompositionLocalProvider(LocalUi provides ui) { CalendarView(SAMPLE.copy(garden = garden), LocalDate.of(2026, 1, 2), shown, { shown = it }) {} } }
            }
        }
        fun cell(what: String) = screen.onAllNodes(hasContentDescription("3 stycznia", substring = true) and hasContentDescription(what, substring = true)).fetchSemanticsNodes().size
        await("🌕 Pełnia, 11:03")
        fun sun() = screen.onNode(hasContentDescription("Słońce: wschód", substring = true)).fetchSemanticsNode().config[SemanticsProperties.ContentDescription].first()
        val sun = sun()
        assertEquals(1, cell("Pełnia"))
        picture("phases-pinned")
        tap("Piaseczno")
        await("Przypięte do widoku dnia i kalendarza")
        await("3 sty, 11:03")
        picture("phases-sheet", "Słońce i Księżyc")
        screen.onNodeWithContentDescription("Pokazuj fazy", substring = true).performScrollTo().performClick()
        await("Widoczne tylko tutaj")
        await("3 sty, 11:03")
        // The day of rest is told here, and nowhere else.
        await("Dzień odpoczynku")
        picture("phases-sheet-off", "Słońce i Księżyc")
        screen.onNodeWithContentDescription("Zamknij").performClick()
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Pełnia", substring = true).fetchSemanticsNodes().isEmpty() }
        // With them goes the day of rest; the hours of the sun stay as they were.
        assertEquals(0, cell("Pełnia") + cell("dzień odpoczynku"))
        assertEquals(0, screen.onAllNodesWithText("Dzień odpoczynku").fetchSemanticsNodes().size)
        assertEquals(sun, sun())
        picture("phases-off")
        assertFalse(Session(app).phases.value)
    }

    @Test
    fun `first signs of the season and conclusions for the next`() {
        await("Podlewanie")
        openMore("Sezony")
        await("Wykonane prace")
        tap("Oznaki")
        await("Pierwszy krokus")
        await("6 dni wcześniej niż w 2019")
        picture("signs")
        // Last year's name again, without typing it.
        val now = LocalDate.now()
        tap("Dodaj w ${now.year}")
        await("Z poprzednich sezonów")
        await(LocalDate.of(2021, 2, 24).short())
        typeInto("Notatka (opcjonalnie)", "na rabacie")
        picture("sign-again", "Z poprzednich sezonów")
        save()
        await("na rabacie")
        FakeServer.bodies.last().let { assertTrue(it, "\"name\":\"Pierwszy krokus\"" in it && "\"notes\":\"na rabacie\"" in it && "\"first_sign\":true" in it) }
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Dodaj w ${now.year}").fetchSemanticsNodes().isEmpty() }
        tap("Oznacz wydarzenie z kalendarza")
        await("Wybierz wydarzenie")
        tap("Pierwszy przymrozek")
        await("Pierwsza oznaka sezonu")
        picture("sign", "Wydarzenie")
        screen.onNodeWithText("Zapisz").performScrollTo().performClick()
        screen.waitUntil(10_000) { "PATCH /v1/gardens/g1/events/e1" in FakeServer.requests }
        // The form closes only after the answer.
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Zapisz").fetchSemanticsNodes().isEmpty() }

        tapIcon("Dodaj oznakę")
        await("Nazwa wydarzenia")
        screen.onNodeWithText("Nazwa wydarzenia").performTextInput("Pierwsza pszczoła")
        save()
        screen.waitUntil(10_000) { "POST /v1/gardens/g1/events" in FakeServer.requests }
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Nazwa wydarzenia").fetchSemanticsNodes().isEmpty() }

        tap("Wnioski")
        await("Z sezonu 2025")
        await("Większe odstępy między krzakami")
        picture("season-notes")
        tapIcon("Dodaj wniosek")
        await("Czego dotyczy")
        screen.onNode(hasSetTextAction() and hasText("Wniosek")).performTextInput("Kupić agrowłókninę")
        picture("season-note", "Z sezonu")
        save()
        await("Kupić agrowłókninę")
        screen.onAllNodesWithContentDescription("Menu wniosku").onLast().performClick()
        await("Przypnij")
        tap("Przypnij")
        screen.waitUntil(10_000) { "PATCH /v1/gardens/g1/season-notes/n1" in FakeServer.requests }
        assertTrue("\"pinned\":true" in FakeServer.changes.last())
        await("Przypięte")
        picture("season-notes-pinned")
        screen.onAllNodesWithContentDescription("Menu wniosku").onFirst().performClick()
        await("Odepnij")
        tap("Edytuj")
        await("Wniosek na przyszły sezon")
        tap("Usuń")
        screen.waitUntil(10_000) { "DELETE /v1/gardens/g1/season-notes/n1" in FakeServer.requests }
        await("Usunięto wniosek.")
        tap("Cofnij")
        screen.waitUntil(10_000) { "Większe odstępy" in FakeServer.bodies.last() }
    }

    @Test
    fun `a small purchase, corrected later`() {
        FakeServer.keep()
        refresh()
        openMore("Koszty ogrodu")
        await("Ziemia do pomidorów")
        val now = LocalDate.now()
        await("Z paragonem")
        picture("costs")
        val month = (screen.activity.application as TestApp).gardens.state.value.snapshot!!.costs().sum(YearMonth.now())
        await(money(month))
        tapIcon("Dodaj zakup")
        typeInto("Co kupiono", "Sekator ręczny")
        typeInto("Kwota (zł)", "30")
        screen.onNodeWithText("🧰 Sprzęt i akcesoria").assertIsSelected()
        picture("purchase", "Nowy zakup")
        tapSheet("Zapisz")
        await(money(month + 30))
        FakeServer.bodies.last().let { assertTrue(it, "\"spent_on\":\"$now\"" in it && "\"category\":\"tools\"" in it && "\"amount\":30" in it) }
        tap("Ziemia do pomidorów")
        await("Zmień zakup")
        typeInto("Kwota (zł)", "50,50")
        tapSheet("Zapisz")
        await(money(month + 35))
        tap("Cały rok ${now.year}")
        await("Nasiona sałaty")
        await(money(6.0))
        picture("costs-year")
        tap("Nasiona sałaty")
        await("Usuń zakup")
        screen.onNodeWithText("Usuń zakup").performScrollTo().performClick()
        await("Usunąć zakup?")
        tapLast("Usuń")
        screen.waitUntil(10_000) { "DELETE /v1/gardens/g1/expenses/x2" in FakeServer.requests }
    }

    /** A button at the end of a sheet's form. */
    private fun tapSheet(text: String) = ready(screen.onAllNodesWithText(text)) { it.last() }.onLast().also { runCatching { it.performScrollTo() } }.performClick()

    @Test
    fun `seeds in the bank, sown and bought again`() {
        FakeServer.keep()
        refresh()
        openMore("Bank nasion")
        await("Pomidor, Malinowy Ożarowski")
        await("Po terminie")
        picture("seeds")
        screen.onNode(hasSetTextAction()).performTextInput("ozarowski")
        await("Wyniki: 1")
        tapLast("Malinowy Ożarowski")
        await("Zaplanuj siew")
        picture("seeds-card", "Zaplanuj siew")
        tap("Otwarte")
        screen.waitUntil(10_000) { FakeServer.changes.lastOrNull()?.contains("opened") == true }
        tap("Zaplanuj siew")
        await("Zaplanuj pracę")
        await("Siew: Malinowy Ożarowski")
        await("Dotyczy: 🍅 Pomidor")
        picture("seeds-sowing", "Zaplanuj pracę")
        tapSheet("Zapisz")
        screen.waitUntil(10_000) { "POST /v1/gardens/g1/tasks" in FakeServer.requests }
        FakeServer.bodies.last().let { assertTrue(it, "\"kind\":\"sowing\"" in it && "Malinowy Ożarowski" in it) }
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Zaplanuj pracę").fetchSemanticsNodes().isEmpty() }
        tapLast("Malinowy Ożarowski")
        await("Dodaj do listy zakupów")
        tap("Dodaj do listy zakupów")
        await("Co kupić")
        await("Nasiona: Pomidor, Malinowy Ożarowski")
        tapSheet("Zapisz")
        screen.waitUntil(10_000) { "POST /v1/gardens/g1/shopping-items" in FakeServer.requests }
        // Own seeds need no photo and no date; nothing is planted.
        FakeServer.requests.clear()
        tapIcon("Dodaj nasiona")
        await("Nowe nasiona")
        tap("Gatunek")
        await("Jakie to nasiona?")
        tapLast("Lawenda")
        screen.onNode(hasText("Z własnych zbiorów") and isToggleable()).performScrollTo().performClick()
        picture("seeds-new", "Nowe nasiona")
        tapSheet("Zapisz")
        screen.waitUntil(10_000) { "POST /v1/gardens/g1/seeds" in FakeServer.requests }
        FakeServer.bodies.last().let { assertTrue(it, "\"own\":true" in it && "\"species_id\":\"lavender-s\"" in it && "\"expires_on\":null" in it) }
        assertTrue(FakeServer.requests.none { it.startsWith("POST") && ("plants" in it || "tasks" in it) })
    }

    @Test
    fun `a harvest from a plant's card and from the gallery`() {
        FakeServer.keep()
        refresh()
        tapLast("Rośliny")
        await("Wszystkie: ")
        tap("Pomidor")
        await("Zapisz zbiór")
        tap("Zapisz zbiór")
        await("Nowy zbiór")
        tapIcon("Smak 4 z 5")
        tap("Średni")
        picture("harvest", "Nowy zbiór")
        tapSheet("Zapisz")
        screen.waitUntil(10_000) { "POST /v1/gardens/g1/harvests" in FakeServer.requests }
        FakeServer.bodies.last().let { assertTrue(it, "\"taste\":4" in it && "\"crop_size\":\"medium\"" in it && "\"weight_kg\":null" in it) }
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Nowy zbiór").fetchSemanticsNodes().isEmpty() }
        openPart("Zbiory")
        await("Zapisz kolejny zbiór")
        await("Słodkie, prosto z krzaka.")
        picture("plant-harvests")
        tapIcon("Wstecz")

        // A photo that is in the garden already shows a harvest and isn't added again.
        val photos = FakeServer.photos.size
        tapLast("Galeria")
        awaitIcon("Importuj zdjęcia z telefonu")
        // The latest one is of a pest.
        screen.onAllNodesWithContentDescription("Zdjęcie: ", substring = true)[1].performClick()
        await("Zapisz zbiór")
        picture("viewer-harvest")
        tap("Zapisz zbiór")
        await("Nowy zbiór")
        awaitIcon("Zdejmij zdjęcie ze zbioru")
        tapIcon("Smak 5 z 5")
        picture("harvest-photo", "Nowy zbiór")
        tapSheet("Zapisz")
        await("Zbiór z ")
        assertEquals(photos, FakeServer.photos.size)
        assertEquals(FakeServer.harvests.last().id, FakeServer.photos.single { it.harvestId != null }.harvestId)
        assertTrue(FakeServer.requests.none { it == "POST /v1/gardens/g1/photos" })
        tapIcon("Wstecz")
        openMore("Zbiory i smaki")
        await("Pomidor")
        picture("harvests")
    }

    @Test
    fun `only a photo of a plant can become a harvest`() {
        val day = LocalDate.now().minusDays(1)
        val bird = Photo("b1", "", null, day, notes = "Szczygieł", sectionId = SAMPLE.garden.sections[0].id)
        fun show(vararg photos: Photo) {
            FakeServer.photos = photos.toList()
            runBlocking { (screen.activity.application as GardenApp).gardens.refresh() }
        }
        await("Podlewanie")
        show(bird, Photo("b2", "tomato-s", null, day.minusDays(1), notes = "Krzak"))
        tapLast("Galeria")
        awaitIcon("Importuj zdjęcia z telefonu")
        screen.onAllNodesWithContentDescription("Zdjęcie: ", substring = true).onFirst().performClick()
        fun offered() = screen.onAllNodesWithText("Zapisz zbiór").fetchSemanticsNodes().isNotEmpty()
        await("Szczygieł")
        assertFalse(offered())
        picture("viewer-bird")
        screen.onRoot().performTouchInput { swipeRight() }
        await("Krzak")
        await("Zapisz zbiór")
        screen.onRoot().performTouchInput { swipeLeft() }
        await("Szczygieł")
        screen.waitUntil(10_000) { !offered() }
        // It is of the plant it sits on, and then it isn't any more.
        show(bird.copy(speciesId = "tomato-s"), Photo("b2", "tomato-s", null, day.minusDays(1), notes = "Krzak"))
        await("Zapisz zbiór")
        show(bird, Photo("b2", "tomato-s", null, day.minusDays(1), notes = "Krzak"))
        screen.waitUntil(10_000) { !offered() }
        await("Szczygieł")
    }

    @Test
    fun `an album of harvests with photos, filters and a cover`() {
        val year = LocalDate.now().year - 1
        val long = "Pierwsze były drobne, ale z każdym tygodniem lepsze. ".repeat(8).trim()
        FakeServer.harvests = listOf(
            Harvest("h1", "tomato-s", null, "Malinowy", harvestedOn = LocalDate.of(year, 7, 12), lastOn = LocalDate.of(year, 9, 30), taste = 4, cropSize = CropSize.Abundant, growAgain = GrowAgain.Yes, notes = long),
            Harvest("h2", "apple-s", null, harvestedOn = LocalDate.of(year - 1, 9, 10), taste = 5, growAgain = GrowAgain.Maybe),
        )
        FakeServer.photos = listOf("f1", "f2").mapIndexed { i, id -> Photo(id, "tomato-s", null, LocalDate.of(year, 7, 12 + i), harvestId = "h1") }
        refresh()
        openMore("Zbiory i smaki")
        await("12 lipca – 30 września $year (81 dni)")
        await("1/2")
        picture("album")
        screen.onNode(hasScrollToNodeAction() and hasAnyDescendant(hasText("Czytaj więcej"))).performScrollToNode(hasText("Czytaj więcej"))
        tap("Czytaj więcej")
        await("Zwiń")
        tapIcon("Zmień zbiór")
        await("Okres zbiorów")
        picture("harvest-edit", "Zbiór")
        screen.onNodeWithText("Ustaw jako okładkę").performScrollTo().performClick()
        screen.onNodeWithText("Cechy smaku").performScrollTo().performClick()
        screen.onNodeWithText("słodki").performScrollTo().performClick()
        screen.onNodeWithText("soczysty").performScrollTo().performClick()
        picture("harvest-traits", "Zbiór")
        tapSheet("Zapisz")
        screen.waitUntil(10_000) { "PATCH /v1/gardens/g1/harvests/h1" in FakeServer.requests }
        FakeServer.changes.last().let { assertTrue(it, "\"traits\":[\"słodki\",\"soczysty\"]" in it && "\"cover_photo_id\":\"f2\"" in it && "\"last_on\":\"$year-09-30\"" in it && long in it) }
        await("słodki, soczysty")
        // Of one season, only those to be planted again, the best first.
        screen.onNode(hasScrollToNodeAction() and hasAnyDescendant(hasContentDescription("Zmień zbiór"))).performScrollToNode(hasText("Wszystkie"))
        tap("${year - 1}")
        await("Może posadzę ponownie")
        screen.onNode(hasText("Posadzę ponownie") and hasClickAction()).performClick()
        await("Nie ma takiego zbioru.")
        screen.onNode(hasText("Wszystkie") and hasClickAction()).performClick()
        await("81 dni")
        tap("Sortuj: data")
        tap("Smak")
        await("Sortuj: smak")
        picture("album-taste")
    }

    @Test
    fun `a crop with its sowing in the calendar and what was learnt before`() {
        val year = LocalDate.now().year + 1
        val sowing = SAMPLE.tasks.first().copy(id = "sow", kind = TaskKind.Sowing, notes = "Skrzynia", speciesId = "tomato-s", plantId = null, dueOn = LocalDate.of(year, 3, 1), doneOn = null)
        FakeServer.tasks = FakeServer.tasks + sowing
        FakeServer.beds = listOf(Bed("b1", "front", "☀️", crops = listOf(Crop("k1", "b1", "tomato-s", year, Stage.Main, LocalDate.of(year, 3, 1), LocalDate.of(year + 1, 2, 1), taskIds = listOf("sow")))))
        refresh()
        openMore("Grządki i skrzynie")
        await("☀️ Miejsce bez nazwy")
        tap("Dodaj nazwę")
        await("Ikona ☀️ zostanie przed nazwą.")
        typeInto("Nazwa skrzyni lub grządki", "Słoneczna")
        picture("bed-name", "Zmień miejsce")
        save()
        screen.waitUntil(10_000) { "PATCH /v1/gardens/g1/beds/b1" in FakeServer.requests }
        assertTrue("\"name\":\"☀️ Słoneczna\"" in FakeServer.changes.last())
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Zmień miejsce").fetchSemanticsNodes().isEmpty() }
        // The 12 months from today may end before it.
        tap("Cały rok")
        tapIcon("Następny rok")
        tapIcon("Pomidor, planowana")
        await("Wniosek z sezonu 2025")
        await("Większe odstępy między krzakami")
        await("1 mar $year")
        await("1 lut ${year + 1}")
        await("Najważniejsza uprawa sezonu")
        await("Połączono z kalendarzem")
        await("🌰 Siew, 1 marca $year")
        // Nothing looks like a step that is still to be done.
        assertEquals(0, screen.onAllNodes((hasText("Siew") or hasText("Sadzenie")) and hasClickAction()).fetchSemanticsNodes().size)
        picture("crop-learnt", "Początek uprawy")
        screen.onNodeWithText("Dodaj inną czynność").performScrollTo().performClick()
        screen.onNodeWithText("Połącz z innym wpisem").performScrollTo()
        screen.onNode(hasText("Sadzenie", substring = true) and hasClickAction()).performScrollTo().performClick()
        await("Dzień: sadzenie")
        picture("crop-linked", "Połączono z kalendarzem")
        screen.onNode(hasText("🌱 Sadzenie") and hasClickAction()).performScrollTo().performClick()
        // Another plant, another hint.
        screen.onNodeWithText("Co rośnie").performScrollTo().performClick()
        await("Co dodajesz na plan?")
        screen.onAllNodesWithText("Lawenda").onLast().performClick()
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Wniosek z sezonu 2025", substring = true).fetchSemanticsNodes().isEmpty() }
        // Without choosing anything else, saving adds no work to the calendar.
        tapSheet("Zapisz")
        screen.waitUntil(10_000) { "PATCH /v1/gardens/g1/crops/k1" in FakeServer.requests }
        assertTrue("\"task_ids\":[\"sow\"]" in FakeServer.changes.last())
        assertTrue(FakeServer.requests.none { it == "POST /v1/gardens/g1/tasks" })
    }

    @Test
    fun `tomatoes planned after lettuce in the same bed`() {
        val year = LocalDate.now().year + 1
        FakeServer.beds = listOf(Bed("b1", "front", "Skrzynia przy tarasie", crops = listOf(
            Crop("k1", "b1", "lavender-s", year, Stage.Before, LocalDate.of(year, 4, 1), LocalDate.of(year, 6, 20)),
            Crop("k2", "b1", "apple-s", year - 1, Stage.Main, LocalDate.of(year - 1, 1, 1), LocalDate.of(year - 1, 1, 1)),
        )))
        refresh()
        openMore("Grządki i skrzynie")
        await("Skrzynia przy tarasie")
        // The 12 months from today may end before it.
        tap("Cały rok")
        tapIcon("Następny rok")
        awaitIcon("Lawenda, planowana, przedplon, 1 kwi – ${LocalDate.of(year, 6, 20).short()}")
        await("Wolna do 31 marca $year")
        await("Wolna od 21 czerwca $year")
        picture("timeline")
        openBed("Skrzynia przy tarasie")
        await("Oś czasu")
        tap("Cały rok")
        tapIcon("Następny rok")
        awaitIcon("Lawenda, planowana, przedplon, 1 kwi – ${LocalDate.of(year, 6, 20).short()}")
        picture("timeline-bed")
        // The button begins with the first free time, which ends before the lettuce; nothing is saved by opening the form.
        screen.onNodeWithText("Zaplanuj kolejną uprawę").performScrollTo().performClick()
        await("Wolne w $year: 1 sty – ")
        await(LocalDate.of(year, 3, 31).short())
        screen.onAllNodesWithContentDescription("Zamknij").onLast().performClick()
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Co rośnie").fetchSemanticsNodes().isEmpty() }
        // Touching July right of the bar begins on its first day, and June on the first free one.
        fun touch(day: LocalDate) {
            val bar = screen.onNodeWithContentDescription("Lawenda, planowana", substring = true).fetchSemanticsNode().boundsInRoot
            val perDay = bar.width / 81
            screen.onRoot().performTouchInput { click(Offset(bar.left + perDay * (ChronoUnit.DAYS.between(LocalDate.of(year, 4, 1), day) + 0.5f), bar.center.y)) }
        }
        touch(LocalDate.of(year, 7, 9))
        await(LocalDate.of(year, 7, 1).short())
        screen.onAllNodesWithContentDescription("Zamknij").onLast().performClick()
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Co rośnie").fetchSemanticsNodes().isEmpty() }
        touch(LocalDate.of(year, 6, 25))
        await("Co rosło tu wcześniej")
        await(LocalDate.of(year, 6, 21).short())
        tap("Co rośnie")
        await("Co dodajesz na plan?")
        screen.onAllNodesWithText("Pomidor").onLast().performClick()
        val app = screen.activity.application as TestApp
        assertEquals(1, app.gardens.state.value.snapshot!!.beds[0].crops.count { it.year == year })
        tapSheet("Zapisz")
        screen.waitUntil(10_000) { "POST /v1/gardens/g1/beds/b1/crops" in FakeServer.requests }
        FakeServer.bodies.last().let { assertTrue(it, "\"grown_from\":\"$year-06-21\"" in it && "\"companion\":false" in it && "\"year\":$year" in it) }
        await("Wolna do 31 marca $year")
        // Too early, which is explained and can be put right; growing together on purpose is no mistake.
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Co rośnie").fetchSemanticsNodes().isEmpty() }
        FakeServer.beds = FakeServer.beds.map { it.copy(crops = it.crops + Crop("k3", "b1", "tomato-s", year, Stage.Main, LocalDate.of(year, 6, 10), LocalDate.of(year, 9, 30))) }
        runBlocking { app.gardens.refresh() }
        awaitIcon("Pomidor, planowana, plon główny, 10 cze – ${LocalDate.of(year, 9, 30).short()}")
        picture("timeline-overlap")
        tapIcon("Pomidor, planowana")
        await("Miejsce jest wtedy zajęte")
        await("Wspólne dni: 10 cze – ")
        picture("crop-overlap", "Co rosło tu wcześniej")
        screen.onNode(hasText("Współuprawa") and isToggleable()).performScrollTo().performClick()
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Wspólne dni", substring = true).fetchSemanticsNodes().isEmpty() }
        screen.onNode(hasText("Współuprawa") and isToggleable()).performScrollTo().performClick()
        await("Wspólne dni")
        screen.onNodeWithText("Zacznij ${LocalDate.of(year, 6, 21).short()}").performScrollTo().performClick()
        await("Zapisz i zaplanuj następną")
        screen.onNodeWithText("Zapisz i zaplanuj następną").performScrollTo().performClick()
        screen.waitUntil(10_000) { "PATCH /v1/gardens/g1/crops/k3" in FakeServer.requests }
        FakeServer.changes.last().let { assertTrue(it, "\"grown_from\":\"$year-06-21\"" in it && "\"grown_to\":\"$year-10-11\"" in it) }
        await("Wybierz roślinę")
        await(LocalDate.of(year, 10, 12).short())
    }

    @Test
    fun `a year in numbers, compared with the one before`() {
        await("Podlewanie")
        openMore("Sezony")
        await("Wykonane prace")
        picture("year")
        val year = LocalDate.now().year
        screen.onNodeWithContentDescription("Poprzedni rok").performClick()
        await("${year - 2}: brak danych")
        tap("Wykonane prace")
        await("Naprawa płotu")
        picture("year-works")
        tap("Naprawa płotu")
        await("Zmień pracę")
    }

    @Test
    fun `what grew in a bed, and what will`() {
        await("Podlewanie")
        openMore("Sezony")
        await("Płodozmian")
        tap("Płodozmian")
        await("Skrzynia przy tarasie")
        picture("beds")
        openBed("Skrzynia przy tarasie")
        picture("bed")
        screen.onNode(hasScrollToNodeAction() and hasAnyDescendant(hasText("Oś czasu"))).performScrollToNode(hasText("Dwa krzaki obok siebie"))
        screen.onNode(hasScrollToNodeAction() and hasAnyDescendant(hasText("Dwa krzaki obok siebie"))).performScrollToNode(hasText("Zobacz wpis w kalendarzu"))
        picture("bed-crops")
        screen.onNode(hasScrollToNodeAction() and hasAnyDescendant(hasText("Dwa krzaki obok siebie"))).performScrollToIndex(0)
        val next = LocalDate.now().year + 1
        tap("Zaplanuj na $next")
        await("Co rosło tu wcześniej")
        tap("Co rośnie")
        await("Co dodajesz na plan?")
        screen.onAllNodesWithText("Pomidor").onLast().performClick()
        await("Ta sama uprawa była tu w ${next - 1}, ${next - 2}.")
        tap("Połącz z wpisem z kalendarza")
        await("Wybierz pracę albo wydarzenie")
        screen.onAllNodesWithText("Pierwszy przymrozek", substring = true).onLast().performScrollTo().performClick()
        await("Odłącz wpis")
        picture("crop", "Co rosło tu wcześniej")
        screen.onNodeWithText("Zapisz").performScrollTo().performClick()
        await("planowana")
        assertTrue("POST /v1/gardens/g1/beds/b1/crops" in FakeServer.requests)
        assertTrue("\"event_ids\":[\"e1\"]" in FakeServer.bodies.last() && "\"year\":$next" in FakeServer.bodies.last())

        // A bed that isn't on the plan gets its place there.
        tapIcon("Wstecz")
        await("Szklarnia, lewa strona")
        openBed("Szklarnia, lewa strona")
        await("Zaznacz na planie")
        tap("Zaznacz na planie")
        await("Zaznacz tutaj")
        screen.onNode(hasSetTextAction() and hasText("Szerokość, m")).performTextReplacement("1,5")
        picture("bed-placing")
        tap("Zaznacz tutaj")
        await("Historia upraw")
        assertTrue("PATCH /v1/gardens/g1/beds/b2" in FakeServer.requests && "\"width\":1.5" in FakeServer.bodies.last())
        picture("bed-on-plan")
    }

    @Test
    fun `a plant through the years`() {
        await("Podlewanie")
        tap("Rośliny")
        await("Jeszcze nieposadzone")
        picture("plants")
        tap("Jabłoń")
        await("Od dziadka.")
        picture("plant")
        tap("Galeria")
        await("Od początku")
        picture("gallery")
        tap("Porównaj")
        await("Wcześniej")
        picture("compare")
        tapIcon("Wstecz")
        await("Od początku")
        tapIcon("Zdjęcie: ")
        await("po posadzeniu")
        picture("viewer")
        // A touch hides both bars, which stay hidden from photo to photo until another touch.
        val count = screen.onNodeWithText(" / 6", substring = true).fetchSemanticsNode().config[SemanticsProperties.Text].first().text
        fun bars() = screen.onAllNodesWithContentDescription("Wstecz").fetchSemanticsNodes().size + screen.onAllNodesWithText(" / 6", substring = true).fetchSemanticsNodes().size
        val whole = screen.onAllNodes(isRoot()).onFirst()
        fun touch() { whole.performTouchInput { click(center) }; screen.mainClock.advanceTimeBy(1_000); screen.waitForIdle() }
        touch()
        assertEquals(0, bars())
        picture("viewer-bare")
        whole.performTouchInput { swipeRight() }
        screen.waitForIdle()
        whole.performTouchInput { swipeRight() }
        screen.waitForIdle()
        assertEquals(0, bars())
        // Zooming isn't a touch, but a zoomed picture can be touched too.
        whole.performTouchInput { doubleClick(center) }
        screen.mainClock.advanceTimeBy(1_000)
        assertEquals(0, bars())
        touch()
        assertEquals(2, bars())
        touch()
        whole.performTouchInput { doubleClick(center) }
        screen.mainClock.advanceTimeBy(1_000)
        whole.performTouchInput { pinch(center - Offset(40f, 0f), center - Offset(120f, 0f), center + Offset(40f, 0f), center + Offset(120f, 0f)) }
        whole.performTouchInput { doubleClick(center) }
        screen.mainClock.advanceTimeBy(1_000)
        screen.waitForIdle()
        assertEquals(0, bars())
        touch()
        assertEquals(2, bars())
        assertEquals(0, screen.onAllNodesWithText(count).fetchSemanticsNodes().size)
        repeat(2) { whole.performTouchInput { swipeLeft() }; screen.waitForIdle() }
        assertEquals(2, bars())
        tapIcon("Zmień datę i notatkę")
        await("Edytuj zdjęcie")
        picture("photo-edit", "Edytuj zdjęcie")
        screen.onNode(hasText("Jabłoń", substring = true) and !hasText("›", substring = true) and hasClickAction()).performClick()
        await("Szukaj rośliny")
        picture("photo-subject", "Szukaj rośliny")
        tapLast("Cały ogród")
        await("Cały ogród")
        save()
        screen.waitUntil(10_000) { FakeServer.changes.isNotEmpty() }
        assertTrue("\"species_id\":null" in FakeServer.changes.single())
    }

    @Test
    @Config(qualifiers = "w740dp-h360dp-land")
    fun `a photo on a phone turned on its side`() {
        val app = screen.activity.application as GardenApp
        screen.waitUntil(10_000) { app.gardens.state.value.snapshot != null }
        screen.runOnUiThread {
            screen.activity.setContent {
                val ui = Ui(app, remember { Nav().apply { open(Screen.Viewer(Subject(""), "f6", filter = PhotoFilter())) } }, remember { SnackbarHostState() }, rememberCoroutineScope())
                val snapshot = app.gardens.state.collectAsState().value.snapshot!!
                GardenTheme { CompositionLocalProvider(LocalUi provides ui) { (ui.nav.current as? Screen.Viewer)?.let { ViewerScreen(snapshot, shownPhotos(snapshot, emptyList()), it) } } }
            }
        }
        await("Lawenda")
        picture("viewer-land")
        // One line under the photo, so that it isn't covered.
        assertTrue(screen.onNodeWithText("Lawenda", substring = true).getBoundsInRoot().let { it.bottom - it.top } < 50.dp)
    }

    @Test
    fun `what a photo is assigned to, and how its plant grew`() {
        val apple = SAMPLE.garden.plants.first { it.id == "apple" }
        val today = LocalDate.now()
        // Another apple tree, and a photo of this one from before it was planted here.
        FakeServer.garden = SAMPLE.garden.copy(plants = SAMPLE.garden.plants + apple.copy(id = "apple2", x = 9.0))
        val long = "Pierwsze kwiaty po zimie. ".repeat(12).trim()
        FakeServer.photos = SAMPLE.photos.map { if (it.id == "f6") it.copy(notes = long) else it } +
            Photo("g1", "apple-s", "apple2", today.minusDays(30)) + Photo("g2", "apple-s", "apple", today.minusYears(4))
        refresh()
        tap("Galeria")
        await("Wszystkie: ")
        fun view(id: String) = screen.runOnUiThread {
            screen.activity.setContent {
                val nav = remember(id) { Nav().apply { open(Screen.Viewer(Subject(""), id, filter = PhotoFilter())) } }
                val app = screen.activity.application as GardenApp
                val ui = Ui(app, nav, remember { SnackbarHostState() }, rememberCoroutineScope())
                val snapshot = app.gardens.state.collectAsState().value.snapshot!!
                val all = shownPhotos(snapshot, emptyList())
                val kept = rememberSaveableStateHolder()
                GardenTheme {
                    CompositionLocalProvider(LocalUi provides ui) {
                        BackHandler { nav.back() }
                        val open = nav.current
                        kept.SaveableStateProvider("$id ${nav.stack.size} $open") {
                            when (open) {
                                is Screen.Viewer -> ViewerScreen(snapshot, all, open)
                                is Screen.Growth -> GrowthScreen(snapshot, all, open.plant)
                                is Screen.Compare -> CompareScreen(snapshot, all, open)
                                else -> Unit
                            }
                        }
                    }
                }
            }
        }
        // With a section and a long note.
        view("f6")
        await("Lawenda")
        assertEquals(1, screen.onAllNodesWithText("Lawenda", substring = true).fetchSemanticsNodes().size)
        awaitIcon("Strefa")
        await("Rozwiń")
        picture("viewer-facts")
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_USER, screen.activity.requestedOrientation)
        val top = screen.onNodeWithText("Lawenda\u00a0›").getBoundsInRoot().top
        tap("Rozwiń")
        await("Zwiń")
        assertTrue(screen.onNodeWithText("Lawenda\u00a0›").getBoundsInRoot().top < top)
        picture("viewer-note")
        // The next one is of no plant, and the one after it of a tree without a section or a note.
        screen.onAllNodes(isRoot()).onFirst().performTouchInput { swipeLeft() }
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Lawenda\u00a0›").fetchSemanticsNodes().isEmpty() }
        assertEquals(0, screen.onAllNodesWithText("Jabłoń\u00a0›").fetchSemanticsNodes().size + screen.onAllNodesWithText("Ogród").fetchSemanticsNodes().size)
        screen.onAllNodes(isRoot()).onFirst().performTouchInput { swipeLeft() }
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Jabłoń\u00a0›").fetchSemanticsNodes().size == 1 && screen.onAllNodesWithText("Lawenda\u00a0›").fetchSemanticsNodes().isEmpty() }
        assertEquals(0, screen.onAllNodesWithText("Zwiń").fetchSemanticsNodes().size + screen.onAllNodesWithText("Rozwiń").fetchSemanticsNodes().size)
        assertEquals(0, screen.onAllNodesWithContentDescription("Strefa").fetchSemanticsNodes().size)
        val count = screen.onNodeWithText(" / ", substring = true).fetchSemanticsNode().config[SemanticsProperties.Text].first().text
        tap("po posadzeniu")
        await("Historia wzrostu")
        // Six of this tree since it was planted, none of the other.
        await("6 zdjęć")
        screen.onNodeWithText("Porównaj").assertIsNotEnabled()
        val thumbs = { screen.onAllNodesWithContentDescription("Zdjęcie: ", substring = true) }
        thumbs()[0].performClick()
        thumbs()[2].performClick()
        thumbs()[3].performClick()
        await("Wybrane: 2")
        picture("growth")
        tap("Porównaj")
        await("Dopasuj kadr")
        picture("growth-compared")
        assertEquals(0, screen.onAllNodesWithText("Kiedyś i dziś").fetchSemanticsNodes().size)
        tapIcon("Wstecz")
        await("Wybrane: 2")
        tapIcon("Wstecz")
        await(count)
        // The only one of a tree is shown without comparing.
        view("g1")
        await("po posadzeniu")
        tap("po posadzeniu")
        await("1 zdjęcie")
        assertEquals(0, screen.onAllNodesWithText("Porównaj").fetchSemanticsNodes().size)
        picture("growth-one")
    }

    /** From a photo to what is known of its plant and back to the same photo. */
    private fun plantOfPhoto(name: String) {
        val app = screen.activity.application as GardenApp
        val today = LocalDate.now()
        FakeServer.photos = SAMPLE.photos + Photo("g1", "lavender-s", "l1", today.minusDays(2)) + Photo("g2", "lavender-s", takenOn = today.minusDays(1)) + Photo("g3", takenOn = today)
        screen.waitUntil(10_000) { app.gardens.state.value.snapshot != null }
        runBlocking { app.gardens.refresh() }
        tapLast("Galeria")
        await("Wszystkie: ")
        screen.onAllNodesWithContentDescription("Zdjęcie: ", substring = true).onFirst().performClick()
        fun number() = screen.onNodeWithText(" / ", substring = true).fetchSemanticsNode().config[SemanticsProperties.Text].first().text.substringBefore(" /").toInt()
        fun swipe(back: Boolean = true) { screen.onAllNodes(isRoot()).onFirst().performTouchInput { if (back) swipeRight() else swipeLeft() }; screen.waitForIdle() }
        fun closed() = screen.waitUntil(10_000) { screen.onAllNodes(isRoot()).fetchSemanticsNodes().size == 1 }
        await(" / ")
        val last = number()
        // Of no plant, so there is nothing to open.
        assertEquals(0, screen.onAllNodesWithText("›", substring = true).fetchSemanticsNodes().size)
        swipe()
        await("Lawenda\u00a0›")
        assertEquals(last - 1, number())
        // Of the species only: the plant is chosen first, and nothing about the photo changes.
        tap("Lawenda\u00a0›")
        await("Wybierz okaz")
        picture("$name-which", "Tagi gatunku")
        tapIcon("Zamknij")
        closed()
        assertEquals(last - 1, number())
        swipe()
        screen.waitUntil(10_000) { number() == last - 2 }
        // Of one plant, which is chosen at once.
        tap("Lawenda\u00a0›")
        await("Odmiana (opcjonalnie)")
        assertEquals(0, screen.onAllNodesWithText("Wybierz okaz", substring = true).fetchSemanticsNodes().size)
        await("Cała karta")
        picture("$name-plant", "Odmiana (opcjonalnie)")
        FakeServer.changes.clear()
        screen.onNode(hasSetTextAction() and hasText("Odmiana (opcjonalnie)")).performTextInput("Hidcote")
        // Leaving for the card would lose it.
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Cała karta", substring = true).fetchSemanticsNodes().isEmpty() }
        // The name can be corrected over it, without losing what was typed.
        screen.onNodeWithContentDescription("Zmień nazwę i ikonę: Lawenda").performScrollTo().performClick()
        await("To wspólna pozycja katalogu")
        screen.onNode(hasSetTextAction() and hasText("Nazwa")).performTextReplacement("Lawenda wąskolistna")
        screen.onAllNodesWithText("Zapisz").onLast().performScrollTo().performClick()
        screen.waitUntil(10_000) { screen.onAllNodesWithText("To wspólna pozycja", substring = true).fetchSemanticsNodes().isEmpty() }
        screen.onNode(hasSetTextAction() and hasText("Odmiana (opcjonalnie)")).assertTextContains("Hidcote")
        screen.onAllNodesWithText("Zapisz").onLast().performScrollTo().performClick()
        closed()
        await("Lawenda wąskolistna\u00a0›")
        assertEquals(last - 2, number())
        assertEquals("Hidcote", json.parseToJsonElement(FakeServer.changes.last()).jsonObject["variety"]!!.jsonPrimitive.content)
        assertTrue(FakeServer.requests.any { it == "PATCH /v1/gardens/g1/plants/l1" } && FakeServer.requests.none { it.startsWith("PATCH") && ("/photos/" in it || "/plants/l2" in it || "/plants/l3" in it) })
        picture("$name-back")
        // The whole card is a step away, and going back leads to the photo again.
        tap("Lawenda wąskolistna\u00a0›")
        await("Cała karta")
        screen.onNodeWithText("Cała karta", substring = true).performScrollTo().performClick()
        awaitIcon("Menu")
        closed()
        back()
        await("Lawenda wąskolistna\u00a0›")
        assertEquals(last - 2, number())
        swipe(back = false)
        screen.waitUntil(10_000) { number() == last - 1 }
    }

    @Test
    @Config(qualifiers = "w360dp-h720dp-420dpi")
    fun `from a photo to its plant and back`() { plantOfPhoto("photo-plant") }

    @Test
    @Config(qualifiers = "w360dp-h720dp-420dpi", fontScale = 1.5f)
    fun `from a photo to its plant and back in large letters`() { plantOfPhoto("photo-plant-large") }

    /** Corrects the name of a plant from the views that show it, which stay as they were. */
    private fun namesCorrected(name: String) {
        val app = screen.activity.application as GardenApp
        val long = "Trzmielina pospolita Red Cascade"
        FakeServer.garden = SAMPLE.garden.copy(species = SAMPLE.garden.species.map { if (it.id == "lavender-s") it.copy(name = long) else it })
        screen.waitUntil(10_000) { app.gardens.state.value.snapshot != null }
        runBlocking { app.gardens.refresh() }
        fun pencil(of: String) = "Zmień nazwę i ikonę: $of"
        fun correct(from: String, to: String?) {
            awaitIcon(pencil(from))
            tapIcon(pencil(from))
            await("To wspólna pozycja katalogu")
            if (to != null) screen.onNode(hasSetTextAction() and hasText("Nazwa")).performTextReplacement(to)
            screen.onAllNodesWithText(if (to == null) "Anuluj" else "Zapisz").onLast().performScrollTo().performClick()
            screen.waitUntil(10_000) { screen.onAllNodesWithText("To wspólna pozycja", substring = true).fetchSemanticsNodes().isEmpty() }
        }
        // The list of plants, then the card, whose top bar has the pencil beside the star.
        tapLast("Rośliny")
        await("Jabłoń")
        screen.onAllNodes(hasScrollToNodeAction()).onLast().performScrollToNode(hasText(long, substring = true))
        picture("$name-list")
        tapLast(long)
        awaitIcon("Menu")
        awaitIcon(pencil(long))
        picture("$name-card")
        val requests = FakeServer.changes.size
        correct(long, null)
        assertEquals(requests, FakeServer.changes.size)
        correct(long, "Trzmielina")
        await("Trzmielina")
        assertEquals(0, screen.onAllNodesWithText(long, substring = true).fetchSemanticsNodes().size)
        back()
        // The search keeps what was typed.
        tapIcon("Szukaj")
        await("Szukaj w ogrodzie")
        screen.onNode(hasSetTextAction()).performTextInput("trzm")
        correct("Trzmielina", "Trzmielina 2")
        await("Trzmielina 2")
        screen.onNode(hasSetTextAction()).assertTextContains("trzm")
        picture("$name-search")
    }

    @Test
    @Config(qualifiers = "w360dp-h720dp-420dpi")
    fun `the name of a plant is corrected where it is shown`() { namesCorrected("pencil") }

    @Test
    @Config(qualifiers = "w360dp-h720dp-420dpi", fontScale = 1.5f)
    fun `the name of a plant is corrected where it is shown in large letters`() { namesCorrected("pencil-large") }

    private fun typeInto(label: String, text: String) = screen.onNode(hasSetTextAction() and hasText(label, substring = true)).performScrollTo().performTextReplacement(text)

    /** The controller of the watering, at home and away. */
    private fun controllerRead(name: String) {
        val app = screen.activity.application as TestApp
        screen.waitUntil(10_000) { app.gardens.state.value.snapshot != null }
        FakeServer.utilities = Utilities(circuits = listOf(WaterCircuit("k1", 1, "Szklarnia"), WaterCircuit("k2", 2)), points = listOf(UtilityPoint("s1", UtilityKind.Sprinkler, "Trawnik przed domem", areaId = "front", x = 3.0, y = 3.0)))
        runBlocking { app.gardens.refresh() }
        val fake = FakeRainBird()
        openMore("Nawadnianie")
        await("Połącz sterownik")
        picture("$name-none")
        tap("Połącz sterownik")
        await("Hasło sterownika")
        typeInto("Adres sterownika", fake.host)
        typeInto("Hasło sterownika", "inne")
        picture("$name-form", "Hasło sterownika")
        tapLast("Połącz")
        await("Sterownik odrzucił hasło")
        // Nothing is kept until it answers.
        assertFalse(app.home.rainBird("g1").state.value.connected)
        typeInto("Hasło sterownika", "tajne")
        screen.onAllNodesWithText("Połącz").onLast().performScrollTo().performClick()
        await("ESP-TM2")
        await("jeszcze 2 dni")
        screen.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Sekcja 3", substring = true))
        // The third one waters the greenhouse and the lawn.
        tap("Sekcja 3")
        await("Co podlewa ta sekcja?")
        tapLast("Obieg 1 · Szklarnia")
        tapLast("Trawnik przed domem")
        picture("$name-link", "Trawnik przed domem")
        screen.onAllNodesWithText("Zapisz").onLast().performScrollTo().performClick()
        await("Obieg 1 · Szklarnia, Trawnik przed domem")
        assertEquals(1, screen.onAllNodesWithText("podlewa").fetchSemanticsNodes().size)
        picture("$name-read")
        assertEquals(mapOf(3 to listOf("k1", "s1")), app.home.store.links("g1"))
        // The password isn't written down as it is.
        val kept = app.getSharedPreferences("home", Context.MODE_PRIVATE).all.values.joinToString()
        assertFalse("tajne" in kept || fake.host in kept)
        assertEquals("tajne", app.home.store.access("rainbird g1")!!.password)
        // Away from home the last reading stays, and is said to be old.
        app.atHome = false
        tapIcon("Odczytaj teraz")
        screen.onNode(hasScrollToNodeAction()).performScrollToIndex(0)
        await("Telefon nie jest w Wi-Fi")
        await("Ostatni udany odczyt: dzisiaj")
        screen.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Sekcja 3", substring = true))
        await("podlewała")
        screen.onNode(hasScrollToNodeAction()).performScrollToIndex(0)
        picture("$name-away")
        // Only questions were asked.
        assertEquals(setOf("02", "0300", "0B", "3F00", "36", "3E"), fake.asked.toSet())
        tapIcon("Zmień połączenie")
        await("Zostaw puste")
        screen.onNodeWithText("Rozłącz").performScrollTo().performClick()
        await("Rozłączyć?")
        tapLast("Rozłącz")
        await("Połącz sterownik")
        assertNull(app.home.store.access("rainbird g1"))
        fake.stop()
    }

    @Test
    @Config(qualifiers = "w360dp-h720dp-420dpi")
    fun `the controller of the watering is read at home`() { controllerRead("rainbird") }

    @Test
    @Config(qualifiers = "w360dp-h720dp-420dpi", fontScale = 1.5f)
    fun `the controller of the watering is read at home in large letters`() { controllerRead("rainbird-large") }

    /** The mower is off for the winter, so the gateway doesn't know it, and later both come back. */
    private fun gatewayAlone(name: String) {
        val app = screen.activity.application as TestApp
        screen.waitUntil(10_000) { app.gardens.state.value.snapshot != null }
        FakeServer.equipment = SAMPLE.equipment + Equipment("q8", "Kosiarka automatyczna", EquipmentCategory.Machine, manufacturer = "GARDENA", model = "smart SILENO city 500")
        runBlocking { app.gardens.refresh() }
        val fake = FakeGateway().apply { mowers = emptyList() }
        openMore("Sprzęt i narzędzia")
        await("SILENO")
        tap("SILENO")
        fun see(text: String) = screen.onNode(hasScrollToNodeAction()).performScrollToNode(hasAnyDescendant(hasText(text, substring = true)) or hasText(text, substring = true))
        see("Połącz przez bramę")
        tap("Połącz przez bramę")
        await("Hasło bramy")
        typeInto("Adres bramy", fake.host)
        typeInto("Hasło bramy", "1234abcd")
        screen.onAllNodesWithText("Połącz").onLast().performScrollTo().performClick()
        await("Brama jest zapisana.")
        see("Brama jest zapisana.")
        await("brama jej teraz nie wykrywa")
        picture("$name-alone")
        val device = app.home.mower("g1", "q8")
        // Switched on: it comes by itself, on the same card.
        fake.mowers = listOf("m1")
        screen.mainClock.advanceTimeBy(31_000)
        screen.waitUntil(10_000) { device.state.value.reading?.one != null }
        see("Czas koszenia")
        await("412 godz.")
        // Out of reach, which the gateway says itself.
        fake.online = false
        runBlocking { device.read() }
        await("offline")
        // Forgotten by the gateway: what was known stays, with its time.
        fake.mowers = emptyList()
        runBlocking { device.read() }
        await("Ostatnio wykryta")
        see("Stan kosiarki")
        picture("$name-last")
        assertEquals(412, device.state.value.reading!!.known!!.cuttingHours)
        // The gateway got another address; a stranger that announces itself too isn't told the password.
        val stranger = FakeGateway()
        val moved = FakeGateway(certificate = fake.certificate)
        fake.stop()
        app.gateways = listOf(stranger.host, moved.host)
        runBlocking { device.read() }
        assertEquals(moved.host, device.state.value.host)
        assertEquals(0, stranger.asked.size)
        assertEquals("m1", device.state.value.reading!!.one!!.id)
        assertTrue((fake.asked + moved.asked).all { it["op"]!!.jsonPrimitive.content == "read" })
        moved.stop()
        stranger.stop()
    }

    @Test
    @Config(qualifiers = "w360dp-h720dp-420dpi")
    fun `a gateway is kept without its mower`() { gatewayAlone("gateway") }

    @Test
    @Config(qualifiers = "w360dp-h720dp-420dpi", fontScale = 1.5f)
    fun `a gateway is kept without its mower in large letters`() { gatewayAlone("gateway-large") }

    /** A mower on its card, one of two that the gateway knows. */
    private fun mowerRead(name: String) {
        val app = screen.activity.application as TestApp
        screen.waitUntil(10_000) { app.gardens.state.value.snapshot != null }
        FakeServer.equipment = SAMPLE.equipment + Equipment("q8", "Kosiarka automatyczna", EquipmentCategory.Machine, manufacturer = "GARDENA", model = "smart SILENO city 500")
        runBlocking { app.gardens.refresh() }
        val fake = FakeGateway().apply { mowers = listOf("m1", "m2") }
        openMore("Sprzęt i narzędzia")
        // One that burns petrol has no gateway.
        await("RMA 339")
        tap("RMA 339")
        await("Zaplanuj serwis")
        assertEquals(0, screen.onAllNodesWithText("bramę GARDENA", substring = true).fetchSemanticsNodes().size)
        back()
        await("SILENO")
        tap("SILENO")
        fun see(text: String) = screen.onNode(hasScrollToNodeAction()).performScrollToNode(hasAnyDescendant(hasText(text, substring = true)) or hasText(text, substring = true))
        see("Połącz przez bramę")
        tap("Połącz przez bramę")
        await("Hasło bramy")
        typeInto("Adres bramy", fake.host)
        typeInto("Hasło bramy", "1234abcd")
        picture("$name-form", "Hasło bramy")
        screen.onAllNodesWithText("Połącz").onLast().performScrollTo().performClick()
        screen.waitUntil(10_000) { app.home.mower("g1", "q8").state.value.connected }
        screen.waitForIdle()
        see("Która to ta?")
        // What was just said at the bottom may cover it.
        screen.onNodeWithText("Nr seryjny 00m2").performSemanticsAction(SemanticsActions.OnClick)
        see("Stan kosiarki")
        await("stoi w stacji, czeka na godzinę z harmonogramu")
        await("83%")
        picture("$name-read")
        fake.status = 12
        fake.online = false
        see("Odczyt:")
        tapIcon("Odczytaj teraz")
        await("zgłasza błąd")
        await("poza zasięgiem bramy")
        await("21 (znaczenie w instrukcji)")
        assertTrue(fake.asked.all { it["op"]!!.jsonPrimitive.content == "read" })
        fake.stop()
        tapIcon("Odczytaj teraz")
        await("niedostępna")
        picture("$name-away")
        assertEquals("m2", app.home.store.access("mower g1 q8")!!.chosen)
    }

    @Test
    @Config(qualifiers = "w360dp-h720dp-420dpi")
    fun `a mower is read through its gateway`() { mowerRead("mower") }

    @Test
    @Config(qualifiers = "w360dp-h720dp-420dpi", fontScale = 1.5f)
    fun `a mower is read through its gateway in large letters`() { mowerRead("mower-large") }

    private val notifications get() = shadowOf(screen.activity.getSystemService(NotificationManager::class.java))
    private fun titles() = notifications.allNotifications.map { it.extras.getCharSequence("android.title").toString() }.sorted()
    private fun morning(hour: Int = 9) = LocalDate.now().atTime(hour, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** What to be told about is chosen, told and seen. */
    private fun noticesChosen(name: String) {
        val app = screen.activity.application as TestApp
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        FakeServer.garden = SAMPLE.garden.copy(location = Location("Piaseczno", 52.08, 21.02, "Europe/Warsaw"))
        screen.waitUntil(10_000) { app.gardens.state.value.snapshot != null }
        runBlocking { app.gardens.refresh() }
        awaitIcon("Powiadomienia")
        picture("$name-bell")
        openMore("Powiadomienia")
        await("Wszystkie wyłączone")
        assertEquals(0, screen.onAllNodesWithText("Cisza nocna").fetchSemanticsNodes().size)
        tap("Wszystkie wyłączone")
        await("Cisza nocna")
        picture("$name-settings")
        fun see(text: String) = screen.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText(text))
        see("Zimna noc, przymrozek")
        tap("Zimna noc, przymrozek")
        await("O wybranej godzinie")
        tapLast("O wybranej godzinie")
        await("Minimum poniżej")
        tapIcon("Mniej")
        await("2 °C")
        picture("$name-kind", "Minimum poniżej")
        tapIcon("Zamknij")
        await("Minimum poniżej 2 °C · dzień wcześniej o 18:00")
        see("Pozostałe prace")
        picture("$name-kinds")
        tap("Pozostałe prace")
        await("Nawożenie, przycinanie")
        tapLast("O wybranej godzinie")
        await("tego dnia")
        tapIcon("Zamknij")
        await("Tego dnia o 8:00")
        // As if it had been chosen yesterday.
        app.notifier.store!!.settle { old -> old.change("g1") { g -> g.copy(choices = g.choices + (NoticeKind.Works to g.choices.getValue(NoticeKind.Works).copy(since = 0))) } }
        runBlocking { app.notifier.run(morning()) }
        assertEquals(listOf("Kontrola (Mszyce)", "Przycinanie"), titles().map { it.substringAfter(' ') }.sorted())
        val pruning = notifications.allNotifications.first { "Przycinanie" in it.extras.getCharSequence("android.title")!! }
        assertEquals(listOf("Wykonano", "Przypomnij za godzinę"), pruning.actions.map { it.title.toString() })
        runBlocking { app.notifier.run(morning(10)) }
        assertEquals(2, app.notifier.store!!.history.value.size)
        // Put off, it comes back after an hour; done, it goes away.
        val check = app.notifier.store!!.history.value.first { "Mszyce" in it.title }
        runBlocking { app.notifier.later(check.id, morning(10)) }
        val done = app.notifier.store!!.history.value.first { "Przycinanie" in it.title }
        runBlocking { app.notifier.done(done.id) }
        assertTrue("POST /v1/gardens/g1/tasks/t2/complete" in FakeServer.requests)
        runBlocking { app.notifier.run(morning(11) + 60_000) }
        assertEquals(listOf("Kontrola (Mszyce)"), titles().map { it.substringAfter(' ') }.sorted())
        tapLast("Start")
        awaitIcon("Powiadomienia, nieprzeczytane: 1")
        picture("$name-unread")
        tapIcon("Powiadomienia, nieprzeczytane: 1")
        await("Oznacz wszystkie jako przeczytane")
        picture("$name-history")
        tap("Kontrola (Mszyce)")
        screen.waitForIdle()
        picture("$name-opened")
        await("Do zrobienia")
        awaitIcon("Powiadomienia")
        assertEquals(emptyList<String>(), titles())
        // Nothing of it stays for the next user.
        runBlocking { app.notifier.signedOut() }
        assertEquals(0, app.notifier.store!!.history.value.size)
    }

    @Test
    @Config(qualifiers = "w360dp-h720dp-420dpi")
    fun `notices are chosen, told and seen`() { noticesChosen("notices") }

    @Test
    @Config(qualifiers = "w360dp-h720dp-420dpi", fontScale = 1.5f)
    fun `notices are chosen, told and seen in large letters`() { noticesChosen("notices-large") }

    @Test
    @Config(qualifiers = "w360dp-h720dp-420dpi")
    fun `a new version is told once and opens what it changes`() {
        val app = screen.activity.application as TestApp
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        await("Podlewanie")
        app.notifier.store!!.settle { it.copy(on = true, phone = mapOf(NoticeKind.Version to Choice(Mode.Now, loud = true))) }
        // The same as the one that is installed.
        runBlocking { app.notifier.refresh() }
        assertEquals(emptyList<String>(), titles())
        FakeServer.latestBuild = 7
        runBlocking { app.notifier.refresh(); app.notifier.refresh() }
        assertEquals(listOf("📦 Nowa wersja aplikacji: 1.7"), titles())
        assertEquals("• Widok z lotu ptaka", notifications.allNotifications.single().extras.getCharSequence("android.text").toString())
        screen.activity.getSystemService(NotificationManager::class.java).cancelAll()
        runBlocking { app.notifier.refresh(); app.notifier.run() }
        assertEquals(emptyList<String>(), titles())
        app.touched.value = app.notifier.store!!.history.value.single().id
        await("Plan można obejrzeć z góry.")
        assertEquals(0, screen.onAllNodesWithText("Dawno").fetchSemanticsNodes().size)
        picture("notices-version", "Plan można obejrzeć z góry.")
    }

    /** A reminder of one's own is written, told, put off and paused. */
    private fun reminded(name: String) {
        val app = screen.activity.application as TestApp
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        screen.waitUntil(10_000) { app.gardens.state.value.snapshot != null }
        openMore("Moje przypomnienia")
        await("Dodaj przypomnienie")
        tapLast("Dodaj przypomnienie")
        await("O czym przypomnieć?")
        typeInto("O czym przypomnieć?", "Sprawdź wilgotność w skrzyniach")
        tapLast("co kilka dni")
        await("Co ile dni")
        picture("$name-form", "Co ile dni")
        screen.onAllNodesWithText("Zapisz").onLast().performScrollTo().performClick()
        await("co 3 dni")
        picture("$name-list")
        val store = app.notifier.store!!
        assertTrue(store.settings.value.run { on && choice("g1", NoticeKind.Own).mode == Mode.Now })
        val one = store.reminders.value.single()
        assertEquals(listOf(Repeat.Days, 3, 8 * 60), listOf(one.repeat, one.every, one.at))
        store.save(one.copy(since = 0))
        runBlocking { app.notifier.run(morning(8)) }
        assertEquals(listOf("Sprawdź wilgotność w skrzyniach"), titles())
        runBlocking { app.notifier.later(store.history.value.single().id, morning(8)) }
        assertEquals(mapOf(LocalDate.now() to morning(9)), store.reminders.value.single().moved)
        runBlocking { app.notifier.run(morning(9)) }
        val told = store.history.value.first()
        runBlocking { app.notifier.done(told.id) }
        assertEquals(emptyList<String>(), titles())
        assertEquals(setOf(LocalDate.now()), store.reminders.value.single().done)
        screen.waitForIdle()
        tapIcon("Działania: Sprawdź")
        await("Wstrzymaj")
        tapLast("Wstrzymaj")
        await("Wstrzymane i zakończone")
        tapIcon("Działania: Sprawdź")
        await("Wznów")
        tapLast("Usuń")
        await("Usunięto przypomnienie.")
        tap("Cofnij")
        await("Sprawdź wilgotność")
    }

    @Test
    @Config(qualifiers = "w360dp-h720dp-420dpi")
    fun `own reminders`() { reminded("reminders") }

    @Test
    @Config(qualifiers = "w360dp-h720dp-420dpi", fontScale = 1.5f)
    fun `own reminders in large letters`() { reminded("reminders-large") }

    @Test
    @Config(qualifiers = "w360dp-h720dp-420dpi", fontScale = 1.5f)
    fun `only the return of the mower is told, once, and its blades`() {
        val app = screen.activity.application as TestApp
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        screen.waitUntil(10_000) { app.gardens.state.value.snapshot != null }
        val fake = FakeGateway().apply { status = 1 }
        app.notifier.store!!.settle { old -> old.copy(on = true).choose("g1", NoticeKind.Docked, Choice(Mode.Now, loud = true)) }
        val mower = SAMPLE.equipment.first().id
        runBlocking {
            app.home.mower("g1", mower).connect(fake.host, "1234abcd")
            app.notifier.lookHome()
            assertEquals(emptyList<String>(), titles())
            fake.status = 7
            app.notifier.lookHome()
            app.notifier.lookHome()
        }
        assertEquals(1, titles().size)
        assertTrue(titles().single(), "Powrót do stacji" in titles().single())
        app.touched.value = app.notifier.store!!.history.value.single().id
        await("Przypominaj o wymianie ostrzy")
        screen.onAllNodesWithText("Przypominaj o wymianie ostrzy").onLast().performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        await("Co ile godzin koszenia")
        picture("notices-blades", "Co ile godzin koszenia")
        screen.onAllNodesWithText("Zapisz").onLast().performScrollTo().performClick()
        await("za 100 godz. koszenia")
        assertEquals(412, app.notifier.store!!.settings.value.of("g1").blades.getValue(mower).from)
        // Its hours are looked at though nothing else about it is chosen.
        app.notifier.store!!.settle { it.choose("g1", NoticeKind.Docked, Choice()) }
        fake.hours = 515
        runBlocking { app.notifier.lookHome() }
        await("pora wymienić")
        fake.stop()
    }

    @Test
    fun `the end of watering is told once`() {
        val app = screen.activity.application as TestApp
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        await("Podlewanie")
        val fake = FakeRainBird()
        app.notifier.store!!.settle { old -> old.copy(on = true).choose("g1", NoticeKind.WateringEnded, Choice(Mode.Now, loud = true)) }
        runBlocking {
            app.home.rainBird("g1").connect(fake.host, "tajne")
            app.notifier.lookHome()
            assertEquals(emptyList<String>(), titles())
            // Out of home nothing is known, so nothing has ended.
            app.atHome = false
            app.notifier.lookHome()
            app.atHome = true
            assertEquals(emptyList<String>(), titles())
            fake.answers = fake.answers + ("3F00" to "BF0000000000")
            app.notifier.lookHome()
            app.notifier.lookHome()
        }
        assertEquals(listOf("💧 Zakończenie podlewania"), titles())
        assertTrue("sekcja 3 · odczyt" in notifications.allNotifications.single().extras.getCharSequence("android.text")!!)
        assertEquals(setOf("02", "0300", "0B", "3F00", "36", "3E"), fake.asked.toSet())
        fake.stop()
    }

    @Test
    fun `sliding a photo's form down saves it`() {
        await("Podlewanie")
        tap("Rośliny")
        tap("Jabłoń")
        await("Dodaj zdjęcie")
        tapIcon("Zdjęcie: ")
        await("po posadzeniu")
        fun count() = screen.onNodeWithText(" / ", substring = true).fetchSemanticsNode().config[SemanticsProperties.Text].first().text
        val whole = count()
        fun form() = screen.onNode(isRoot() and hasAnyDescendant(hasText("Edytuj zdjęcie")))
        fun open() { awaitIcon("Zmień datę i notatkę"); tapIcon("Zmień datę i notatkę"); await("Edytuj zdjęcie"); screen.waitForIdle() }
        fun top() = screen.onNodeWithText("Edytuj zdjęcie").getBoundsInRoot().top
        fun slide() = form().performTouchInput { swipe(Offset(centerX, top().toPx() + 20f), Offset(centerX, height - 5f), 150) }
        fun closed() = screen.waitUntil(10_000) { screen.onAllNodesWithText("Edytuj zdjęcie").fetchSemanticsNodes().isEmpty() }
        // Nothing was changed.
        open()
        slide()
        closed()
        assertTrue(FakeServer.changes.isEmpty())

        open()
        screen.onNode(hasText("Jabłoń", substring = true) and !hasText("›", substring = true) and hasClickAction()).performClick()
        await("Szukaj rośliny")
        tapLast("Cały ogród")
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Szukaj rośliny").fetchSemanticsNodes().isEmpty() }
        // A finger that goes back up.
        val at = top()
        form().performTouchInput {
            down(Offset(centerX, at.toPx() + 20f))
            repeat(10) { moveBy(Offset(0f, (height - at.toPx()) * 0.08f)) }
            repeat(10) { moveBy(Offset(0f, -(height - at.toPx()) * 0.08f)) }
            up()
        }
        screen.waitForIdle()
        assertEquals(at.value, top().value, 1f)
        assertTrue(FakeServer.changes.isEmpty() && screen.onAllNodesWithText("Porzucić zmiany?").fetchSemanticsNodes().isEmpty())
        // What couldn't be saved stays, to be tried again.
        FakeServer.offline = true
        slide()
        await("Brak połączenia")
        screen.waitForIdle()
        // Neither a plant nor a section.
        assertEquals(2, screen.onAllNodes(hasText("Cały ogród") and hasClickAction()).fetchSemanticsNodes().size)
        screen.waitUntil(10_000) { top() < at }
        picture("photo-unsaved", "Edytuj zdjęcie")
        FakeServer.offline = false
        slide()
        closed()
        await("Zapisano.")
        assertTrue("\"species_id\":null" in FakeServer.changes.single())
        // The same photo is still there, though it isn't of the apple tree any more.
        assertEquals(whole, count())
        screen.onNodeWithText("Galeria").assertExists()
        assertEquals(1, FakeServer.requests.count { it.startsWith("PATCH /v1/gardens/g1/photos/") })

        // The buttons are as they were.
        open()
        screen.onNode(hasSetTextAction()).performTextReplacement("Pod płotem")
        tap("Anuluj")
        await("Porzucić zmiany?")
        tap("Porzuć")
        closed()
        assertEquals(1, FakeServer.changes.size)
    }

    @Test
    fun `something new on the list for a photo being changed`() {
        await("Podlewanie")
        tap("Rośliny")
        tap("Jabłoń")
        await("Dodaj zdjęcie")
        tapIcon("Zdjęcie: ")
        await("po posadzeniu")
        tapIcon("Zmień datę i notatkę")
        await("Edytuj zdjęcie")
        screen.onNode(hasSetTextAction()).performTextReplacement("Pod jabłonią")
        fun choose() {
            screen.onNode(hasText("Jabłoń", substring = true) and !hasText("›", substring = true) and hasClickAction()).performClick()
            await("Dodaj nową pozycję")
            screen.onNode(hasSetTextAction() and hasText("Szukaj rośliny")).performTextInput("Grzyb")
            await("Dodaj „Grzyb”")
        }
        choose()
        picture("photo-new-plant", "Dodaj „Grzyb”")
        tap("Dodaj „Grzyb”")
        await("Nowa pozycja na liście")
        // Given up, it leads back to the photo as it was.
        tapLast("Anuluj")
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Szukaj rośliny").fetchSemanticsNodes().isEmpty() }
        screen.onNode(hasSetTextAction()).assertTextContains("Pod jabłonią")
        choose()
        tap("Dodaj „Grzyb”")
        await("Nowa pozycja na liście")
        // One that is there already is offered instead.
        screen.onNode(hasSetTextAction() and hasText("Nazwa")).performTextReplacement("pomidor")
        await("Na liście jest już: 🍅 Pomidor.")
        screen.onNode(hasSetTextAction() and hasText("Nazwa")).performTextReplacement("Grzyb")
        picture("new-plant", "Nowa pozycja na liście")
        tapLast("Zapisz")
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Szukaj rośliny").fetchSemanticsNodes().isEmpty() && screen.onAllNodesWithText("Rodzaj").fetchSemanticsNodes().isEmpty() }
        await("🍄 Grzyb")
        assertTrue(FakeServer.bodies.last().let { "\"kind\":\"fungus\"" in it && "\"name\":\"Grzyb\"" in it })
        screen.onNode(hasSetTextAction()).assertTextContains("Pod jabłonią")
        save()
        screen.waitUntil(10_000) { FakeServer.changes.isNotEmpty() }
        assertTrue(FakeServer.changes.single().let { "\"species_id\":\"new-s\"" in it && "Pod jabłonią" in it })
        assertFalse("POST /v1/gardens/g1/plants" in FakeServer.requests)
    }

    @Test
    fun `plants by kind, and back from one of them`() {
        await("Podlewanie")
        tap("Rośliny")
        await("Moje rośliny")
        tap("Filtry")
        await("Filtry roślin")
        tapLast("Warzywo")
        picture("plants-filters", "Filtry roślin")
        tap("Pokaż wyniki")
        await("Filtry (1)")
        picture("plants-filtered")
        assertEquals(0, screen.onAllNodesWithText("Jabłoń").fetchSemanticsNodes().size)
        tap("Pomidor")
        await("Lokalizacje")
        tapIcon("Wstecz")
        await("Filtry (1)")
        screen.onNode(hasSetTextAction()).performTextInput("lawenda")
        await("Nic nie pasuje do wyszukiwania i filtrów.")
        tap("Wyczyść filtry")
        await("Lawenda")
        await("Jabłoń")
    }

    @Test
    @Config(qualifiers = "w360dp-h720dp-420dpi")
    fun `plants, mushrooms and things are told apart above the list`() {
        val more = listOf(Species("bolete", "Borowik", "🍄", PlantKind.Fungus, sectionIds = listOf("z1")), Species("tap", "Kran", "🚰", PlantKind.Structure, sectionIds = listOf("z2")))
        val unknown = listOf(1.0, 2.0).map { Plant("u$it", "back", "lavender-s", it, 5.0, 0.5, toIdentify = true, temporaryName = "Różowe przy płocie") }
        FakeServer.garden = SAMPLE.garden.copy(species = SAMPLE.garden.species + more, plants = SAMPLE.garden.plants + unknown)
        refresh()
        tap("Rośliny")
        await("Wszystkie: ")
        await("❓ Do identyfikacji: 2")
        picture("groups")
        tap("Grzyby")
        await("Wyniki: 1 pozycja")
        await("Borowik")
        // Those stay at hand, and the group is kept after a card.
        await("❓ Do identyfikacji: 2")
        tap("Borowik")
        await("Lokalizacje")
        tapIcon("Wstecz")
        await("Wyniki: 1 pozycja")
        tap("Obiekty")
        await("Kran")
        assertEquals(0, screen.onAllNodesWithText("Borowik").fetchSemanticsNodes().size)
        screen.onNode(hasSetTextAction()).performTextInput("lawenda")
        await("Nic nie pasuje do wyszukiwania i filtrów.")
        // The first is the title, then the group's, and the last the bar's.
        screen.onAllNodesWithText("Rośliny")[1].performClick()
        await("do identyfikacji: 2")
        tap("❓ Do identyfikacji: 2")
        await("Zostało: 2 okazy")
        assertEquals(2, screen.onAllNodesWithText("Różowe przy płocie", substring = true).fetchSemanticsNodes().size)
        picture("unknown-two")
        tapIcon("Pokaż na planie: ")
        await("Dodaj zdjęcie")
        screen.onNodeWithContentDescription("Plan: Za domem", substring = true).assertExists()
    }

    @Test
    @Config(qualifiers = "w360dp-h720dp-420dpi")
    fun `a species is looked for on the plan, place by place`() {
        val more = listOf(Species("bolete", "Borowik", "🍄", PlantKind.Fungus, sectionIds = listOf("z1")), Species("mint", "Mięta", "🌿", PlantKind.Herb))
        FakeServer.garden = SAMPLE.garden.copy(species = SAMPLE.garden.species + more, plants = SAMPLE.garden.plants + Plant("l4", "back", "lavender-s", 3.0, 6.0, 1.0))
        refresh()
        tap("Plan")
        await("Przed domem")
        fun area(name: String) = screen.waitUntil(10_000) { screen.onAllNodesWithContentDescription("Plan: $name", substring = true).fetchSemanticsNodes().isNotEmpty() }
        picture("find-before")
        tapIcon("Szukaj na planie")
        await("Roślina, grzyb lub obiekt")
        picture("find", "Szukaj na planie")
        screen.onNode(hasSetTextAction()).performTextInput("lawen")
        tapLast("Lawenda")
        await("1/4")
        await("Przed domem · Strefa 2")
        picture("find-first")
        tapIcon("Poprzednie miejsce")
        await("4/4")
        area("Za domem")
        picture("find-other-area")
        tapIcon("Następne miejsce")
        await("1/4")
        area("Przed domem")
        tapIcon("Następne miejsce")
        await("2/4")
        // Its page and back again.
        tap("Otwórz")
        awaitIcon("Wstecz")
        tapIcon("Wstecz")
        await("2/4")
        tap("Za domem")
        await("4/4")
        tapIcon("Zakończ szukanie")
        area("Przed domem")
        assertEquals(0, screen.onAllNodesWithText("4/4").fetchSemanticsNodes().size)
        picture("find-after")

        // Without a mark, its section is shown.
        tapIcon("Szukaj na planie")
        await("Roślina, grzyb lub obiekt")
        tapLast("Borowik")
        await("Nie ma znacznika na planie. Strefa: 1. Warzywnik")
        await("1/2")
        picture("find-section")
        tapIcon("Szukaj na planie")
        await("Roślina, grzyb lub obiekt")
        tapLast("Mięta")
        await("Nie ma znacznika na planie ani przypisanej strefy.")
        tapIcon("Zakończ szukanie")
        tapIcon("Szukaj na planie")
        tap("Szukaj w całym ogrodzie")
        await("Wpisz minimum 2 znaki.")
    }

    @Test
    @Config(qualifiers = "w360dp-h720dp-420dpi")
    fun `a long gallery is gone through by months, with photos of any size`() {
        val today = LocalDate.now()
        FakeServer.photos = List(60) { Photo("p$it", "apple-s", "apple", today.minusDays(it * 12L)) }
        refresh()
        tap("Galeria")
        await("Wszystkie: 60 zdjęć")
        val grid = screen.onNode(hasScrollToIndexAction())
        // Not how many are seen: that depends on how the months fall today.
        val width = { screen.onAllNodesWithContentDescription("Zdjęcie: ", substring = true).fetchSemanticsNodes().first().size.width }
        val before = width()
        tapIcon("Mniejsze miniatury")
        tapIcon("Mniejsze miniatury")
        screen.waitUntil(10_000) { width() < before }
        assertEquals(5, Session(screen.activity.application).columns)
        picture("gallery-small")
        // The same with two fingers.
        for (columns in listOf(4, 3)) grid.performTouchInput { pinch(center - Offset(40f, 0f), center - Offset(60f, 0f), center + Offset(40f, 0f), center + Offset(60f, 0f)) }.also { screen.waitUntil(10_000) { Session(screen.activity.application).columns == columns } }

        // Time beside the photos, while they move.
        grid.performTouchInput { down(center); moveBy(Offset(0f, -300f)); moveBy(Offset(0f, -300f)) }
        screen.waitUntil(10_000) { screen.onAllNodesWithContentDescription("Oś czasu: ", substring = true).fetchSemanticsNodes().isNotEmpty() }
        picture("gallery-time")
        grid.performTouchInput { up() }
        tapIcon("Oś czasu: ")
        await("Przejdź do miesiąca")
        picture("gallery-months", "Przejdź do miesiąca")
        val month = YearMonth.from(today.minusDays(40 * 12L))
        screen.onNodeWithContentDescription("${month.title()}, zdjęć: ", substring = true).performScrollTo().performClick()
        val there = "Zdjęcie: ${FakeServer.photos.first { YearMonth.from(it.takenOn) == month }.takenOn.full()}"
        awaitIcon(there)
        picture("gallery-jumped")
        // A photo opened and closed leaves the gallery where it was.
        tapIcon(there)
        awaitIcon("Zmień datę i notatkę")
        tapIcon("Wstecz")
        awaitIcon(there)
        tapIcon("Zwiń: ${month.title()}")
        screen.waitUntil(10_000) { screen.onAllNodesWithContentDescription(there).fetchSemanticsNodes().isEmpty() }
        picture("gallery-folded")
        tapIcon("Rozwiń: ${month.title()}")
        awaitIcon(there)
    }

    @Test
    @Config(qualifiers = "w360dp-h720dp-420dpi")
    fun `photos without a section or a plant are put in order`() {
        val day = LocalDate.now().minusDays(20)
        val tomato = SAMPLE.garden.plants.first { it.id == "tomato" }
        // Basil is in one section, lavender in two places, and the tomato's mark says where it is.
        FakeServer.garden = SAMPLE.garden.copy(species = SAMPLE.garden.species.map { if (it.id == "basil-s") it.copy(sectionIds = listOf("z1")) else it })
        FakeServer.photos = listOf(
            Photo("b1", "basil-s", null, day), Photo("b2", "basil-s", null, day), Photo("l1", "lavender-s", null, day), Photo("t1", tomato.speciesId, tomato.id, day.minusDays(1)),
            Photo("n1", takenOn = day), Photo("s1", takenOn = day, sectionId = "z2"), Photo("ok", "basil-s", null, day, sectionId = "z1"),
        )
        refresh()
        tap("Galeria")
        openPhotoActions("Do uporządkowania (6)")
        await("Bez strefy (4)")
        await("Bez rośliny (1)")
        await("Bez obu (1)")
        await("Bazylia jest tylko w tej strefie.")
        picture("sorting")
        // One of the two, and nothing until it is accepted.
        assertTrue(FakeServer.requests.none { it.endsWith("/photos/batch") })
        tapIcon("Wybierz zdjęcie z ")
        tap("Zatwierdź (1)")
        await("Bez strefy (3)")
        assertEquals("""{"update":[{"id":"b2","section_id":"z1"}]}""", FakeServer.bodies.last())
        // The rest of what is suggested at once.
        tap("Zatwierdź podpowiedzi (2)")
        await("Zatwierdzić podpowiedzi?")
        await("1. Warzywnik: 2 zdjęcia")
        tapLast("Zatwierdź")
        await("Bez strefy (1)")
        await("Ta roślina jest w tej strefie, ale też poza strefami.")
        picture("sorting-several")
        tap("Pomiń")
        await("Pokaż pominięte serie (1)")
        tap("Bez obu (1)")
        await("Zostaw ogólne")
        tap("Zostaw ogólne")
        await("Ogólne (1)")
        assertEquals("""{"update":[{"id":"n1","general":true}]}""", FakeServer.bodies.last())
        tap("Bez rośliny (1)")
        tap("Przypisz do rośliny")
        tapLast("Bazylia")
        tap("Zatwierdź (1)")
        await("Nic tu nie czeka na uporządkowanie.")
        assertEquals("""{"update":[{"id":"s1","species_id":"basil-s"}]}""", FakeServer.bodies.last())
        tap("Ogólne (1)")
        await("Uporządkuj jednak (1)")
        tapIcon("Wstecz")
        awaitIcon("Więcej działań, do uporządkowania: 1")
    }

    @Test
    fun `the archive of plants`() {
        await("Podlewanie")
        tap("Rośliny")
        await("Jeszcze nieposadzone")
        screen.onAllNodesWithText("Róża", substring = true).assertCountEquals(0)
        tap("Archiwum roślin")
        await("cały gatunek")
        picture("archive")
        tap("Róża, Przed domem")
        await("Przemarzła.")
        await("W archiwum od")
        picture("archived-plant")
        tap("Przywróć")
        screen.waitUntil(10_000) { FakeServer.bodies.isNotEmpty() }
        assertEquals("""{"update":[{"id":"rose","archived":false}]}""", FakeServer.bodies.single())
        tapIcon("Wstecz")
        await("Moje rośliny")
        tap("Moje rośliny")
        tap("Lawenda")
        await("Lokalizacje")
        tapIcon("Menu")
        await("Przenieś do archiwum")
        tap("Przenieś do archiwum")
        await("Z planu znikną wszystkie znaczniki (3).")
        screen.onAllNodesWithText("Przenieś").onFirst().performClick()
        screen.waitUntil(10_000) { FakeServer.changes.isNotEmpty() }
        assertEquals("""{"archived":true}""", FakeServer.changes.single())
        assertEquals(3, Regex("true").findAll(FakeServer.bodies.last()).count())
    }

    @Test
    fun `the result of a planned check is written down`() {
        await("Podlewanie")
        tapIcon("Zapisz wynik: Kontrola (Mszyce)")
        await("Co widać")
        screen.onNodeWithText("Zapisz").performClick()
        await("Wybierz, co widać.")
        await("Uzupełnij pola oznaczone na czerwono.")
        assertTrue(FakeServer.bodies.isEmpty())
        tap("Problem ustąpił")
        screen.onAllNodesWithText("Nasilenie").fetchSemanticsNodes().let { assertEquals(0, it.size) }
        tap("Pogorszenie")
        await("Nasilenie")
        picture("check", "Co widać")
        screen.onNodeWithText("Zapisz").performClick()
        await("Kontrola zapisana")
        assertTrue("POST /v1/gardens/g1/checks" in FakeServer.requests)
        assertTrue(FakeServer.bodies.single().let { "\"occurrence_id\":\"o2\"" in it && "\"task_id\":\"t5\"" in it && "\"result\":\"worse\"" in it })
    }

    @Test
    fun `pests and diseases`() {
        await("Podlewanie")
        openMore("Zdrowie")
        await("Warto sprawdzić wcześniej")
        picture("health")
        tap("Dodaj do kalendarza")
        await("Kontrola jest w kalendarzu")
        assertTrue("POST /v1/gardens/g1/forecasts/accept" in FakeServer.requests)
        tap("Środki")
        await("Szare mydło")
        screen.onAllNodesWithText("Topsin").fetchSemanticsNodes().let { assertEquals(0, it.size) }
        tap("Pokaż też zużyte i po terminie (2)")
        await("Po terminie")
        awaitIcon("Filtry, aktywne: 1")
        picture("products")
        tap("Problemy")
        await("1 wystąpienie")
        picture("problems")
        tap("Środki")
        tap("Szare mydło")
        await("Historia użycia")
        await("dawka: 20 ml na 1 l wody")
        picture("product")
        tapIcon("Zmień środek")
        // Only what is always needed is open; the rest tells what is known.
        await("Kategoria i zastosowanie")
        assertEquals(0, screen.onAllNodesWithText("Substancja czynna").fetchSemanticsNodes().size)
        tap("Kategoria i zastosowanie")
        await("Substancja czynna")
        picture("product-edit", "Substancja czynna")
        tap("Anuluj")
        tapIcon("Wstecz")
        tapIcon("Dodaj środek")
        await("Nowy preparat")
        screen.onNode(hasSetTextAction() and hasText("Nazwa")).performTextInput("Biohumus")
        screen.onNode(hasSetTextAction() and hasText("Ilość")).performTextInput("1,5")
        picture("product-new", "Nowy preparat")
        screen.onNodeWithText("Zapisz").performScrollTo().performClick()
        screen.waitUntil(10_000) { "POST /v1/gardens/g1/products" in FakeServer.requests }
        assertTrue(FakeServer.bodies.last().let { "\"name\":\"Biohumus\"" in it && "\"amount\":1.5" in it && "\"unit\":\"ml\"" in it })
    }

    @Test
    fun `a homemade product is made again and used`() {
        await("Podlewanie")
        screen.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText("Gnojówka z pokrzywy"))
        tap("Gnojówka z pokrzywy")
        await("2. Mieszaj co dzień.")
        picture("homemade")
        tap("Przygotuj ponownie")
        await("Nowa porcja")
        picture("batch", "Nowa porcja: Gnojówka z pokrzywy")
        screen.onNodeWithText("Zapisz").performClick()
        await("Porcja zapisana")
        assertTrue("POST /v1/gardens/g1/product-batches" in FakeServer.requests)
        assertTrue(FakeServer.bodies.last().let { "\"product_id\":\"nettle\"" in it && "\"amount\":9.5" in it })
        tap("Zapisz użycie")
        await("Ile zostało")
        tap("Strefa")
        screen.onNodeWithText("Zapisz").performScrollTo().performClick()
        await("Wskaż strefę.")
        tap("Wybierz strefę")
        await("1. Warzywnik")
        tapLast("1. Warzywnik")
        picture("use", "Ile zostało")
        screen.onNodeWithText("Ile zostało").performTextReplacement("3")
        screen.onNodeWithText("Zapisz").performScrollTo().performClick()
        await("Użycie zapisane")
        assertTrue(FakeServer.bodies.last().let { "\"section_id\":\"z1\"" in it && "\"product_id\":\"nettle\"" in it })
        assertEquals("""{"amount":3.0,"unit":"l"}""", FakeServer.changes.single())
    }

    @Test
    fun `a problem of a whole section without a day`() {
        await("Podlewanie")
        openMore("Zdrowie")
        await("Warto sprawdzić wcześniej")
        screen.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("maj 2023", substring = true))
        picture("health-section")
        tap("maj 2023")
        await("Przebieg")
        await("1. Warzywnik")
        picture("occurrence-section")
        tap("Rozwiązany")
        screen.waitUntil(10_000) { FakeServer.changes.isNotEmpty() }
        assertEquals("""{"status":"resolved"}""", FakeServer.changes.single())
        tapIcon("Wstecz")
        await("Historia")
        tapIcon("Dodaj obserwację")
        await("Szkodnik lub choroba")
        screen.onAllNodesWithText("Strefa").onLast().performClick()
        tap("Wybierz strefę")
        await("Strefa 2")
        tapLast("Strefa 2")
        tap("Tylko rok")
        picture("noticed-section", "Szkodnik lub choroba")
        screen.onNodeWithText("Zapisz").performScrollTo().performClick()
        screen.waitUntil(10_000) { "POST /v1/gardens/g1/occurrences" in FakeServer.requests }
        assertTrue(FakeServer.bodies.last().let { "\"section_id\":\"z2\"" in it && "\"noticed_on\":null" in it && "\"noticed_year\":${LocalDate.now().year}" in it && "\"noticed_month\":null" in it })
    }

    @Test
    fun `the shopping list`() {
        await("Podlewanie")
        openMore("Lista zakupów")
        await("Lawenda wąskolistna")
        await("3 szt.")
        picture("shopping")
        tapIcon("Kupione: Sekator")
        screen.waitUntil(10_000) { FakeServer.changes.isNotEmpty() }
        assertEquals("""{"bought_on":"${LocalDate.now()}"}""", FakeServer.changes.single())
        awaitIcon("Przywróć na listę: Sekator")
        tapIcon("Przywróć na listę: Biohumus")
        awaitIcon("Kupione: Biohumus")
        assertEquals("""{"bought_on":null}""", FakeServer.changes.last())
        // Only the latest message is shown, for three seconds.
        fun said(text: String) = screen.onAllNodesWithText(text).fetchSemanticsNodes().size
        await("Znów do kupienia: Biohumus.")
        screen.waitForIdle()
        assertEquals(listOf(0, 1), listOf(said("Kupione: Sekator."), said("Cofnij")))
        screen.mainClock.advanceTimeBy(3_500)
        screen.waitForIdle()
        assertEquals(listOf(0, 0, 0), listOf(said("Kupione: Sekator."), said("Znów do kupienia: Biohumus."), said("Cofnij")))
        // It doesn't go along to another screen.
        tapIcon("Kupione: Biohumus")
        await("Kupione: Biohumus.")
        tapLast("Start")
        screen.waitForIdle()
        assertEquals(0, said("Kupione: Biohumus."))
        openMore("Lista zakupów")
        await("Lawenda wąskolistna")
        assertEquals(0, said("Kupione: Biohumus."))
        tapIcon("Dodaj do listy zakupów")
        await("Co kupić")
        tapLast("Środek")
        screen.onNode(hasSetTextAction() and hasText("Nazwa")).performTextInput("Siarczan magnezu")
        screen.onNode(hasSetTextAction() and hasText("Ilość")).performTextInput("2,5")
        picture("shopping-item", "Co kupić")
        save()
        await("2,5 szt.")
        assertTrue(FakeServer.bodies.last().let { "\"kind\":\"product\"" in it && "\"amount\":2.5" in it })

        // Deleted by mistake, it comes back as it was.
        tap("Lawenda wąskolistna")
        await("Zmień pozycję")
        tapLast("Usuń z listy")
        await("Usunięto z listy: Lawenda wąskolistna.")
        picture("shopping-undo")
        tap("Cofnij")
        screen.waitUntil(10_000) { "wąskolistna" in FakeServer.bodies.last() }
        assertTrue(FakeServer.bodies.last().let { "\"kind\":\"plant\"" in it && "\"amount\":3" in it })
    }

    /** Lines on the screen that end with a one-letter word, though the text goes on. */
    private fun lonelyWords(): List<String> = screen.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true).fetchSemanticsNodes().flatMap { node ->
        val laid = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(laid)
        val text = laid.first().layoutInput.text.text
        (0 until laid.first().lineCount - 1).map { text.substring(laid.first().getLineStart(it), laid.first().getLineEnd(it)) }.filter { Regex("""(^|[\s\u00A0])[aiouwzAIOUWZ]\s*$""").containsMatchIn(it) }
    }

    private fun noLonelyWords() {
        FakeServer.equipment = emptyList()
        runBlocking { (screen.activity.application as GardenApp).gardens.refresh() }
        awaitIcon("Aktywne problemy: 1")
        assertEquals(emptyList<String>(), lonelyWords())
        for (page in listOf("Sprzęt i narzędzia", "Do identyfikacji", "Historia planu", "Kosz", "Zdrowie", "Sezony")) {
            tap("Więcej")
            screen.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(page))
            assertEquals(emptyList<String>(), lonelyWords())
            tap(page)
            awaitIcon("Wstecz")
            screen.waitForIdle()
            assertEquals(page, emptyList<String>(), lonelyWords())
            if (page.startsWith("Sprzęt")) {
                // The text for screen readers is as it was written.
                await("narzędzia i maszyny z ogrodu")
                val text = screen.onNodeWithText("Zapisz narzędzia", substring = true).fetchSemanticsNode().positionInRoot
                val bar = screen.onNodeWithText(page).fetchSemanticsNode()
                assertTrue(text.y - (bar.positionInRoot.y + bar.size.height) < 40 * screen.density.density)
                assertEquals(16 * screen.density.density, text.x, 1f)
                picture("equipment-empty-${screen.activity.resources.configuration.screenWidthDp}")
            }
        }
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-420dpi")
    fun `no one-letter word ends a line on a narrow screen`() = noLonelyWords()

    @Test
    @Config(qualifiers = "w360dp-h720dp-420dpi", fontScale = 1.5f)
    fun `no one-letter word ends a line in large letters`() = noLonelyWords()

    /** What does not fit on the screen: text that is cut, and what can be touched but is small. */
    private fun squeezed(): List<String> {
        val dp = screen.density.density
        val cut = screen.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true).fetchSemanticsNodes().mapNotNull { node ->
            val laid = mutableListOf<TextLayoutResult>()
            node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(laid)
            val text = laid.first()
            val split = (1 until text.lineCount).any { line -> text.layoutInput.text.text.let { val at = text.getLineStart(line); at < it.length && it[at - 1].isLetter() && it[at].isLetter() } }
            text.layoutInput.text.text.takeIf { split || text.didOverflowHeight || (0 until text.lineCount).any(text::isLineEllipsized) }
        }
        val small = screen.onAllNodes(hasClickAction()).fetchSemanticsNodes().filter { !it.touchBoundsInRoot.isEmpty && minOf(it.touchBoundsInRoot.width, it.touchBoundsInRoot.height) < 40 * dp - 1 }
            .map { node -> "small: ${node.config.getOrNull(SemanticsProperties.ContentDescription) ?: node.config.getOrNull(SemanticsProperties.Text)} ${node.touchBoundsInRoot.size / dp}" }
        return cut + small
    }

    /** Goes through the tabs, the pages of "Więcej" and the main panels. */
    private fun fits(name: String) {
        val found = LinkedHashMap<String, List<String>>()
        fun look(where: String, sheet: String? = null) {
            screen.waitForIdle()
            // The days of the calendar only hint at what the list below says in full.
            squeezed().distinct().filter { where != "calendar" || it.startsWith("small") }.let { if (it.isNotEmpty()) found[where] = it }
            picture("$name-$where", sheet)
        }
        FakeServer.keep()
        await("Lista")
        runBlocking { (screen.activity.application as GardenApp).gardens.refresh() }
        look("start")
        tap("Kalendarz"); await(YearMonth.now().title().substringBefore(' ')); look("calendar"); tap("Lista")
        tapLast("Plan"); awaitIcon("Szukaj na planie"); look("plan")
        tapLast("Rośliny"); await("Wszystkie: "); look("plants")
        openFilters("Filtry roślin"); look("plants-filters", "Filtry roślin"); screen.onNodeWithContentDescription("Zamknij").performClick()
        tapLast("Galeria"); awaitIcon("Importuj zdjęcia z telefonu"); look("gallery")
        openPhotoActions("Przypisz zdjęcia do strefy"); tap("Zaznacz wszystkie"); look("gallery-choice"); tap("Anuluj")
        tapLast("Więcej"); look("more")
        for ((where, page) in listOf(
            "sections" to "Strefy", "beds" to "Grządki i skrzynie", "products" to "Preparaty", "treatments" to "Zabiegi", "papers" to "Dokumenty", "identify" to "Do identyfikacji", "history" to "Historia planu", "health" to "Zdrowie", "shopping" to "Lista zakupów", "equipment" to "Sprzęt i narzędzia", "seasons" to "Sezony", "seeds" to "Bank nasion", "harvests" to "Zbiory i smaki", "costs" to "Koszty ogrodu",
            "animals" to "Mieszkańcy i goście", "import" to "Importuj zdjęcia z telefonu", "tags" to "Tagi", "trash" to "Kosz", "copy" to "Kopia ogrodu", "gardens" to "Moje ogrody",
        )) {
            screen.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(page))
            tap(page)
            awaitIcon("Wstecz")
            look(where)
            tapIcon("Wstecz")
            screen.waitForIdle()
        }
        tapIcon("Dziennik ogrodu"); await("Wszystkie: "); look("journal"); tapIcon("Wstecz")
        tapLast("Rośliny"); tap("Jabłoń"); awaitIcon("Wstecz"); look("plant")
        tap("Galeria ("); screen.waitForIdle(); look("photos")
        assertEquals("", found.entries.joinToString("\n") { (where, what) -> "$where: $what" })
    }

    @Test
    @Config(qualifiers = "w360dp-h760dp-420dpi", fontScale = 1.5f)
    fun `forms of seeds, harvests, purchases and crops fit in large letters`() {
        val year = LocalDate.now().year
        FakeServer.keep()
        FakeServer.beds = listOf(Bed("b1", "front", "Skrzynia przy tarasie", crops = listOf(
            Crop("k1", "b1", "lavender-s", year, Stage.Before, LocalDate.of(year, 4, 1), LocalDate.of(year, 6, 20)), Crop("k3", "b1", "tomato-s", year, Stage.Main, LocalDate.of(year, 6, 10), LocalDate.of(year, 9, 30)),
            Crop("k4", "b1", "tomato-s", year - 1),
        )))
        await("Lista")
        val app = screen.activity.application as TestApp
        runBlocking { app.gardens.refresh() }
        val found = LinkedHashMap<String, List<String>>()
        fun look(name: String, sheet: String) {
            await(sheet)
            screen.waitForIdle()
            squeezed().distinct().let { if (it.isNotEmpty()) found[name] = it }
            picture("large-$name", sheet)
            screen.onAllNodesWithContentDescription("Zamknij").onLast().performClick()
            screen.waitUntil(10_000) { screen.onAllNodesWithText(sheet).fetchSemanticsNodes().isEmpty() }
        }
        openMore("Bank nasion"); await("Malinowy"); tapIcon("Dodaj nasiona"); look("seeds-new", "Nowe nasiona")
        tapLast("Malinowy"); look("seeds-card", "Zaplanuj siew"); tapIcon("Wstecz")
        openMore("Koszty ogrodu"); awaitIcon("Dodaj zakup"); tapIcon("Dodaj zakup"); look("purchase", "Nowy zakup"); tapIcon("Wstecz")
        openMore("Zbiory i smaki"); awaitIcon("Zapisz zbiór"); tapIcon("Zapisz zbiór"); look("harvest", "Nowy zbiór"); tapIcon("Wstecz")
        openMore("Grządki i skrzynie"); await("Skrzynia przy tarasie"); picture("large-beds")
        tap("Miesiąc"); screen.waitForIdle(); picture("large-beds-month"); tap("Cały rok")
        openBed("Skrzynia przy tarasie"); await("Oś czasu"); tap("Cały rok")
        screen.onNode(hasScrollToNodeAction()).performScrollToNode(hasContentDescription("Pomidor, ", substring = true))
        picture("large-timeline")
        tapIcon("Pomidor, "); look("crop", "Co rosło tu wcześniej")
        assertEquals("", found.entries.joinToString("\n") { (where, what) -> "$where: $what" })
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-420dpi", fontScale = 1.3f)
    fun `everything fits on a narrow phone in large letters and full sun`() {
        outdoor = true
        fits("narrow")
    }

    @Test
    @Config(qualifiers = "w360dp-h720dp-420dpi", fontScale = 1.8f)
    fun `everything fits in the largest letters`() = fits("largest")

    @Test
    @Config(qualifiers = "w360dp-h760dp-420dpi")
    fun `everything fits on a small phone`() = fits("small")

    @Test
    @Config(qualifiers = "w412dp-h915dp-420dpi", fontScale = 1.5f)
    fun `everything fits on a large phone in large letters and full sun`() {
        outdoor = true
        fits("wide")
    }

    @Test
    fun `tools and machines`() {
        await("Podlewanie")
        openMore("Sprzęt i narzędzia")
        await("Stary sekator")
        await("Stihl RMA 339")
        picture("equipment")
        // A name is enough.
        tapIcon("Dodaj sprzęt")
        await("Nowy sprzęt")
        // What is missing is said under its field.
        save()
        await("Podaj nazwę.")
        screen.onNode(hasSetTextAction() and hasText("Nazwa")).performTextInput("Taczka")
        picture("equipment-form", "Nowy sprzęt")
        screen.onNodeWithText("Zapisz").performClick()
        await("Dopisz szczegóły")
        assertTrue(FakeServer.bodies.last().let { "\"name\":\"Taczka\"" in it && "\"category\":\"other\"" in it })
        tapIcon("Wstecz")
        await("Taczka")
        screen.onNode(hasSetTextAction()).performTextInput("stihl")
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Taczka").fetchSemanticsNodes().isEmpty() }
        tap("Kosiarka")

        // What is planned with it, its papers and its history.
        await("Koszty eksploatacji: 105,50 zł")
        await("Ostrzenie noża")
        picture("equipment-card")
        tap("Dodaj wpis")
        await("Nowy wpis: Kosiarka")
        screen.onNode(hasSetTextAction() and hasText("Co zrobiono")).performTextInput("Wymiana oleju")
        screen.onNode(hasSetTextAction() and hasText("Koszt", substring = true)).performTextInput("59,90")
        picture("equipment-entry", "Nowy wpis: Kosiarka")
        save()
        await("Wpis zapisany.")
        assertEquals("""{"equipment_id":"q2","kind":"maintenance","done_on":"${LocalDate.now()}","description":"Wymiana oleju","cost":59.9}""", FakeServer.bodies.last())
        tap("Zaplanuj serwis")
        await("Zaplanuj pracę")
        await("Dotyczy: Kosiarka")
        tap("Więcej opcji")
        await("Koszt (zł, opcjonalnie)")
        picture("equipment-service", "Zaplanuj pracę")
        screen.onNodeWithText("Zapisz").performScrollTo().performClick()
        await("Zaplanowane")
        assertTrue(FakeServer.bodies.last().let { "\"equipment_id\":\"q2\"" in it && "\"notes\":\"Serwis\"" in it && "\"kind\":\"other\"" in it })
    }

    @Test
    fun `a photo of the gallery shows a tool too`() {
        await("Podlewanie")
        openMore("Sprzęt i narzędzia")
        await("Stihl RMA 339")
        tap("Kosiarka")
        await("Dodaj wpis")
        val pictures = screen.onAllNodesWithContentDescription("Zdjęcie: ", substring = true)
        assertEquals(1, pictures.fetchSemanticsNodes().size)
        // Given up, nothing changes.
        tap("Zdjęcie")
        await("Zrób zdjęcie")
        picture("equipment-photo", "Zrób zdjęcie")
        tap("Wybierz z galerii ogrodu")
        await("Na kartę: Kosiarka")
        tap("Anuluj")
        await("Dodaj wpis")
        assertTrue(FakeServer.changes.isEmpty())

        tap("Zdjęcie")
        tap("Wybierz z galerii ogrodu")
        await("Na kartę: Kosiarka")
        pictures[0].performClick()
        await("Wybrane: 1")
        picture("equipment-gallery")
        tap("Dodaj na kartę")
        await("Dodano na kartę: 1 zdjęcie.")
        val linked = FakeServer.changes.single()
        assertTrue(Regex("""\{"gallery_photo_ids":\["[^"]+"]}""").matches(linked))
        assertEquals(2, pictures.fetchSemanticsNodes().size)
        picture("equipment-photos")

        // Taken off the card it is still in the gallery.
        val added = SAMPLE.photos.first { it.id in linked }
        screen.onAllNodesWithContentDescription("Zdjęcie: ", substring = true).let { all -> all[if (added.takenOn < SAMPLE.equipment[1].photos[0].takenOn) 0 else 1].performClick() }
        await("Zdejmij z karty sprzętu")
        picture("equipment-viewer")
        tap("Zdejmij z karty sprzętu")
        await("Zdjęcie jest już tylko w galerii ogrodu.")
        assertEquals("""{"gallery_photo_ids":[]}""", FakeServer.changes.last())
        assertTrue((screen.activity.application as GardenApp).gardens.state.value.snapshot!!.photos.any { it.id == added.id })
    }

    @Test
    fun `papers of a tool`() {
        await("Podlewanie")
        val app = screen.activity.application as GardenApp
        val receipt = File(app.cacheDir, "Paragon kosiarka.pdf").apply { writeText("%PDF-1.7 ...") }
        val picked = runBlocking { Documents.read(app, Uri.fromFile(receipt)) }
        assertTrue(picked.pdf)
        assertEquals("%PDF-1.7 ...", picked.file.readText())
        val picture = File(app.cacheDir, "scan.jpg").apply { writeBytes(FakeServer.pictures[0]) }
        assertFalse(runBlocking { Documents.read(app, Uri.fromFile(picture)) }.pdf)
        val text = File(app.cacheDir, "notes.txt").apply { writeText("?") }
        assertEquals("To nie jest PDF ani zdjęcie.", runCatching { runBlocking { Documents.read(app, Uri.fromFile(text)) } }.exceptionOrNull()?.message)

        openMore("Sprzęt i narzędzia")
        await("Stihl RMA 339")
        tap("Kosiarka")
        await("Dodaj wpis")
        // The photos scroll too, on their own.
        screen.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText("Zdjęcie dokumentu"))
        tap("Paragon")
        screen.waitUntil(10_000) { shadowOf(screen.activity).peekNextStartedActivity() != null }
        val shown = shadowOf(screen.activity).nextStartedActivity
        assertEquals("application/pdf", shown.type)
        assertEquals("content", shown.data!!.scheme)
        assertEquals("%PDF-1.7 paragon", Documents.fileOf(app, SAMPLE.equipment[1].documents[0]).readText())
        // One photographed or picked now.
        screen.runOnUiThread { runBlocking { app.gardens.addDocument("q2", DocumentKind.Manual, "Instrukcja", picked) } }
        assertTrue(FakeServer.requests.any { it == "POST /v1/gardens/g1/equipment-documents" })
        assertFalse(picked.file.exists())
    }

    @Test
    fun `how a problem on a plant went`() {
        await("Podlewanie")
        tap("Rośliny")
        await("Pomidor")
        tap("Pomidor")
        await("Lokalizacje")
        openPart("Zdrowie")
        screen.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Cała historia zdrowia", substring = true))
        picture("plant-health")
        screen.onNodeWithText("Mszyce").performScrollTo().performClick()
        await("Przebieg")
        screen.onNodeWithText("dawka: 20 ml", substring = true).assertExists()
        picture("occurrence")
        tap("Porównaj")
        await("Wcześniej")
        tapIcon("Wstecz")
        await("Przebieg")
        tap("Zapisz zabieg")
        await("Co zrobiono")
        picture("treatment", "Co zrobiono")
    }

    @Test
    fun `a new problem is described and put on the list`() {
        await("Podlewanie")
        tap("Rośliny")
        await("Bazylia")
        tap("Pomidor")
        await("Lokalizacje")
        openPart("Zdrowie")
        screen.onNodeWithText("Dodaj problem").performScrollTo().performClick()
        await("Szkodnik lub choroba")
        tap("Jeszcze nie wiem")
        await("Nowy na liście")
        tap("Nowy na liście")
        await("Rozpoznanie")
        screen.onNode(hasSetTextAction() and hasText("Nazwa")).performTextInput("Przędziorki")
        picture("noticed", "Rozpoznanie")
        screen.onNodeWithText("Zapisz").performScrollTo().performClick()
        await("Przebieg")
        assertTrue("POST /v1/gardens/g1/problems" in FakeServer.requests)
        assertTrue("\"plant_id\":\"tomato\"" in FakeServer.bodies.last() && "\"diagnosis\":\"suspected\"" in FakeServer.bodies.last())
    }

    @Test
    fun `the plan, upright`() {
        await("Podlewanie")
        tap("Plan")
        await("Przed domem")
        picture("plan")
        planTool("Dodaj na plan")
        await("Co dodajesz na plan?")
        picture("choose", "Co dodajesz na plan?")
        screen.onNode(hasSetTextAction()).performTextInput("lawen")
        tap("Lawenda")
        await("Posadź tutaj")
        picture("planting")
        tap("Anuluj")
        tap("Rośliny")
        await("Lawenda")
        tap("Lawenda")
        await("Lokalizacje")
        picture("species")
        openPart("Lokalizacje")
        // Two of them stand there, and one in no section.
        screen.onNode(hasText("Strefa 2") and hasClickAction()).assertExists()
        picture("species-places")
        tap("Poza strefami")
        // The plant is chosen on the same card.
        screen.onNode(hasText("20,5 m od lewej", substring = true) and hasClickAction()).performScrollTo().performClick()
        await("Wybrany okaz")
        picture("species-chosen")
        tap("Pokaż cały gatunek")
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Wybrany okaz").fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun `a section is marked on the plan and gets photos`() {
        await("Podlewanie")
        tap("Plan")
        await("Przed domem")
        tapIcon("Warstwy")
        await("Pokaż strefy na planie")
        picture("sections", "Strefy ogrodu")
        tapLast("Strefa 2")
        await("2 znaczniki · 1 zdjęcie")
        tapIcon("Warstwy")
        await("Pokaż strefy na planie")
        tap("Nowa strefa")
        await("Dalej")
        // The lowest free number.
        screen.onAllNodes(hasSetTextAction())[0].assertTextContains("3")
        screen.onAllNodes(hasSetTextAction())[0].performTextReplacement("2")
        await("Strefa z tym numerem już jest.")
        screen.onAllNodes(hasSetTextAction())[0].performTextReplacement("3")
        screen.onAllNodes(hasSetTextAction())[1].performTextInput("Taras")
        picture("section-new", "Nowa strefa")
        tap("Dalej")
        await("3. Taras: 0 m²")
        val plan = screen.onNodeWithContentDescription("Plan: Przed domem", substring = true)
        plan.performTouchInput { swipe(center, center + Offset(0f, height * 0.2f)) }
        await("Zapisz strefę")
        assertEquals(0, screen.onAllNodesWithText("3. Taras: 0 m²").fetchSemanticsNodes().size)
        picture("section-marking")
        // The same square metre again takes it out, and the next touch puts it back.
        repeat(2) { plan.performTouchInput { click(center + Offset(0f, height * 0.1f)) } }
        // Taken back one by one, the whole drag at once, and drawn again.
        repeat(2) { tap("Cofnij") }
        assertEquals(0, screen.onAllNodesWithText("3. Taras: 0 m²").fetchSemanticsNodes().size)
        tap("Cofnij")
        await("3. Taras: 0 m²")
        screen.onNodeWithText("Cofnij").assertIsNotEnabled()
        plan.performTouchInput { swipe(center, center + Offset(0f, height * 0.2f)) }
        // Two fingers only move the plan.
        val marked = screen.onNodeWithText("3. Taras: ", substring = true).fetchSemanticsNode().config[SemanticsProperties.Text].single().text
        plan.performTouchInput { pinch(center - Offset(40f, 0f), center - Offset(80f, 0f), center + Offset(40f, 0f), center + Offset(80f, 0f)) }
        await(marked)
        tap("Zapisz strefę")
        await("Nic tu jeszcze nie ma")
        val sent = json.parseToJsonElement(FakeServer.changes.single()).jsonObject
        assertTrue("PUT /v1/gardens/g1/areas/front/sections" in FakeServer.requests)
        assertEquals("3. Taras: ${sent["cells"]!!.jsonArray.size} m²", marked)
        assertTrue(sent["cells"]!!.jsonArray.size in 3..8)

        screen.onNodeWithContentDescription("Zamknij").performClick()
        tapIcon("Warstwy")
        await("Pokaż strefy na planie")
        tapLast("Strefa 2")
        await("2 znaczniki · 1 zdjęcie")
        picture("section")
        tapIcon("Zmień nazwę i numer")
        await("Zmień strefę")
        save()
        await("2. Rabata")
        tap("Zdjęcia")
        awaitIcon("Importuj zdjęcia z telefonu")
        // Only those of the section.
        assertEquals(1, screen.onAllNodesWithContentDescription("Zdjęcie: ", substring = true).fetchSemanticsNodes().size)
        openFilters()
        tapLast("2. Rabata")
        await("Bez strefy")
        tap("Bez strefy")
        closeFilters()
        await("Wyniki: ")
        openPhotoActions("Przypisz zdjęcia do strefy")
        await("Wybierz zdjęcia")
        val pictures = screen.onAllNodesWithContentDescription("Zdjęcie: ", substring = true)
        repeat(2) { pictures[it].performClick() }
        await("Wybrane: 2")
        picture("section-photos")
        FakeServer.bodies.clear()
        tap("Przypisz do strefy")
        await("Do której strefy?")
        picture("section-choice", "Do której strefy?")
        // Given up, the photos are still chosen.
        screen.onNodeWithContentDescription("Zamknij").performClick()
        await("Wybrane: 2")
        tap("Przypisz do strefy")
        await("Do której strefy?")
        tapLast("1. Warzywnik")
        screen.waitUntil(10_000) { "POST /v1/gardens/g1/photos/batch" in FakeServer.requests }
        assertEquals(2, "\"section_id\":\"z1\"".toRegex().findAll(FakeServer.bodies.single()).count())
        await("Przypisano: 2 zdjęcia.")
        tap("Cofnij")
        screen.waitUntil(10_000) { FakeServer.bodies.size == 2 }
        assertEquals(2, "\"section_id\":null".toRegex().findAll(FakeServer.bodies.last()).count())
        openPhotoActions("Przypisz zdjęcia do strefy")
        await("Wybierz zdjęcia")
        repeat(2) { pictures[it].performClick() }
        tap("Przypisz do strefy")
        await("Do której strefy?")
        tapLast("1. Warzywnik")
        screen.waitUntil(10_000) { FakeServer.bodies.size == 3 }
        openFilters()
        tapLast("Bez strefy")
        await("1. Warzywnik")
        tapLast("1. Warzywnik")
        closeFilters()
        screen.waitUntil(10_000) { screen.onAllNodesWithContentDescription("Zdjęcie: ", substring = true).fetchSemanticsNodes().size == 2 }
    }

    @Test
    fun `a plant is put in a section, and its places are pointed out later`() {
        await("Podlewanie")
        tap("Rośliny")
        await("Bazylia")
        tap("Bazylia")
        openPart("Lokalizacje")
        await("Jeszcze nie wiadomo.")
        tap("Dodaj do strefy")
        await("W których strefach rośnie?")
        tapLast("1. Warzywnik")
        picture("species-sections", "W których strefach rośnie?")
        tap("Gotowe")
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Jeszcze nie wiadomo.").fetchSemanticsNodes().isEmpty() }
        assertEquals("""{"section_ids":["z1"]}""", FakeServer.changes.single())
        // Nothing was put on the plan.
        assertTrue(FakeServer.requests.none { it == "POST /v1/gardens/g1/plants" })
        screen.onNode(hasText("1. Warzywnik") and hasClickAction()).assertIsDisplayed()
        picture("species-in-section")
        FakeServer.bodies.clear()
        tap("Wskaż miejsce")
        await("Rośnie tutaj")
        picture("species-pointing")
        tap("Rośnie tutaj")
        await("wskazane miejsca: 1")
        tap("Cofnij")
        await("Przesuń plan tak")
        assertEquals(1, FakeServer.requests.count { it.startsWith("DELETE /v1/gardens/g1/plants/") })
        tap("Rośnie tutaj")
        await("wskazane miejsca: 1")
        tap("Rośnie tutaj")
        await("wskazane miejsca: 2")
        val sent = json.parseToJsonElement(FakeServer.bodies.last()).jsonObject
        assertEquals("z1", SAMPLE.garden.sections.at(sent["area_id"]!!.jsonPrimitive.content, sent["x"]!!.jsonPrimitive.double, sent["y"]!!.jsonPrimitive.double)?.id)
        // Nobody said when it was planted.
        assertEquals("null", sent["planted_on"].toString())
        tapLast("Gotowe")
        await("Zmień granice")
        await("Bazylia: 2 znaczniki")
        picture("section-with-pointed")
    }

    @Test
    fun `places of a species are grouped by section, apart from the number of its plants`() {
        await("Podlewanie")
        tap("Rośliny")
        await("Lawenda")
        await("3 znaczniki")
        tap("Lawenda")
        await("Lokalizacje")
        openPart("Lokalizacje")
        await("2 znaczniki")
        await("Poza strefami")
        // One row for each, until it is opened.
        assertEquals(0, screen.onAllNodesWithText("m od lewej", substring = true).fetchSemanticsNodes().size)
        picture("species-places")
        screen.onNode(hasText("Strefa 2") and hasClickAction()).performClick()
        await("Przed domem: 2,5 m od lewej, 10,5 m od góry")
        assertEquals(2, screen.onAllNodesWithText("m od lewej", substring = true).fetchSemanticsNodes().size)
        picture("species-places-open")
        tap("Podaj liczbę roślin")
        await("Ile roślin tu rośnie?")
        screen.onNode(hasSetTextAction()).performTextInput("50")
        save()
        await("2 znaczniki · roślin: 50")
        assertEquals("""{"plant_counts":[{"section_id":"z2","count":50}]}""", FakeServer.changes.single())
        // Nobody said how many grow outside sections.
        await("3 znaczniki · co najmniej 50 roślin")
        screen.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Wskaż kolejne miejsce"))
        tap("Przed domem: 2,5 m")
        await("Wybrany okaz")
        await("Strefa 2 · Przed domem: 2,5 m")
        await("(wybrany)")
    }

    private fun buttonsOfPlaces(name: String, beside: Boolean) {
        screen.waitUntil(10_000) { (screen.activity.application as GardenApp).gardens.state.value.snapshot != null }
        tap("Rośliny")
        await("Lawenda")
        tap("Lawenda")
        await("Lokalizacje")
        openPart("Lokalizacje")
        val list = screen.onNode(hasScrollToNodeAction())
        list.performScrollToNode(hasText("Strefa 2") and hasClickAction())
        screen.onNode(hasText("Strefa 2") and hasClickAction()).performClick()
        list.performScrollToNode(hasText("Dodaj do strefy"))
        screen.waitForIdle()
        picture(name)
        fun bounds(text: String) = screen.onNode(hasText(text) and hasClickAction()).getUnclippedBoundsInRoot()
        val (count, place, add) = listOf("Podaj liczbę roślin", "Wskaż kolejne miejsce", "Dodaj do strefy").map(::bounds)
        assertEquals(add.left, count.left)
        assertTrue(kotlin.math.abs((add.right - place.right).value) < 1)
        assertTrue(kotlin.math.abs(((count.right - count.left) - (place.right - place.left)).value) < 1)
        assertTrue(kotlin.math.abs(((count.bottom - count.top) - (place.bottom - place.top)).value) < 1)
        assertEquals(beside, count.top == place.top)
        // Also when the section is folded.
        list.performScrollToNode(hasText("Strefa 2") and hasClickAction())
        screen.onNode(hasText("Strefa 2") and hasClickAction()).performClick()
        list.performScrollToNode(hasText("Dodaj do strefy"))
        assertEquals(0, screen.onAllNodesWithText("Podaj liczbę roślin").fetchSemanticsNodes().size)
    }

    @Test
    fun `the buttons of places are of one width`() = buttonsOfPlaces("places-buttons", beside = true)

    @Test
    @Config(qualifiers = "w360dp-h720dp-420dpi", fontScale = 1.5f)
    fun `the buttons of places are of one width in large letters`() = buttonsOfPlaces("places-buttons-large", beside = false)

    @Test
    fun `from a plant to the plan and back`() {
        await("Podlewanie")
        tap("Rośliny")
        await("Lawenda")
        tap("Lawenda")
        openPart("Lokalizacje")
        val list = screen.onNode(hasScrollToNodeAction())
        list.performScrollToNode(hasText("Strefa 2") and hasClickAction())
        screen.onNode(hasText("Strefa 2") and hasClickAction()).performClick()
        await("Przed domem: 2,5 m od lewej, 10,5 m od góry")
        list.performScrollToNode(hasText("Pokaż na planie"))
        screen.waitForIdle()
        val before = screen.onNodeWithText("Lokalizacje").getBoundsInRoot().top
        tap("Pokaż na planie")
        await("1/3")
        tapIcon("Następne miejsce")
        await("2/3")
        back()
        await("Przed domem: 2,5 m od lewej, 10,5 m od góry")
        assertEquals(before, screen.onNodeWithText("Lokalizacje").getBoundsInRoot().top)
        // Then to the list, as before.
        back()
        await("Moje rośliny")
        // Nothing is looked for on the plan any more, and all of it is as large as it fits.
        tap("Plan")
        await("Przed domem")
        assertEquals(0, screen.onAllNodesWithText("/3").fetchSemanticsNodes().size)
        picture("plan-after-card")

        // The same from one of the plants.
        screen.onNodeWithContentDescription("Plan: Przed domem", substring = true).performTouchInput {
            val scale = minOf(width / 12f, height / 24f) * 0.96f
            click(Offset((width - 12 * scale) / 2 + (12 - 3) * scale, (height - 24 * scale) / 2 + 4 * scale))
        }
        tap("Otwórz")
        await("Lokalizacje")
        tap("Pokaż na planie")
        await("Edytuj znacznik")
        back()
        await("Lokalizacje")
        back()
        awaitIcon("Edytuj plan")
        // Another tab forgets the way.
        await("Przed domem")
    }

    @Test
    @Config(qualifiers = "w360dp-h720dp-420dpi")
    fun `a section fills the plan above its panel`() {
        refresh()
        tapIcon("Szukaj w ogrodzie")
        screen.onNode(hasSetTextAction()).performTextReplacement("strefa 2")
        await("Strefy")
        screen.onAllNodes(hasText("Strefa 2") and hasClickAction() and !hasSetTextAction()).onFirst().performClick()
        await("Co tu rośnie")
        tap("Pokaż na planie")
        await("Zmień granice")
        picture("plan-section-shown")
        // Touching outside takes it off.
        back()
        await("Co tu rośnie")
        tap("Pokaż na planie")
        await("Zmień granice")
        tapIcon("Zamknij")
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Zmień granice").fetchSemanticsNodes().isEmpty() }
        picture("plan-section-closed")
    }

    @Test
    @Config(qualifiers = "w360dp-h720dp-420dpi")
    fun `marks close together are one from far away`() {
        val many = List(5) { Plant("n$it", "front", "lavender-s", 12.0 + it * 0.5, 4.0, 1.0) } + List(3) { Plant("m$it", "front", if (it == 0) "apple-s" else "lavender-s", 17.0 + it * 0.5, 7.0, 1.0) }
        FakeServer.garden = SAMPLE.garden.copy(plants = SAMPLE.garden.plants + many)
        refresh()
        tap("Plan")
        await("Przed domem")
        fun plan() = screen.onNodeWithContentDescription("Plan: Przed domem", substring = true)
        fun touch(x: Double, y: Double) = plan().performTouchInput {
            val scale = minOf(width / 12f, height / 24f) * 0.96f
            click(Offset(((width - 12 * scale) / 2 + (12 - y) * scale).toFloat(), ((height - 24 * scale) / 2 + x * scale).toFloat()))
        }
        picture("plan-groups")
        touch(13.0, 4.0)
        screen.waitForIdle()
        // It came closer, and nothing was chosen.
        assertEquals(0, screen.onAllNodesWithText("Otwórz").fetchSemanticsNodes().size)
        picture("plan-group-open")
        plan().performTouchInput { click(center) }
        await("Otwórz")
        tap("Edytuj znacznik")
        tap("Przesuń")
        await("Przeciągnij znacznik")
        picture("plan-moving-one")
        tap("Anuluj")
        await("Więcej")
        picture("plan-moving-cancelled")
    }

    private fun monthInCards(name: String) {
        screen.waitUntil(10_000) { (screen.activity.application as GardenApp).gardens.state.value.snapshot != null }
        val app = screen.activity.application as GardenApp
        val month = YearMonth.of(2027, 2)
        val more = listOf(
            Task("moon", TaskKind.Other, "🌕 Półcieniowe zaćmienie Księżyca w Rybniku – noc z 20 na 21 lutego. Początek 20.02 o 22:12, maksimum 21.02 o 00:12, koniec o 02:13. Czas lokalny.", dueOn = month.atDay(20)),
            Task("a", TaskKind.Other, "Szklarnia – umyj szyby i półki.", dueOn = month.atDay(3)),
            Task("b", TaskKind.Sowing, "Rzodkiewka pod osłonami", dueOn = month.atDay(10), doneOn = month.atDay(10)), Task("c", TaskKind.Other, "Kurier dostarczy zamówioną szklarnię.", dueOn = month.atDay(10)),
            Task("d", TaskKind.Watering, "Tylko przy bezchmurnym niebie.", plantId = "tomato", dueOn = month.atDay(17)), Task("e", TaskKind.Planting, "Truskawki", dueOn = month.atDay(20)),
        )
        val garden = SAMPLE.copy(
            garden = SAMPLE.garden.copy(location = Location("Rybnik", 50.1, 18.54, "Europe/Warsaw")), tasks = more, months = emptyList(),
            events = listOf(GardenEvent("s", "Składanie szklarni 1", month.atDay(12)), GardenEvent("m", "zaćmienie księżyca", month.atDay(21))),
        ).withoutSky()
        var day by mutableStateOf<LocalDate?>(null)
        var added = 0
        screen.runOnUiThread {
            screen.activity.setContent {
                val ui = Ui(app, remember { Nav() }, remember { SnackbarHostState() }, rememberCoroutineScope())
                GardenTheme { CompositionLocalProvider(LocalUi provides ui) { CalendarView(garden, month.atDay(1), day, { day = it }, month, onAdd = { added++ }) {} } }
            }
        }
        screen.waitForIdle()
        picture("$name-grid")
        val list = screen.onAllNodes(hasScrollToNodeAction()).onFirst()
        list.performScrollToNode(hasText("Zaplanowane prace"))
        screen.onNodeWithContentDescription("zrobione 1 z 5").assertExists()
        screen.onAllNodesWithContentDescription("Zaplanuj pracę").onFirst().performClick()
        assertEquals(1, added)
        list.performScrollToNode(hasText("Wydarzenia astronomiczne"))
        list.performTouchInput { swipeUp() }
        screen.waitForIdle()
        picture("$name-cards")
        // Each folds on its own.
        list.performScrollToNode(hasContentDescription("Zwiń zaplanowane prace"))
        tapIcon("Zwiń zaplanowane prace")
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Szklarnia", substring = true, useUnmergedTree = false).fetchSemanticsNodes().isEmpty() }
        await("Półcieniowe zaćmienie Księżyca")
        assertTrue(app.session.plannedFolded && !app.session.skyFolded)
        picture("$name-folded")
        // A day that is touched shows all it has, with whole names.
        day = month.atDay(20)
        await("Truskawki")
        list.performScrollToNode(hasText("Półcieniowe zaćmienie Księżyca"))
        await("noc z 20 na 21 lutego".replaceFirstChar { it.uppercase() })
        picture("$name-day")
    }

    @Test
    fun `work and the sky are on two cards under the days`() { monthInCards("month-cards") }

    @Test
    @Config(qualifiers = "w360dp-h720dp-420dpi", fontScale = 1.5f)
    fun `work and the sky are on two cards in large letters`() { monthInCards("month-cards-large") }

    /** Nothing that can be touched is on anything else, and giving up changes nothing. */
    private fun datePicked(name: String) {
        var day by mutableStateOf<LocalDate?>(LocalDate.of(2026, 3, 12))
        screen.runOnUiThread { screen.activity.setContent { GardenTheme { DayButton(day, "Ustaw datę", clearable = true) { day = it } } } }
        tap("12 mar")
        await("Usuń datę")
        picture(name, "Usuń datę")
        val places = listOf("Usuń datę", "Anuluj", "Ustaw").map { screen.onNode(hasText(it) and hasClickAction()).getUnclippedBoundsInRoot() }
        for ((i, a) in places.withIndex()) for (b in places.drop(i + 1)) assertTrue(a.right <= b.left || b.right <= a.left || a.bottom <= b.top || b.bottom <= a.top)
        tap("Anuluj")
        screen.waitForIdle()
        assertEquals(LocalDate.of(2026, 3, 12), day)
        tap("12 mar")
        await("Usuń datę")
        tap("Usuń datę")
        screen.waitForIdle()
        assertNull(day)
    }

    @Test
    fun `a date is removed apart from giving up`() { datePicked("date") }

    @Test
    @Config(qualifiers = "w360dp-h720dp-420dpi", fontScale = 1.5f)
    fun `a date is removed apart from giving up in large letters`() { datePicked("date-large") }

    /** Chooses, adds and corrects in the list of what can be put on the plan. */
    private fun speciesListed(name: String) {
        screen.waitUntil(10_000) { (screen.activity.application as GardenApp).gardens.state.value.snapshot != null }
        val app = screen.activity.application as GardenApp
        val more = (1..30).map { Species("n$it", "Narcyz ${"%02d".format(it)}", "🌼", PlantKind.Flower) } + Species("house", "Szklarnia", "🪨", PlantKind.Structure)
        FakeServer.garden = SAMPLE.garden.copy(species = SAMPLE.garden.species + more)
        runBlocking { app.gardens.refresh() }
        tapLast("Plan")
        await("Przed domem")
        planTool("Dodaj na plan")
        await("Ostatnio używane")
        picture("$name-list", "Co dodajesz na plan?")
        // What was planted last comes first, until something is chosen.
        val list = screen.onAllNodes(hasScrollToNodeAction()).onLast()
        list.performScrollToNode(hasText("Narcyz 20"))
        screen.onNodeWithText("+ Nowa roślina").assertIsDisplayed()
        // Corrected, and back to the same place of the list.
        tapIcon("Zmień nazwę i ikonę: Narcyz 20")
        await("To wspólna pozycja katalogu")
        screen.onNode(hasSetTextAction() and hasText("Nazwa")).performTextReplacement("pomidor")
        await("Na liście jest już: 🍅 Pomidor.")
        screen.onNode(hasSetTextAction() and hasText("Nazwa")).performTextReplacement("Narcyz 20a")
        screen.onNodeWithText("🥬 Warzywo").performScrollTo().performClick()
        tap("Zmień ikonę")
        await("Wybierz ikonę")
        screen.onAllNodes(hasScrollToNodeAction()).onLast().performScrollToNode(hasText("🧄"))
        tapLast("🧄")
        picture("$name-edit", "Edytuj roślinę")
        screen.onAllNodesWithText("Zapisz").onLast().performScrollTo().performClick()
        await("Narcyz 20a")
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Edytuj roślinę").fetchSemanticsNodes().isEmpty() }
        assertEquals("""{"name":"Narcyz 20a","emoji":"🧄","kind":"vegetable","icon_key":null}""", FakeServer.changes.last())
        assertTrue("PATCH /v1/gardens/g1/species/n20" in FakeServer.requests && FakeServer.requests.none { it.startsWith("POST") && it.endsWith("/species") })
        screen.onNodeWithText("Narcyz 20a").assertIsDisplayed()
        // Things are apart, but are found from here too.
        val search = screen.onNode(hasSetTextAction() and hasText("Szukaj rośliny"))
        search.performTextInput("szklar")
        await("Nie ma tu „szklar”")
        await("Szklarnia")
        picture("$name-found", "Co dodajesz na plan?")
        screen.onNode(hasSetTextAction()).performTextReplacement("")
        tap("Obiekty")
        await("+ Nowy obiekt")
        await("Szklarnia")
        tapLast("Rośliny")
        await("+ Nowa roślina")
        // What isn't there is added under the name that was typed.
        screen.onNode(hasSetTextAction()).performTextInput("Czosnek")
        await("Dodaj „Czosnek”")
        tap("+ Nowa roślina")
        await("Rodzaj")
        screen.onNode(hasSetTextAction() and hasText("Nazwa")).assertTextContains("Czosnek")
        picture("$name-new", "Zmień ikonę")
        screen.onAllNodesWithText("Zapisz").onLast().performScrollTo().performClick()
        await("Posadź tutaj")
        // The next time it is among those used last.
        assertEquals("new-s", app.session.recentSpecies("g1").first())
        tap("Anuluj")
        planTool("Dodaj na plan")
        await("Ostatnio używane")
        awaitIcon("Zmień nazwę i ikonę: Czosnek")
    }

    @Test
    fun `the list of what to put on the plan`() { speciesListed("species-pick") }

    @Test
    @Config(qualifiers = "w360dp-h720dp-420dpi", fontScale = 1.5f)
    fun `the list of what to put on the plan in large letters`() { speciesListed("species-pick-large") }

    private val LIBRARY = IconCatalogue(
        "2",
        listOf(
            Icon("czosnek", "Czosnek", PlantKind.Vegetable, hash = "c1"), Icon("jablon", "Jabłoń", PlantKind.Tree, listOf("jabłko"), "j1"), Icon("own-karczoch", "Karczoch", PlantKind.Vegetable, listOf("artichoke"), "k1", own = true),
            Icon("lawenda", "Lawenda", PlantKind.Flower, hash = "l1"), Icon("pomidor", "Pomidor", PlantKind.Vegetable, hash = "p1"), Icon("pomidor-koktajlowy", "Pomidor koktajlowy", PlantKind.Vegetable, hash = "p2"),
        ),
    )

    private fun iconsShown(name: String) {
        val app = screen.activity.application as GardenApp
        fun shown(species: String) = app.gardens.state.value.snapshot?.let { s -> app.icons.shown(s, s.species.getValue(species)) }?.emoji?.let(PictureLetter::of)
        val given = mapOf("apple-s" to "jablon", "tomato-s" to "pomidor", "lavender-s" to "lawenda")
        FakeServer.garden = SAMPLE.garden.copy(species = SAMPLE.garden.species.map { it.copy(iconKey = given[it.id]) })
        FakeServer.icons = LIBRARY
        screen.waitUntil(10_000) { app.gardens.state.value.snapshot != null }
        runBlocking { app.gardens.refresh() }
        screen.waitUntil(10_000) { app.icons.onPhone.value.size == 6 }
        assertNotNull(shown("apple-s")?.picture)
        picture("$name-start")
        tapLast("Rośliny")
        // Only its picture is new; the words, also those of a screen reader, are as before.
        await("🍎 Jabłoń")
        await("Lawenda")
        picture("$name-list")
        tapLast("Plan")
        await("Przed domem")
        picture("$name-plan")
        planTool("Dodaj na plan")
        await("Co dodajesz na plan?")
        tap("+ Nowa roślina")
        await("Rodzaj")
        screen.onNode(hasSetTextAction() and hasText("Nazwa")).performTextInput("Pomidor malinowy")
        // It fits by its name, and a variety can have the icon of the species.
        await("Pasują do nazwy")
        picture("$name-form", "Zmień ikonę")
        tap("Zmień ikonę")
        await("Wybierz ikonę")
        picture("$name-pick", "Wybierz ikonę")
        screen.onNode(hasSetTextAction() and hasText("Szukaj ikony")).performTextInput("ARTICH")
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Emotikony").fetchSemanticsNodes().isEmpty() }
        await("Karczoch")
        tapLast("Karczoch")
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Wybierz ikonę").fetchSemanticsNodes().isEmpty() }
        await("Karczoch")
        screen.onAllNodesWithText("Zapisz").onLast().performScrollTo().performClick()
        await("Posadź tutaj")
        assertTrue(FakeServer.bodies.any { """"icon_key":"own-karczoch"""" in it })
        picture("$name-placing")
    }

    @Test
    fun `icons in place of emoji`() { iconsShown("icons") }

    @Test
    @Config(qualifiers = "w360dp-h720dp-420dpi", fontScale = 1.5f)
    fun `icons in place of emoji in large letters`() { iconsShown("icons-large") }

    @Test
    fun `icons without a connection`() {
        val app = screen.activity.application as GardenApp
        val dir = File(app.filesDir, "icons")
        fun files() = dir.list().orEmpty().toSet()
        FakeServer.garden = SAMPLE.garden.copy(species = SAMPLE.garden.species.map { if (it.id == "apple-s") it.copy(iconKey = "own-karczoch") else it })
        FakeServer.icons = LIBRARY.copy(icons = LIBRARY.icons.filter { it.own })
        refresh()
        screen.waitUntil(10_000) { files() == setOf("g1_own-karczoch_k1.png") }
        // The app is started again without a connection.
        FakeServer.offline = true
        val store = GardenStore(app.filesDir, app.api)
        runBlocking { store.open("g1") }
        val saved = store.state.value.snapshot!!
        fun iconOf(species: Species) = IconStore(dir, app.api).shown(saved, species)
        assertEquals("own-karczoch", saved.species.getValue("apple-s").iconKey)
        assertNotNull(PictureLetter.of(iconOf(saved.species.getValue("apple-s")).emoji)?.picture)
        assertEquals("🍎", PictureLetter.spoken(iconOf(saved.species.getValue("apple-s")).emoji))
        // Another name changes nothing about the icon, nor do others get it.
        assertEquals(iconOf(saved.species.getValue("apple-s")).emoji, iconOf(saved.species.getValue("apple-s").copy(name = "Coś innego")).emoji)
        assertEquals("🍅", iconOf(saved.species.getValue("tomato-s")).emoji)
        FakeServer.offline = false
        // A new picture that can't be fetched leaves the last one.
        FakeServer.drawing = false
        FakeServer.icons = IconCatalogue("3", listOf(LIBRARY.icons.first { it.own }.copy(hash = "k2"), LIBRARY.icons.first()))
        runBlocking { app.gardens.refresh() }
        screen.waitUntil(10_000) { FakeServer.requests.count { "/icons/own-karczoch/image" in it } >= 2 && FakeServer.requests.any { "/icons/czosnek/image" in it } }
        screen.waitForIdle()
        assertEquals(setOf("g1_own-karczoch_k1.png"), files())
        // The next time only what is new is fetched.
        FakeServer.drawing = true
        FakeServer.requests.clear()
        runBlocking { app.gardens.refresh() }
        screen.waitUntil(10_000) { files() == setOf("g1_own-karczoch_k2.png", "all_czosnek_c1.png") }
        FakeServer.requests.clear()
        runBlocking { app.gardens.refresh() }
        screen.waitForIdle()
        Thread.sleep(200)
        assertTrue(FakeServer.requests.none { "/image" in it && "/icons/" in it })
        // One that was deleted goes from the phone too.
        FakeServer.icons = IconCatalogue("4", listOf(LIBRARY.icons.first()))
        runBlocking { app.gardens.refresh() }
        screen.waitUntil(10_000) { files() == setOf("all_czosnek_c1.png") }
    }

    private fun iconImported(name: String) {
        val app = screen.activity.application as GardenApp
        screen.waitUntil(10_000) { app.gardens.state.value.snapshot != null }
        fun choose(file: String, text: String) {
            screen.onNode(hasClickAction() and (hasText("Wybierz plik SVG lub PNG") or hasText("Wybierz inny plik"))).performScrollTo().performClick()
            screen.waitForIdle()
            val uri = Uri.parse("content://files/$file")
            shadowOf(app.contentResolver).registerInputStream(uri, text.byteInputStream())
            screen.runOnUiThread { shadowOf(screen.activity).run { receiveResult(nextStartedActivityForResult.intent, android.app.Activity.RESULT_OK, Intent().setData(uri)) } }
        }
        tapLast("Rośliny")
        await("Lawenda")
        tapLast("Lawenda")
        awaitIcon("Menu")
        tapIcon("Zmień nazwę i ikonę: Lawenda")
        await("Edytuj roślinę")
        screen.onNodeWithText("Zmień ikonę").performScrollTo().performClick()
        await("Biblioteka ikon jest jeszcze pusta")
        picture("$name-empty", "Wybierz ikonę")
        tap("Importuj ikonę")
        await("Wybierz plik SVG lub PNG")
        choose("a.txt", "Dzień dobry")
        await("To nie jest plik SVG ani PNG.")
        choose("b.svg", "<svg><script/></svg>")
        await("Z tego pliku nie da się zrobić ikony")
        choose("c.svg", "<svg/>")
        awaitIcon("Podgląd ikony")
        screen.onNode(hasSetTextAction() and hasText("Nazwa ikony")).performTextReplacement("Lawenda wąskolistna")
        picture("$name-import", "Nazwa ikony")
        screen.onAllNodesWithText("Dodaj").onLast().performScrollTo().performClick()
        // Added and chosen, though the plant isn't saved yet.
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Nazwa ikony").fetchSemanticsNodes().isEmpty() }
        await("Lawenda wąskolistna")
        assertEquals("""{"name":"Lawenda wąskolistna","kind":"flower","svg":"<svg/>"}""", FakeServer.bodies.last { "wąskolistna" in it })
        picture("$name-chosen", "Zmień ikonę")
        screen.onAllNodesWithText("Zapisz").onLast().performScrollTo().performClick()
        screen.waitUntil(10_000) { "own-new" in FakeServer.changes.lastOrNull().orEmpty() }
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Edytuj roślinę").fetchSemanticsNodes().isEmpty() }
        picture("$name-card")
    }

    @Test
    fun `an icon from a file`() { iconImported("icon-file") }

    @Test
    @Config(qualifiers = "w360dp-h720dp-420dpi", fontScale = 1.5f)
    fun `an icon from a file in large letters`() { iconImported("icon-file-large") }

    @Test
    fun `the name of a greenhouse on the plan`() {
        FakeServer.garden = SAMPLE.garden.copy(plants = SAMPLE.garden.plants + (1..4).map { Plant("g$it", "back", "tomato-s", 1.0 + it * 0.8, 5.0, 0.5) })
        val beds = listOf(Bed("g", "back", "Szklarnia Ewy", Bed.Place(1.0, 3.6, 4.0, 2.8)), Bed("k", "back", "Skrzynia", Bed.Place(0.2, 0.2, 1.2, 0.8)), Bed("s", "back", "Długa skrzynia z ziołami", Bed.Place(3.0, 1.0, 2.8, 1.0)))
        val area = SAMPLE.garden.areas.last()
        val camera = PlanCamera(PlanView(area, false))
        screen.runOnUiThread { screen.activity.setContent { GardenTheme { PlanCanvas(camera, FakeServer.garden.plants.filter { it.areaId == "back" }, FakeServer.garden.species.associateBy { it.id }, beds = beds) { _, _, _ -> } } } }
        screen.waitForIdle()
        picture("bed-names")
        screen.runOnIdle { camera.zoom(Offset(500f, 900f), Offset.Zero, 2.2f) }
        picture("bed-names-near")
        screen.runOnIdle { camera.zoom(Offset(500f, 900f), Offset.Zero, 0.2f) }
        picture("bed-names-far")
    }

    /** A tap is on the plan already, as a mark. */
    private fun gardenWithWater(utilities: Utilities) {
        val (garden, tap) = SAMPLE.garden to Species("tap-s", "Kran z wodą", "🚰", PlantKind.Structure)
        FakeServer.garden = garden.copy(species = garden.species + tap, plants = garden.plants + Plant("tap", "front", "tap-s", 15.0, 8.5, 0.75, notes = "Zakręcić na zimę."))
        FakeServer.utilities = utilities
        val gardens = (screen.activity.application as GardenApp).gardens
        screen.waitUntil(10_000) { gardens.state.value.snapshot != null }
        runBlocking { gardens.refresh() }
        tapLast("Plan")
        await("Przed domem")
        tapIcon("Warstwy")
        await("Pokaż strefy na planie")
    }

    /** Touches the plan of the front at metres, or drags from one place to another. */
    private fun onFront(x: Double, y: Double, to: Pair<Double, Double>? = null) {
        screen.waitForIdle()
        if (screen.onAllNodesWithContentDescription("Pokaż całość").fetchSemanticsNodes().isNotEmpty()) tapIcon("Pokaż całość") else planTool("Pokaż całość")
        screen.waitForIdle()
        screen.onNodeWithContentDescription("Plan: Przed domem", substring = true).performTouchInput {
            val scale = minOf(width / 12f, height / 24f) * 0.96f
            fun at(x: Double, y: Double) = Offset(((width - 12 * scale) / 2 + (12 - y) * scale).toFloat(), ((height - 24 * scale) / 2 + x * scale).toFloat())
            if (to == null) click(at(x, y)) else swipe(at(x, y), at(to.first, to.second))
        }
        screen.waitForIdle()
    }

    private fun line(id: String, circuit: String?, kind: WaterLineKind, vararg points: Pair<Double, Double>) = WaterLine(id, "front", circuit, kind, points.map { LinePoint(it.first, it.second) })

    @Test
    fun `water and power over a grey plan`() {
        gardenWithWater(
            Utilities(
                listOf(WaterCircuit("c1", 1, "Rabaty"), WaterCircuit("c2", 2)),
                listOf(
                    UtilityPoint("u1", UtilityKind.Tap, "Kran główny", plantId = "tap", areaId = "front", x = 0.0, y = 0.0),
                    UtilityPoint("u2", UtilityKind.Tank, areaId = "front", x = 1.5, y = 1.5), UtilityPoint("u3", UtilityKind.Power, "Gniazdko", areaId = "front", x = 13.0, y = 7.0),
                    UtilityPoint("u4", UtilityKind.Sprinkler, areaId = "front", x = 20.0, y = 8.0, radius = 2.5),
                ),
                listOf(
                    line("w1", "c1", WaterLineKind.Drip, 1.0 to 10.5, 8.0 to 10.5, 8.0 to 8.5), line("w2", "c1", WaterLineKind.Watered, 17.0 to 0.5, 21.0 to 0.5, 21.0 to 3.0, 17.0 to 3.0),
                    line("w3", "c2", WaterLineKind.Drip, 12.0 to 11.0, 22.0 to 11.0),
                    // Its middle is outside.
                    line("w4", "c2", WaterLineKind.Watered, 10.0 to 0.5, 15.5 to 0.5, 15.5 to 1.7, 11.2 to 1.7, 11.2 to 6.0, 10.0 to 6.0),
                ),
            ),
        )
        picture("layers", "Warstwy planu")
        tap("Woda: krany")
        closeLayers()
        await("Obieg 1 · Rabaty")
        tap("Legenda")
        await("Obszar podlewania, orientacyjny")
        await("Kran")
        // Power is switched on its own.
        assertEquals(0, screen.onAllNodesWithText("Punkt zasilania").fetchSemanticsNodes().size)
        tapIcon("Warstwy")
        await("Pokaż strefy na planie")
        tap("Prąd: punkty")
        closeLayers()
        await("Punkt zasilania")
        planTool("Pokaż całość")
        picture("utilities")
        tap("Legenda")
        // Every circuit has its whole list of places, one under another.
        await("1. Warzywnik")
        await("Strefa 2")
        picture("utilities-list")
        // The panel can be put away without the layer.
        tapLast("Zwiń")
        await("Rozwiń")
        assertEquals(0, screen.onAllNodesWithText("Obieg 2").fetchSemanticsNodes().size)
        picture("utilities-folded")
        onFront(5.0, 10.4)
        // What is chosen names it.
        await("Obieg 1 · Rabaty")
        screen.onNodeWithText("Rozwiń").performTouchInput { swipe(center, center - Offset(0f, 300f)) }
        await("Rzeczywista trasa przewodu, 9 m")
        screen.onNodeWithContentDescription("Zamknij").performClick()
        // The tap is where its mark is, whose notes it shows.
        onFront(15.0, 8.5)
        await("Kran główny")
        await("Zakręcić na zimę.")
        await("Otwórz znacznik")
        picture("utilities-point")
        screen.onNodeWithContentDescription("Zamknij").performClick()
        // A pipe shows its whole circuit.
        onFront(5.0, 10.4)
        await("Rzeczywista trasa przewodu, 9 m")
        await("Podlewa:")
        picture("utilities-circuit")
        onFront(19.0, 1.0)
        await("Orientacyjnie, bez trasy przewodu")
        screen.onNodeWithContentDescription("Zamknij").performClick()
        tap("Obieg 2")
        await("Cały obieg: 10 m linii kroplującej")
        screen.onNodeWithContentDescription("Zamknij").performClick()
        tap("Wyłącz warstwę")
        awaitIcon("Więcej narzędzi planu")
        assertTrue(FakeServer.changes.isEmpty())
    }

    private fun wateringChosen(name: String) {
        fun patch(id: String, x: Double, y: Double, width: Double, height: Double) = line(id, "c3", WaterLineKind.Watered, x to y, x + width to y, x + width to y + height, x to y + height)
        FakeServer.beds = listOf(Bed("b1", "front", "Pałac", Bed.Place(1.0, 9.0, 2.0, 3.0)), Bed("b2", "front", "☀️", Bed.Place(4.0, 9.5, 2.0, 1.0)))
        gardenWithWater(Utilities(listOf(WaterCircuit("c3", 3, "Szklarnia i skrzynie")), lines = listOf(patch("w1", 1.0, 9.0, 2.0, 3.0), patch("w2", 4.0, 9.5, 2.0, 1.0))))
        tap("Woda: krany")
        closeLayers()
        await("Obieg 3")
        fun pressed(text: String) = screen.onNode(hasText(text, substring = true) and hasClickAction()).performScrollTo()
        pressed("Obieg 3").performClick()
        // The section around them isn't watered.
        await("Strefa 2:")
        await("Obszary łącznie: 8 m²")
        assertEquals(0, screen.onAllNodesWithText("cała strefa", substring = true).fetchSemanticsNodes().size)
        picture("$name-circuit")
        pressed("Edytuj obszary podlewania").performClick()
        await("Zaznacz, co podlewa ten obieg.")
        pressed("Strefa 2 (cała strefa)").assertIsOff()
        pressed("Pałac").assertIsOn()
        picture("$name-choice")
        pressed("Strefa 2 (cała strefa)").performClick()
        pressed("Strefa 2 (cała strefa)").assertIsOn()
        await("Zmian: 1")
        picture("$name-whole")
        // Off again it leaves the beds, and nothing to save.
        pressed("Strefa 2 (cała strefa)").performClick()
        pressed("Strefa 2 (cała strefa)").assertIsOff()
        pressed("Pałac").assertIsOn()
        assertEquals(0, screen.onAllNodesWithText("Zmian:", substring = true).fetchSemanticsNodes().size)
        pressed("Pałac").performClick()
        pressed("Pałac").assertIsOff()
        // Given up, it is as it was.
        tapLast("Anuluj")
        await("Porzucić zmiany?")
        tap("Porzuć")
        await("Obieg 3")
        assertTrue(FakeServer.changes.isEmpty())
        pressed("Obieg 3").performClick()
        await("Pałac (")
        pressed("Edytuj obszary podlewania").performClick()
        pressed("☀️").performClick()
        tapLast("Zapisz")
        screen.waitUntil(10_000) { FakeServer.changes.isNotEmpty() }
        assertEquals("""{"delete":["w2"],"circuits":[],"points":[],"lines":[]}""", FakeServer.changes.last())
        await("Obszary łącznie: 6 m²")
        assertEquals(0, screen.onAllNodesWithText("☀️", substring = true).fetchSemanticsNodes().size)
    }

    @Test
    fun `what a circuit waters`() { wateringChosen("watering") }

    @Test
    @Config(qualifiers = "w360dp-h720dp-420dpi", fontScale = 1.5f)
    fun `what a circuit waters in large letters`() { wateringChosen("watering-large") }

    @Test
    fun `a thing on the plan is not called a plant`() {
        gardenWithWater(Utilities())
        screen.onNodeWithContentDescription("Zamknij arkusz").performSemanticsAction(SemanticsActions.OnClick)
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Warstwy planu").fetchSemanticsNodes().isEmpty() }
        onFront(15.0, 8.5)
        await("Kran z wodą")
        assertEquals(0, screen.onAllNodesWithText("osadz", substring = true).fetchSemanticsNodes().size)
        tap("Edytuj znacznik")
        await("Przesuń")
        tap("Przesuń")
        await("Aby przesunąć plan, użyj dwóch palców.")
        picture("thing-editing")
        tap("Anuluj")
        await("Usuń z planu")
        tapIcon("Zakończ edycję znacznika")
        tap("Otwórz")
        await("Obiekt")
        await("Lokalizacje")
        picture("thing")
        assertEquals(0, screen.onAllNodesWithText("roślin", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, screen.onAllNodesWithText("Zdrowie").fetchSemanticsNodes().size)
        tapIcon("Menu")
        tap("Usuń z planu")
        await("Usunąć obiekt z planu?")
        picture("thing-deleting", "Usunąć obiekt z planu?")
        tapLast("Usuń")
        await("Obiekt jest w koszu.")
    }

    @Test
    fun `water is drawn, saved all at once or given up`() {
        gardenWithWater(Utilities())
        tap("Woda: krany")
        closeLayers()
        await("nic jeszcze nie zaznaczono")
        tapIcon("Edytuj wodę i prąd")
        await("albo dodaj:")
        screen.onNodeWithText("Zapisz").assertIsNotEnabled()
        // Of what is on the plan, not once more next to it.
        tap("Kran")
        await("Albo wybierz znacznik")
        tap("Kran z wodą")
        await("Nazwa (opcjonalnie)")
        tap("Gotowe")
        await("Stoi tam, gdzie jego znacznik")
        screen.onNodeWithContentDescription("Zamknij").performClick()
        tap("Zbiornik")
        await("Dotknij na planie miejsca")
        onFront(2.0, 5.0)
        await("Nazwa (opcjonalnie)")
        screen.onAllNodes(hasSetTextAction())[0].performTextInput("Beczka")
        picture("utilities-new", "Opis (opcjonalnie)")
        tap("Gotowe")
        await("Beczka")
        onFront(2.0, 5.0, to = 3.0 to 6.0)
        screen.onNodeWithContentDescription("Zamknij").performClick()

        tap("Nowy obieg")
        await("nie ma związku z numerami stref")
        tap("Gotowe")
        await("Obieg 1")
        screen.onNodeWithContentDescription("Zamknij").performClick()
        tap("Linia kroplująca")
        await("Dotykaj po kolei")
        onFront(4.0, 10.0)
        screen.onNodeWithText("Gotowe").assertIsNotEnabled()
        onFront(10.0, 10.0)
        onFront(12.0, 3.0)
        picture("utilities-drawing")
        tap("Cofnij")
        tap("Gotowe")
        await("Rzeczywista trasa przewodu, 6 m")
        // In the middle there is a new point to be dragged.
        onFront(7.0, 10.0, to = 7.0 to 8.0)
        await("Usuń punkt")
        picture("utilities-editing")
        onFront(7.0, 8.0, to = 8.0 to 6.0)
        tap("Cofnij")
        save()
        await("Zapisano.")
        val sent = json.decodeFromString<UtilityChanges>(FakeServer.changes.single())
        assertEquals(listOf("tap", null), sent.points.map { it.plantId })
        assertEquals(listOf("Beczka", 3.0, 6.0), sent.points[1].let { listOf(it.name, it.x, it.y) })
        assertEquals(listOf(4.0 to 10.0, 7.0 to 8.0, 10.0 to 10.0), sent.lines.single().points.map { it.x to it.y })
        assertEquals(sent.circuits.single().id, sent.lines.single().circuitId)
        assertEquals(SAMPLE.garden.plants.size + 1, (screen.activity.application as GardenApp).gardens.state.value.snapshot!!.garden.plants.size)

        // Given up, nothing changes.
        // The message about saving covers the buttons.
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Zapisano.").fetchSemanticsNodes().isEmpty() }
        awaitIcon("Edytuj wodę i prąd")
        tapIcon("Edytuj wodę i prąd")
        tap("Usuń linię")
        await("Zmian: 1")
        tap("Anuluj")
        await("Porzucić zmiany?")
        tap("Porzuć")
        tap("Obieg 1")
        await("m linii kroplującej")
        assertEquals(1, FakeServer.changes.size)
    }

    private fun closeLayers() {
        tap("Pokaż na planie")
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Warstwy planu").fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun `plants move only while the plan is edited, and the plan can fill the screen`() {
        await("Podlewanie")
        tap("Plan")
        await("Przed domem")
        fun plan() = screen.onNodeWithContentDescription("Plan: Przed domem", substring = true)
        /** Drags the apple tree, which stands at 4 × 3 m of an area lying upright and as large as it fits. */
        fun drag() = plan().performTouchInput {
            val scale = minOf(width / 12f, height / 24f) * 0.96f
            val tree = Offset((width - 12 * scale) / 2 + (12 - 3) * scale, (height - 24 * scale) / 2 + 4 * scale)
            swipe(tree, tree + Offset(0f, 5 * scale))
        }
        drag()
        awaitIcon("Edytuj plan")
        assertEquals(0, screen.onAllNodesWithText("Zmieniono", substring = true).fetchSemanticsNodes().size)
        tapIcon("Edytuj plan")
        await("Przeciągnij znacznik")
        // What else can be done on the layer with plants and sections.
        await("Dodaj na plan")
        await("Nowa strefa")
        await("Granice strefy")
        picture("plan-edit-tools")
        screen.onNodeWithText("Zapisz").assertIsNotEnabled()
        // The bars give way to it.
        assertEquals(0, screen.onAllNodesWithText("Więcej").fetchSemanticsNodes().size)
        screen.waitForIdle()
        drag()
        await("Zmieniono: 1 znacznik")
        await("Duplikuj")
        picture("plan-editing")
        tap("Cofnij")
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Zmieniono", substring = true).fetchSemanticsNodes().isEmpty() }
        screen.onNodeWithText("Cofnij").assertIsNotEnabled()
        screen.onNodeWithText("Zapisz").assertIsNotEnabled()
        drag()
        await("Zmieniono: 1 znacznik")
        tap("Anuluj")
        await("Więcej")
        assertTrue(FakeServer.bodies.isEmpty())
        tapIcon("Edytuj plan")
        await("Przeciągnij znacznik")
        screen.waitForIdle()
        drag()
        await("Zmieniono: 1 znacznik")
        save()
        await("Zapisano: 1 znacznik.")
        val moved = json.parseToJsonElement(FakeServer.bodies.single()).jsonObject["update"]!!.jsonArray.single().jsonObject
        assertEquals(listOf("apple", "9.0", "3.0"), listOf("id", "x", "y").map { moved[it]!!.jsonPrimitive.content })
        // Locked again.
        awaitIcon("Edytuj plan")

        plan().performTouchInput { pinch(center - Offset(40f, 0f), center - Offset(120f, 0f), center + Offset(40f, 0f), center + Offset(120f, 0f)) }
        // The message about saving covers a part of it.
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Zapisano: 1 znacznik.").fetchSemanticsNodes().isEmpty() }
        picture("plan-zoomed")
        // Without the buttons, of which the one just touched looks different.
        fun pixels() = plan().captureToImage().asAndroidBitmap().let { b -> (b.width * 4 / 5).let { w -> IntArray(w * b.height).also { b.getPixels(it, 0, w, 0, 0, w, b.height) }.toList() } }
        val before = pixels()
        planTool("Pełny ekran")
        awaitIcon("Zamknij pełny ekran")
        assertEquals(0, screen.onAllNodesWithText("Więcej").fetchSemanticsNodes().size + screen.onAllNodesWithText("Zielony Zakątek").fetchSemanticsNodes().size)
        picture("plan-whole")
        tapIcon("Zamknij pełny ekran")
        await("Więcej")
        picture("plan-zoomed-again")
        // The same part of it, as large as before.
        assertTrue(before == pixels())
    }

    @Test
    fun `search fields are the same everywhere`() = searchFields("search-fields")

    @Test
    @Config(qualifiers = "w360dp-h720dp-420dpi", fontScale = 1.5f)
    fun `search fields are the same everywhere in large letters and full sun`() {
        screen.runOnUiThread { outdoor = true }
        searchFields("search-fields-large")
    }

    /** The gallery, plants, the plan, the journal, equipment and products: the field is as tall, and as far from the edge. */
    private fun searchFields(name: String) {
        await("Galeria")
        awaitIcon("Dziennik ogrodu")
        val found = LinkedHashMap<String, List<Int>>()
        fun measure(where: String) {
            screen.waitUntil(10_000) { screen.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
            screen.waitForIdle()
            val field = screen.onAllNodes(hasSetTextAction()).onFirst().fetchSemanticsNode()
            found[where] = listOf(field.size.height, field.positionInRoot.x.toInt())
            picture("$name-$where")
        }
        tapLast("Galeria"); measure("gallery")
        tapLast("Rośliny"); measure("plants")
        tapLast("Plan"); awaitIcon("Szukaj na planie"); tapIcon("Szukaj na planie"); await("Szukaj w całym ogrodzie"); measure("plan")
        screen.onNodeWithContentDescription("Zamknij").performClick()
        tapIcon("Dziennik"); measure("journal")
        for ((where, item) in listOf("equipment" to "Sprzęt i narzędzia", "products" to "Zdrowie")) {
            tapLast("Więcej")
            screen.waitForIdle()
            screen.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText(item))
            tap(item)
            if (where == "products") { await("Środki"); tap("Środki"); awaitIcon("Dodaj środek") }
            measure(where)
        }
        assertEquals("$found", 1, found.values.toSet().size)
    }

    @Test
    fun `tabs are found as they were left`() {
        await("Podlewanie")
        await("Kalendarz")
        tap("Rośliny")
        await("Moje rośliny")
        screen.onNode(hasSetTextAction()).performTextInput("lawen")
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Pomidor").fetchSemanticsNodes().isEmpty() }
        tap("Więcej")
        await("Mój ogród")
        picture("more")
        for (item in listOf("Wyloguj", "Kalendarz", "Sezony", "Mieszkańcy i goście", "Zdrowie")) screen.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(item))
        tap("Zdrowie")
        await("Środki")
        // The bar stays, and leads back at once.
        picture("health-with-bar")
        tap("Rośliny")
        await("Lawenda")
        assertEquals(0, screen.onAllNodesWithText("Pomidor").fetchSemanticsNodes().size)
        tap("Lawenda")
        await("Lokalizacje")
        tap("Start")
        await("Podlewanie")
        tap("Rośliny")
        await("Lawenda")
        assertEquals(0, screen.onAllNodesWithText("Pomidor").fetchSemanticsNodes().size)
    }

    @Test
    fun `filters of the gallery work together`() {
        await("Podlewanie")
        tap("Galeria")
        await("Wszystkie: ")
        fun pictures() = screen.onAllNodesWithContentDescription("Zdjęcie: ", substring = true).fetchSemanticsNodes().size
        screen.onNode(hasSetTextAction()).performTextInput("jablon")
        await("Wyniki: ")
        openFilters()
        tap("Dowolna roślina")
        await("Zdjęcia której rośliny?")
        picture("photos-plant", "Zdjęcia której rośliny?")
        tapLast("Jabłoń")
        await("🍎 Jabłoń")
        val year = SAMPLE.photos.first { it.id == "f1" }.takenOn.year
        tap("Dowolny rok")
        tapLast("$year")
        val expected = SAMPLE.photos.count { it.speciesId == "apple-s" && it.takenOn.year == year && it.productId == null }
        await("Pokaż wyniki ($expected)")
        picture("photos-filter-sheet", "Filtry zdjęć")
        closeFilters()
        await("Wyniki: ${com.mwalczak.garden.data.photoCount(expected)}")
        await("Filtry (2)")
        picture("photos-filters")
        // Back from a photo, everything is as it was.
        tapIcon("Zdjęcie: ")
        await("po posadzeniu")
        tapIcon("Wstecz")
        await("Wyniki: ${com.mwalczak.garden.data.photoCount(expected)}")
        tapIcon("Usuń filtr: $year")
        screen.waitUntil(10_000) { screen.onAllNodesWithContentDescription("Usuń filtr: $year").fetchSemanticsNodes().isEmpty() }
        openFilters()
        tap("Bez oznaczeń (")
        await("Pokaż wyniki (0)")
        closeFilters()
        await("Żadne zdjęcie nie pasuje do tych filtrów.")
        assertEquals(0, pictures())
        picture("photos-none")
        openFilters()
        // The words stay.
        tapLast("Wyczyść")
        await("Pokaż wyniki (${SAMPLE.photos.count { it.speciesId == "apple-s" }})")
        closeFilters()
        assertTrue(pictures() > 0)
    }

    @Test
    fun `photos by season, also after their date changes`() {
        val may = LocalDate.of(LocalDate.now().year - 1, 5, 10)
        FakeServer.photos = listOf(Photo("m1", "basil-s", null, may), Photo("m2", "tomato-s", null, may.minusMonths(1)), Photo("m3", "apple-s", null, may.plusMonths(3)))
        (RuntimeEnvironment.getApplication() as GardenApp).let { app -> kotlinx.coroutines.runBlocking { app.gardens.refresh() } }
        await("Podlewanie")
        tap("Galeria")
        await("Wszystkie: 3 zdjęcia")
        openFilters()
        await("jesień")
        tapLast("wiosna")
        await("Pokaż wyniki (2)")
        tap("Dowolny miesiąc")
        await("kwiecień")
        // Only months of the season.
        assertEquals(0, screen.onAllNodesWithText("sierpień").fetchSemanticsNodes().size)
        tapLast("maj")
        await("Pokaż wyniki (1)")
        closeFilters()
        await("Wyniki: 1 zdjęcie")
        picture("photos-season")
        tapIcon("Usuń filtr: maj")
        await("Wyniki: 2 zdjęcia")
        tapIcon("Zdjęcie: 10 maja")
        await("wiosna")
        tapIcon("Zmień datę")
        await("Więcej szczegółów")
        picture("photo-simple", "Edytuj zdjęcie")
        assertEquals(0, screen.onAllNodesWithText("Data wykonania", substring = true).fetchSemanticsNodes().size)
        tap("Więcej szczegółów")
        await("Data wykonania zdjęcia · wiosna")
        // A species with many plants is enough; which one can still be told.
        screen.onNode(hasText("Roślina") and hasClickAction()).performClick()
        await("Szukaj rośliny")
        tapLast("Lawenda")
        await("Konkretny egzemplarz")
        await("Cały gatunek")
        picture("photo-season", "Edytuj zdjęcie")
        tap("Cały gatunek")
        await("Dotknij jej na planie.")
        tap("Cały gatunek, bez wskazywania")
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Dotknij jej na planie.").fetchSemanticsNodes().isEmpty() }
        // Closed, the details still count.
        tap("Więcej szczegółów")
        screen.onNodeWithText("Zapisz").performScrollTo().performClick()
        screen.waitUntil(10_000) { FakeServer.changes.isNotEmpty() }
        assertTrue(FakeServer.changes.single().let { "\"species_id\":\"lavender-s\"" in it && "plant_id" !in it })
    }

    @Test
    fun `photos suggest the section of a species`() {
        FakeServer.photos = SAMPLE.photos + Photo("s1", "basil-s", null, LocalDate.now(), sectionId = "z2")
        (RuntimeEnvironment.getApplication() as GardenApp).let { app -> kotlinx.coroutines.runBlocking { app.gardens.refresh() } }
        await("Podlewanie")
        tap("Rośliny")
        await("Bazylia")
        tap("Bazylia")
        await("są zdjęcia ze strefy „Strefa 2”")
        openPart("Lokalizacje")
        await("Są zdjęcia ze strefy „Strefa 2”")
        picture("species-suggested")
        tap("Tak, dodaj")
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Są zdjęcia ze strefy", substring = true).fetchSemanticsNodes().isEmpty() }
        assertEquals("""{"section_ids":["z2"]}""", FakeServer.changes.single())
        await("Strefa 2")
    }

    @Test
    fun `from a section to its photos and back`() {
        await("Podlewanie")
        tap("Plan")
        await("Przed domem")
        tapIcon("Warstwy")
        await("Strefa 2")
        tap("Strefa 2")
        await("Zmień granice")
        tap("Zdjęcia")
        await("Wyniki: 1 zdjęcie")
        awaitIcon("Usuń filtr: Strefa 2")
        screen.onNode(hasSetTextAction()).performTextInput("lawen")
        tapIcon("Zdjęcie: ")
        awaitIcon("Zmień datę i notatkę")
        tapIcon("Wstecz")
        awaitIcon("Usuń filtr: Strefa 2")
        screen.onNode(hasSetTextAction()).assertTextContains("lawen")
        tapIcon("Wstecz")
        await("Zmień granice")
        await("Strefa 2")
    }

    @Test
    fun `the number of a section on the plan shows its name`() {
        await("Podlewanie")
        tap("Plan")
        await("Przed domem")
        assertEquals(0, screen.onAllNodesWithText("Strefa 2", substring = true).fetchSemanticsNodes().size)
        // The area lies upright and as large as it fits, with this section in its first corner.
        screen.onNodeWithContentDescription("Plan: Przed domem", substring = true).performTouchInput {
            val scale = minOf(width / 12f, height / 24f) * 0.96f
            click(Offset((width - 12 * scale) / 2 + 10.dp.toPx(), (height - 24 * scale) / 2 + 10.dp.toPx()))
        }
        await("Strefa 2")
        picture("section-bubble", "Strefa 2")
        // Only the name, not the section with its plants.
        assertEquals(0, screen.onAllNodesWithText("Zmień granice").fetchSemanticsNodes().size)
        val bubble = screen.onNode(isRoot() and hasAnyDescendant(hasText("Strefa 2"))).fetchSemanticsNode().root as ViewRootForTest
        screen.runOnUiThread { bubble.view.rootView.dispatchTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_OUTSIDE, 0f, 0f, 0)) }
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Strefa 2").fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun `holding a finger opens the section, a short touch the plant`() {
        // Tomatoes cover the whole section.
        val tomato = SAMPLE.garden.plants.first { it.id == "tomato" }
        FakeServer.garden = SAMPLE.garden.copy(plants = SAMPLE.garden.plants + (1..4).flatMap { row -> (0..3).map { col -> tomato.copy(id = "t$row$col", x = col + 0.5, y = row + 0.5, spread = 1.5) } })
        (RuntimeEnvironment.getApplication() as GardenApp).let { app -> kotlinx.coroutines.runBlocking { app.gardens.refresh() } }
        await("Podlewanie")
        tap("Plan")
        tap("Za domem")
        fun plan() = screen.onNodeWithContentDescription("Plan: Za domem", substring = true)
        fun shown(text: String) = screen.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
        /** Where a point of the area is, while the plan is as large as it fits. */
        fun TouchInjectionScope.at(x: Float, y: Float) = (minOf(width / 6f, height / 8f) * 0.96f).let { Offset((width - 6 * it) / 2 + x * it, (height - 8 * it) / 2 + y * it) }
        for (whole in listOf(false, true)) {
            if (whole) {
                planTool("Pełny ekran")
                awaitIcon("Zamknij pełny ekran")
            }
            screen.waitForIdle()
            plan().performTouchInput { down(at(2.5f, 2.5f)); advanceEventTime(700); move() }
            // Before the finger is lifted.
            await("Zmień granice")
            plan().performTouchInput { up() }
            screen.waitForIdle()
            assertTrue(shown("Zmień granice"))
            assertFalse(shown("Otwórz"))
            picture("plan-held" + if (whole) "-whole" else "")
            screen.onNodeWithContentDescription("Zamknij").performClick()
            screen.waitUntil(10_000) { !shown("Zmień granice") }
            if (whole) awaitIcon("Zamknij pełny ekran")
            screen.waitForIdle()
            plan().performTouchInput { click(at(2.5f, 2.5f)) }
            await("Otwórz")
            assertFalse(shown("Zmień granice"))
            screen.onAllNodesWithContentDescription("Zamknij").onFirst().performClick()
            screen.waitUntil(10_000) { !shown("Otwórz") && !shown("Zmień granice") }
        }
    }

    @Test
    fun `moving and zooming the plan is not holding`() {
        await("Podlewanie")
        tap("Plan")
        tap("Za domem")
        fun plan() = screen.onNodeWithContentDescription("Plan: Za domem", substring = true)
        fun none() = assertEquals(0, listOf("Zmień granice", "Otwórz").sumOf { screen.onAllNodesWithText(it).fetchSemanticsNodes().size })
        screen.waitForIdle()
        // One finger that begins to move and stops.
        plan().performTouchInput { down(center); moveBy(Offset(0f, 60.dp.toPx())); advanceEventTime(900); move(); up() }
        screen.waitForIdle()
        none()
        // Two fingers that haven't moved yet.
        plan().performTouchInput { down(0, center); advanceEventTime(100); down(1, center + Offset(80.dp.toPx(), 0f)); advanceEventTime(900); move(); up(1); up(0) }
        screen.waitForIdle()
        none()
        plan().performTouchInput { longClick(center) }
        await("Zmień granice")
    }

    @Test
    fun `a plant without photos leads to those of its species`() {
        await("Podlewanie")
        tap("Plan")
        tap("Za domem")
        screen.onNodeWithContentDescription("Plan: Za domem", substring = true).performTouchInput {
            val scale = minOf(width / 6f, height / 8f) * 0.96f
            click(Offset((width - 6 * scale) / 2 + 2 * scale, (height - 8 * scale) / 2 + 2 * scale))
        }
        await("Otwórz")
        picture("plant-on-plan")
        tap("Otwórz")
        await("Dodaj zdjęcie")
        await("1. Warzywnik")
        picture("plant-no-photos")
        // Photos of the species count and show, though none is of this plant.
        tap("Galeria (1)")
        await("Dodaj zdjęcie")
        assertEquals(1, screen.onAllNodesWithContentDescription("Zdjęcie: ", substring = true).fetchSemanticsNodes().size)
        picture("species-gallery")
        tap("Dodaj zdjęcie")
        await("Wybierz z telefonu")
        await("Zrób aparatem")
        tap("Zrób aparatem")
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Galeria (1)").fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun `one gallery of a species and its plants`() {
        val day = LocalDate.now().minusDays(3)
        fun photo(id: String, plant: String?, section: String?) = Photo(id, "lavender-s", plant, day, sectionId = section)
        // One of the plants stands in section 2 without the photo saying so.
        FakeServer.photos = SAMPLE.photos.filter { it.speciesId != "lavender-s" } + listOf(photo("p1", null, null), photo("p2", null, "z1"), photo("p3", "l1", null), photo("p4", "l3", null))
        refresh()
        fun pictures() = screen.onAllNodesWithContentDescription("Zdjęcie: ", substring = true).fetchSemanticsNodes().size
        tap("Rośliny")
        await("Lawenda")
        tap("Lawenda")
        await("4 zdjęcia")
        tap("Galeria (4)")
        await("Wszystkie strefy")
        assertEquals(4, pictures())
        tap("Wszystkie strefy")
        tapLast("Strefa 2")
        await("Wyniki: 1 zdjęcie")
        assertEquals(1, pictures())
        picture("gallery-filtered")
        tap("Strefa 2")
        tapLast("Wszystkie strefy")
        screen.waitUntil(10_000) { pictures() == 4 }
        tap("Wszystkie okazy")
        tapLast("20,5 m od lewej")
        await("Wyniki: 1 zdjęcie")
        await("Galeria (4)")
        tapIcon("Zdjęcie: ")
        awaitIcon("Zmień datę i notatkę")
        // Only what was chosen is gone through.
        assertEquals(0, screen.onAllNodesWithText(" / ", substring = true).fetchSemanticsNodes().size)
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-420dpi")
    fun `the gallery is one touch away on a narrow screen`() {
        awaitIcon("Aktywne problemy: 1")
        screen.onNodeWithContentDescription("Zmień ogród", useUnmergedTree = true).assertIsDisplayed()
        screen.onNodeWithContentDescription("Dziennik ogrodu").assertIsDisplayed()
        screen.onNodeWithContentDescription("Zrób zdjęcie rośliny").assertIsDisplayed()
        for (tab in listOf("Start", "Plan", "Rośliny", "Galeria", "Więcej")) screen.onNodeWithText(tab).assertIsDisplayed()
        picture("top-bar-narrow")
        tap("Galeria")
        await("Szukaj")
    }

    @Test
    fun `a plant from the plan suggests the section of a photo`() {
        await("Podlewanie")
        tap("Galeria")
        awaitIcon("Importuj zdjęcia z telefonu")
        screen.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Wszystkie: ", substring = true))
        openFilters()
        tap("Dowolna roślina")
        await("Zdjęcia której rośliny?")
        tap("Bez rośliny")
        closeFilters()
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Lawenda").fetchSemanticsNodes().isEmpty() }
        tapIcon("Zdjęcie: ")
        awaitIcon("Zmień datę i notatkę")
        tapIcon("Zmień datę")
        await("Strefa")
        assertEquals(0, screen.onAllNodesWithText("1. Warzywnik").fetchSemanticsNodes().size)
        screen.onNode(hasText("Roślina") and hasClickAction()).performClick()
        await("Pomidor")
        tapLast("Pomidor")
        await("1. Warzywnik")
        picture("photo-section", "1. Warzywnik")
        save()
        screen.waitUntil(10_000) { FakeServer.changes.isNotEmpty() }
        assertTrue("\"section_id\":\"z1\"" in FakeServer.changes.single())
    }

    @Test
    fun `a saved photo is sent and shown`() {
        await("Podlewanie")
        val app = RuntimeEnvironment.getApplication() as GardenApp
        val file = File(app.cacheDir, "taken.jpg").apply { writeBytes(FakeServer.pictures[0]) }
        app.savePhotos(listOf(PendingPhoto("new", "g1", "basil-s", null, LocalDate.now(), null) to file))
        screen.waitUntil(10_000) { app.uploads.pending.value.isEmpty() }
        assertTrue("POST /v1/gardens/g1/photos" in FakeServer.requests)
        tap("Rośliny")
        await("1 zdjęcie, ostatnie dzisiaj")
        tapIcon("Zrób zdjęcie rośliny")
        await("Zdjęcie rośliny")
        picture("camera")
    }

    @Test
    fun `one winter over two years in the gallery and the journal`() {
        val year = LocalDate.now().year - 2
        val days = listOf(LocalDate.of(year - 1, 12, 30), LocalDate.of(year, 12, 21), LocalDate.of(year, 12, 22), LocalDate.of(year + 1, 1, 1), LocalDate.of(year + 1, 3, 20), LocalDate.of(year + 1, 3, 21))
        FakeServer.photos = days.mapIndexed { i, day -> Photo("w$i", "", null, day, notes = "Na przełomie") }
        (RuntimeEnvironment.getApplication() as GardenApp).let { app -> kotlinx.coroutines.runBlocking { app.gardens.refresh() } }
        val winter = "Zima $year/${year + 1} · 22.12.$year–20.03.${year + 1}"
        await("Podlewanie")
        tap("Galeria")
        await("Wszystkie: 6 zdjęć")
        openFilters()
        tapLast("zima")
        await("Zima · 22.12–20.03")
        await("Pokaż wyniki (4)")
        picture("season-every", "Filtry zdjęć")
        tap("Wszystkie zimy")
        tapLast(winter)
        await("Pokaż wyniki (3)")
        picture("season-one", "Filtry zdjęć")
        closeFilters()
        await("Wyniki: 3 zdjęcia")
        picture("season-gallery")
        // Off with one touch.
        tapIcon("Usuń filtr: $winter")
        await("Wszystkie: 6 zdjęć")
        openMore("Dziennik ogrodu")
        openFilters("Filtry dziennika")
        tapLast("zima")
        tap("Wszystkie zimy")
        tapLast(winter)
        tap("Pokaż wyniki")
        // Beside what else was done in the garden that winter.
        screen.onNode(hasSetTextAction()).performTextInput("na przełomie")
        await("Wyniki: 3 dni")
        picture("season-journal")
    }

    @Test
    fun `animals seen in the garden`() {
        await("Podlewanie")
        openMore("Mieszkańcy i goście")
        await("lato 2025")
        screen.onNodeWithText("Nieznane zwierzę").assertIsDisplayed()
        picture("sightings")
        tapIcon("Dodaj zwierzę")
        await("Nowe zwierzę")
        screen.onNodeWithText("Zapisz").performClick()
        await("Podaj nazwę albo dodaj zdjęcie.")
        screen.onNode(hasSetTextAction()).performTextInput("Ropucha")
        assertEquals(0, screen.onAllNodesWithText("Okres").fetchSemanticsNodes().size)
        tap("Pory roku")
        tap("zima")
        picture("sighting-new")
        // What was typed is still there after the camera.
        tap("Dodaj zdjęcie")
        await("Wybierz z galerii")
        picture("sighting-photo")
        tap("Zrób zdjęcie")
        await("Zdjęcie zwierzęcia")
        tapIcon("Wstecz")
        await("Ropucha")
        screen.onNodeWithText("Zapisz").performScrollTo().performClick()
        await("lato 2025")
        val sent = FakeServer.bodies.last()
        assertTrue("Ropucha" in sent && "winter" in sent && "seen_to" !in sent)
        // The next form starts empty.
        tapIcon("Dodaj zwierzę")
        await("Nowe zwierzę")
        screen.onAllNodesWithText("Ropucha").fetchSemanticsNodes().let { assertEquals(0, it.size) }
        tapIcon("Wstecz")
        await("lato 2025")
        // The dates of an older one stay when something else is changed.
        tap("Jeż")
        await("Pory roku")
        picture("sighting-kept")
        screen.onNode(hasSetTextAction()).performTextInput("yk")
        screen.onNodeWithText("Zapisz").performScrollTo().performClick()
        await("Sójka")
        assertFalse("seen_from" in FakeServer.changes.single())
        tap("Sójka")
        await("Zmień zdjęcie")
        picture("sighting")
        tap("Usuń zdjęcie")
        screen.onNodeWithText("Zapisz").performScrollTo().performClick()
        await("lato 2025")
        tap("Wróbel")
        await("Jedna lub kilka")
        tap("zima")
        picture("sighting-seasons")
        assertTrue(screen.onNodeWithText("cały rok").fetchSemanticsNode().config[SemanticsProperties.Selected].not())
        screen.onNodeWithText("Zapisz").performScrollTo().performClick()
        await("lato 2025")
        assertTrue("""{"name":"Wróbel","seen_from":null,"seen_to":null,"seasons":["spring","summer","autumn"]}""" in FakeServer.changes)
        assertEquals(listOf("PATCH /v1/gardens/g1/sightings/s3", "DELETE /v1/gardens/g1/sightings/s3/photo"), FakeServer.requests.filter { "/sightings/s3" in it })
    }

    @Test
    fun `new photos get a plant and their missing date`() {
        await("Podlewanie")
        val app = screen.activity.application as GardenApp
        val drafts = listOf(LocalDate.now().minusYears(1), null).mapIndexed { i, day ->
            Draft("draft$i", File(app.cacheDir, "draft$i.jpg").apply { writeBytes(FakeServer.pictures[i]) }.path, day)
        }
        fun begin(key: String) = screen.runOnUiThread {
            screen.activity.setContent {
                val ui = Ui(app, remember { Nav() }, remember { SnackbarHostState() }, rememberCoroutineScope())
                key(key) { GardenTheme { CompositionLocalProvider(LocalUi provides ui) { SaveScreen(SAMPLE, shownPhotos(SAMPLE, emptyList()), Screen.Save(drafts, null)) } } }
            }
        }
        begin("first")
        await("W pliku nie ma daty")
        screen.onNode(hasSetTextAction() and hasText("Opis")).performTextInput("Pąki")
        // One taken out, then the other: what was written stays, and others can be picked.
        screen.onAllNodesWithContentDescription("Usuń z wyboru")[0].performClick()
        await("Dodaj zdjęcie")
        tapIcon("Usuń z wyboru")
        await("Wybierz inne zdjęcia")
        await("Pąki")
        picture("save-none")
        assertTrue(app.uploads.pending.value.isEmpty() && File(drafts[0].path).exists())
        begin("again")
        await("W pliku nie ma daty")
        tap("Cały ogród")
        await("Szukaj rośliny")
        picture("whose", "Szukaj rośliny")
        tap("Jabłoń")
        tap("Więcej szczegółów")
        tap("Dodaj do kalendarza")
        screen.onNode(hasSetTextAction() and hasText("Nazwa wydarzenia")).performTextInput("Szadź")
        picture("event-new")
        tap("Z innego dnia")
        await("Wybierz wydarzenie")
        picture("event-choice", "Wybierz wydarzenie")
        tap("Pierwszy przymrozek")
        await("📌 Pierwszy przymrozek, ")
        screen.onNodeWithText("Najpierw podaj brakujące daty").assertIsNotEnabled()
        picture("save")
        tap("Podaj datę")
        await("Anuluj")
        picture("date", "Anuluj")
    }

    @Test
    fun `many photos from the phone`() {
        await("Podlewanie")
        val app = screen.activity.application as GardenApp
        openMore("Importuj zdjęcia z telefonu")
        await("Wybierz cały album")
        picture("import-start")
        fun file(i: Int) = Uri.fromFile(File(app.cacheDir, "phone$i.jpg").apply { writeBytes(FakeServer.pictures[i]) })
        val today = LocalDate.now()
        // The second one is in the garden already.
        val photos = listOf(today.minusDays(3), today.minusDays(9), today.minusMonths(2), null).mapIndexed { i, day ->
            val same = shownPhotos(SAMPLE, emptyList()).first { it.photo.id == "f5" }.takeIf { i == 1 }
            Candidate(file(i), day, null, chosen = same == null, same = same)
        }
        screen.runOnUiThread { app.photoImport.show(ImportState("g1", photos)) }
        await("Możliwe duplikaty: 1 zdjęcie")
        await("Zaznaczone: 3 zdjęcia")
        await("Bez daty")
        screen.onNodeWithText("Najpierw podaj brakujące daty").assertIsNotEnabled()
        picture("import")
        tap("Podaj datę: 1 zdjęcie")
        await("Ustaw")
        tap("Ustaw")
        await("Zapisz: 3 zdjęcia")
        tapIcon("Powiększ")
        await("Pomiń to zdjęcie")
        tap("Pomiń to zdjęcie")
        await("Zapisz: 2 zdjęcia")
        tap("Praca z kalendarza")
        await("Do której pracy należą?")
        picture("import-task", "Do której pracy należą?")
        tap("Nawożenie")
        // The work is about the apple tree.
        await("🍎 Jabłoń")
        picture("import-chosen")

        // One is taken out, and the rest of the choices stay. Not all may be on the screen, when they are of more months.
        val left = { app.photoImport.state.value!!.photos.size }
        assertEquals(4, left())
        screen.onAllNodesWithContentDescription("Usuń z wyboru")[1].performClick()
        await("Zapisz: 1 zdjęcie")
        assertEquals(3, left())
        await("🍎 Jabłoń")
        // Nothing is saved before the question about the copy.
        tap("Zapisz: 1 zdjęcie")
        await("To zdjęcie jest już w galerii. Czy na pewno chcesz je dodać ponownie?")
        await("W galerii, ")
        picture("copies", "Powtórzenia: 1 zdjęcie")
        assertTrue(app.uploads.pending.value.isEmpty())
        tap("Dodaj mimo to")
        await("Zapisz: 2 zdjęcia")
        tap("Pomiń")
        tapLast("Zapisz: 1 zdjęcie")
        screen.waitUntil(20_000) { app.photoImport.state.value?.let { it.saving == null && it.photos.size == 1 } == true }
        await("Do tej pory: Dodano: 1 zdjęcie, pominięto: 1 zdjęcie.")
        // The last one is not wanted either.
        tapIcon("Usuń z wyboru")
        await("Dodano: 1 zdjęcie, pominięto: 1 zdjęcie.")
    }

    @Test
    fun `photos shared from the phone's gallery`() {
        await("Podlewanie")
        val app = screen.activity.application as GardenApp
        // The app is offered where photos are shared, one or many.
        for (action in listOf(Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE)) {
            assertEquals(1, app.packageManager.queryIntentActivities(Intent(action).setType("image/jpeg").setPackage(app.packageName), 0).size)
        }
        val (one, two, own) = listOf("content://media/external/images/1", "content://media/external/images/2", "content://${app.packageName}.files/a").map(Uri::parse)
        fun many(vararg uris: Uri) = Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(*uris))
        assertEquals(listOf(one), sharedPhotos(Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, one), app.packageName))
        assertEquals(listOf(one, two), sharedPhotos(many(one, two, one, own, Uri.fromFile(app.cacheDir)), app.packageName))
        assertEquals(emptyList<Uri>(), sharedPhotos(many(one).addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY), app.packageName) + sharedPhotos(Intent(Intent.ACTION_MAIN), app.packageName))

        fun file(i: Int) = Uri.fromFile(File(app.cacheDir, "shared$i.jpg").apply { writeBytes(newPicture()) })
        screen.runOnUiThread { app.shared.value = listOf(file(0)) }
        await("Do ogrodu: Zielony Zakątek")
        await("Bez daty")
        picture("import-shared")
        assertTrue(app.shared.value.isEmpty())
        // Given up, nothing is saved.
        tapIcon("Wstecz")
        await("Zakończyć import?")
        tapLast("Zakończ")
        await("Podlewanie")
        assertTrue(app.uploads.pending.value.isEmpty() && app.photoImport.state.value == null)

        screen.runOnUiThread { app.shared.value = listOf(file(1)) }
        await("Podaj datę: 1 zdjęcie")
        tap("Podaj datę: 1 zdjęcie")
        await("Ustaw")
        tap("Ustaw")
        await("Zapisz: 1 zdjęcie")
        tap("Zapisz: 1 zdjęcie")
        // Back where the app was, with the news told over the phone's gallery.
        screen.waitUntil(20_000) { ShadowToast.getTextOfLatestToast() == "Dodano: 1 zdjęcie." }
        await("Podlewanie")
        screen.waitUntil(20_000) { app.uploads.pending.value.isEmpty() }
        assertEquals(1, FakeServer.requests.count { it == "POST /v1/gardens/g1/photos" })
        // No picture at all.
        screen.runOnUiThread { app.shared.value = listOf(Uri.fromFile(File(app.cacheDir, "shared-broken.jpg").apply { writeText("?") })) }
        await("Nie udało się odczytać: 1 zdjęcie.")
    }

    @Test
    fun `stars are kept, and narrow plants and photos`() {
        await("Podlewanie")
        tap("Rośliny")
        await("Lawenda")
        // Of the first plant on the list.
        screen.onAllNodesWithContentDescription("Dodaj do ulubionych").onFirst().performClick()
        awaitIcon("Usuń z ulubionych")
        assertEquals("""{"kind":"species","id":"apple-s","favourite":true}""", FakeServer.changes.last())
        picture("plants-stars")
        openFilters("Filtry roślin")
        tap("★ Ulubione")
        tap("Pokaż wyniki (1)")
        await("Wyniki: 1 pozycja")
        tap("Jabłoń")
        awaitIcon("Usuń z ulubionych")
        picture("plant-star")
        tapIcon("Usuń z ulubionych")
        awaitIcon("Dodaj do ulubionych")
        tapIcon("Wstecz")
        await("Wyczyść filtry")
        tap("Wyczyść filtry")
        await("Lawenda")

        tap("Galeria")
        awaitIcon("Dodaj do ulubionych")
        screen.onAllNodesWithContentDescription("Dodaj do ulubionych").onFirst().performClick()
        awaitIcon("Usuń z ulubionych")
        picture("gallery-stars")
        openFilters()
        tap("★ Ulubione")
        tap("Pokaż wyniki (1)")
        await("Wyniki: 1 zdjęcie")
        tapIcon("Zdjęcie: ")
        awaitIcon("Usuń z ulubionych")
        // It stays on screen, also without the star.
        tapIcon("Usuń z ulubionych")
        awaitIcon("Dodaj do ulubionych")
        picture("photo-star")
        tapIcon("Wstecz")
        await("Żadne zdjęcie nie pasuje do tych filtrów.")
        assertEquals(SAMPLE.photos.size, (screen.activity.application as GardenApp).gardens.state.value.snapshot!!.photos.size)
    }

    @Test
    fun `the whole garden is searched from one field, which stays as it was`() {
        await("Podlewanie")
        tapIcon("Szukaj w ogrodzie")
        await("Wpisz minimum 2 znaki.")
        picture("search-empty")
        screen.onNode(hasSetTextAction()).performTextInput("lawend")
        await("Wyniki: ")
        picture("search")
        await("Rośliny (1)")
        await("Strefy i skrzynie (1)")
        // The bed where it grew leads to its history.
        tap("Skrzynia przy tarasie")
        awaitIcon("Wstecz")
        await("Dwa krzaki obok siebie")
        tapIcon("Wstecz")
        await("Rośliny (1)")
        val list = screen.onNode(hasScrollToNodeAction() and hasAnyDescendant(hasText("Rośliny (1)")))
        list.performScrollToNode(hasText("Lawenda wąskolistna"))
        tap("Okryć lawendę")
        await("Zapisz")
        tapLast("Anuluj")
        await("Lawenda wąskolistna")

        // Without Polish letters, in any order; more than a few of one kind are shown when asked for.
        screen.onNode(hasSetTextAction()).performTextReplacement("jablon")
        await("Prace (")
        picture("search-works")
        tapIcon("Zdjęcie: ")
        awaitIcon("Wstecz")
        tapIcon("Wstecz")
        await("Prace (")
        screen.onNode(hasSetTextAction()).performTextReplacement("nadmiar xyz")
        await("Nic takiego nie ma w tym ogrodzie.")

        screen.onNode(hasSetTextAction()).performTextReplacement("warzywnik")
        tap("1. Warzywnik")
        await("Co tu rośnie")
        await("Pomidor")
        picture("section-card")
        tap("Pokaż na planie")
        await("Zmień granice")
    }

    @Test
    fun `tags on plants, photos and entries of the journal`() {
        await("Podlewanie")
        tap("Rośliny")
        tap("Lawenda")
        tap("Tagi")
        await("Nowy tag lub szukaj")
        screen.onNode(hasSetTextAction()).performTextInput("do przycięcia")
        tap("Dodaj „do przycięcia”")
        screen.onNode(hasSetTextAction()).performTextInput("obserwować")
        picture("tags", "Nowy tag lub szukaj")
        // The first was saved at once, and what was only typed on closing.
        assertEquals("""{"kind":"species","id":"lavender-s","tags":["do przycięcia"]}""", FakeServer.changes.last())
        tapLast("Gotowe")
        await("#obserwować")
        await("Zmieniono tagi.")
        assertEquals("""{"kind":"species","id":"lavender-s","tags":["do przycięcia","obserwować"]}""", FakeServer.changes.last())
        picture("plant-tags")
        tapIcon("Wstecz")
        await("#do przycięcia #obserwować")
        openFilters("Filtry roślin")
        tapLast("#obserwować")
        tap("Pokaż wyniki (1)")
        await("Wyniki: 1 pozycja")

        tapIcon("Dziennik ogrodu")
        awaitIcon("Tagi wpisu")
        screen.onAllNodesWithContentDescription("Tagi wpisu").onFirst().performClick()
        await("Nowy tag lub szukaj")
        // Suggested, as it is in use already.
        screen.onAllNodes(hasSetTextAction()).onLast().performTextInput("przyc")
        assertEquals(0, screen.onAllNodesWithText("#obserwować").fetchSemanticsNodes().size)
        screen.onAllNodes(hasSetTextAction()).onLast().performTextReplacement("")
        tapLast("#obserwować")
        // The message about the plant would be undone instead.
        screen.waitUntil(30_000) { screen.onAllNodesWithText("Zmieniono tagi.").fetchSemanticsNodes().isEmpty() }
        tapLast("Gotowe")
        await("#obserwować")
        await("Zmieniono tagi.")
        tap("Cofnij")
        screen.waitUntil(10_000) { FakeServer.changes.last().endsWith("\"tags\":[]}") && screen.onAllNodesWithText("#obserwować").fetchSemanticsNodes().isEmpty() }
        screen.onAllNodesWithContentDescription("Tagi wpisu").onFirst().performClick()
        await("Nowy tag lub szukaj")
        tapLast("#obserwować")
        tapLast("Gotowe")
        await("#obserwować")
        picture("journal-tags")
        openFilters("Filtry dziennika")
        tapLast("#obserwować")
        tap("Pokaż wyniki (1)")
        await("Wyniki: 1 dzień")

        openMore("Tagi")
        await("1 roślina · 1 wpis")
        picture("tags-all")
        tapIcon("Zmień tag obserwować")
        await("Zmień tag")
        // How it works is told only when asked.
        assertEquals(0, screen.onAllNodesWithText("Nowa nazwa pojawi się", substring = true).fetchSemanticsNodes().size)
        screen.onAllNodesWithContentDescription("Informacja").onLast().performClick()
        await("Nowa nazwa pojawi się")
        picture("tag-info", "Zmień tag")
        val bubble = screen.onNode(isRoot() and hasAnyDescendant(hasText("Nowa nazwa pojawi się", substring = true))).fetchSemanticsNode().root as ViewRootForTest
        screen.runOnUiThread { bubble.view.rootView.dispatchTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_OUTSIDE, 0f, 0f, 0)) }
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Nowa nazwa pojawi się", substring = true).fetchSemanticsNodes().isEmpty() }
        screen.onNode(hasSetTextAction()).performTextReplacement("pilnować")
        save()
        await("#pilnować")
        tapIcon("Zmień tag pilnować")
        tap("Usuń tag")
        await("zostaną")
        tapLast("Usuń")
        screen.waitUntil(10_000) { screen.onAllNodesWithText("#pilnować").fetchSemanticsNodes().isEmpty() }
        assertTrue("DELETE /v1/gardens/g1/tags/tag-obserwować" in FakeServer.requests.map { java.net.URLDecoder.decode(it, "UTF-8") })
    }

    /** Like none of the garden's. */
    private fun newPicture(): ByteArray {
        val bitmap = Bitmap.createBitmap(600, 800, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply {
            drawColor(Color.rgb(240, 200, 60))
            drawRect(0f, 0f, 300f, 400f, Paint().apply { color = Color.rgb(150, 30, 90) })
        }
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
    }

    @Test
    fun `a picked photo that is in the garden already is asked about`() {
        await("Podlewanie")
        val app = screen.activity.application as GardenApp
        val day = LocalDate.now().minusDays(20)
        val drafts = listOf(FakeServer.pictures[2], newPicture(), newPicture(), FakeServer.pictures[4]).mapIndexed { i, picture ->
            Draft("picked$i", File(app.cacheDir, "picked$i.jpg").apply { writeBytes(picture) }.path, day.plusDays(i.toLong()), picked = true)
        }
        screen.runOnUiThread {
            screen.activity.setContent {
                val ui = Ui(app, remember { Nav() }, remember { SnackbarHostState() }, rememberCoroutineScope())
                GardenTheme { CompositionLocalProvider(LocalUi provides ui) { SaveScreen(SAMPLE, shownPhotos(SAMPLE, emptyList()), Screen.Save(drafts, null)) } }
            }
        }
        await("Dodaj zdjęcia")
        screen.onNode(hasSetTextAction() and hasText("Opis")).performTextInput("Wiosna")
        picture("save-many")
        save()
        await("Powtórzenia: 3 zdjęcia")
        await("To zdjęcie jest już w galerii.")
        picture("copies-picked", "Powtórzenia: 3 zdjęcia")
        await("Zapisz: 1 zdjęcie")
        screen.onAllNodesWithText("Dodaj mimo to").onFirst().performClick()
        await("Zapisz: 2 zdjęcia")
        assertTrue(app.uploads.pending.value.isEmpty())
        tap("Pomiń wszystkie duplikaty")
        await("Dodano: 1 zdjęcie, pominięto: 3 zdjęcia.")
        screen.waitUntil(20_000) { app.uploads.pending.value.isEmpty() }
        assertEquals(1, FakeServer.requests.count { it == "POST /v1/gardens/g1/photos" })
    }

    @Test
    fun `photos from the phone are read, compared and sent`() {
        await("Podlewanie")
        val app = screen.activity.application as GardenApp
        val taken = LocalDate.now().minusDays(9)
        // The same picture as the garden's photo of that day, as one of years ago, two of the same new one, and no picture at all.
        val files = listOf(FakeServer.pictures[4], FakeServer.pictures[0], newPicture(), newPicture()).mapIndexed { i, picture ->
            File(app.cacheDir, "read$i.jpg").apply {
                writeBytes(picture)
                ExifInterface(this).run { setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, "${taken.toString().replace('-', ':')} 12:00:00"); saveAttributes() }
            }
        } + File(app.cacheDir, "broken.jpg").apply { writeText("?") }
        app.photoImport.add("g1", files.map(Uri::fromFile))
        screen.waitUntil(20_000) { app.photoImport.state.value?.reading == 0 }
        val state = app.photoImport.state.value!!
        assertEquals(List(4) { taken }, state.photos.map { it.takenOn })
        assertEquals(listOf("f5", "f1", null, null), state.photos.map { it.same?.photo?.id })
        assertEquals(listOf(null, null, null, state.photos[2].uri), state.photos.map { it.twin })
        assertEquals(listOf(false, false, true, false), state.photos.map { it.chosen })
        assertEquals(1, state.unreadable)
        // The repeated one takes the place of the one taken out.
        app.photoImport.remove(state.photos[2].uri)
        assertEquals(listOf(false, false, true), app.photoImport.state.value!!.photos.map { it.chosen })
        app.photoImport.skipDuplicates()
        app.photoImport.saveChosen(Subject("apple-s", "apple"), "t4")
        screen.waitUntil(20_000) { app.photoImport.state.value?.let { it.saving == null && it.photos.isEmpty() && it.added == 1 && it.skipped == 2 } == true && app.uploads.pending.value.isEmpty() }
        assertEquals(1, FakeServer.requests.count { it == "POST /v1/gardens/g1/photos" })
    }

    @Test
    @Config(qualifiers = "w360dp-h720dp-420dpi")
    fun `the gallery begins with photos on a usual phone`() {
        await("Podlewanie")
        tap("Galeria")
        await("Wszystkie: ")
        val row = screen.onAllNodesWithContentDescription("Zdjęcie: ", substring = true).onFirst().fetchSemanticsNode()
        val bar = screen.onNodeWithText("Start").fetchSemanticsNode()
        assertTrue(row.positionInRoot.y + row.size.height < bar.positionInRoot.y)
        assertEquals(row.size.width.toFloat(), row.size.height.toFloat(), 1f)
        val actions = listOf(screen.onNodeWithContentDescription("Importuj zdjęcia z telefonu"), screen.onNodeWithContentDescription("Więcej działań", substring = true))
        // In one line.
        assertEquals(1, actions.map { it.getBoundsInRoot().run { top + bottom } }.distinct().size)
        for (action in actions) action.assertTouchHeightIsEqualTo(48.dp)
        picture("gallery-usual")
    }

    @Test
    fun `all photos by month`() {
        await("Podlewanie")
        tap("Galeria")
        awaitIcon("Importuj zdjęcia z telefonu")
        screen.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Lawenda", substring = true))
        picture("photos")
        screen.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Wszystkie: ", substring = true))
        openFilters()
        tap("Dowolna roślina")
        await("Zdjęcia której rośliny?")
        tap("Bez rośliny")
        closeFilters()
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Lawenda").fetchSemanticsNodes().isEmpty() }
        tapIcon("Zdjęcie: ")
        await("Nawożenie")
    }

    @Test
    fun `two photos of the garden are compared and matched`() {
        await("Podlewanie")
        tap("Galeria")
        awaitIcon("Importuj zdjęcia z telefonu")
        openPhotoActions("Porównaj dwa zdjęcia")
        await("Wybrane: 0 z 2")
        screen.onNodeWithText("Porównaj").assertIsNotEnabled()
        val pictures = screen.onAllNodesWithContentDescription("Zdjęcie: ", substring = true)
        repeat(3) { pictures[it].performClick() }
        // The third one took the place of the second.
        await("Wybrane: 2 z 2")
        picture("compare-choice")
        tap("Porównaj")
        await("Dopasuj kadr")
        val frame = screen.onAllNodesWithContentDescription("Porównanie: ", substring = true).onFirst()
        frame.performTouchInput { swipeLeft() }
        picture("compare-garden")
        tap("Dopasuj kadr")
        await("Od nowa")
        frame.performTouchInput { swipeRight(startX = width * 0.3f, endX = width * 0.6f) }
        picture("compare-fitting")
        tap("Gotowe")
        await("Dopasuj kadr")
        picture("compare-fitted")
        tapIcon("Wstecz")
        await("Wybrane: 2 z 2")
        tap("Anuluj")
        awaitIcon("Importuj zdjęcia z telefonu")
    }

    @Test
    fun `from photos to their month in the calendar and back`() {
        await("Podlewanie")
        tap("Galeria")
        awaitIcon("Importuj zdjęcia z telefonu")
        val oldest = SAMPLE.photos.first { it.id == "f1" }.takenOn
        val month = YearMonth.from(oldest)
        screen.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("${month.year}"))
        // The same month may be there in later years too.
        fun name() = screen.onAllNodesWithText(month.title().substringBefore(' ')).onLast()
        val before = name().fetchSemanticsNode().positionInRoot
        assertTrue(before.y > 0)
        name().performClick()
        await(month.title())
        picture("month-from-photos")
        tapIcon(oldest.long())
        awaitIcon("Następny dzień")
        screen.onNode(hasScrollToNodeAction() and hasAnyDescendant(hasContentDescription("Następny dzień"))).performScrollToNode(hasText("Świeżo posadzona"))
        tapIcon("Wstecz")
        awaitIcon("Zwiń: miesiące roku ${month.year}")
        assertEquals(before, name().fetchSemanticsNode().positionInRoot)
    }

    @Test
    fun `an update says what is new, once`() {
        await("Podlewanie")
        screen.activity.getSharedPreferences("news", Context.MODE_PRIVATE).edit().putInt("seen", 1).commit()
        screen.activityRule.scenario.recreate()
        await("Po aktualizacji aplikacja pokazuje")
        picture("news", "Co nowego")
        tap("OK")
        screen.activityRule.scenario.recreate()
        await("Podlewanie")
        screen.onAllNodesWithText("Co nowego").fetchSemanticsNodes().let { assertEquals(0, it.size) }
        openMore("Co nowego")
        await("Pierwsza wersja")
        picture("news-all", "Pierwsza wersja")
    }

    @Test
    fun `signing in`() {
        await("Podlewanie")
        screen.runOnUiThread { (screen.activity.application as GardenApp).session.end() }
        await("Zaloguj się przez Google")
        picture("signin")
    }
}
