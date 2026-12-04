package tv.quiet.home

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext

internal const val UPDATE_VERSION_URL =
    "https://github.com/LeadingTrendTechnologies/quiet-tv/releases/latest/download/version.json"
internal const val UPDATE_APK_URL =
    "https://github.com/LeadingTrendTechnologies/quiet-tv/releases/latest/download/quiet-home.apk"

internal const val UPDATE_CHECK_INTERVAL_MS = 24L * 60L * 60L * 1000L
internal const val UPDATE_PROMPT_DELAY_MS = 2_000L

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

internal sealed class UpdateOffer {
    data object Checking : UpdateOffer()
    data object Current : UpdateOffer()
    data class Available(val versionName: String) : UpdateOffer()
    data object Unreachable : UpdateOffer()
}

internal fun offerFromCheck(check: UpdateCheck, previous: UpdateOffer): UpdateOffer {
    return when (check) {
        is UpdateCheck.Ready -> UpdateOffer.Available(check.update.version.versionName)
        UpdateCheck.Current -> UpdateOffer.Current
        UpdateCheck.Failed -> when (previous) {
            is UpdateOffer.Available -> previous
            else -> UpdateOffer.Unreachable
        }
    }
}

internal enum class UpdatePhase {
    Download,
    Session,
    Install,
}

internal data class UpdateVisual(
    val active: Boolean = false,
    val fraction: Float? = null,
)

internal val updateVisual = MutableStateFlow(UpdateVisual())

internal val updateFailed = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

private val installInFlight = AtomicBoolean(false)

internal fun updateFraction(phase: UpdatePhase, completed: Long, total: Long): Float? {
    if (total <= 0L) return null
    val ratio = (completed.toDouble() / total.toDouble()).coerceIn(0.0, 1.0)
    val start: Double
    val end: Double
    when (phase) {
        UpdatePhase.Download -> {
            start = 0.0
            end = 0.80
        }
        UpdatePhase.Session -> {
            start = 0.80
            end = 0.95
        }
        UpdatePhase.Install -> {
            start = 0.95
            end = 1.0
        }
    }
    return (start + (end - start) * ratio).toFloat()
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
): Boolean {
    return homeIsClear(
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
}

internal suspend fun checkForUpdate(
    context: Context,
    reveal: () -> Boolean = { false },
    onProgress: (Float?) -> Unit = {},
): UpdateCheck {
    val body = try {
        withContext(Dispatchers.IO) { httpText(UPDATE_VERSION_URL) }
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
        withContext(Dispatchers.IO) { clearUpdateFiles(context) }
        return UpdateCheck.Current
    }
    val showing = reveal()
    val ready = withContext(Dispatchers.IO) {
        val dest = updateApk(context)
        val stamp = updateStamp(context)
        val stamped = stamp.takeIf { it.isFile }?.readText()?.trim()
        if (dest.isFile && dest.length() > 0L && stamped == remote.versionCode.toString()) {
            return@withContext DownloadedUpdate(dest, remote)
        }
        null
    }
    if (ready != null) {
        if (showing) onProgress(updateFraction(UpdatePhase.Session, 0, 1))
        return UpdateCheck.Ready(ready)
    }
    if (showing) onProgress(null)
    val partial = File(context.cacheDir, "$UPDATE_APK_NAME.partial")
    try {
        withContext(Dispatchers.IO) {
            httpToFile(UPDATE_APK_URL, partial) { fraction ->
                if (showing) onProgress(fraction)
            }
        }
    } catch (_: IOException) {
        partial.delete()
        return UpdateCheck.Failed
    }
    val stored = withContext(Dispatchers.IO) {
        storeDownload(context, partial, remote)
    }
    return if (stored == null) UpdateCheck.Failed else UpdateCheck.Ready(stored)
}

private fun storeDownload(context: Context, partial: File, remote: RemoteVersion): DownloadedUpdate? {
    val dest = updateApk(context)
    val stamp = updateStamp(context)
    if (partial.length() <= 0L) {
        partial.delete()
        return null
    }
    if (dest.exists() && !dest.delete()) {
        partial.delete()
        return null
    }
    if (!partial.renameTo(dest)) {
        try {
            partial.copyTo(dest, overwrite = true)
            partial.delete()
        } catch (_: IOException) {
            partial.delete()
            return null
        }
    }
    stamp.writeText(remote.versionCode.toString())
    return DownloadedUpdate(dest, remote)
}

private fun packageInfo(context: Context) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
    context.packageManager.getPackageInfo(
        context.packageName,
        PackageManager.PackageInfoFlags.of(0),
    )
} else {
    @Suppress("DEPRECATION")
    context.packageManager.getPackageInfo(context.packageName, 0)
}

internal fun installedVersionCode(context: Context): Long {
    val info = packageInfo(context)
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        info.longVersionCode
    } else {
        @Suppress("DEPRECATION")
        info.versionCode.toLong()
    }
}

internal fun installedVersionName(context: Context): String {
    return packageInfo(context).versionName?.trim().orEmpty()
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

internal fun commitSelfUpdate(
    context: Context,
    apk: File,
    onProgress: (Float?) -> Unit = {},
): Boolean {
    if (!apk.isFile || apk.length() <= 0L) throw IOException("update apk is missing")
    if (!installInFlight.compareAndSet(false, true)) return false
    val silent = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    try {
        try {
            commitSession(context, apk, silent, onProgress)
        } catch (error: SecurityException) {
            if (!silent) throw error
            commitSession(context, apk, userActionNotRequired = false, onProgress)
        }
        return true
    } catch (error: Exception) {
        installInFlight.set(false)
        throw error
    }
}

private fun commitSession(
    context: Context,
    apk: File,
    userActionNotRequired: Boolean,
    onProgress: (Float?) -> Unit,
) {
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
    var watcher: PackageInstaller.SessionCallback? = null
    try {
        session.openWrite("base.apk", 0, apk.length()).use { output ->
            apk.inputStream().use { input ->
                copyWithProgress(input, output, apk.length(), UpdatePhase.Session, onProgress)
            }
            output.flush()
            session.fsync(output)
        }
        watcher = watchInstall(context, sessionId, onProgress)
        onProgress(updateFraction(UpdatePhase.Install, 0, 1))
        val callback = Intent(context, UpdateResultReceiver::class.java).setPackage(context.packageName)
        var flags = PendingIntent.FLAG_UPDATE_CURRENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            flags = flags or PendingIntent.FLAG_MUTABLE
        }
        val pending = PendingIntent.getBroadcast(context, sessionId, callback, flags)
        session.commit(pending.intentSender)
    } catch (error: Exception) {
        watcher?.let { runCatching { installer.unregisterSessionCallback(it) } }
        runCatching { session.abandon() }
        throw error
    } finally {
        session.close()
    }
}

private fun watchInstall(
    context: Context,
    sessionId: Int,
    onProgress: (Float?) -> Unit,
): PackageInstaller.SessionCallback {
    val installer = context.packageManager.packageInstaller
    val callback = object : PackageInstaller.SessionCallback() {
        override fun onCreated(id: Int) = Unit

        override fun onBadgingChanged(id: Int) = Unit

        override fun onActiveChanged(id: Int, active: Boolean) = Unit

        override fun onProgressChanged(id: Int, progress: Float) {
            if (id != sessionId) return
            val completed = (progress.coerceIn(0f, 1f) * 1000).toLong()
            onProgress(updateFraction(UpdatePhase.Install, completed, 1000))
        }

        override fun onFinished(id: Int, success: Boolean) {
            if (id == sessionId) runCatching { installer.unregisterSessionCallback(this) }
        }
    }
    installer.registerSessionCallback(callback, Handler(Looper.getMainLooper()))
    return callback
}

class UpdateResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> launchConfirm(context, intent)
            PackageInstaller.STATUS_SUCCESS -> clearUpdateFiles(context)
            else -> {
                clearUpdateFiles(context)
                installInFlight.set(false)
                updateVisual.value = UpdateVisual()
                updateFailed.tryEmit(Unit)
            }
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

private fun httpToFile(url: String, dest: File, onProgress: (Float?) -> Unit) {
    val connection = open(url)
    try {
        if (connection.responseCode != HttpURLConnection.HTTP_OK) {
            throw IOException("HTTP ${connection.responseCode}")
        }
        val total = connection.contentLengthLong
        dest.outputStream().use { output ->
            connection.inputStream.use { input ->
                copyWithProgress(input, output, total, UpdatePhase.Download, onProgress)
            }
        }
    } finally {
        connection.disconnect()
    }
}

private fun copyWithProgress(
    input: InputStream,
    output: OutputStream,
    total: Long,
    phase: UpdatePhase,
    onProgress: (Float?) -> Unit,
) {
    val pump = ProgressPump(onProgress)
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    var copied = 0L
    while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        output.write(buffer, 0, count)
        copied += count
        pump.report(phase, copied, total)
    }
}

private class ProgressPump(private val onProgress: (Float?) -> Unit) {
    private var last = Float.NaN

    fun report(phase: UpdatePhase, copied: Long, total: Long) {
        val fraction = updateFraction(phase, copied, total)
        if (fraction == null) {
            if (!last.isNaN()) return
            last = -1f
            onProgress(null)
            return
        }
        if (last.isNaN() || last < 0f || fraction - last >= 0.01f || fraction >= 0.999f) {
            last = fraction
            onProgress(fraction)
        }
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
