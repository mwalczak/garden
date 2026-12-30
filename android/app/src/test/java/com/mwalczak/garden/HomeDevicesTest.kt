package com.mwalczak.garden

import com.mwalczak.garden.data.HomeAccess
import com.mwalczak.garden.data.HomeAddress
import com.mwalczak.garden.data.HomeException
import com.mwalczak.garden.data.MowerGateway
import com.mwalczak.garden.data.MowerReading
import com.mwalczak.garden.data.MowerState
import com.mwalczak.garden.data.RainBird
import com.mwalczak.garden.data.Wifi
import com.mwalczak.garden.data.json
import java.net.InetAddress
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.net.SocketFactory
import javax.net.ssl.SSLSocketFactory
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Credentials
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun selfSigned() = HeldCertificate.Builder().commonName("device").build().let { HandshakeCertificates.Builder().heldCertificate(it).build().sslSocketFactory() }

/** A controller with sections 1, 2, 3 and 9, of which the third waters. */
class FakeRainBird(private val password: String = "tajne", secure: Boolean = true) : Dispatcher() {
    /** What it was asked, in the codes of the controller. */
    val asked = CopyOnWriteArrayList<String>()
    @Volatile var status = 200
    /** How many times it is still busy. */
    @Volatile var busy = 0
    @Volatile var answers = mapOf("02" to "82000A0208", "0300" to "830007010000", "0B" to "8B01020037", "3F00" to "BF0004000000", "36" to "B60002", "3E" to "BE01")
    private val server = MockWebServer().also { if (secure) it.useHttps(selfSigned()); it.dispatcher = this; it.start() }
    val host = "127.0.0.1:${server.port}"

    private fun sha(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
    private val key = SecretKeySpec(sha(password.toByteArray()), "AES")

    override fun dispatch(request: RecordedRequest): MockResponse {
        assertEquals("POST /stick", "${request.method} ${request.url.encodedPath}")
        if (busy > 0) { busy--; return MockResponse.Builder().code(503).build() }
        if (status != 200) return MockResponse.Builder().code(status).build()
        val body = request.body!!.toByteArray()
        val plain = Cipher.getInstance("AES/CBC/NoPadding").run { init(Cipher.DECRYPT_MODE, key, IvParameterSpec(body, 32, 16)); doFinal(body, 48, body.size - 48) }
        val text = String(plain).trimEnd('\u0000')
        if (!sha(text.toByteArray()).contentEquals(body.copyOf(32))) return MockResponse.Builder().code(403).build()
        val question = json.parseToJsonElement(text).jsonObject
        assertEquals("tunnelSip", question["method"]!!.jsonPrimitive.content)
        val sent = question["params"]!!.jsonObject["data"]!!.jsonPrimitive.content
        assertEquals(sent.length / 2, question["params"]!!.jsonObject["length"]!!.jsonPrimitive.content.toInt())
        asked += sent
        val data = answers[sent] ?: "00${sent.take(2)}01"
        val answer = """{"jsonrpc":"2.0","result":{"length":${data.length / 2},"data":"$data"},"id":${question["id"]}}""".toByteArray()
        val start = ByteArray(16) { it.toByte() }
        val sealed = Cipher.getInstance("AES/CBC/NoPadding").run { init(Cipher.ENCRYPT_MODE, key, IvParameterSpec(start)); doFinal(answer.copyOf((answer.size + 15) / 16 * 16)) }
        return MockResponse.Builder().body(Buffer().write(sha(answer) + start + sealed)).build()
    }

    fun stop() = server.close()
}

/** A gateway with a sensor and a mower. */
class FakeGateway(private val password: String = "1234abcd", val certificate: SSLSocketFactory = selfSigned()) : Dispatcher() {
    /** Everything it was sent. */
    val asked = CopyOnWriteArrayList<JsonObject>()
    @Volatile var status = 7
    @Volatile var online = true
    @Volatile var hours = 412
    @Volatile var silent = false
    @Volatile var mowers = listOf("m1")
    private val server = MockWebServer().also { it.useHttps(certificate); it.dispatcher = this; it.start() }
    val host = "127.0.0.1:${server.port}"

    private fun mower(id: String) = """"$id":{"device":{"0":{"model_number":{"vs":"53988"},"serial_number":{"vs":"00$id"}}},"connection_status":{"0":{"online":{"vb":$online,"ts":1766000000}}}${if (silent) "}" else state()}"""

    private fun state() = """,
        "lemonbeat":{"0":{"status":{"vi":$status,"ts":1766000000},"battery_level":{"vi":83},"last_error_code":{"vi":21},"cutting_time":{"vi":$hours},"charging_cycles":{"vi":530},"position":{"vo":"AAA="}}}}"""

    override fun dispatch(request: RecordedRequest): MockResponse {
        if (request.headers["Authorization"] != Credentials.basic("_", password)) return MockResponse.Builder().code(401).build()
        return MockResponse.Builder().webSocketUpgrade(object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                val messages = json.parseToJsonElement(text).jsonArray.map { it.jsonObject }
                asked += messages
                // Something that happened on its own comes in between.
                webSocket.send("""[{"op":"update","entity":{"path":"lemonbeat/0/battery_level","device":"m1","service":"lemonbeatd"},"payload":{"vi":82}}]""")
                webSocket.send("""[{"request_id":${messages.single()["request_id"]},"success":true,"payload":{"s1":{"device":{"0":{"model_number":{"vs":"18845"}}},"lemonbeat":{"0":{"battery_level":{"vi":50}}}}${mowers.joinToString("") { "," + mower(it) }}}}]""")
            }
        }).build()
    }

    fun stop() = server.close()
}

val HOME_WIFI = Wifi(SocketFactory.getDefault(), InetAddress::getByName, everyone = InetAddress.getLoopbackAddress())

class HomeDevicesTest {
    private fun failure(block: suspend () -> Unit): HomeException = try {
        runBlocking { block() }
        throw AssertionError("nothing failed")
    } catch (e: HomeException) {
        e
    }

    private fun rainBird(host: String, password: String = "tajne", certificate: String? = null) = RainBird(HOME_WIFI, HomeAccess(host, password, certificate))
    private fun gateway(host: String, password: String = "1234abcd", certificate: String? = null) = MowerGateway(HOME_WIFI, HomeAccess(host, password, certificate))

    @Test
    fun `a controller is read and never told to do anything`() {
        for (secure in listOf(true, false)) {
            val fake = FakeRainBird(secure = secure)
            val client = rainBird(fake.host)
            val reading = runBlocking { client.read() }
            assertEquals(listOf("ESP-TM2", "1.2.55", listOf(1, 2, 3, 9), listOf(3), 2, true), reading.run { listOf(model, firmware, stations, active, delayDays, rain) })
            assertEquals(listOf("02", "0300", "0B", "3F00", "36", "3E"), fake.asked)
            assertEquals(secure, client.trust.seen != null)
            fake.stop()
        }
    }

    @Test
    fun `what a controller doesn't know is left out`() {
        val fake = FakeRainBird()
        fake.answers = fake.answers - setOf("0B", "36", "3E")
        fake.busy = 1
        assertEquals(listOf(null, null, null), runBlocking { rainBird(fake.host).read() }.run { listOf(firmware, delayDays, rain) })
        fake.answers = fake.answers + ("0300" to "8300")
        assertTrue("zrozumieć" in failure { rainBird(fake.host).read() }.message!!)
        fake.stop()
    }

    @Test
    fun `a wrong password is told apart and not tried again`() {
        val fake = FakeRainBird()
        assertTrue(failure { rainBird(fake.host, "inne").read() }.password)
        fake.status = 430
        failure { rainBird(fake.host).read() }.let { assertTrue(it.password && "15 minut" in it.message!!) }
        assertEquals(emptyList<String>(), fake.asked)
        fake.stop()
        assertFalse(failure { rainBird(fake.host).read() }.password)
    }

    @Test
    fun `only the device from before gets the password`() {
        val fake = FakeRainBird()
        val known = rainBird(fake.host).also { runBlocking { it.read() } }.trust.seen!!
        runBlocking { rainBird(fake.host, certificate = known).read() }
        fake.asked.clear()
        assertTrue("inne urządzenie" in failure { rainBird(fake.host, certificate = "00").read() }.message!!)
        // Neither is it asked without encryption once it was reached safely.
        val plain = FakeRainBird(secure = false)
        failure { rainBird(plain.host, certificate = known).read() }
        val gateway = FakeGateway()
        assertTrue("inne urządzenie" in failure { gateway(gateway.host, certificate = known).read() }.message!!)
        assertEquals(0, fake.asked.size + plain.asked.size + gateway.asked.size)
        listOf(fake, plain).forEach { it.stop() }
        gateway.stop()
    }

    @Test
    fun `addresses out of the home are refused`() {
        for (typed in listOf("8.8.8.8", "https://1.1.1.1/stick")) assertTrue("domowej sieci" in failure { HomeAddress.of(typed).find(HOME_WIFI) }.message!!)
        for (typed in listOf("", "a b", "x@y")) assertTrue("Wpisz adres" in failure { HomeAddress.of(typed) }.message!!)
        assertEquals(HomeAddress("192.168.1.20", null), HomeAddress.of(" http://192.168.1.20/ "))
        assertNotNull(HomeAddress.of("192.168.1.20").find(HOME_WIFI))
        assertEquals(HomeAddress("GARDENA-1a2b3c.local", 8443), HomeAddress.of("GARDENA-1a2b3c.local:8443"))
    }

    @Test
    fun `a mower is read through its gateway and never told to do anything`() {
        val fake = FakeGateway()
        val client = gateway(fake.host)
        val mower = runBlocking { client.read() }.single()
        assertEquals(listOf("m1", "00m1", true, MowerState.Scheduled, 83, 412, 530, 1766000000L), mower.run { listOf(id, serial, online, state, battery, cuttingHours, charges, toldAt) })
        assertNotNull(client.trust.seen)
        val request = fake.asked.single()
        assertEquals("read", request["op"]!!.jsonPrimitive.content)
        assertEquals("""{"path":"devices","service":"lemonbeatd"}""", request["entity"].toString())
        assertNull(request["payload"])
        assertTrue(failure { gateway(fake.host, "zle").read() }.password)
        // Off for the winter; the gateway itself still works.
        fake.mowers = emptyList()
        assertEquals(emptyList<MowerReading>(), runBlocking { gateway(fake.host).read() })
        // It is on the list, but hasn't told anything since the gateway was started.
        fake.silent = true
        fake.mowers = listOf("m1")
        assertEquals(listOf(MowerState.Unknown, null), runBlocking { gateway(fake.host).read() }.single().run { listOf(state, battery) })
        fake.stop()
        assertTrue("Local API" in failure { gateway(fake.host).read() }.message!!)
    }

    @Test
    fun `every state of a mower has one name`() {
        assertEquals((0..18).toSet() - 11, MowerState.entries.flatMap { it.codes.toList() }.also { assertEquals(it.size, it.toSet().size) }.toSet())
    }
}
