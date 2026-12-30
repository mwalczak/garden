package com.mwalczak.garden.data

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.SocketTimeoutException
import java.security.KeyStore
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable

/** How a device in the home network is reached. Kept only on this phone, encrypted. */
@Serializable
data class HomeAccess(val host: String, val password: String, /** What it showed when it was connected, see [HomeTrust]. */ val certificate: String? = null, /** Which mower of the gateway it is. */ val chosen: String? = null)

interface HomeReading {
    /** When it was read, in milliseconds. */
    val at: Long
}

/** A device and what is known of it. `reading` is the last one, also after the phone has left home. */
data class HomeState<R>(val host: String? = null, val reading: R? = null, val problem: String? = null, val asking: Boolean = false, /** The password was refused, so it isn't tried again by itself. */ val refused: Boolean = false) {
    val connected get() = host != null
}

/** A device at home, that is only read. One question is asked at a time, as Rain Bird answers one client. */
class HomeDevice<R : HomeReading>(private val store: HomeStore, private val id: String, private val shape: KSerializer<R>, private val wifi: () -> Wifi?, /** Addresses where it may be when it doesn't answer at the known one. */ private val seek: suspend () -> List<String> = { emptyList() }, private val ask: suspend (Wifi, HomeAccess) -> Pair<R, String?>) {
    private val one = Mutex()
    private val _state = MutableStateFlow(HomeState(store.access(id)?.host, store.reading(id, shape)))
    val state: StateFlow<HomeState<R>> = _state

    /** Remembers how to reach it, only once it has answered. Without a password the one from before is used. */
    suspend fun connect(host: String, password: String) = one.withLock {
        val access = HomeAccess(host.trim(), password.ifEmpty { store.access(id)?.password ?: throw HomeException("Wpisz hasło.") }, chosen = store.access(id)?.chosen)
        val (reading, certificate) = read(access)
        store.keep(id, access.copy(certificate = certificate))
        told(access.host, reading)
    }

    suspend fun read() = one.withLock {
        val access = store.access(id) ?: return@withLock
        _state.update { it.copy(asking = true) }
        try {
            val (at, answer) = readAnywhere(access)
            val (reading, certificate) = answer
            val new = access.copy(host = at, certificate = certificate)
            if (new != access) store.keep(id, new)
            told(at, reading)
        } catch (e: CancellationException) {
            _state.update { it.copy(asking = false) }
            throw e
        } catch (e: IOException) {
            _state.update { it.copy(problem = e.message, asking = false, refused = (e as? HomeException)?.password == true) }
        }
    }

    /** Which one of those that answer it is. */
    suspend fun choose(chosen: String) {
        store.access(id)?.let { store.keep(id, it.copy(chosen = chosen)) }
        read()
    }

    /** With the address, which may have changed, e.g. since it was in its own network for setting it up. */
    private suspend fun readAnywhere(access: HomeAccess): Pair<String, Pair<R, String?>> = try {
        access.host to read(access)
    } catch (e: IOException) {
        // Elsewhere the password goes only to the device with the same certificate.
        if (access.certificate == null || (e as? HomeException)?.password == true) throw e
        val others = try {
            seek()
        } catch (_: IOException) {
            emptyList()
        }
        others.filter { it != access.host }.firstNotNullOfOrNull { host ->
            try {
                host to read(access.copy(host = host))
            } catch (_: IOException) {
                null
            }
        } ?: throw e
    }

    private suspend fun read(access: HomeAccess): Pair<R, String?> = withContext(Dispatchers.IO) {
        ask(wifi() ?: throw HomeException("Telefon nie jest w Wi-Fi. Urządzenie można odczytać tylko w domowej sieci."), access)
    }

    private fun told(host: String, reading: R) {
        store.keepReading(id, reading, shape)
        _state.value = HomeState(host, reading)
    }

    fun forget() {
        store.forget(id)
        _state.value = HomeState()
    }
}

/** What is kept of them on the phone. */
class HomeStore(context: Context, private val key: () -> SecretKey) {
    private val store = context.getSharedPreferences("home", Context.MODE_PRIVATE)

    fun access(id: String): HomeAccess? = store.getString("access $id", null)?.let { text ->
        // The key may be gone, e.g. after the phone was reset; then it is connected anew.
        runCatching {
            val bytes = Base64.decode(text, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(CIPHER).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, START)) }
            json.decodeFromString<HomeAccess>(String(cipher.doFinal(bytes, START, bytes.size - START)))
        }.getOrNull()
    }

    fun keep(id: String, access: HomeAccess) {
        val cipher = Cipher.getInstance(CIPHER).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val bytes = cipher.iv + cipher.doFinal(json.encodeToString(access).toByteArray())
        store.edit { putString("access $id", Base64.encodeToString(bytes, Base64.NO_WRAP)) }
    }

    fun <R> reading(id: String, shape: KSerializer<R>): R? = store.getString("reading $id", null)?.let { runCatching { json.decodeFromString(shape, it) }.getOrNull() }
    fun <R> keepReading(id: String, reading: R, shape: KSerializer<R>) = store.edit { putString("reading $id", json.encodeToString(shape, reading)) }

    /** The ids of circuits and sprinklers of the plan that each station waters, by its number; chosen by the user. */
    fun links(garden: String): Map<Int, List<String>> = store.getString("links $garden", null)?.let { runCatching { json.decodeFromString<Map<Int, List<String>>>(it) }.getOrNull() }.orEmpty()
    fun link(garden: String, station: Int, to: List<String>) = store.edit { putString("links $garden", json.encodeToString((links(garden) + (station to to)).filterValues { it.isNotEmpty() })) }

    fun forget(id: String) = store.edit { remove("access $id"); remove("reading $id") }
    fun clear() = store.edit { clear() }

    private companion object {
        const val CIPHER = "AES/GCM/NoPadding"
        const val START = 12
    }
}

/** Devices the app reads straight from the phone, while it is in the home network. */
open class HomeDevices(private val context: Context, private val wifi: () -> Wifi?, key: () -> SecretKey = ::phoneKey) {
    val store = HomeStore(context, key)
    private val controllers = ConcurrentHashMap<String, HomeDevice<RainBirdReading>>()
    private val mowers = ConcurrentHashMap<String, HomeDevice<Mowers>>()

    fun rainBird(garden: String) = controllers.getOrPut(garden) {
        HomeDevice(store, "rainbird $garden", RainBirdReading.serializer(), wifi) { wifi, access -> RainBird(wifi, access).run { read() to trust.seen } }
    }

    fun mower(garden: String, equipment: String) = mowers.getOrPut("$garden $equipment") {
        val id = "mower $garden $equipment"
        HomeDevice(store, id, Mowers.serializer(), wifi, ::findGateways) { wifi, access ->
            MowerGateway(wifi, access).run {
                val new = Mowers(read(), access.chosen, System.currentTimeMillis())
                val before = store.reading(id, Mowers.serializer())?.known?.takeIf { access.chosen == null || it.id == access.chosen }
                new.copy(last = if (new.one == null) before else null) to trust.seen
            }
        }
    }

    /** Nothing of them stays for the next user of the phone. */
    fun forgetAll() {
        store.clear()
        controllers.clear()
        mowers.clear()
    }

    /** Addresses of controllers that answer in this Wi-Fi. */
    suspend fun findRainBird(): List<String> = withContext(Dispatchers.IO) {
        val wifi = wifi() ?: throw HomeException("Telefon nie jest w Wi-Fi.")
        val found = LinkedHashSet<String>()
        // Newer modules answer to this port, older ones to the one that asked.
        DatagramSocket(33668).use { socket ->
            wifi.bind(socket)
            socket.broadcast = true
            socket.soTimeout = 300
            val call = "RBD-ANDROID".toByteArray()
            socket.send(DatagramPacket(call, call.size, wifi.everyone, 33667))
            val until = System.nanoTime() + 3_000_000_000
            while (System.nanoTime() < until) {
                val answer = DatagramPacket(ByteArray(256), 256)
                try {
                    socket.receive(answer)
                } catch (_: SocketTimeoutException) {
                    continue
                }
                if (!answer.data.copyOf(answer.length).contentEquals(call)) answer.address.hostAddress?.let(found::add)
            }
        }
        found.toList()
    }

    /** Addresses of GARDENA gateways that announce themselves in this Wi-Fi. */
    open suspend fun findGateways(): List<String> {
        if (wifi() == null) throw HomeException("Telefon nie jest w Wi-Fi.")
        val services = context.getSystemService(NsdManager::class.java) ?: return emptyList()
        val found = ConcurrentHashMap.newKeySet<String>()
        val listener = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(service: NsdServiceInfo) {
                @Suppress("DEPRECATION") // What replaces it needs Android 14.
                services.resolveService(service, object : NsdManager.ResolveListener {
                    override fun onServiceResolved(service: NsdServiceInfo) { service.host?.hostAddress?.takeIf { ':' !in it }?.let(found::add) }
                    override fun onResolveFailed(service: NsdServiceInfo, code: Int) = Unit
                })
            }
            override fun onServiceLost(service: NsdServiceInfo) = Unit
            override fun onDiscoveryStarted(type: String) = Unit
            override fun onDiscoveryStopped(type: String) = Unit
            override fun onStartDiscoveryFailed(type: String, code: Int) = Unit
            override fun onStopDiscoveryFailed(type: String, code: Int) = Unit
        }
        services.discoverServices("_gardena-smart._tcp", NsdManager.PROTOCOL_DNS_SD, listener)
        try {
            var waited = 0
            while (found.isEmpty() && waited < 6_000) { delay(200); waited += 200 }
        } finally {
            runCatching { services.stopServiceDiscovery(listener) }
        }
        return found.toList()
    }
}

/** What a gateway knows, of whose mowers one belongs to the card. There may be none, e.g. when it is switched off for the winter. */
@Serializable
data class Mowers(val all: List<MowerReading>, val chosen: String? = null, private val readAt: Long? = null, /** The mower as it was when the gateway last knew it, once it no longer does. */ val last: MowerReading? = null) : HomeReading {
    override val at get() = readAt ?: all.firstOrNull()?.at ?: 0
    /** Null: the gateway doesn't know it now, or there are more and none was chosen. */
    val one get() = if (chosen != null) all.firstOrNull { it.id == chosen } else all.singleOrNull()
    val known get() = one ?: last
}

/** The gateway's own network, which it opens only to be set up, has this address for it. */
fun isSetupAddress(host: String?) = host?.substringBefore(':') == "10.0.0.1"

/** What stations can water, by the names it has on the plan; what left the plan is skipped. */
fun Snapshot.namesOf(ids: List<String>): List<String> = waterings().filter { it.first in ids }.map { it.second }

fun Snapshot.waterings(): List<Pair<String, String>> =
    utilities.circuits.map { it.id to it.title } + utilities.points.filter { it.kind == UtilityKind.Sprinkler }.map { it.id to it.title }

/** The key that encrypts passwords; it never leaves the phone's secure storage. */
private fun phoneKey(): SecretKey {
    val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    (keys.getKey(KEY, null) as? SecretKey)?.let { return it }
    return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
        init(KeyGenParameterSpec.Builder(KEY, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
    }.generateKey()
}

private const val KEY = "home"
