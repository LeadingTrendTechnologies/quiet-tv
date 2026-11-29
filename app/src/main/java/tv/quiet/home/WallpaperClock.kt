package tv.quiet.home

val WALLPAPERS: List<Pair<String, String>> = listOf(
    "coast.jpg" to "Foggy coast and pines",
    "desert.jpg" to "Desert mesas at dusk",
    "alpine.jpg" to "Alpine lake in the morning",
    "redwood.jpg" to "Redwood grove",
    "tide.jpg" to "Ocean at blue hour",
    "snow.jpg" to "Snowfield and ridgeline",
)

val WALLPAPER_INTERVALS_MIN: List<Int> = listOf(2, 5, 8, 15, 30, 60)

/** Saved when the idle clock is turned off. */
const val IDLE_OFF = -1L

const val DEFAULT_IDLE_MS = 2 * 60_000L

val IDLE_CHOICES_MS: List<Long> = listOf(
    30_000L,
    60_000L,
    DEFAULT_IDLE_MS,
    5 * 60_000L,
    10 * 60_000L,
    IDLE_OFF,
)

/** Null when the idle clock is off. Anything outside [IDLE_CHOICES_MS] falls back to two minutes. */
fun idleDelayMillis(saved: Long): Long? {
    if (saved == IDLE_OFF) return null
    return if (saved in IDLE_CHOICES_MS) saved else DEFAULT_IDLE_MS
}

fun backdropClip(wallpaperFile: String): String {
    val stem = wallpaperFile.substringBeforeLast('.').ifBlank { "coast" }
    return "$stem.mp4"
}

/** Audio files in assets/ambient. The generated tone beds are not part of this list. */
internal fun ambientSongs(names: Array<String>?): List<String> {
    return names.orEmpty()
        .filter { name ->
            val lower = name.lowercase()
            lower.endsWith(".mp3") || lower.endsWith(".m4a") || lower.endsWith(".ogg")
        }
        .sorted()
}

/**
 * An index in `0 until count`, never [current] when another choice exists.
 * [roll] is any integer and is folded into the legal range.
 */
fun randomOtherIndex(current: Int, count: Int, roll: Int): Int {
    if (count <= 1) return 0
    if (current !in 0 until count) {
        val mod = roll % count
        return if (mod < 0) mod + count else mod
    }
    val span = count - 1
    var pick = roll % span
    if (pick < 0) pick += span
    if (pick >= current) pick += 1
    return pick
}

const val DOCK_LIMIT = 12

/** Reserved dock entry for the Channels tile. It is not an installed package. */
const val CHANNELS_DOCK_ID = "tv.quiet.home.channels"

fun withChannelsTile(dock: List<String>): List<String> {
    if (CHANNELS_DOCK_ID in dock) return dock
    return dock + CHANNELS_DOCK_ID
}

fun keptDock(dock: List<String>, installed: (String) -> Boolean): List<String> {
    return dock.filter { it == CHANNELS_DOCK_ID || installed(it) }.distinct()
}

fun dockAppCount(dock: List<String>): Int = dock.count { it != CHANNELS_DOCK_ID }

/** Streaming apps, in the order they belong on a fresh dock. */
val DOCK_SEED = listOf(
    "com.google.android.youtube.tvunplugged",
    "com.apple.atve.androidtv.appletv",
    "com.netflix.ninja",
    "com.wbd.stream",
    "com.disney.disneyplus",
    "com.amazon.amazonvideo.livingroom",
    "com.hulu.livingroomplus",
    "com.peacocktv.peacockandroid",
    "com.google.android.youtube.tv",
    "tv.twitch.android.app",
    "com.cbs.ott",
    "com.tubitv",
)

fun moveDockItem(items: List<String>, from: Int, to: Int): List<String> {
    if (from == to || from !in items.indices || to !in items.indices) return items
    val next = items.toMutableList()
    next.add(to, next.removeAt(from))
    return next
}

fun seedDock(installed: Collection<String>, limit: Int = DOCK_LIMIT): List<String> {
    if (limit <= 0) return emptyList()
    val present = installed.toSet()
    return DOCK_SEED.filter { it in present }.distinct().take(limit)
}

fun wallpaperIndex(nowMillis: Long, anchorMillis: Long, intervalMillis: Long, count: Int): Int {
    if (count <= 0 || intervalMillis <= 0L) return 0
    val elapsed = (nowMillis - anchorMillis).coerceAtLeast(0L)
    return ((elapsed / intervalMillis) % count).toInt()
}

fun millisUntilNext(nowMillis: Long, anchorMillis: Long, intervalMillis: Long): Long {
    if (intervalMillis <= 0L) return 60_000L
    val elapsed = (nowMillis - anchorMillis).coerceAtLeast(0L)
    val into = elapsed % intervalMillis
    return (intervalMillis - into).coerceAtLeast(1L)
}
