package tv.quiet.home

import android.content.Context
import android.net.wifi.WifiManager
import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Base64
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import kotlin.random.Random

private const val LG_SEARCH =
    "M-SEARCH * HTTP/1.1\r\n" +
        "HOST: 239.255.255.250:1900\r\n" +
        "MAN: \"ssdp:discover\"\r\n" +
        "MX: 2\r\n" +
        "ST: urn:lge-com:service:webos-second-screen:1\r\n" +
        "\r\n"

/**
 * Asks an LG television on the LAN to show its Antenna, Cable, or Live TV input.
 * Returns true when the TV switched. The first connection needs the Allow prompt on the TV.
 */
/**
 * Points an LG television at the HDMI ARC soundbar. The Sonos Beam is that
 * device. The first connection needs the Allow prompt on the TV.
 */
fun routeLgSoundToSonos(context: Context, store: DockStore): Boolean {
    val key = store.lgClientKey()
    val saved = store.lgHost()
    if (!saved.isNullOrBlank() && routeHost(saved, key, store)) return true
    for (host in discoverLgHosts(context)) {
        if (host == saved) continue
        if (routeHost(host, key, store)) return true
    }
    return false
}

internal fun arcSoundOutput(current: String?): String? {
    val value = current?.trim()?.lowercase().orEmpty()
    if ("arc" in value || value == "soundbar") return null
    return "external_arc"
}

internal fun lgReturned(reply: String): Boolean =
    "\"returnValue\":true" in reply.replace(" ", "")

private fun routeHost(host: String, key: String?, store: DockStore): Boolean {
    val link = runCatching { openRegisteredLg(host, key) }.getOrNull() ?: return false
    try {
        if (!link.clientKey.isNullOrBlank()) store.setLgClientKey(link.clientKey)
        if (!link.registered) return false
        val current = link.request("sound", "ssap://audio/getSoundOutput", null)
        val desired = arcSoundOutput(jsonStringField(current, "soundOutput"))
        val routed = if (desired == null) {
            lgReturned(current)
        } else {
            val payload = """{"soundOutput":${jsonQuote(desired)}}"""
            lgReturned(link.request("arc", "ssap://audio/changeSoundOutput", payload)) ||
                lgReturned(link.request("arc2", "ssap://audio/setSoundOutput", payload))
        }
        link.request("unmute", "ssap://audio/setMute", """{"mute":false}""")
        if (routed) store.setLgHost(host)
        return routed
    } finally {
        link.close()
    }
}

fun switchLgToAntenna(context: Context, store: DockStore): Boolean {
    val key = store.lgClientKey()
    val saved = store.lgHost()
    if (!saved.isNullOrBlank() && rememberLg(saved, key, store)) return true
    for (host in discoverLgHosts(context)) {
        if (host == saved) continue
        if (rememberLg(host, key, store)) return true
    }
    return false
}

private fun rememberLg(host: String, key: String?, store: DockStore): Boolean {
    val result = runCatching { lgSwitch(host, key) }.getOrNull() ?: return false
    if (!result.clientKey.isNullOrBlank()) store.setLgClientKey(result.clientKey)
    if (!result.switched) return false
    store.setLgHost(host)
    return true
}

internal data class LgSwitch(val switched: Boolean, val clientKey: String?)

internal data class LgChannelsCall(val uri: String, val inputId: String?, val appId: String?)

/**
 * Antenna/Cable on webOS is Live TV. Newer sets launch that app. Older sets
 * switch to the tuner id from the input list, or to "TV" when the list omits it.
 */
internal fun lgChannelsCalls(inputs: List<TvExternalInput>): List<LgChannelsCall> {
    val calls = mutableListOf<LgChannelsCall>()
    val inputId = antennaInputId(inputs)
    if (!inputId.isNullOrBlank()) {
        calls += if (inputId.contains("livetv", ignoreCase = true)) {
            liveTvLaunch()
        } else {
            LgChannelsCall("ssap://tv/switchInput", inputId, null)
        }
    }
    val launch = liveTvLaunch()
    if (launch !in calls) calls += launch
    val tuner = LgChannelsCall("ssap://tv/switchInput", "TV", null)
    if (calls.none { it.uri == tuner.uri && it.inputId.equals(tuner.inputId, ignoreCase = true) }) {
        calls += tuner
    }
    return calls
}

private fun liveTvLaunch() = LgChannelsCall("ssap://system.launcher/launch", null, "com.webos.app.livetv")

private class LgLink(
    val socket: Socket,
    val input: InputStream,
    val output: OutputStream,
    var clientKey: String?,
    val registered: Boolean,
) {
    fun request(id: String, uri: String, payload: String?, timeoutMs: Int = 2_500): String {
        output.write(wsClientText(requestPayload(id, uri, payload)))
        output.flush()
        val reply = StringBuilder()
        readUntil(socket, input, output, timeoutMs) { text ->
            reply.append(text)
            "returnValue" in reply
        }
        return reply.toString()
    }

    fun close() {
        runCatching { socket.close() }
    }
}

private fun lgAccepted(link: LgLink, id: String, call: LgChannelsCall): Boolean {
    val payload = when {
        call.inputId != null -> """{"inputId":${jsonQuote(call.inputId)}}"""
        call.appId != null -> """{"id":${jsonQuote(call.appId)}}"""
        else -> return false
    }
    return lgReturned(link.request(id, call.uri, payload))
}

internal fun lgSwitch(host: String, clientKey: String?): LgSwitch {
    val link = openRegisteredLg(host, clientKey)
    try {
        if (!link.registered) return LgSwitch(switched = false, clientKey = link.clientKey)
        val switched = lgChannelsCalls(emptyList()).withIndex().any { (index, call) ->
            lgAccepted(link, "switch$index", call)
        }
        return LgSwitch(switched = switched, link.clientKey)
    } finally {
        link.close()
    }
}

private fun openRegisteredLg(host: String, clientKey: String?): LgLink {
    val failures = mutableListOf<Exception>()
    for ((secure, port) in listOf(true to 3001, false to 3000)) {
        try {
            return openRegisteredOn(host, port, secure, clientKey)
        } catch (error: Exception) {
            failures += error
        }
    }
    throw failures.lastOrNull() ?: IllegalStateException("no lg connection")
}

private fun openRegisteredOn(host: String, port: Int, secure: Boolean, clientKey: String?): LgLink {
    val socket = openLgSocket(host, port, secure)
    try {
        val input = socket.inputStream
        val output = socket.outputStream
        webSocketHandshake(host, port, input, output)
        output.write(wsClientText(registerPayload(clientKey)))
        output.flush()
        var key = clientKey
        val reply = StringBuilder()
        val registerWait = if (clientKey.isNullOrBlank()) 12_000 else 2_500
        val registered = readUntil(socket, input, output, registerWait) { text ->
            reply.append(text)
            val found = jsonStringField(text, "client-key")
            if (!found.isNullOrBlank()) key = found
            "\"registered\"" in reply.toString()
        }
        return LgLink(socket, input, output, key, registered)
    } catch (error: Exception) {
        runCatching { socket.close() }
        throw error
    }
}

internal fun discoverLgHosts(context: Context): List<String> {
    val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
    val lock = wifi?.createMulticastLock("quiet-lg")
    lock?.setReferenceCounted(false)
    lock?.acquire()
    val socket = DatagramSocket(null)
    return try {
        socket.reuseAddress = true
        socket.broadcast = true
        socket.bind(InetSocketAddress(0))
        val data = LG_SEARCH.toByteArray()
        val packet = DatagramPacket(
            data,
            data.size,
            InetAddress.getByName("239.255.255.250"),
            1900,
        )
        socket.send(packet)
        val found = LinkedHashSet<String>()
        val buf = ByteArray(2048)
        val deadline = System.currentTimeMillis() + 700
        while (System.currentTimeMillis() < deadline) {
            val reply = DatagramPacket(buf, buf.size)
            socket.soTimeout = (deadline - System.currentTimeMillis()).toInt().coerceAtLeast(200)
            try {
                socket.receive(reply)
            } catch (_: SocketTimeoutException) {
                break
            }
            val text = String(reply.data, 0, reply.length, Charsets.UTF_8)
            val host = locationHost(text) ?: reply.address?.hostAddress
            if (!host.isNullOrBlank()) found += host
        }
        found.toList()
    } catch (_: Exception) {
        emptyList()
    } finally {
        socket.close()
        if (lock?.isHeld == true) lock.release()
    }
}

internal fun locationHost(response: String): String? {
    val line = response.lineSequence().firstOrNull { it.startsWith("LOCATION:", ignoreCase = true) }
        ?: return null
    val url = line.substringAfter(':').trim()
    val withoutScheme = url.substringAfter("://")
    return withoutScheme.substringBefore('/').substringBefore(':').ifBlank { null }
}

private fun openLgSocket(host: String, port: Int, secure: Boolean): Socket {
    val raw = Socket()
    raw.connect(InetSocketAddress(host, port), 1_200)
    raw.soTimeout = 2_000
    if (!secure) return raw
    val trust = arrayOf<TrustManager>(object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    })
    val context = SSLContext.getInstance("TLS")
    context.init(null, trust, SecureRandom())
    return (context.socketFactory.createSocket(raw, host, port, true) as SSLSocket).also {
        it.soTimeout = 2_000
        it.startHandshake()
    }
}

private fun webSocketHandshake(host: String, port: Int, input: InputStream, output: OutputStream) {
    val key = Base64.getEncoder().encodeToString(Random.nextBytes(16))
    val request = "GET / HTTP/1.1\r\n" +
        "Host: $host:$port\r\n" +
        "Upgrade: websocket\r\n" +
        "Connection: Upgrade\r\n" +
        "Sec-WebSocket-Key: $key\r\n" +
        "Sec-WebSocket-Version: 13\r\n" +
        "\r\n"
    output.write(request.toByteArray())
    output.flush()
    val status = readHttpHeaders(input)
    if (!status.startsWith("HTTP/1.1 101")) error("lg handshake")
}

private fun readHttpHeaders(input: InputStream): String {
    val text = StringBuilder()
    while (!text.endsWith("\r\n\r\n") && text.length < 4096) {
        val byte = input.read()
        if (byte < 0) error("lg closed")
        text.append(byte.toChar())
    }
    return text.toString()
}

private fun readUntil(
    socket: Socket,
    input: InputStream,
    output: OutputStream,
    timeoutMs: Int,
    done: (String) -> Boolean,
): Boolean {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < deadline) {
        socket.soTimeout = (deadline - System.currentTimeMillis()).toInt().coerceIn(250, 1_000)
        val frame = try {
            readWsFrame(input, output)
        } catch (_: SocketTimeoutException) {
            continue
        } ?: return false
        if (frame.isNotEmpty() && done(frame)) return true
    }
    return false
}

private fun readWsFrame(input: InputStream, output: OutputStream): String? {
    val first = input.read()
    val second = input.read()
    if (first < 0 || second < 0) return null
    val opcode = first and 0x0f
    var length = second and 0x7f
    if (length == 126) {
        val hi = input.read()
        val lo = input.read()
        if (hi < 0 || lo < 0) return null
        length = (hi shl 8) or lo
    } else if (length == 127) {
        return null
    }
    val data = ByteArray(length)
    var offset = 0
    while (offset < length) {
        val read = input.read(data, offset, length - offset)
        if (read < 0) return null
        offset += read
    }
    if (opcode == 0x8) return null
    if (opcode == 0x9) {
        output.write(byteArrayOf(0x8A.toByte(), 0x80.toByte()) + Random.nextBytes(4))
        output.flush()
        return ""
    }
    if (opcode != 0x1) return ""
    return String(data, Charsets.UTF_8)
}

internal fun wsClientText(text: String): ByteArray {
    val payload = text.toByteArray(Charsets.UTF_8)
    val mask = Random.nextBytes(4)
    val header = when {
        payload.size < 126 -> byteArrayOf(0x81.toByte(), (0x80 or payload.size).toByte())
        payload.size < 65536 -> byteArrayOf(
            0x81.toByte(),
            (0x80 or 126).toByte(),
            (payload.size shr 8).toByte(),
            (payload.size and 0xFF).toByte(),
        )
        else -> error("lg message")
    }
    val masked = ByteArray(payload.size) { index ->
        (payload[index].toInt() xor mask[index % 4].toInt()).toByte()
    }
    return header + mask + masked
}

private fun registerPayload(clientKey: String?): String {
    val keyField = if (clientKey.isNullOrBlank()) "" else ""","client-key":${jsonQuote(clientKey)}"""
    return """{"type":"register","id":"register_0","payload":{"forcePairing":false,"pairingType":"PROMPT","manifest":$LG_MANIFEST$keyField}}"""
}

private fun requestPayload(id: String, uri: String, payload: String?): String {
    val body = if (payload == null) "" else ""","payload":$payload"""
    return """{"type":"request","id":"$id","uri":"$uri"$body}"""
}

private fun jsonQuote(value: String): String {
    val escaped = value.replace("\\", "\\\\").replace("\"", "\\\"")
    return "\"$escaped\""
}

private const val LG_MANIFEST =
    """{"manifestVersion":1,"appVersion":"1.1","signed":{"created":"20140509","appId":"com.lge.test","vendorId":"com.lge","localizedAppNames":{"":"LG Remote App","ko-KR":"리모컨 앱","zxx-XX":"ЛГ Rэмotэ Aпп"},"localizedVendorNames":{"":"LG Electronics"},"permissions":["TEST_SECURE","CONTROL_INPUT_TEXT","CONTROL_MOUSE_AND_KEYBOARD","READ_INSTALLED_APPS","READ_LGE_SDX","READ_NOTIFICATIONS","SEARCH","WRITE_SETTINGS","WRITE_NOTIFICATION_ALERT","CONTROL_POWER","READ_CURRENT_CHANNEL","READ_RUNNING_APPS","READ_UPDATE_INFO","UPDATE_FROM_REMOTE_APP","READ_LGE_TV_INPUT_EVENTS","READ_TV_CURRENT_TIME"],"serial":"2f930e2d2cfe083771f68e4fe7bb07"},"permissions":["LAUNCH","LAUNCH_WEBAPP","APP_TO_APP","CLOSE","TEST_OPEN","TEST_PROTECTED","CONTROL_INPUT_TEXT","CONTROL_MOUSE_AND_KEYBOARD","READ_INSTALLED_APPS","READ_LGE_SDX","READ_NOTIFICATIONS","SEARCH","WRITE_SETTINGS","WRITE_NOTIFICATION_ALERT","CONTROL_POWER","READ_CURRENT_CHANNEL","READ_RUNNING_APPS","READ_UPDATE_INFO","UPDATE_FROM_REMOTE_APP","READ_LGE_TV_INPUT_EVENTS","READ_TV_CURRENT_TIME"],"signatures":[{"signatureVersion":1,"signature":"eyJhbGdvcml0aG0iOiJSU0EtU0hBMjU2Iiwia2V5SWQiOiJ0ZXN0LXNpZ25pbmctY2VydCIsInNpZ25hdHVyZVZlcnNpb24iOjF9.hrVRgjCwXVvE2OOSpDZ58hR+59aFNwYDyjQgKk3auukd7pcegmE2CzPCa0bJ0ZsRAcKkCTJrWo5iDzNhMBWRyaMOv5zWSrthlf7jcTf7BM4dMmC4BFggCA=="}]}"""
