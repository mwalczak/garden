package com.mwalczak.garden.data

import okhttp3.Credentials
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.net.ConnectException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** What the gateway knows about a mower. What it doesn't tell is null. */
@Serializable
data class MowerReading(
    override val at: Long, val id: String, val serial: String? = null, /** The gateway hears it. */ val online: Boolean? = null, val status: Int? = null, val battery: Int? = null,
    /** The last error it had, which may be long gone. */ val lastError: Int? = null, val cuttingHours: Int? = null, val charges: Int? = null, /** When the mower told its state, in seconds. */ val toldAt: Long? = null,
) : HomeReading {
    val state get() = MowerState.entries.firstOrNull { status != null && status in it.codes } ?: MowerState.Unknown
}

enum class MowerState(val label: String, vararg val codes: Int) {
    Mowing("kosi", 1, 15),
    Returning("wraca do stacji", 2),
    Charging("ładuje się w stacji", 3),
    Leaving("wyjeżdża ze stacji", 4),
    Updating("aktualizuje oprogramowanie", 5),
    Scheduled("stoi w stacji, czeka na godzinę z harmonogramu", 7),
    Parked("stoi w stacji do odwołania", 8),
    Rested("stoi w stacji, trawnik jest już skoszony", 16),
    Limit("stoi w stacji, wykorzystała dzienny limit", 17),
    Frost("stoi w stacji z powodu mrozu", 18),
    Off("wyłączona głównym wyłącznikiem", 9),
    Stopped("zatrzymana, czeka przy trawniku", 0, 6, 10, 14),
    Failed("zgłasza błąd", 12, 13),
    Unknown("nieznany"),
}

/**
 * Reads mowers through the GARDENA smart Gateway in the home network, by its "Local API", which GARDENA calls a preview and which is
 * switched on in the gateway's own web page. The messages are those of GARDENA's library gardena-smart-local-api.
 */
class MowerGateway(private val wifi: Wifi, private val access: HomeAccess) {
    val trust = HomeTrust(access.certificate)

    /**
     * Asks only what the gateway already knows, which neither wakes a mower nor tells it anything. Without any mower the gateway
     * still works: one that is switched off for the winter may be missing.
     */
    suspend fun read(): List<MowerReading> {
        val address = HomeAddress.of(access.host)
        val found = address.find(wifi)
        val client = OkHttpClient.Builder().socketFactory(wifi.sockets).sslSocketFactory(trust.sockets, trust).hostnameVerifier { _, _ -> true }
            .dns(object : Dns { override fun lookup(hostname: String) = listOf(found) }).connectTimeout(5, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).followRedirects(false).build()
        val url = HttpUrl.Builder().scheme("https").host(address.host).port(address.port ?: 8443).build()
        val question = UUID.randomUUID().toString()
        val answer = CompletableDeferred<JsonObject>()
        val socket = client.newWebSocket(
            Request.Builder().url(url).header("Authorization", Credentials.basic("_", access.password)).build(),
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    val request = buildJsonArray {
                        addJsonObject {
                            putJsonObject("entity") { put("path", "devices"); put("service", "lemonbeatd") }
                            put("op", "read")
                            put("request_id", question)
                        }
                    }
                    webSocket.send(request.toString())
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    val messages = runCatching { json.parseToJsonElement(text) as? JsonArray }.getOrNull().orEmpty().filterIsInstance<JsonObject>()
                    messages.firstOrNull { (it["request_id"] as? JsonPrimitive)?.contentOrNull == question }?.let(answer::complete)
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    answer.completeExceptionally(HomeException(SILENT))
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    answer.completeExceptionally(
                        when {
                            trust.changed -> HomeException(CERTIFICATE_CHANGED)
                            response?.code == 401 || response?.code == 403 -> HomeException("Brama odrzuciła hasło. To pierwsze 8 znaków identyfikatora z naklejki na spodzie bramy.", password = true)
                            response != null -> HomeException("Pod tym adresem odpowiada coś innego niż lokalne API bramy GARDENA (kod ${response.code}).")
                            t is ConnectException && t.message.orEmpty().contains("refused", ignoreCase = true) || t.cause?.message.orEmpty().contains("refused", ignoreCase = true) ->
                                HomeException("Urządzenie jest w sieci, ale lokalne API jest wyłączone. Włącz „Local API” na stronie bramy, w ustawieniach zaawansowanych. Jeśli nie ma tam tej opcji, brama wymaga nowszego oprogramowania.")
                            else -> HomeException("Brama nie odpowiada pod adresem ${access.host}. Sprawdź, czy telefon jest w tym samym Wi-Fi i czy adres się nie zmienił.")
                        },
                    )
                }
            },
        )
        val reply = try {
            withTimeout(20_000) { answer.await() }
        } catch (_: TimeoutCancellationException) {
            throw HomeException(SILENT)
        } finally {
            socket.cancel()
            client.dispatcher.executorService.shutdown()
            client.connectionPool.evictAll()
        }
        val payload = reply["payload"] as? JsonObject
        if ((reply["success"] as? JsonPrimitive)?.booleanOrNull != true || payload == null) throw HomeException("Brama nie podała swoich urządzeń.")
        val now = System.currentTimeMillis()
        return payload.mapNotNull { (id, device) -> (device as? JsonObject)?.let { mowerOf(id, it, now) } }
    }

    companion object {
        private const val SILENT = "Brama przyjęła połączenie, ale nie odpowiedziała na pytanie. Spróbuj za chwilę."

        /** Numbers of models that are mowers, from GARDENA's library; one that hasn't told anything yet is known only by it. */
        private val MODELS = setOf("6146", "29694", "53988")

        /** Null for something else than a mower: only mowers tell how long they have cut. */
        private fun mowerOf(id: String, device: JsonObject, now: Long): MowerReading? {
            fun field(group: String, name: String) = ((device[group] as? JsonObject)?.get("0") as? JsonObject)?.get(name) as? JsonObject
            fun number(name: String) = (field("lemonbeat", name)?.get("vi") as? JsonPrimitive)?.intOrNull
            val model = (field("device", "model_number")?.get("vs") as? JsonPrimitive)?.contentOrNull
            if (model !in MODELS && field("lemonbeat", "cutting_time") == null && field("lemonbeat", "running_time") == null) return null
            return MowerReading(
                now, id, (field("device", "serial_number")?.get("vs") as? JsonPrimitive)?.contentOrNull, (field("connection_status", "online")?.get("vb") as? JsonPrimitive)?.booleanOrNull,
                number("status"), number("battery_level"), number("last_error_code"), number("cutting_time"), number("charging_cycles"), (field("lemonbeat", "status")?.get("ts") as? JsonPrimitive)?.longOrNull,
            )
        }
    }
}
