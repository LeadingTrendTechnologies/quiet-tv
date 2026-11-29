package tv.quiet.home

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable

data class TvApp(
    val packageName: String,
    val label: String,
)

private const val OWN_PACKAGE = "tv.quiet.home"

fun queryTvApps(pm: PackageManager): List<TvApp> {
    val found = LinkedHashMap<String, TvApp>()
    fun add(category: String) {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(category)
        for (info in pm.queryIntentActivities(intent, 0)) {
            val pkg = info.activityInfo?.packageName ?: continue
            if (pkg == OWN_PACKAGE || pkg in found) continue
            val label = info.loadLabel(pm)?.toString()?.trim().orEmpty().ifBlank { pkg }
            found[pkg] = TvApp(pkg, label)
        }
    }
    add(Intent.CATEGORY_LEANBACK_LAUNCHER)
    add(Intent.CATEGORY_LAUNCHER)
    return found.values.sortedBy { it.label.lowercase() }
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
