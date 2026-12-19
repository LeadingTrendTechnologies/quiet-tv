package tv.quiet.home

import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.tv.TvContract
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.SupplicantState
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

internal data class TvSource(
    val id: String,
    val label: String,
)

internal data class WifiStatus(
    val label: String,
)

internal fun cleanSsid(raw: String?): String? {
    val value = raw?.trim()?.removeSurrounding("\"")?.trim().orEmpty()
    if (value.isEmpty() || value.equals("<unknown ssid>", ignoreCase = true)) return null
    return value
}

internal fun normalizeInputType(type: Int): Int = when (type) {
    2 -> TvInputInfo.TYPE_TUNER
    3 -> TvInputInfo.TYPE_COMPOSITE
    4 -> TvInputInfo.TYPE_SVIDEO
    5 -> TvInputInfo.TYPE_SCART
    6 -> TvInputInfo.TYPE_COMPONENT
    7 -> TvInputInfo.TYPE_VGA
    8 -> TvInputInfo.TYPE_DVI
    9 -> TvInputInfo.TYPE_HDMI
    10 -> TvInputInfo.TYPE_DISPLAY_PORT
    else -> type
}

internal fun isDeviceInput(type: Int, inputId: String, passthrough: Boolean = false): Boolean {
    if (passthrough || inputId.contains("/HW")) return true
    return when (normalizeInputType(type)) {
        TvInputInfo.TYPE_COMPOSITE,
        TvInputInfo.TYPE_SVIDEO,
        TvInputInfo.TYPE_SCART,
        TvInputInfo.TYPE_COMPONENT,
        TvInputInfo.TYPE_VGA,
        TvInputInfo.TYPE_DVI,
        TvInputInfo.TYPE_HDMI,
        TvInputInfo.TYPE_DISPLAY_PORT,
        -> true
        else -> false
    }
}

internal fun wifiPermissions(): Array<String> {
    return if (Build.VERSION.SDK_INT >= 33) {
        arrayOf(android.Manifest.permission.NEARBY_WIFI_DEVICES)
    } else {
        arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION)
    }
}

internal data class ListedInput(
    val id: String,
    val type: Int,
    val label: String,
)

internal fun broadcastInput(inputs: List<ListedInput>): ListedInput? {
    fun rank(input: ListedInput): Int {
        val type = normalizeInputType(input.type)
        val label = input.label.lowercase()
        val id = input.id.lowercase()
        if (type == TvInputInfo.TYPE_HDMI || "hdmi" in label || "hdmi" in id) return 0
        if ("antenna" in label || "antenna" in id || "live tv" in label || "livetv" in id) return 3
        if ("cable" in label || id == "cable" || id.endsWith("/cable")) return 2
        val tuner = type == TvInputInfo.TYPE_TUNER || "tuner" in id
        if (tuner && (id.contains("/hw") || id.contains("tvinput"))) return 2
        if (label == "tv" && tuner) return 2
        return 0
    }
    return inputs.maxByOrNull { rank(it) }?.takeIf { rank(it) > 0 }
}

internal fun broadcastInputId(context: Context): String? {
    val manager = context.getSystemService(TvInputManager::class.java) ?: return null
    val listed = manager.tvInputList.map { info ->
        ListedInput(info.id, info.type, loadedInputLabel(context, info))
    }
    return broadcastInput(listed)?.id
}

internal fun loadTvSources(context: Context): List<TvSource> {
    val manager = context.getSystemService(TvInputManager::class.java) ?: return emptyList()
    val listed = manager.tvInputList.mapNotNull { info ->
        if (!isDeviceInput(info.type, info.id, info.isPassthroughInput)) return@mapNotNull null
        ListedInput(info.id, normalizeInputType(info.type), loadedInputLabel(context, info))
    }
    return presentSources(listed)
}

internal fun presentSources(inputs: List<ListedInput>): List<TvSource> {
    val named = inputs.map { it to friendlyInputName(it) }
    var plainHdmi = 0
    val sources = named.map { (input, name) ->
        val title = if (name.equals("HDMI", ignoreCase = true)) {
            plainHdmi += 1
            "HDMI $plainHdmi"
        } else {
            name
        }
        TvSource(input.id, title) to input.type
    }
    return sources
        .sortedWith(compareBy({ sourceRank(it.first.label, it.second) }, { it.first.label }))
        .map { it.first }
}

internal fun friendlyInputName(input: ListedInput): String {
    val type = normalizeInputType(input.type)
    val loaded = input.label.trim().replace(Regex("""(?i)^HDMI\s*(\d+)$""")) {
        "HDMI ${it.groupValues[1]}"
    }
    val generic = loaded.isEmpty() || loaded.contains('/') || loaded.endsWith("Service")
    if (!generic) return loaded
    val hardware = Regex("""HW(\d+)$""").find(input.id)?.groupValues?.get(1)?.toIntOrNull()
    return when (type) {
        TvInputInfo.TYPE_HDMI -> when (hardware) {
            15 -> "HDMI 1"
            16 -> "HDMI 2"
            17 -> "HDMI 3"
            else -> "HDMI"
        }
        TvInputInfo.TYPE_TUNER -> "TV"
        TvInputInfo.TYPE_COMPOSITE -> "AV"
        else -> "Input"
    }
}

@Composable
internal fun rememberWifiLabel(): String {
    val context = LocalContext.current
    var label by remember { mutableStateOf(readWifiStatus(context).label) }
    DisposableEffect(context) {
        val main = Handler(Looper.getMainLooper())
        fun refresh() {
            main.post { label = readWifiStatus(context).label }
        }
        refresh()
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = refresh()
            override fun onLost(network: Network) = refresh()
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = refresh()
        }
        runCatching { manager.registerDefaultNetworkCallback(callback) }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) = refresh()
        }
        val filter = IntentFilter(WifiManager.WIFI_STATE_CHANGED_ACTION)
        if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            context.registerReceiver(receiver, filter)
        }
        onDispose {
            runCatching { manager.unregisterNetworkCallback(callback) }
            runCatching { context.unregisterReceiver(receiver) }
        }
    }
    return label
}

internal fun readWifiStatus(context: Context): WifiStatus {
    val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
        ?: return WifiStatus(context.getString(R.string.wifi_off))
    if (!wifi.isWifiEnabled) return WifiStatus(context.getString(R.string.wifi_off))
    val caps = context.getSystemService(ConnectivityManager::class.java)
        ?.let { manager -> manager.activeNetwork?.let { manager.getNetworkCapabilities(it) } }
    val info = runCatching { wifi.connectionInfo }.getOrNull()
    val fromTransport = if (Build.VERSION.SDK_INT >= 29) {
        (caps?.transportInfo as? WifiInfo)?.ssid
    } else {
        null
    }
    val ssid = cleanSsid(fromTransport) ?: cleanSsid(info?.ssid)
    val onWifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true ||
        info?.supplicantState == SupplicantState.COMPLETED
    return when {
        ssid != null -> WifiStatus(ssid)
        onWifi -> WifiStatus(context.getString(R.string.wifi_on))
        else -> WifiStatus(context.getString(R.string.wifi_none))
    }
}

internal fun openWifiSettings(context: Context) {
    context.startActivity(
        Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}

internal fun openAccessibilitySettings(context: Context) {
    val flags = Intent.FLAG_ACTIVITY_NEW_TASK
    val attempts = listOf(
        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(flags),
        Intent(Settings.ACTION_SETTINGS).addFlags(flags),
        context.packageManager.getLaunchIntentForPackage("com.android.tv.settings")?.addFlags(flags),
    )
    for (intent in attempts) {
        if (intent == null) continue
        try {
            context.startActivity(intent)
            return
        } catch (_: ActivityNotFoundException) {
            continue
        }
    }
    throw ActivityNotFoundException()
}

internal fun openDeviceSettings(context: Context) {
    val flags = Intent.FLAG_ACTIVITY_NEW_TASK
    val attempts = listOf(
        Intent(Settings.ACTION_SETTINGS).addFlags(flags),
        context.packageManager.getLaunchIntentForPackage("com.android.tv.settings")?.addFlags(flags),
    )
    for (intent in attempts) {
        if (intent == null) continue
        try {
            context.startActivity(intent)
            return
        } catch (_: ActivityNotFoundException) {
            continue
        }
    }
    throw ActivityNotFoundException()
}

internal fun openTvInput(context: Context, inputId: String) {
    val tcl = Intent()
        .setClassName("com.tcl.tv", "com.tcl.player.TVActivity")
        .putExtra("inputId", inputId)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(tcl)
        return
    } catch (_: ActivityNotFoundException) {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput(inputId))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

private fun loadedInputLabel(context: Context, info: TvInputInfo): String {
    val custom = runCatching { info.loadCustomLabel(context)?.toString() }.getOrNull()
    val loaded = runCatching { info.loadLabel(context)?.toString() }.getOrNull()
    return custom?.takeIf { it.isNotBlank() } ?: loaded.orEmpty()
}

private fun sourceRank(label: String, type: Int): Int {
    val port = Regex("""(?i)HDMI\s*(\d+)""").find(label)?.groupValues?.get(1)?.toIntOrNull()
    if (port != null) return port
    val kind = normalizeInputType(type)
    if (kind == TvInputInfo.TYPE_HDMI) return 50
    if (kind == TvInputInfo.TYPE_TUNER) return 80
    return 90
}
