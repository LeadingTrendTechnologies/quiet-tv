package tv.quiet.home

import android.content.Context

class DockStore(context: Context) {
    private val prefs = context.getSharedPreferences("quiet_dock", Context.MODE_PRIVATE)

    fun dock(): List<String> {
        return prefs.getString(KEY_DOCK, "").orEmpty()
            .split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
    }

    fun setDock(packages: List<String>) {
        prefs.edit().putString(KEY_DOCK, packages.distinct().joinToString("\n")).apply()
    }

    fun intervalMinutes(): Int {
        val saved = prefs.getInt(KEY_INTERVAL, DEFAULT_INTERVAL)
        return if (saved in WALLPAPER_INTERVALS_MIN) saved else DEFAULT_INTERVAL
    }

    fun anchorMillis(): Long {
        val saved = prefs.getLong(KEY_ANCHOR, 0L)
        if (saved > 0L) return saved
        val now = System.currentTimeMillis()
        prefs.edit().putLong(KEY_ANCHOR, now).apply()
        return now
    }

    fun setInterval(minutes: Int, anchor: Long) {
        prefs.edit()
            .putInt(KEY_INTERVAL, minutes)
            .putLong(KEY_ANCHOR, anchor)
            .apply()
    }

    fun hasLaunchedAnApp(): Boolean = prefs.getBoolean(KEY_LAUNCHED, false)

    fun markLaunched() {
        prefs.edit().putBoolean(KEY_LAUNCHED, true).apply()
    }

    fun dockSeeded(): Boolean = prefs.getBoolean(KEY_SEEDED, false)

    fun markDockSeeded() {
        prefs.edit().putBoolean(KEY_SEEDED, true).apply()
    }

    fun photoAccount(): String? = prefs.getString(KEY_PHOTO_ACCOUNT, null)?.trim()?.ifBlank { null }

    fun setPhotoAccount(name: String?) {
        prefs.edit()
            .putString(KEY_PHOTO_ACCOUNT, name?.trim().orEmpty())
            .putBoolean(KEY_PHOTOS_DECLINED, false)
            .apply()
    }

    fun photosDeclined(): Boolean = prefs.getBoolean(KEY_PHOTOS_DECLINED, false)

    fun setPhotosDeclined(declined: Boolean) {
        prefs.edit().putBoolean(KEY_PHOTOS_DECLINED, declined).apply()
    }

    fun sportsTeams(): List<String> {
        return prefs.getString(KEY_SPORTS, "").orEmpty()
            .split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
    }

    fun setSportsTeams(ids: List<String>) {
        prefs.edit()
            .putString(KEY_SPORTS, ids.distinct().joinToString("\n"))
            .apply()
    }

    fun idleMillis(): Long? {
        if (!prefs.contains(KEY_IDLE)) return DEFAULT_IDLE_MS
        return idleDelayMillis(prefs.getLong(KEY_IDLE, DEFAULT_IDLE_MS))
    }

    fun setIdleMillis(delay: Long?) {
        prefs.edit().putLong(KEY_IDLE, delay ?: IDLE_OFF).apply()
    }

    fun sleepEndsAt(): Long = prefs.getLong(KEY_SLEEP_ENDS, 0L)

    fun setSleepEndsAt(endsAt: Long) {
        prefs.edit().putLong(KEY_SLEEP_ENDS, endsAt.coerceAtLeast(0L)).apply()
    }

    fun sleepKeyCode(): Int? = sleepSavedKey(prefs.getInt(KEY_SLEEP_KEY, SLEEP_KEY_NONE))

    fun setSleepKeyCode(keyCode: Int?) {
        val saved = keyCode?.takeIf(::sleepKeyAssignable) ?: SLEEP_KEY_NONE
        prefs.edit().putInt(KEY_SLEEP_KEY, saved).apply()
    }

    fun channelsApp(): String? = prefs.getString(KEY_CHANNELS, null)?.trim()?.ifBlank { null }

    fun setChannelsApp(packageName: String?) {
        prefs.edit().putString(KEY_CHANNELS, packageName?.trim().orEmpty()).apply()
    }

    fun lgClientKey(): String? = prefs.getString(KEY_LG_KEY, null)?.trim()?.ifBlank { null }

    fun setLgClientKey(key: String?) {
        prefs.edit().putString(KEY_LG_KEY, key?.trim().orEmpty()).apply()
    }

    fun lgHost(): String? = prefs.getString(KEY_LG_HOST, null)?.trim()?.ifBlank { null }

    fun setLgHost(host: String?) {
        prefs.edit().putString(KEY_LG_HOST, host?.trim().orEmpty()).apply()
    }

    fun updatePromptDeclined(): Long = prefs.getLong(KEY_UPDATE_DECLINED, 0L)

    fun setUpdatePromptDeclined(versionCode: Long) {
        prefs.edit().putLong(KEY_UPDATE_DECLINED, versionCode).apply()
    }

    internal fun weatherPlace(): WeatherPlace? {
        if (!prefs.contains(KEY_WEATHER_AT)) return null
        val fetchedAt = prefs.getLong(KEY_WEATHER_AT, 0L)
        if (fetchedAt <= 0L) return null
        if (!prefs.contains(KEY_WEATHER_LAT) || !prefs.contains(KEY_WEATHER_LON)) return null
        val latitude = Double.fromBits(prefs.getLong(KEY_WEATHER_LAT, 0L))
        val longitude = Double.fromBits(prefs.getLong(KEY_WEATHER_LON, 0L))
        if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return null
        return WeatherPlace(latitude, longitude, fetchedAt)
    }

    internal fun setWeatherPlace(place: WeatherPlace) {
        prefs.edit()
            .putLong(KEY_WEATHER_LAT, place.latitude.toRawBits())
            .putLong(KEY_WEATHER_LON, place.longitude.toRawBits())
            .putLong(KEY_WEATHER_AT, place.fetchedAt)
            .apply()
    }

    companion object {
        const val DEFAULT_INTERVAL = 8
        private const val KEY_DOCK = "dock"
        private const val KEY_INTERVAL = "interval_min"
        private const val KEY_ANCHOR = "anchor"
        private const val KEY_LAUNCHED = "launched"
        private const val KEY_SEEDED = "seeded"
        private const val KEY_PHOTO_ACCOUNT = "photo_account"
        private const val KEY_PHOTOS_DECLINED = "photos_declined"
        private const val KEY_SPORTS = "sports_teams"
        private const val KEY_CHANNELS = "channels_app"
        private const val KEY_LG_KEY = "lg_client_key"
        private const val KEY_LG_HOST = "lg_host"
        private const val KEY_IDLE = "idle_ms"
        private const val KEY_SLEEP_ENDS = "sleep_ends_at"
        private const val KEY_SLEEP_KEY = "sleep_key"
        private const val KEY_UPDATE_DECLINED = "update_declined"
        private const val KEY_WEATHER_LAT = "weather_lat"
        private const val KEY_WEATHER_LON = "weather_lon"
        private const val KEY_WEATHER_AT = "weather_at"
    }
}
