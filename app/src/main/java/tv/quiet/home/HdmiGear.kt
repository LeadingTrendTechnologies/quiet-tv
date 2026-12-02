package tv.quiet.home

import android.content.Context

internal data class HdmiNeighbor(
    val name: String,
    val vendorId: Int,
)

data class ConnectedGear(
    val lg: Boolean,
    val sonos: Boolean,
) {
    companion object {
        val Absent = ConnectedGear(lg = false, sonos = false)
    }
}

internal const val LG_VENDOR_ID = 0x00E091
internal const val SONOS_VENDOR_ID = 0x000E58

internal fun isLgNeighbor(device: HdmiNeighbor): Boolean =
    device.vendorId == LG_VENDOR_ID || isLgName(device.name)

internal fun isSonosNeighbor(device: HdmiNeighbor): Boolean =
    device.vendorId == SONOS_VENDOR_ID || isSonosName(device.name)

internal fun isLgName(name: String): Boolean =
    name.trim().lowercase().split(Regex("[^a-z0-9]+")).any { it == "lg" }

internal fun isSonosName(name: String): Boolean =
    "sonos" in name.trim().lowercase()

internal fun connectedGear(devices: List<HdmiNeighbor>): ConnectedGear =
    ConnectedGear(
        lg = devices.any(::isLgNeighbor),
        sonos = devices.any(::isSonosNeighbor),
    )

/**
 * Devices on this TV's HDMI tree. An empty list means none were readable,
 * which counts as neither an LG nor a Sonos.
 */
internal fun hdmiNeighbors(context: Context): List<HdmiNeighbor> {
    return try {
        val manager = context.getSystemService("hdmi_control") ?: return emptyList()
        val method = manager.javaClass.methods.firstOrNull { candidate ->
            candidate.name == "getConnectedDevices" && candidate.parameterCount == 0
        } ?: return emptyList()
        val devices = method.invoke(manager) as? List<*> ?: return emptyList()
        devices.mapNotNull { device -> neighbor(device) }
    } catch (_: Exception) {
        emptyList()
    }
}

internal fun connectedGear(context: Context): ConnectedGear =
    connectedGear(hdmiNeighbors(context))

private fun neighbor(device: Any?): HdmiNeighbor? {
    if (device == null) return null
    val name = stringField(device, "getDisplayName")
        ?: stringField(device, "getDeviceName")
        ?: ""
    val vendorId = intField(device, "getVendorId") ?: 0
    return HdmiNeighbor(name, vendorId)
}

private fun stringField(target: Any, name: String): String? {
    val method = target.javaClass.methods.firstOrNull { candidate ->
        candidate.name == name && candidate.parameterCount == 0
    } ?: return null
    return method.invoke(target) as? String
}

private fun intField(target: Any, name: String): Int? {
    val method = target.javaClass.methods.firstOrNull { candidate ->
        candidate.name == name && candidate.parameterCount == 0
    } ?: return null
    return method.invoke(target) as? Int
}
