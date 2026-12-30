package com.mwalczak.garden.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.io.IOException
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.UnknownHostException
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.SocketFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.X509TrustManager

/** Why a device at home can't be read, in words for the user. */
class HomeException(message: String, /** Trying again with the same password would only lock the device. */ val password: Boolean = false) : IOException(message)

/** The Wi-Fi the phone is in, by which devices at home are reached also when the internet comes from elsewhere. */
class Wifi(val sockets: SocketFactory, val find: (String) -> InetAddress, val bind: (DatagramSocket) -> Unit = {}, val everyone: InetAddress = InetAddress.getByName("255.255.255.255"))

@Suppress("DEPRECATION") // Nothing else lists networks without waiting for them.
fun wifiOf(context: Context): Wifi? {
    val networks = context.getSystemService(ConnectivityManager::class.java) ?: return null
    val home = networks.allNetworks.firstOrNull { one ->
        networks.getNetworkCapabilities(one)?.let {
            !it.hasTransport(NetworkCapabilities.TRANSPORT_VPN) && (it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || it.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
        } == true
    } ?: return null
    return Wifi(home.socketFactory, home::getByName, home::bindSocket)
}

/** Where a device is, as typed: an address or a name in the home network, with a port only when it isn't the usual one. */
data class HomeAddress(val host: String, val port: Int?) {
    companion object {
        fun of(typed: String): HomeAddress {
            val text = typed.trim().substringAfter("://").substringBefore('/')
            val port = text.substringAfter(':', "").toIntOrNull()?.takeIf { it in 1..65535 }
            val host = text.substringBefore(':')
            if (host.isEmpty() || !host.all { it.isLetterOrDigit() || it == '.' || it == '-' }) throw HomeException("Wpisz adres urządzenia, np. 192.168.1.20.")
            return HomeAddress(host, port)
        }
    }

    /** Passwords are never sent out of the home, whatever was typed. */
    fun find(wifi: Wifi): InetAddress {
        val address = try {
            wifi.find(host)
        } catch (_: UnknownHostException) {
            throw HomeException("Nie znaleziono „$host” w tej sieci Wi-Fi. Wpisz adres liczbowy, np. 192.168.1.20.")
        }
        val local = address.isSiteLocalAddress || address.isLinkLocalAddress || address.isLoopbackAddress || (address.address.size == 16 && address.address[0].toInt() and 0xFE == 0xFC)
        if (!local) throw HomeException("„$host” nie jest adresem w domowej sieci.")
        return address
    }
}

/**
 * Devices at home sign their own certificates, which nobody else vouches for. The one seen when connecting for the first time is
 * remembered, and later only that one is talked to.
 */
class HomeTrust(private val known: String?) : X509TrustManager {
    var seen: String? = null
        private set
    val changed get() = known != null && seen != null && seen != known

    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
        seen = MessageDigest.getInstance("SHA-256").digest(chain.first().encoded).hex()
        if (changed) throw CertificateException("another certificate")
    }

    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = throw CertificateException("not a server")
    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()

    val sockets: SSLSocketFactory by lazy { SSLContext.getInstance("TLS").apply { init(null, arrayOf(this@HomeTrust), null) }.socketFactory }
}

const val CERTIFICATE_CHANGED = "Pod tym adresem odpowiada inne urządzenie niż poprzednio, więc hasło nie zostało wysłane. Jeśli urządzenie było wymienione albo aktualizowane, połącz je ponownie."

fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
