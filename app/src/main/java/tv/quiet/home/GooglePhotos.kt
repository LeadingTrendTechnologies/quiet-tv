package tv.quiet.home

import android.accounts.AccountManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

private const val PHOTOS_SCOPE = "oauth2:https://www.googleapis.com/auth/photoslibrary.readonly"
private const val PHOTOS_SEARCH = "https://photoslibrary.googleapis.com/v1/mediaItems:search"
private const val TAG = "QuietPhotos"

private val BASE_URL = Regex(""""baseUrl"\s*:\s*"([^"]+)"""")

fun favoriteBaseUrls(json: String): List<String> {
    return BASE_URL.findAll(json)
        .map { it.groupValues[1].replace("\\/", "/") }
        .distinct()
        .toList()
}

fun photoDownloadUrl(baseUrl: String): String {
    return baseUrl.substringBefore('=') + "=w1920-h1080"
}

fun chooseGoogleAccountIntent(): Intent {
    return AccountManager.newChooseAccountIntent(
        null,
        null,
        arrayOf("com.google"),
        "Quiet shows your Google Photos favorites behind the clock.",
        null,
        null,
        null,
    )
}

fun googleTvLauncherEnabled(context: Context): Boolean {
    return try {
        val state = context.packageManager.getApplicationEnabledSetting(
            "com.google.android.apps.tv.launcherx",
        )
        state != PackageManager.COMPONENT_ENABLED_STATE_DISABLED &&
            state != PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER &&
            state != PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED
    } catch (_: Exception) {
        false
    }
}

fun googleAccounts(context: Context): List<String> {
    return AccountManager.get(context).getAccountsByType("com.google").map { it.name }
}

sealed class PhotoAccess {
    data class Ready(val urls: List<String>) : PhotoAccess()
    data class Consent(val intent: Intent) : PhotoAccess()
    data object Unavailable : PhotoAccess()
}

fun requestFavoriteUrls(context: Context, accountName: String): PhotoAccess {
    val manager = AccountManager.get(context)
    val accounts = manager.getAccountsByType("com.google")
    Log.i(TAG, "visible accounts=${accounts.size}")
    val account = accounts.firstOrNull { it.name == accountName } ?: accounts.firstOrNull()
        ?: return PhotoAccess.Unavailable
    return try {
        val bundle = manager.getAuthToken(account, PHOTOS_SCOPE, null, false, null, null).result
        bundle.authIntent()?.let { intent ->
            Log.i(TAG, "consent ${intent.component?.className ?: intent.action}")
            return if (intent.needsDisabledLauncher(context)) {
                PhotoAccess.Unavailable
            } else {
                PhotoAccess.Consent(intent)
            }
        }
        val token = bundle.getString(AccountManager.KEY_AUTHTOKEN)
        if (token.isNullOrBlank()) {
            Log.i(TAG, "token missing")
            return PhotoAccess.Unavailable
        }
        try {
            PhotoAccess.Ready(searchFavoriteUrls(token))
        } catch (_: PhotoUnauthorized) {
            manager.invalidateAuthToken("com.google", token)
            PhotoAccess.Unavailable
        }
    } catch (error: Exception) {
        if (error is java.util.concurrent.CancellationException) throw error
        Log.w(TAG, "favorites unavailable: ${error.javaClass.simpleName}: ${error.message}")
        PhotoAccess.Unavailable
    }
}

fun cacheFavoritePhoto(context: Context, baseUrl: String): File? {
    val dir = File(context.cacheDir, "photo-favorites")
    if (!dir.isDirectory && !dir.mkdirs()) return null
    val dest = File(dir, cacheName(baseUrl))
    if (dest.isFile && dest.length() > 1_000L) return dest
    val part = File(dir, dest.name + ".part")
    return try {
        if (!download(photoDownloadUrl(baseUrl), part)) {
            part.delete()
            null
        } else if (part.length() < 1_000L) {
            part.delete()
            null
        } else if (!part.renameTo(dest)) {
            part.delete()
            null
        } else {
            dest
        }
    } catch (_: IOException) {
        part.delete()
        null
    }
}

private class PhotoUnauthorized : IOException()

private fun searchFavoriteUrls(token: String): List<String> {
    val connection = open(PHOTOS_SEARCH).apply {
        requestMethod = "POST"
        doOutput = true
        setRequestProperty("Authorization", "Bearer $token")
        setRequestProperty("Content-Type", "application/json")
    }
    val body = """{"pageSize":24,"filters":{"featureFilter":{"includedFeatures":["FAVORITES"]},"mediaTypeFilter":{"mediaTypes":["PHOTO"]}}}"""
    connection.outputStream.use { it.write(body.toByteArray()) }
    val code = connection.responseCode
    val text = (if (code in 200..299) connection.inputStream else connection.errorStream)
        ?.bufferedReader()
        ?.use { it.readText() }
        .orEmpty()
    connection.disconnect()
    if (code == 401) throw PhotoUnauthorized()
    if (code !in 200..299) {
        Log.w(TAG, "favorites http $code")
        throw IOException("photos $code")
    }
    return favoriteBaseUrls(text)
}

private fun download(url: String, dest: File): Boolean {
    val connection = open(url)
    val code = connection.responseCode
    if (code !in 200..299) {
        connection.disconnect()
        return false
    }
    connection.inputStream.use { input ->
        dest.outputStream().use { output -> input.copyTo(output) }
    }
    connection.disconnect()
    return true
}

private fun open(url: String): HttpURLConnection {
    return (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 20_000
        instanceFollowRedirects = true
    }
}

private fun cacheName(baseUrl: String): String {
    val core = baseUrl.substringAfterLast('/').substringBefore('=')
        .replace(Regex("[^A-Za-z0-9_-]"), "")
        .take(80)
    val name = if (core.length >= 8) core else baseUrl.hashCode().toUInt().toString(16)
    return "$name.jpg"
}

@Suppress("DEPRECATION")
private fun Bundle.authIntent(): Intent? = getParcelable(AccountManager.KEY_INTENT)

private fun Intent.needsDisabledLauncher(context: Context): Boolean {
    val pkg = component?.packageName ?: `package`.orEmpty()
    val cls = component?.className.orEmpty()
    val blocked = pkg == "com.google.android.apps.tv.launcherx" ||
        cls.contains("NoTouchAccountPicker") ||
        cls.contains("ProfileChooser")
    return blocked && !googleTvLauncherEnabled(context)
}
