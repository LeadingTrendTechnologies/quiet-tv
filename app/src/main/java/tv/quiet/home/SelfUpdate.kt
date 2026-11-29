package tv.quiet.home

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

internal const val UPDATE_VERSION_URL =
    "https://github.com/LeadingTrendTechnologies/quiet-tv/releases/latest/download/version.json"
internal const val UPDATE_APK_URL =
    "https://github.com/LeadingTrendTechnologies/quiet-tv/releases/latest/download/quiet-home.apk"

internal const val UPDATE_CHECK_INTERVAL_MS = 24L * 60L * 60L * 1000L
internal const val UPDATE_FIRST_CHECK_DELAY_MS = 15_000L
internal const val UPDATE_PROMPT_DELAY_MS = 2_000L
internal const val UPDATE_APPLY_DELAY_MS = 5_000L

private const val UPDATE_APK_NAME = "quiet-update.apk"
private const val UPDATE_STAMP_NAME = "quiet-update.code"
private const val VERSION_BODY_LIMIT = 4096

internal data class RemoteVersion(val versionCode: Long, val versionName: String)

internal data class DownloadedUpdate(val file: File, val version: RemoteVersion)

internal sealed class UpdateCheck {
    data object Current : UpdateCheck()
    data object Failed : UpdateCheck()
    data class Ready(val update: DownloadedUpdate) : UpdateCheck()
}

private val VERSION_CODE = Regex(""""versionCode"\s*:\s*(\d+)""")
private val VERSION_NAME = Regex(""""versionName"\s*:\s*"([^"]+)"""")

internal fun parseRemoteVersion(body: String): RemoteVersion? {
    val code = VERSION_CODE.find(body)?.groupValues?.get(1)?.toLongOrNull() ?: return null
    val name = VERSION_NAME.find(body)?.groupValues?.get(1)?.trim().orEmpty()
    if (code <= 0L || name.isEmpty()) return null
    return RemoteVersion(code, name)
}

internal fun isNewerRelease(remoteCode: Long, installedCode: Long): Boolean {
    return remoteCode > installedCode
}

internal fun homeIsClear(
    homeStarted: Boolean,
    onHomeShelf: Boolean,
    libraryOpen: Boolean,
    sportsOpen: Boolean,
    inputsOpen: Boolean,
    channelsOpen: Boolean,
    stationsOpen: Boolean,
    idlePickerOpen: Boolean,
    playing: Boolean,
    movingDock: Boolean,
): Boolean {
    return homeStarted &&
        onHomeShelf &&
        !libraryOpen &&
        !sportsOpen &&
        !inputsOpen &&
        !channelsOpen &&
        !stationsOpen &&
        !idlePickerOpen &&
        !playing &&
        !movingDock
}

internal fun canApplyUpdate(
    homeStarted: Boolean,
    onHomeShelf: Boolean,
    libraryOpen: Boolean,
    sportsOpen: Boolean,
    inputsOpen: Boolean,
    channelsOpen: Boolean,
    stationsOpen: Boolean,
    idlePickerOpen: Boolean,
    playing: Boolean,
    movingDock: Boolean,
    clockOnly: Boolean,
    idleEnabled: Boolean,
): Boolean {
    if (!homeIsClear(
            homeStarted,
            onHomeShelf,
            libraryOpen,
            sportsOpen,
            inputsOpen,
            channelsOpen,
            stationsOpen,
            idlePickerOpen,
            playing,
            movingDock,
        )
    ) {
        return false
    }
    return clockOnly || !idleEnabled
}

internal fun checkForUpdate(context: Context): UpdateCheck {
    val body = try {
        httpText(UPDATE_VERSION_URL)
    } catch (_: IOException) {
        return UpdateCheck.Failed
    }
    val remote = parseRemoteVersion(body) ?: return UpdateCheck.Failed
    val installed = try {
        installedVersionCode(context)
    } catch (_: PackageManager.NameNotFoundException) {
        return UpdateCheck.Failed
    }
    if (!isNewerRelease(remote.versionCode, installed)) {
        clearUpdateFiles(context)
        return UpdateCheck.Current
    }
    val dest = updateApk(context)
    val stamp = updateStamp(context)
    val stamped = stamp.takeIf { it.isFile }?.readText()?.trim()
    if (dest.isFile && dest.length() > 0L && stamped == remote.versionCode.toString()) {
        return UpdateCheck.Ready(DownloadedUpdate(dest, remote))
    }
    val partial = File(context.cacheDir, "$UPDATE_APK_NAME.partial")
    try {
        httpToFile(UPDATE_APK_URL, partial)
    } catch (_: IOException) {
        partial.delete()
        return UpdateCheck.Failed
    }
    if (partial.length() <= 0L) {
        partial.delete()
        return UpdateCheck.Failed
    }
    if (dest.exists() && !dest.delete()) {
        partial.delete()
        return UpdateCheck.Failed
    }
    if (!partial.renameTo(dest)) {
        try {
            partial.copyTo(dest, overwrite = true)
            partial.delete()
        } catch (_: IOException) {
            partial.delete()
            return UpdateCheck.Failed
        }
    }
    stamp.writeText(remote.versionCode.toString())
    return UpdateCheck.Ready(DownloadedUpdate(dest, remote))
}

internal fun installedVersionCode(context: Context): Long {
    val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.PackageInfoFlags.of(0),
        )
    } else {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(context.packageName, 0)
    }
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        info.longVersionCode
    } else {
        @Suppress("DEPRECATION")
        info.versionCode.toLong()
    }
}

internal fun canInstallUpdates(context: Context): Boolean {
    return runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)
}

internal fun installPermissionIntent(context: Context): Intent {
    return Intent(
        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
        Uri.parse("package:${context.packageName}"),
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}

internal fun commitSelfUpdate(context: Context, apk: File) {
    if (!apk.isFile || apk.length() <= 0L) throw IOException("update apk is missing")
    val silent = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    try {
        commitSession(context, apk, silent)
    } catch (error: SecurityException) {
        if (!silent) throw error
        commitSession(context, apk, userActionNotRequired = false)
    }
}

private fun commitSession(context: Context, apk: File, userActionNotRequired: Boolean) {
    val installer = context.packageManager.packageInstaller
    val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
        setAppPackageName(context.packageName)
        setSize(apk.length())
        if (userActionNotRequired && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
    }
    val sessionId = installer.createSession(params)
    val session = installer.openSession(sessionId)
    try {
        session.openWrite("base.apk", 0, apk.length()).use { output ->
            apk.inputStream().use { input -> input.copyTo(output) }
            output.flush()
            session.fsync(output)
        }
        val callback = Intent(context, UpdateResultReceiver::class.java).setPackage(context.packageName)
        var flags = PendingIntent.FLAG_UPDATE_CURRENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            flags = flags or PendingIntent.FLAG_MUTABLE
        }
        val pending = PendingIntent.getBroadcast(context, sessionId, callback, flags)
        session.commit(pending.intentSender)
    } catch (error: Exception) {
        runCatching { session.abandon() }
        throw error
    } finally {
        session.close()
    }
}

class UpdateResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> launchConfirm(context, intent)
            PackageInstaller.STATUS_SUCCESS -> clearUpdateFiles(context)
            else -> clearUpdateFiles(context)
        }
    }
}

private fun launchConfirm(context: Context, intent: Intent) {
    val confirm = confirmIntent(intent) ?: return
    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(confirm) }
}

private fun confirmIntent(intent: Intent): Intent? {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
    } else {
        @Suppress("DEPRECATION")
        intent.getParcelableExtra(Intent.EXTRA_INTENT)
    }
}

private fun updateApk(context: Context): File = File(context.cacheDir, UPDATE_APK_NAME)

private fun updateStamp(context: Context): File = File(context.cacheDir, UPDATE_STAMP_NAME)

private fun clearUpdateFiles(context: Context) {
    updateApk(context).delete()
    updateStamp(context).delete()
}

private fun httpText(url: String): String {
    val connection = open(url)
    try {
        if (connection.responseCode != HttpURLConnection.HTTP_OK) {
            throw IOException("HTTP ${connection.responseCode}")
        }
        connection.inputStream.use { input ->
            val bytes = readLimited(input, VERSION_BODY_LIMIT)
            if (bytes.size > VERSION_BODY_LIMIT) throw IOException("version file is too large")
            return bytes.toString(Charsets.UTF_8)
        }
    } finally {
        connection.disconnect()
    }
}

private fun httpToFile(url: String, dest: File) {
    val connection = open(url)
    try {
        if (connection.responseCode != HttpURLConnection.HTTP_OK) {
            throw IOException("HTTP ${connection.responseCode}")
        }
        dest.outputStream().use { output ->
            connection.inputStream.use { input -> input.copyTo(output) }
        }
    } finally {
        connection.disconnect()
    }
}

private fun open(url: String): HttpURLConnection {
    val connection = URL(url).openConnection() as HttpURLConnection
    connection.instanceFollowRedirects = true
    connection.useCaches = false
    connection.connectTimeout = 20_000
    connection.readTimeout = 30_000
    connection.setRequestProperty("User-Agent", "QuietHome")
    connection.setRequestProperty("Accept", "*/*")
    connection.setRequestProperty("Cache-Control", "no-cache")
    return connection
}

private fun readLimited(input: InputStream, limit: Int): ByteArray {
    val buffer = ByteArray(limit + 1)
    var total = 0
    while (total <= limit) {
        val count = input.read(buffer, total, limit + 1 - total)
        if (count <= 0) break
        total += count
    }
    return buffer.copyOf(total)
}
