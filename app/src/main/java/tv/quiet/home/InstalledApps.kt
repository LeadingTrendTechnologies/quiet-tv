package tv.quiet.home

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable

data class TvApp(
    val packageName: String,
    val label: String,
    val installed: Boolean = true,
)

private const val OWN_PACKAGE = "tv.quiet.home"
private const val ARCHIVED_ACTIVITY = "com.google.android.archive.ReactivateActivity"

/** Installed apps first, A to Z, then archived apps that are no longer installed. */
fun sortTvApps(apps: Collection<TvApp>): List<TvApp> {
    return apps.sortedWith(
        compareBy<TvApp> { !it.installed }.thenBy { it.label.lowercase() },
    )
}

/**
 * Apps page order: pinned apps in dock order, then other installed apps A to Z,
 * then apps that are no longer installed. The Channels tile is not an app.
 */
fun orderTvApps(apps: List<TvApp>, dock: List<String>): List<TvApp> {
    val byPackage = apps.associateBy { it.packageName }
    val pinned = mutableListOf<TvApp>()
    val pinnedIds = mutableSetOf<String>()
    for (id in dock) {
        if (id == CHANNELS_DOCK_ID || id in pinnedIds) continue
        val app = byPackage[id] ?: continue
        pinned += app
        pinnedIds += id
    }
    val installed = mutableListOf<TvApp>()
    val missing = mutableListOf<TvApp>()
    for (app in apps) {
        if (app.packageName in pinnedIds) continue
        if (app.installed) installed += app else missing += app
    }
    installed.sortBy { it.label.lowercase() }
    missing.sortBy { it.label.lowercase() }
    return pinned + installed + missing
}

fun queryTvApps(pm: PackageManager): List<TvApp> {
    val found = LinkedHashMap<String, TvApp>()
    fun add(category: String) {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(category)
        for (info in pm.queryIntentActivities(intent, 0)) {
            val activity = info.activityInfo ?: continue
            val pkg = activity.packageName ?: continue
            if (pkg == OWN_PACKAGE || pkg in found) continue
            val label = info.loadLabel(pm)?.toString()?.trim().orEmpty().ifBlank { pkg }
            val installed = activity.name != ARCHIVED_ACTIVITY
            found[pkg] = TvApp(pkg, label, installed)
        }
    }
    add(Intent.CATEGORY_LEANBACK_LAUNCHER)
    add(Intent.CATEGORY_LAUNCHER)
    return sortTvApps(found.values)
}

/** Wide TV artwork. Square launcher icons are the fallback when an app has no banner. */
fun tvBanner(pm: PackageManager, packageName: String): Drawable? {
    val leanback = pm.getLeanbackLaunchIntentForPackage(packageName)
    val activityBanner = leanback?.let { runCatching { pm.getActivityBanner(it) }.getOrNull() }
    if (activityBanner != null) return activityBanner
    return runCatching { pm.getApplicationBanner(packageName) }.getOrNull()
}

fun chosenChannelsApp(saved: String?, apps: List<TvApp>): TvApp? {
    val pkg = saved?.trim()?.ifBlank { null } ?: return null
    return apps.firstOrNull { it.packageName == pkg }
}

fun launchTvApp(context: Context, packageName: String) {
    val pm = context.packageManager
    val intent = pm.getLeanbackLaunchIntentForPackage(packageName)
        ?: pm.getLaunchIntentForPackage(packageName)
        ?: error("no launch intent")
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(intent)
}
