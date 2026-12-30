package com.mwalczak.garden.data

import java.io.BufferedInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.SSLSocket
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** What the controller said. What it doesn't tell is null. */
@Serializable
data class RainBirdReading(
    override val at: Long, val model: String, val firmware: String? = null, /** The numbers of the stations it has. */ val stations: List<Int>,
    /** Those that water. */ val active: List<Int>? = null, /** For how many more days its programs are held. */ val delayDays: Int? = null, val rain: Boolean? = null,
) : HomeReading

/**
 * Reads a Rain Bird controller through its Wi-Fi module, in the home network. The way it talks isn't published by Rain Bird; it is
 * known from the open library pyrainbird. The module answers one client at a time, and after five wrong passwords none for 15 minutes.
 */
class RainBird(private val wifi: Wifi, private val access: HomeAccess) {
    /** All that this app can ask, so nothing here can start a valve or change a program. */
    private enum class Question(val sent: String) { Model("02"), Stations("0300"), Firmware("0B"), Active("3F00"), Delay("36"), Rain("3E") }

    private val address = HomeAddress.of(access.host)
    private val key = SecretKeySpec(sha256(access.password.toByteArray()), "AES")
    val trust = HomeTrust(access.certificate)
    /** Older modules know no encrypted connection; what is sent is encrypted with the password anyway. */
    private var secure = true
    private var asked = 0

    suspend fun read(): RainBirdReading {
        val model = ask(Question.Model) ?: throw HomeException("Sterownik nie podał swojego modelu.")
        val stations = ask(Question.Stations) ?: throw HomeException("Ten model sterownika nie podaje swoich sekcji.")
        val firmware = ask(Question.Firmware)
        return RainBirdReading(
            System.currentTimeMillis(), nameOf(model.part(2, 4)), firmware?.let { "${it.part(2, 2).toInt(16)}.${it.part(4, 2).toInt(16)}.${it.part(6, 4).toInt(16)}" }, marked(stations),
            ask(Question.Active)?.let(::marked), ask(Question.Delay)?.part(2, 4)?.toInt(16), ask(Question.Rain)?.part(2, 2)?.let { it.toInt(16) != 0 },
        )
    }

    /** The answer in hexadecimal digits; null when the controller doesn't know such a question. */
    private suspend fun ask(question: Question): String? {
        val request = buildJsonObject {
            put("id", ++asked)
            put("jsonrpc", "2.0")
            put("method", "tunnelSip")
            putJsonObject("params") { put("data", question.sent); put("length", question.sent.length / 2) }
        }
        val answer = opened(send(sealed(request.toString())))
        (answer["error"] as? JsonObject)?.let { error ->
            throw when (error["code"]?.jsonPrimitive?.intOrNull) {
                LOCKED -> HomeException(LOCKED_OUT, password = true)
                BUSY -> HomeException(BUSY_NOW)
                else -> HomeException("Sterownik zgłosił błąd: ${error["message"]?.jsonPrimitive?.contentOrNull ?: "bez opisu"}.")
            }
        }
        val data = (answer["result"].takeIf { it !is JsonNull } as? JsonObject)?.get("data")?.jsonPrimitive?.contentOrNull ?: throw HomeException(NOT_UNDERSTOOD)
        // An answer has the number of its question with the highest bit set, and a refusal is zero.
        return if (data.startsWith("00")) null else data.takeIf { it.part(0, 2).toInt(16) == question.sent.take(2).toInt(16) + 0x80 } ?: throw HomeException(NOT_UNDERSTOOD)
    }

    private suspend fun send(body: ByteArray): ByteArray {
        repeat(TRIES) { tried ->
            if (asked > 1 || tried > 0) delay(if (tried == 0) PAUSE else BUSY_PAUSE)
            val (status, answer) = connected(body)
            when (status) {
                200 -> return answer
                503 -> Unit
                403 -> throw HomeException("Sterownik odrzucił hasło. Po pięciu błędnych próbach blokuje się na 15 minut.", password = true)
                430 -> throw HomeException(LOCKED_OUT, password = true)
                else -> throw HomeException("Pod tym adresem odpowiada coś innego niż sterownik Rain Bird (kod $status).")
            }
        }
        throw HomeException(BUSY_NOW)
    }

    private fun connected(body: ByteArray): Pair<Int, ByteArray> {
        try {
            if (secure) {
                try {
                    return posted(body)
                } catch (e: IOException) {
                    if (e is HomeException) throw e
                    if (trust.changed) throw HomeException(CERTIFICATE_CHANGED)
                    // One that was once reached safely is never asked in another way.
                    if (access.certificate != null || trust.seen != null) throw e
                    secure = false
                }
            }
            return posted(body)
        } catch (e: HomeException) {
            throw e
        } catch (_: IOException) {
            throw HomeException("Sterownik nie odpowiada pod adresem ${access.host}. Sprawdź, czy telefon jest w tym samym Wi-Fi i czy adres się nie zmienił.")
        }
    }

    private fun posted(body: ByteArray): Pair<Int, ByteArray> = wifi.sockets.createSocket().use { plain ->
        plain.soTimeout = ANSWER_TIME
        plain.connect(InetSocketAddress(address.find(wifi), address.port ?: if (secure) 443 else 80), CONNECT_TIME)
        val socket = if (secure) (trust.sockets.createSocket(plain, address.host, plain.port, true) as SSLSocket).apply { startHandshake() } else plain
        val head = "POST /stick HTTP/1.1\r\nHost: ${address.host}\r\nContent-Type: application/octet-stream\r\nAccept: */*\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
        socket.getOutputStream().run { write(head.toByteArray() + body); flush() }
        answered(BufferedInputStream(socket.getInputStream()))
    }

    private fun answered(from: InputStream): Pair<Int, ByteArray> {
        val status = from.line().split(' ').getOrNull(1)?.toIntOrNull() ?: throw HomeException(NOT_UNDERSTOOD)
        val headers = generateSequence { from.line().ifEmpty { null } }.associate { it.substringBefore(':').trim().lowercase() to it.substringAfter(':').trim() }
        val body = when {
            headers["transfer-encoding"]?.lowercase() == "chunked" -> generateSequence {
                val size = from.line().substringBefore(';').trim().toInt(16)
                if (size == 0) null else from.exactly(size).also { from.line() }
            }.fold(ByteArray(0)) { all, more -> all + more }
            "content-length" in headers -> from.exactly(headers.getValue("content-length").toIntOrNull() ?: throw HomeException(NOT_UNDERSTOOD))
            else -> from.readBytes()
        }
        return status to body
    }

    /** The hash of the text, a random start, and the text encrypted with the password. */
    private fun sealed(text: String): ByteArray {
        val plain = text.toByteArray()
        val start = ByteArray(BLOCK).also(SecureRandom()::nextBytes)
        val cipher = Cipher.getInstance("AES/CBC/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key, IvParameterSpec(start)) }
        return sha256(plain) + start + cipher.doFinal(plain.copyOf((plain.size + BLOCK - 1) / BLOCK * BLOCK))
    }

    private fun opened(answer: ByteArray): JsonObject = try {
        val cipher = Cipher.getInstance("AES/CBC/NoPadding").apply { init(Cipher.DECRYPT_MODE, key, IvParameterSpec(answer, HASH, BLOCK)) }
        val plain = cipher.doFinal(answer, HASH + BLOCK, answer.size - HASH - BLOCK)
        json.parseToJsonElement(String(plain).trimEnd { it <= ' ' }).jsonObject
    } catch (_: Exception) {
        throw HomeException(NOT_UNDERSTOOD)
    }

    companion object {
        private const val HASH = 32
        private const val BLOCK = 16
        private const val LOCKED = -32001
        private const val BUSY = -32002
        private const val TRIES = 4
        private const val PAUSE = 100L
        private const val BUSY_PAUSE = 1000L
        private const val CONNECT_TIME = 5_000
        private const val ANSWER_TIME = 10_000
        private const val LONGEST = 1 shl 16
        private const val NOT_UNDERSTOOD = "Nie udało się zrozumieć odpowiedzi sterownika."
        private const val LOCKED_OUT = "Sterownik zablokował się po błędnych hasłach. Spróbuj za 15 minut."
        private const val BUSY_NOW = "Sterownik jest zajęty, np. rozmawia z aplikacją Rain Bird. Zamknij ją i spróbuj za chwilę."

        private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)

        private fun String.part(from: Int, size: Int): String = if (length < from + size) throw HomeException(NOT_UNDERSTOOD) else substring(from, from + size)

        /** Each byte is for eight stations, the first of them in its lowest bit. */
        private fun marked(answer: String): List<Int> = answer.part(4, 8).chunked(2).flatMapIndexed { i, byte -> (0..7).filter { byte.toInt(16) shr it and 1 == 1 }.map { i * 8 + it + 1 } }

        private fun nameOf(code: String) = when (code.uppercase()) {
            "0005", "000A", "010A" -> "ESP-TM2"
            "0007", "0107" -> "ESP-Me"
            "0010" -> "ESP-Me2"
            "0009" -> "ESP-ME3"
            "0003", "0103" -> "ESP-RZXe"
            "0006", "0008" -> "ST8x"
            "0812" -> "RC2"
            "0813" -> "ARC8"
            else -> "Rain Bird (kod $code)"
        }

        private fun InputStream.line(): String {
            val line = StringBuilder()
            while (true) {
                val next = read()
                if (next < 0) throw EOFException()
                if (next == '\n'.code) return line.toString().trimEnd('\r')
                if (line.length > LONGEST) throw HomeException(NOT_UNDERSTOOD)
                line.append(next.toChar())
            }
        }

        private fun InputStream.exactly(size: Int): ByteArray {
            if (size !in 0..LONGEST) throw HomeException(NOT_UNDERSTOOD)
            val all = ByteArray(size)
            var read = 0
            while (read < size) read += read(all, read, size - read).also { if (it < 0) throw EOFException() }
            return all
        }
    }
}
