package tv.quiet.home

val WALLPAPERS: List<Pair<String, String>> = listOf(
    "coast.jpg" to "Rocky coast and clear water",
    "desert.jpg" to "Desert dunes from above",
    "alpine.jpg" to "Alpine lake and peaks",
    "redwood.jpg" to "Pine forest and distant hills",
    "tide.jpg" to "Waves on a rocky shore",
    "snow.jpg" to "Snowfield and ridgeline",
    "canyon.jpg" to "River through a rugged canyon",
    "waterfall.jpg" to "Waterfall in a green forest",
    "meadow.jpg" to "Green hills and pastures",
    "fjord.jpg" to "Green fjord and still water",
    "clouds.jpg" to "Peaks above a sea of clouds",
    "autumn.jpg" to "Forest in fall color",
    "lagoon.jpg" to "Turquoise lagoon and limestone",
    "glacier.jpg" to "Snowy alpine glacier",
    "river.jpg" to "Wide river and forest",
    "rainforest.jpg" to "Mist over rainforest canopy",
    "savanna.jpg" to "African river and sandbars",
    "lavender.jpg" to "Lavender fields under cloud",
    "terraces.jpg" to "Rice terraces in a valley",
    "island.jpg" to "Islands in a calm sea",
)

/** Pinned release. App updates use `latest`, so these clips stay put. */
const val BACKDROP_CLIP_BASE =
    "https://github.com/LeadingTrendTechnologies/quiet-tv/releases/download/backdrops/"

fun backdropClipUrl(name: String): String = BACKDROP_CLIP_BASE + name

/**
 * Files that may stay in the backdrop folder: the clip on screen, the one
 * coming up, and the partial download of each.
 */
fun backdropFilesToKeep(playing: String?, upcoming: String?): Set<String> {
    val keep = linkedSetOf<String>()
    fun add(name: String?) {
        if (name.isNullOrBlank()) return
        keep += name
        keep += "$name.partial"
    }
    add(playing)
    add(upcoming)
    return keep
}

/** Video backdrops. Each name matches a still in [WALLPAPERS]. */
val BACKDROP_CLIPS: List<String> = listOf(
    "coast.mp4",
    "desert.mp4",
    "alpine.mp4",
    "redwood.mp4",
    "tide.mp4",
    "snow.mp4",
    "canyon.mp4",
    "waterfall.mp4",
    "meadow.mp4",
    "fjord.mp4",
    "clouds.mp4",
    "autumn.mp4",
    "lagoon.mp4",
    "glacier.mp4",
    "river.mp4",
    "rainforest.mp4",
    "savanna.mp4",
    "lavender.mp4",
    "terraces.mp4",
    "island.mp4",
)

enum class Season { WINTER, SPRING, SUMMER, AUTUMN }

/** Northern-hemisphere season for a calendar month, 1 through 12. */
fun seasonFor(month: Int): Season = when (month) {
    3, 4, 5 -> Season.SPRING
    6, 7, 8 -> Season.SUMMER
    9, 10, 11 -> Season.AUTUMN
    else -> Season.WINTER
}

private val WINTER_CLIPS = listOf(
    "snow.mp4",
    "glacier.mp4",
    "alpine.mp4",
    "clouds.mp4",
    "tide.mp4",
    "coast.mp4",
    "redwood.mp4",
    "canyon.mp4",
)

private val SPRING_CLIPS = listOf(
    "meadow.mp4",
    "waterfall.mp4",
    "river.mp4",
    "terraces.mp4",
    "fjord.mp4",
    "rainforest.mp4",
    "redwood.mp4",
    "clouds.mp4",
)

private val SUMMER_CLIPS = listOf(
    "coast.mp4",
    "island.mp4",
    "lagoon.mp4",
    "savanna.mp4",
    "desert.mp4",
    "lavender.mp4",
    "meadow.mp4",
    "canyon.mp4",
    "tide.mp4",
)

private val AUTUMN_CLIPS = listOf(
    "autumn.mp4",
    "river.mp4",
    "canyon.mp4",
    "redwood.mp4",
    "clouds.mp4",
    "alpine.mp4",
    "fjord.mp4",
)

fun clipsForSeason(season: Season): List<String> = when (season) {
    Season.WINTER -> WINTER_CLIPS
    Season.SPRING -> SPRING_CLIPS
    Season.SUMMER -> SUMMER_CLIPS
    Season.AUTUMN -> AUTUMN_CLIPS
}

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

/**
 * True while Quiet idle is showing and should keep Google TV Ambient Mode
 * from covering it. Same condition as the idle music: home is up, chrome is
 * hidden, and no update overlay is on screen.
 */
fun shouldHoldIdleScreen(
    chromeVisible: Boolean,
    homeStarted: Boolean,
    updating: Boolean,
): Boolean = homeStarted && !chromeVisible && !updating

fun backdropClip(wallpaperFile: String): String {
    val stem = wallpaperFile.substringBeforeLast('.').ifBlank { "coast" }
    return "$stem.mp4"
}

fun backdropPoster(clip: String?): String {
    val stem = clip?.substringBeforeLast('.')?.ifBlank { null } ?: "coast"
    return "$stem.jpg"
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

/**
 * Tile that should keep the cursor after a dock edit.
 * A move stays on the same package. A removal stays on the tile that slides into
 * that spot, or the last remaining tile. Null means the dock row itself is gone.
 */
fun dockFocusAfterEdit(dock: List<String>, packageName: String): String? {
    if (packageName in dock) return packageName
    return null
}

fun dockFocusAfterRemove(dock: List<String>, removed: String): String? {
    val index = dock.indexOf(removed)
    if (index < 0) return dock.firstOrNull()
    val remaining = dock.filterNot { it == removed }
    return remaining.getOrNull(index) ?: remaining.lastOrNull()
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
