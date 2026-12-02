package tv.quiet.home

import android.content.Context
import android.content.Intent
import android.media.tv.TvContract
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.net.URL

private val BROADCAST_TYPES = setOf(
    "TYPE_ATSC_T",
    "TYPE_ATSC_C",
    "TYPE_ATSC_M_H",
    "TYPE_DVB_T",
    "TYPE_DVB_T2",
    "TYPE_DVB_S",
    "TYPE_DVB_S2",
    "TYPE_DVB_C",
    "TYPE_DVB_C2",
    "TYPE_ISDB_T",
    "TYPE_ISDB_TB",
    "TYPE_ISDB_S",
    "TYPE_ISDB_C",
    "TYPE_NTSC",
    "TYPE_PAL",
    "TYPE_SECAM",
    "TYPE_DTMB",
)

data class LocalStation(
    val name: String,
    val number: String,
    val title: String = "",
    val startMillis: Long = 0L,
    val endMillis: Long = 0L,
    val artworkUri: String? = null,
    val channelId: Long? = null,
    val streamUrl: String? = null,
    val drm: Boolean = false,
)

data class HdhrChannel(
    val number: String,
    val name: String,
    val url: String,
    val drm: Boolean,
)

data class TvExternalInput(
    val id: String,
    val label: String,
)

fun isLocalTunerChannel(type: String?, inputId: String?, appLink: String?): Boolean {
    val kind = type?.trim().orEmpty()
    if (kind.isEmpty() || kind == "TYPE_PREVIEW") return false
    if (kind in BROADCAST_TYPES) return true
    if (kind == "TYPE_OTHER") {
        return !inputId.isNullOrBlank() && appLink.isNullOrBlank()
    }
    return false
}

fun parseLineup(json: String): List<HdhrChannel> {
    return jsonObjects(json).mapNotNull { obj ->
        val url = jsonStringField(obj, "URL") ?: return@mapNotNull null
        val tags = jsonStringField(obj, "Tags").orEmpty()
        HdhrChannel(
            number = jsonStringField(obj, "GuideNumber").orEmpty(),
            name = jsonStringField(obj, "GuideName").orEmpty().ifBlank { "Channel" },
            url = url,
            drm = tags.split(',').any { it.trim().equals("drm", ignoreCase = true) },
        )
    }
}

fun antennaInputId(inputs: List<TvExternalInput>): String? {
    fun rank(input: TvExternalInput): Int {
        val blob = "${input.id} ${input.label}".lowercase()
        val id = input.id.lowercase()
        if ("hdmi" in blob) return 0
        if ("antenna" in blob || "air" in blob || "live tv" in blob || "livetv" in blob) return 3
        if ("cable" in blob) return 2
        if (id in setOf("tv", "atv", "dtv", "cadtv", "sattv")) return 2
        if (blob.trim() == "tv") return 2
        return 0
    }
    return inputs.filter { rank(it) > 0 }.maxByOrNull { rank(it) }?.id
}

fun externalInputs(json: String): List<TvExternalInput> {
    val body = jsonArrayBody(json, "devices") ?: json
    return jsonObjects(body).mapNotNull { obj ->
        val id = jsonStringField(obj, "id") ?: return@mapNotNull null
        if (id == "inputs") return@mapNotNull null
        TvExternalInput(id = id, label = jsonStringField(obj, "label").orEmpty())
    }
}

fun mergeLocalStations(
    hdhr: List<LocalStation>,
    tuner: List<LocalStation>,
    limit: Int = 60,
): List<LocalStation> {
    val byKey = LinkedHashMap<String, LocalStation>()
    fun key(station: LocalStation) = station.number.trim().ifBlank { station.name }
    for (station in tuner) byKey[key(station)] = station
    for (station in hdhr) byKey[key(station)] = station
    return byKey.values
        .sortedWith(compareBy<LocalStation> { channelSortKey(it.number) }.thenBy { it.name })
        .take(limit)
}

fun channelSortKey(number: String): Double {
    val cleaned = number.trim()
    return cleaned.toDoubleOrNull()
        ?: cleaned.substringBefore('-').toDoubleOrNull()
        ?: Double.MAX_VALUE
}

fun loadLocalStations(context: Context, nowMillis: Long): List<LocalStation> {
    val hdhr = runCatching { loadHdhrStations() }.getOrDefault(emptyList())
    val tuner = runCatching { loadTunerStations(context, nowMillis) }.getOrDefault(emptyList())
    return mergeLocalStations(hdhr, tuner)
}

fun loadTunerStations(context: Context, nowMillis: Long): List<LocalStation> {
    val resolver = context.contentResolver
    val cursor = resolver.query(
        TvContract.Channels.CONTENT_URI,
        arrayOf(
            TvContract.Channels._ID,
            TvContract.Channels.COLUMN_DISPLAY_NAME,
            TvContract.Channels.COLUMN_DISPLAY_NUMBER,
            TvContract.Channels.COLUMN_TYPE,
            TvContract.Channels.COLUMN_INPUT_ID,
            TvContract.Channels.COLUMN_APP_LINK_INTENT_URI,
        ),
        null,
        null,
        null,
    ) ?: return emptyList()
    val stations = ArrayList<Pair<Long, LocalStation>>()
    cursor.use {
        val idCol = it.getColumnIndex(TvContract.Channels._ID)
        val nameCol = it.getColumnIndex(TvContract.Channels.COLUMN_DISPLAY_NAME)
        val numberCol = it.getColumnIndex(TvContract.Channels.COLUMN_DISPLAY_NUMBER)
        val typeCol = it.getColumnIndex(TvContract.Channels.COLUMN_TYPE)
        val inputCol = it.getColumnIndex(TvContract.Channels.COLUMN_INPUT_ID)
        val linkCol = it.getColumnIndex(TvContract.Channels.COLUMN_APP_LINK_INTENT_URI)
        while (it.moveToNext()) {
            if (idCol < 0) continue
            if (!isLocalTunerChannel(it.text(typeCol), it.text(inputCol), it.text(linkCol))) continue
            val channelId = it.getLong(idCol)
            stations += channelId to LocalStation(
                name = it.text(nameCol).ifBlank { "Channel" },
                number = it.text(numberCol),
                channelId = channelId,
            )
        }
    }
    if (stations.isEmpty()) return emptyList()
    val programs = currentPrograms(context, nowMillis)
    return stations.map { (channelId, station) ->
        val program = programs[channelId] ?: return@map station
        station.copy(
            title = program.title,
            startMillis = program.startMillis,
            endMillis = program.endMillis,
            artworkUri = program.artworkUri,
        )
    }
}

fun openTunerChannel(context: Context, channelId: Long) {
    context.startActivity(
        Intent(Intent.ACTION_VIEW, TvContract.buildChannelUri(channelId))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}

fun loadHdhrStations(): List<LocalStation> {
    return discoverHdhrLineups().flatMap { url ->
        val body = fetchText(url) ?: return@flatMap emptyList()
        parseLineup(body).map { channel ->
            LocalStation(
                name = channel.name,
                number = channel.number,
                streamUrl = channel.url,
                drm = channel.drm,
            )
        }
    }
}

internal fun discoverHdhrLineups(): List<String> {
    val hosts = LinkedHashSet<String>()
    val socket = DatagramSocket(null)
    try {
        socket.reuseAddress = true
        socket.broadcast = true
        socket.soTimeout = 800
        socket.bind(InetSocketAddress(0))
        val packet = hdhrDiscoverPacket()
        val targets = listOf("255.255.255.255")
        for (target in targets) {
            val data = DatagramPacket(packet, packet.size, InetAddress.getByName(target), 65001)
            runCatching { socket.send(data) }
        }
        val buf = ByteArray(2048)
        val deadline = System.currentTimeMillis() + 700
        while (System.currentTimeMillis() < deadline) {
            val reply = DatagramPacket(buf, buf.size)
            try {
                socket.soTimeout = (deadline - System.currentTimeMillis()).toInt().coerceAtLeast(150)
                socket.receive(reply)
            } catch (_: SocketTimeoutException) {
                break
            }
            val base = hdhrBaseUrl(reply.data, reply.length)
            val host = reply.address?.hostAddress
            hosts += base ?: host?.let { "http://$it" } ?: continue
        }
    } finally {
        socket.close()
    }
    return hosts.map { base ->
        val root = base.trimEnd('/')
        val discovered = fetchText("$root/discover.json")
        jsonStringField(discovered.orEmpty(), "LineupURL") ?: "$root/lineup.json"
    }.distinct()
}

internal fun hdhrDiscoverPacket(): ByteArray {
    val tags = byteArrayOf(
        0x01, 0x04, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
        0x02, 0x04, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
    )
    return byteArrayOf(0x00, 0x02, 0x00, tags.size.toByte()) + tags
}

internal fun hdhrBaseUrl(data: ByteArray, length: Int): String? {
    if (length < 4) return null
    var index = 4
    while (index + 2 <= length) {
        val tag = data[index].toInt() and 0xFF
        val size = data[index + 1].toInt() and 0xFF
        val start = index + 2
        val end = start + size
        if (end > length) return null
        if (tag == 0x2A && size > 0) {
            return String(data, start, size, Charsets.UTF_8).trim().trim('\u0000').ifBlank { null }
        }
        index = end
    }
    return null
}

private fun fetchText(url: String): String? {
    val connection = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 2500
        readTimeout = 4000
        instanceFollowRedirects = true
    }
    return try {
        if (connection.responseCode !in 200..299) return null
        connection.inputStream.bufferedReader().use { it.readText() }
    } catch (_: Exception) {
        null
    } finally {
        connection.disconnect()
    }
}

internal fun jsonArrayBody(json: String, key: String): String? {
    val marker = Regex(""""${Regex.escape(key)}"\s*:\s*\[""").find(json) ?: return null
    val start = marker.range.last + 1
    var depth = 1
    var inString = false
    var escape = false
    for (i in start until json.length) {
        val c = json[i]
        if (inString) {
            if (escape) {
                escape = false
            } else if (c == '\\') {
                escape = true
            } else if (c == '"') {
                inString = false
            }
            continue
        }
        when (c) {
            '"' -> inString = true
            '[' -> depth++
            ']' -> {
                depth--
                if (depth == 0) return json.substring(start, i)
            }
        }
    }
    return null
}

internal fun jsonObjects(json: String): List<String> {
    val objects = mutableListOf<String>()
    var depth = 0
    var start = -1
    var inString = false
    var escape = false
    for (i in json.indices) {
        val c = json[i]
        if (inString) {
            if (escape) {
                escape = false
            } else if (c == '\\') {
                escape = true
            } else if (c == '"') {
                inString = false
            }
            continue
        }
        when (c) {
            '"' -> inString = true
            '{' -> {
                if (depth == 0) start = i
                depth++
            }
            '}' -> {
                depth--
                if (depth == 0 && start >= 0) {
                    objects += json.substring(start, i + 1)
                    start = -1
                }
            }
        }
    }
    return objects
}

internal fun jsonStringField(obj: String, key: String): String? {
    val match = Regex(""""${Regex.escape(key)}"\s*:\s*"((?:\\.|[^"\\])*)"""").find(obj) ?: return null
    return match.groupValues[1]
        .replace("\\\"", "\"")
        .replace("\\\\", "\\")
        .replace("\\/", "/")
}
