@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package tv.quiet.home

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.text.format.DateFormat
import android.view.ViewConfiguration
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal val Inter = FontFamily(
    Font(R.font.inter_light, FontWeight.Light),
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
)

internal val Ink = Color(0xFFF5F5F7)
internal val InkMuted = Color(0xC7F5F5F7)
private val Tile = RoundedCornerShape(18.dp)
private val DockTile = RoundedCornerShape(16.dp)
private val DockTileWidth = 164.dp
private val DockTileHeight = 92.dp

@Composable
fun QuietHome(
    homeArrivals: Int = 0,
    gear: ConnectedGear = ConnectedGear.Absent,
    onIdleScreenHold: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val store = remember { DockStore(context) }
    var dock by remember { mutableStateOf(withChannelsTile(store.dock())) }
    var intervalMin by remember { mutableIntStateOf(store.intervalMinutes()) }
    var anchor by remember { mutableLongStateOf(store.anchorMillis()) }
    var tick by remember { mutableIntStateOf(0) }
    var showLibrary by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var menuFocused by remember { mutableStateOf(false) }
    var menuReturn by remember { mutableStateOf(false) }
    var dockAction by remember { mutableStateOf<String?>(null) }
    val menuFocus = remember { FocusRequester() }
    var apps by remember { mutableStateOf<List<TvApp>?>(null) }
    var appsFailed by remember { mutableStateOf(false) }
    var loadGeneration by remember { mutableIntStateOf(0) }
    var loadClear by remember { mutableStateOf(true) }
    var dockArtwork by remember { mutableStateOf<Map<String, LoadedAppArtwork>>(emptyMap()) }
    var dockTimedOut by remember { mutableStateOf(false) }
    var dockShown by remember { mutableStateOf(false) }
    var dockSeedReady by remember { mutableStateOf(store.dockSeeded()) }
    var loadStartedAt by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    val dockState = rememberUpdatedState(dock)
    var notice by remember { mutableStateOf<String?>(null) }
    var launchedOnce by remember { mutableStateOf(store.hasLaunchedAnApp()) }
    var movingPackage by remember { mutableStateOf<String?>(null) }
    var dockEditing by remember { mutableStateOf(false) }
    var dockSnapshot by remember { mutableStateOf<List<String>?>(null) }
    var photoAccount by remember { mutableStateOf(store.photoAccount()) }
    var photoFiles by remember { mutableStateOf<List<File>>(emptyList()) }
    var photoNonce by remember { mutableIntStateOf(0) }
    var askedPhotos by remember { mutableStateOf(false) }
    var showSports by remember { mutableStateOf(false) }
    var showInputs by remember { mutableStateOf(false) }
    var showChannels by remember { mutableStateOf(false) }
    var showStations by remember { mutableStateOf(false) }
    var localStations by remember { mutableStateOf<List<LocalStation>>(emptyList()) }
    var playingUrl by remember { mutableStateOf<String?>(null) }
    var channelsBusy by remember { mutableStateOf(false) }
    var channelsPackage by remember { mutableStateOf(store.channelsApp()) }
    var tvSources by remember { mutableStateOf<List<TvSource>?>(null) }
    var sportsTeams by remember { mutableStateOf(store.sportsTeams()) }
    var scoreCards by remember { mutableStateOf<List<ScoreCard>>(emptyList()) }
    var weather by remember { mutableStateOf<LocalWeather?>(null) }
    var homeStarted by remember { mutableStateOf(false) }
    var idleDelay by remember { mutableStateOf(store.idleMillis()) }
    var showIdle by remember { mutableStateOf(false) }
    var sleepEndsAt by remember { mutableLongStateOf(store.sleepEndsAt()) }
    var sleepClock by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var sleepKey by remember { mutableStateOf(store.sleepKeyCode()) }
    var sleepListening by remember { mutableStateOf(false) }
    var showSleep by remember { mutableStateOf(false) }
    var chromeVisible by remember { mutableStateOf(true) }
    var interaction by remember { mutableIntStateOf(0) }
    var swallowWake by remember { mutableStateOf(false) }
    var appQuery by remember { mutableStateOf("") }
    var focusSearch by remember { mutableStateOf(false) }
    var voiceBusy by remember { mutableStateOf(false) }
    var pendingSpeech by remember { mutableStateOf<String?>(null) }
    var pendingUpdate by remember { mutableStateOf<DownloadedUpdate?>(null) }
    var updateOffer by remember { mutableStateOf<UpdateOffer>(UpdateOffer.Checking) }
    val installedVersion = remember {
        runCatching { installedVersionName(context) }.getOrDefault("")
    }
    var askInstallPermission by remember { mutableStateOf(false) }
    var updateAttempt by remember { mutableIntStateOf(0) }
    var sessionCommitted by remember { mutableStateOf(false) }
    val ambientFocus = remember { FocusRequester() }
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    fun placeDock() {
        movingPackage = null
        dockSnapshot = null
    }

    fun cancelDockMove() {
        dockSnapshot?.let {
            dock = it
            store.setDock(it)
        }
        placeDock()
    }

    LaunchedEffect(anchor, intervalMin) {
        while (true) {
            val wait = millisUntilNext(
                System.currentTimeMillis(),
                anchor,
                intervalMin * 60_000L,
            )
            delay(wait)
            tick++
        }
    }

    val season = remember(tick) { seasonFor(java.time.LocalDate.now().monthValue) }
    val backdropCount = if (photoFiles.isEmpty()) WALLPAPERS.size else photoFiles.size
    val index = remember(tick, anchor, intervalMin, backdropCount) {
        wallpaperIndex(
            System.currentTimeMillis(),
            anchor,
            intervalMin * 60_000L,
            backdropCount,
        )
    }

    val pickAccount = rememberLauncherForActivityResult(StartActivityForResult()) { result ->
        val name = result.data?.getStringExtra(android.accounts.AccountManager.KEY_ACCOUNT_NAME)
        if (!name.isNullOrBlank()) {
            store.setPhotoAccount(name)
            photoAccount = name
        }
    }
    val approvePhotos = rememberLauncherForActivityResult(StartActivityForResult()) {
        photoNonce++
    }

    LaunchedEffect(photoAccount, photoNonce) {
        if (store.photosDeclined() && photoNonce == 0) return@LaunchedEffect
        val saved = photoAccount
        if (saved.isNullOrBlank()) {
            val visible = withContext(Dispatchers.IO) { googleAccounts(context) }
            val name = visible.firstOrNull()
            if (name == null) {
                if (photoNonce > 0) notice = context.getString(R.string.photos_unavailable)
                return@LaunchedEffect
            }
            store.setPhotoAccount(name)
            photoAccount = name
            return@LaunchedEffect
        }
        val access = withContext(Dispatchers.IO) { requestFavoriteUrls(context, saved) }
        when (access) {
            is PhotoAccess.Consent -> {
                if (askedPhotos) return@LaunchedEffect
                askedPhotos = true
                approvePhotos.launch(access.intent)
            }
            is PhotoAccess.Ready -> {
                askedPhotos = false
                val ready = mutableListOf<File>()
                for (url in access.urls) {
                    val file = withContext(Dispatchers.IO) { cacheFavoritePhoto(context, url) }
                    if (file != null) {
                        ready += file
                        photoFiles = ready.toList()
                    }
                }
                if (access.urls.isEmpty()) {
                    notice = context.getString(R.string.photos_empty)
                } else if (ready.isEmpty()) {
                    notice = context.getString(R.string.photos_unavailable)
                }
            }
            PhotoAccess.Unavailable -> {
                store.setPhotosDeclined(true)
                notice = context.getString(R.string.photos_unavailable)
            }
        }
    }

    fun reloadApps(clear: Boolean = true) {
        appsFailed = false
        loadClear = clear
        if (clear) {
            apps = null
            dockArtwork = emptyMap()
            dockShown = false
        }
        dockTimedOut = false
        loadStartedAt = SystemClock.elapsedRealtime()
        loadGeneration++
    }

    val wifiLabel = rememberWifiLabel()
    val askWifi = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { }
    LaunchedEffect(Unit) {
        val missing = wifiPermissions().filter {
            context.checkSelfPermission(it) != android.content.pm.PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) askWifi.launch(missing.toTypedArray())
    }
    LaunchedEffect(homeStarted, showInputs) {
        if (!homeStarted && !showInputs) return@LaunchedEffect
        val loaded = withContext(Dispatchers.IO) { loadTvSources(context) }
        tvSources = loaded
        if (loaded.isEmpty()) showInputs = false
    }
    LaunchedEffect(showLibrary, showSports) {
        if (showLibrary || showSports) {
            showInputs = false
            showChannels = false
            showStations = false
            playingUrl = null
        }
    }

    LaunchedEffect(loadGeneration) {
        val clear = loadClear
        val deadline = loadStartedAt + APPS_READY_TIMEOUT_MS
        var waitMs = APPS_RETRY_START_MS
        var loaded = if (clear) null else apps
        while (isActive) {
            val queried = withContext(Dispatchers.IO) {
                runCatching { queryTvApps(context.packageManager) }.getOrNull()
            }
            if (queried != null) loaded = queried
            val currentDock = dockState.value
            val complete = appsQueryLooksComplete(loaded, currentDock)
            val timedOut = SystemClock.elapsedRealtime() >= deadline
            if (queried == null && loaded == null && timedOut) {
                appsFailed = true
                dockTimedOut = true
                break
            }
            if (loaded != null && (complete || timedOut)) {
                apps = if (complete) loaded else withDisplayLabels(loaded)
                appsFailed = false
                if (timedOut) dockTimedOut = true
                if (!clear && complete) {
                    val kept = keptDock(currentDock) { pkg ->
                        runCatching { context.packageManager.getApplicationInfo(pkg, 0) }.isSuccess
                    }
                    if (kept.size != currentDock.size) {
                        dock = kept
                        store.setDock(kept)
                    }
                }
                break
            }
            if (timedOut) {
                dockTimedOut = true
                break
            }
            delay(waitMs)
            waitMs = (waitMs * 2).coerceAtMost(APPS_RETRY_MAX_MS)
        }
    }

    LaunchedEffect(loadGeneration) {
        val wait = (loadStartedAt + APPS_READY_TIMEOUT_MS - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
        delay(wait)
        dockTimedOut = true
        apps?.let { current ->
            if (!appsQueryLooksComplete(current, dockState.value)) {
                apps = withDisplayLabels(current)
            }
        }
    }

    LaunchedEffect(loadGeneration, dockAppPackages(dock)) {
        val packages = dockAppPackages(dock)
        if (packages.isEmpty()) return@LaunchedEffect
        val deadline = loadStartedAt + APPS_READY_TIMEOUT_MS
        var waitMs = APPS_RETRY_START_MS
        var art = dockArtwork
        while (isActive) {
            val next = art.toMutableMap()
            var missing = false
            withContext(Dispatchers.IO) {
                for (pkg in packages) {
                    val cached = next[pkg]
                    if (cached?.bitmap != null) {
                        next[pkg] = cached.copy(settled = true)
                        continue
                    }
                    val loadedArt = loadAppArtwork(context.packageManager, pkg, wide = true)
                    next[pkg] = loadedArt
                    if (loadedArt.bitmap == null) missing = true
                }
            }
            art = next
            dockArtwork = next
            val timedOut = SystemClock.elapsedRealtime() >= deadline || dockTimedOut
            if (!missing || timedOut) {
                if (timedOut) {
                    dockArtwork = packages.associateWith { pkg ->
                        (next[pkg] ?: LoadedAppArtwork()).copy(settled = true)
                    } + next.filterKeys { it !in packages }
                }
                break
            }
            delay(waitMs)
            waitMs = (waitMs * 2).coerceAtMost(APPS_RETRY_MAX_MS)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    homeStarted = true
                    sleepEndsAt = store.sleepEndsAt()
                    sleepClock = System.currentTimeMillis()
                    sleepKey = store.sleepKeyCode()
                    SleepTimer.restore(context, store)
                    reloadApps(clear = false)
                }
                Lifecycle.Event.ON_STOP -> {
                    homeStarted = false
                    sleepListening = false
                    SleepService.stopListening()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            homeStarted = true
        }
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(homeStarted) {
        if (homeStarted && showLibrary) reloadApps(clear = false)
    }

    LaunchedEffect(sportsTeams, homeStarted) {
        if (!homeStarted || sportsTeams.isEmpty()) {
            if (sportsTeams.isEmpty()) scoreCards = emptyList()
            return@LaunchedEffect
        }
        var latest = scoreCards
        while (true) {
            val hour24 = DateFormat.is24HourFormat(context)
            latest = withContext(Dispatchers.IO) {
                refreshScoreCards(sportsTeams, latest, hour24 = hour24)
            }
            scoreCards = latest
            delay(60_000)
        }
    }

    LaunchedEffect(homeStarted) {
        if (!homeStarted) return@LaunchedEffect
        while (true) {
            val fahrenheit = usesFahrenheit(Locale.getDefault())
            val saved = store.weatherPlace()
            val refresh = withContext(Dispatchers.IO) {
                runCatching {
                    refreshLocalWeather(saved, System.currentTimeMillis(), fahrenheit)
                }.getOrNull()
            }
            if (refresh != null) {
                val place = refresh.place
                if (place != null && place != saved) store.setWeatherPlace(place)
                if (refresh.weather != null) weather = refresh.weather
            }
            delay(WEATHER_REFRESH_MS)
        }
    }

    LaunchedEffect(apps, dockTimedOut) {
        val loaded = apps ?: return@LaunchedEffect
        if (!appsQueryLooksComplete(loaded, dock) && !dockTimedOut) return@LaunchedEffect
        val appsOnly = dock.filter { it != CHANNELS_DOCK_ID }
        var next = dock
        if (!store.dockSeeded() && appsOnly.isEmpty()) {
            store.markDockSeeded()
            next = seedDock(loaded.map { it.packageName })
        }
        next = withChannelsTile(next)
        if (next != dock || next != store.dock()) {
            dock = next
            store.setDock(next)
        }
        dockSeedReady = true
    }

    fun openChannelsApp(pkg: String, label: String) {
        try {
            launchTvApp(context, pkg)
            launchedOnce = true
            store.markLaunched()
            notice = null
        } catch (_: ActivityNotFoundException) {
            notice = context.getString(R.string.couldnt_open, label)
        } catch (_: IllegalStateException) {
            notice = context.getString(R.string.couldnt_open, label)
        }
    }

    fun openStation(station: LocalStation) {
        when {
            station.drm -> {
                val chosen = chosenChannelsApp(channelsPackage, apps.orEmpty())
                if (chosen != null) {
                    openChannelsApp(chosen.packageName, chosen.label)
                } else {
                    notice = context.getString(R.string.channels_locked)
                }
            }
            !station.streamUrl.isNullOrBlank() -> playingUrl = station.streamUrl
            station.channelId != null -> {
                try {
                    openTunerChannel(context, station.channelId)
                } catch (_: ActivityNotFoundException) {
                    notice = context.getString(R.string.channels_failed)
                }
            }
            else -> notice = context.getString(R.string.channels_failed)
        }
    }

    fun openChosenChannels() {
        val saved = channelsPackage
        val chosen = chosenChannelsApp(saved, apps.orEmpty())
        when {
            chosen != null -> openChannelsApp(chosen.packageName, chosen.label)
            saved != null && apps == null -> openChannelsApp(saved, context.getString(R.string.tab_channels))
            else -> {
                showInputs = false
                showChannels = true
            }
        }
    }

    fun openChannelsTile() {
        if (channelsBusy) return
        channelsBusy = true
        showChannels = false
        showInputs = false
        val opening = context.getString(R.string.channels_opening)
        val allow = context.getString(R.string.channels_allow)
        notice = opening
        scope.launch {
            try {
                val here = withContext(Dispatchers.IO) {
                    runCatching { connectedGear(context) }.getOrDefault(ConnectedGear.Absent)
                }
                if (here.lg && store.lgClientKey().isNullOrBlank()) notice = allow
                val inputId = withContext(Dispatchers.IO) {
                    runCatching { broadcastInputId(context) }.getOrNull()
                }
                if (inputId != null) {
                    try {
                        openTvInput(context, inputId)
                        return@launch
                    } catch (_: ActivityNotFoundException) {
                    }
                }
                if (here.lg && withContext(Dispatchers.IO) { switchLgToAntenna(context, store) }) return@launch
                val stations = withContext(Dispatchers.IO) {
                    loadLocalStations(context, System.currentTimeMillis())
                }
                if (stations.isNotEmpty()) {
                    localStations = stations
                    showStations = true
                } else {
                    openChosenChannels()
                }
            } finally {
                channelsBusy = false
                if (notice == opening || notice == allow) notice = null
            }
        }
    }

    fun closeLibrary() {
        showLibrary = false
        showIdle = false
        showSleep = false
        sleepListening = false
        SleepService.stopListening()
        appQuery = ""
        focusSearch = false
        pendingSpeech = null
        if (notice == context.getString(R.string.photos_unavailable) ||
            notice == context.getString(R.string.photos_empty) ||
            notice == context.getString(R.string.voice_unavailable)
        ) {
            notice = null
        }
    }

    fun backToMenu(): Boolean {
        if (!menuReturn) return false
        menuReturn = false
        menuOpen = true
        return true
    }

    fun openFromMenu(block: () -> Unit) {
        menuOpen = false
        menuFocused = false
        menuReturn = true
        dockAction = null
        block()
    }

    fun returnToHome() {
        closeLibrary()
        showSports = false
        showInputs = false
        showChannels = false
        showStations = false
        showIdle = false
        showSleep = false
        sleepListening = false
        SleepService.stopListening()
        menuOpen = false
        menuFocused = false
        menuReturn = false
        dockAction = null
        playingUrl = null
        if (movingPackage != null) cancelDockMove()
    }

    LaunchedEffect(homeArrivals) {
        if (homeArrivals == 0) return@LaunchedEffect
        returnToHome()
    }

    val idleEligible = homeStarted &&
        !showLibrary &&
        !showSports &&
        !showInputs &&
        !showChannels &&
        !showStations &&
        !showIdle &&
        !showSleep &&
        !menuOpen &&
        dockAction == null &&
        playingUrl == null &&
        movingPackage == null &&
        idleDelay != null

    val homeClear = homeIsClear(
        homeStarted = homeStarted,
        onHomeShelf = !menuOpen && dockAction == null,
        libraryOpen = showLibrary,
        sportsOpen = showSports,
        inputsOpen = showInputs,
        channelsOpen = showChannels,
        stationsOpen = showStations,
        idlePickerOpen = showIdle || showSleep,
        playing = playingUrl != null,
        movingDock = movingPackage != null,
    )
    val updateClear = canApplyUpdate(
        homeStarted = homeStarted,
        onHomeShelf = !menuOpen && dockAction == null,
        libraryOpen = showLibrary,
        sportsOpen = showSports,
        inputsOpen = showInputs,
        channelsOpen = showChannels,
        stationsOpen = showStations,
        idlePickerOpen = showIdle || showSleep,
        playing = playingUrl != null,
        movingDock = movingPackage != null,
    )
    val updateState by updateVisual.collectAsState()
    val updating = updateState.active
    val holdIdleScreen = shouldHoldIdleScreen(
        chromeVisible = chromeVisible,
        homeStarted = homeStarted,
        updating = updating,
    )
    DisposableEffect(holdIdleScreen) {
        onIdleScreenHold(holdIdleScreen)
        onDispose { onIdleScreenHold(false) }
    }

    LaunchedEffect(idleEligible, interaction, idleDelay) {
        val wait = idleDelay
        if (!idleEligible || wait == null) {
            chromeVisible = true
            return@LaunchedEffect
        }
        chromeVisible = true
        delay(wait)
        chromeVisible = false
    }

    LaunchedEffect(sleepEndsAt, menuOpen, showSleep) {
        sleepClock = System.currentTimeMillis()
        while (sleepEndsAt > 0L) {
            val now = System.currentTimeMillis()
            sleepClock = now
            if (now >= sleepEndsAt) {
                SleepTimer.onAlarm(context, store)
                sleepEndsAt = store.sleepEndsAt()
                break
            }
            delay(15_000)
        }
    }

    LaunchedEffect(gear.lg, gear.sonos) {
        if (!gear.lg || !gear.sonos) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            runCatching { routeLgSoundToSonos(context, store) }
        }
    }

    fun shelfClearForUpdate(): Boolean {
        return canApplyUpdate(
            homeStarted = homeStarted,
            onHomeShelf = !menuOpen && dockAction == null,
            libraryOpen = showLibrary,
            sportsOpen = showSports,
            inputsOpen = showInputs,
            channelsOpen = showChannels,
            stationsOpen = showStations,
            idlePickerOpen = showIdle || showSleep,
            playing = playingUrl != null,
            movingDock = movingPackage != null,
        )
    }

    LaunchedEffect(homeStarted) {
        if (!homeStarted) {
            if (!sessionCommitted) updateVisual.value = UpdateVisual()
            return@LaunchedEffect
        }
        while (isActive) {
            if (updateVisual.value.active) {
                delay(UPDATE_CHECK_INTERVAL_MS)
                continue
            }
            val result = try {
                checkForUpdate(
                    context,
                    reveal = { canInstallUpdates(context) && shelfClearForUpdate() },
                    onProgress = onProgress@{ fraction ->
                        if (!isActive) return@onProgress
                        updateVisual.value = UpdateVisual(active = true, fraction = fraction)
                    },
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                UpdateCheck.Failed
            }
            if (!isActive) return@LaunchedEffect
            when (result) {
                is UpdateCheck.Ready -> pendingUpdate = result.update
                UpdateCheck.Current -> pendingUpdate = null
                UpdateCheck.Failed -> {
                    if (updateVisual.value.active && !sessionCommitted) {
                        updateVisual.value = UpdateVisual()
                    }
                }
            }
            updateOffer = offerFromCheck(result, updateOffer)
            delay(UPDATE_CHECK_INTERVAL_MS)
        }
    }

    LaunchedEffect(Unit) {
        updateFailed.collect {
            pendingUpdate = null
            sessionCommitted = false
            updateVisual.value = UpdateVisual()
            updateOffer = UpdateOffer.Unreachable
        }
    }

    LaunchedEffect(pendingUpdate, homeClear, chromeVisible) {
        val ready = pendingUpdate
        if (ready == null || !homeClear) {
            askInstallPermission = false
            return@LaunchedEffect
        }
        if (!chromeVisible) return@LaunchedEffect
        delay(UPDATE_PROMPT_DELAY_MS)
        if (canInstallUpdates(context)) {
            askInstallPermission = false
            return@LaunchedEffect
        }
        askInstallPermission = store.updatePromptDeclined() != ready.version.versionCode
    }

    LaunchedEffect(pendingUpdate, updateClear, updateAttempt) {
        val ready = pendingUpdate ?: return@LaunchedEffect
        if (sessionCommitted) return@LaunchedEffect
        if (!canInstallUpdates(context)) return@LaunchedEffect
        if (!updateClear && !updateVisual.value.active) return@LaunchedEffect
        askInstallPermission = false
        if (!updateVisual.value.active) {
            updateVisual.value = UpdateVisual(
                active = true,
                fraction = updateFraction(UpdatePhase.Session, 0, 1),
            )
        }
        val committed = try {
            withContext(NonCancellable) {
                val started = withContext(Dispatchers.IO) {
                    commitSelfUpdate(context, ready.file) { fraction ->
                        updateVisual.value = UpdateVisual(active = true, fraction = fraction)
                    }
                }
                if (started) {
                    sessionCommitted = true
                    pendingUpdate = null
                }
                started
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        if (committed == null) {
            sessionCommitted = false
            updateVisual.value = UpdateVisual()
            delay(60_000)
            updateAttempt++
        }
    }

    fun noteInteraction() {
        if (!chromeVisible) menuFocused = false
        interaction++
    }

    fun commitSpeech(raw: String, loaded: List<TvApp>) {
        val match = matchAppQuery(raw, loaded)
        appQuery = match.query
        val hit = match.launch ?: return
        openChannelsApp(hit.packageName, hit.label)
    }

    val voiceSearch = rememberLauncherForActivityResult(StartActivityForResult()) { result ->
        voiceBusy = false
        if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val spoken = recognizedSpeech(result.data) ?: return@rememberLauncherForActivityResult
        showSports = false
        showIdle = false
        showSleep = false
        sleepListening = false
        SleepService.stopListening()
        focusSearch = false
        showLibrary = true
        val loaded = apps
        if (loaded == null) {
            appQuery = appSearchText(spoken)
            pendingSpeech = spoken
        } else {
            commitSpeech(spoken, loaded)
        }
    }

    fun startVoiceSearch() {
        if (voiceBusy) return
        val intent = voiceSearchIntent(context.getString(R.string.search_prompt))
        if (intent.resolveActivity(context.packageManager) == null) {
            notice = context.getString(R.string.voice_unavailable)
            showSports = false
            focusSearch = true
            showLibrary = true
            return
        }
        voiceBusy = true
        if (runCatching { voiceSearch.launch(intent) }.isFailure) {
            voiceBusy = false
            notice = context.getString(R.string.voice_unavailable)
            showSports = false
            focusSearch = true
            showLibrary = true
        }
    }

    LaunchedEffect(apps, pendingSpeech) {
        val raw = pendingSpeech ?: return@LaunchedEffect
        val loaded = apps ?: return@LaunchedEffect
        pendingSpeech = null
        commitSpeech(raw, loaded)
    }

    val showUpdatePrompt = askInstallPermission && chromeVisible && homeClear && !updating

    LaunchedEffect(menuOpen, menuFocused) {
        if (menuOpen || !menuFocused) return@LaunchedEffect
        delay(40)
        runCatching { menuFocus.requestFocus() }
    }

    BackHandler(enabled = true) {
        when {
            updating -> Unit
            showUpdatePrompt -> {
                askInstallPermission = false
                pendingUpdate?.let { store.setUpdatePromptDeclined(it.version.versionCode) }
            }
            !chromeVisible -> noteInteraction()
            playingUrl != null -> playingUrl = null
            dockAction != null -> dockAction = null
            showStations -> showStations = false
            showChannels -> {
                showChannels = false
                backToMenu()
            }
            showIdle -> {
                showIdle = false
                backToMenu()
            }
            sleepListening -> {
                sleepListening = false
                SleepService.stopListening()
            }
            showSleep -> {
                showSleep = false
                backToMenu()
            }
            showInputs -> {
                showInputs = false
                backToMenu()
            }
            menuOpen -> {
                menuOpen = false
                menuFocused = true
            }
            showSports -> {
                showSports = false
                backToMenu()
            }
            showLibrary -> {
                closeLibrary()
                backToMenu()
            }
            movingPackage != null -> cancelDockMove()
            menuFocused -> menuFocused = false
        }
    }

    val chromeAlpha by animateFloatAsState(
        targetValue = if (chromeVisible) 1f else 0f,
        animationSpec = tween(durationMillis = 700, easing = LinearEasing),
        label = "chrome",
    )

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onPreviewKeyEvent { event ->
                if (isVolumeKey(event)) return@onPreviewKeyEvent false
                if (updating) return@onPreviewKeyEvent true
                if (isMicKey(event)) {
                    if (event.type == KeyEventType.KeyDown &&
                        event.nativeKeyEvent.repeatCount == 0
                    ) {
                        swallowWake = false
                        noteInteraction()
                        startVoiceSearch()
                    } else if (event.type == KeyEventType.KeyUp) {
                        swallowWake = false
                    }
                    return@onPreviewKeyEvent true
                }
                if (swallowWake) {
                    if (event.type == KeyEventType.KeyUp) swallowWake = false
                    return@onPreviewKeyEvent true
                }
                val down = event.type == KeyEventType.KeyDown &&
                    event.nativeKeyEvent.repeatCount == 0
                if (!chromeVisible) {
                    if (down) {
                        swallowWake = true
                        noteInteraction()
                    }
                    true
                } else {
                    if (down) noteInteraction()
                    false
                }
            },
    ) {
        WallpaperLayer(index, photoFiles, clipsForSeason(season))
        Vignette()
        ClockBlock(
            cards = scoreCards,
            weather = weather,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 58.dp, top = 42.dp),
        )
        MenuPill(
            focusRequester = menuFocus,
            enabled = chromeVisible &&
                !showLibrary &&
                !showSports &&
                !showInputs &&
                !showChannels &&
                !showIdle &&
                !showSleep &&
                !menuOpen &&
                !dockEditing &&
                dockAction == null &&
                !showUpdatePrompt &&
                !updating &&
                playingUrl == null &&
                !showStations,
            onOpen = { menuOpen = true },
            onDown = { menuFocused = false },
            onFocused = { menuFocused = it },
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 48.dp, end = 48.dp)
                .graphicsLayer { alpha = chromeAlpha },
        )
        if (!notice.isNullOrBlank() && !showLibrary) {
            Notice(
                notice.orEmpty(),
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 118.dp)
                    .graphicsLayer { alpha = chromeAlpha },
            )
        }
        val dockPackages = dockAppPackages(dock)
        val dockArtReady = dockPackages.all { dockArtwork[it]?.settled == true }
        val dockPrepared = dockSeedReady &&
            apps != null &&
            dockLabelsReady(dock, apps) &&
            dockArtReady
        val dockReady = dockTimedOut || dockShown || dockPrepared
        SideEffect {
            if (dockPrepared || dockTimedOut) dockShown = true
        }
        if (playingUrl == null && !showStations) Dock(
            dock = dock,
            apps = apps.orEmpty(),
            ready = dockReady,
            artwork = dockArtwork,
            showHint = dock.isNotEmpty() && !launchedOnce && !showLibrary,
            takeFocus = chromeVisible && !showLibrary && !showSports && !showInputs && !showChannels && !showStations && !showIdle && !showSleep && !menuOpen && playingUrl == null && !menuFocused && !showUpdatePrompt && !updating,
            movingPackage = movingPackage,
            actionFor = dockAction,
            focusEnabled = !showLibrary && !showSports && chromeVisible && !showUpdatePrompt && !updating && dockAction == null && !menuOpen,
            onOpenLibrary = { showLibrary = true },
            onLaunch = { pkg, label ->
                try {
                    launchTvApp(context, pkg)
                    launchedOnce = true
                    store.markLaunched()
                    notice = null
                } catch (_: ActivityNotFoundException) {
                    notice = context.getString(R.string.couldnt_open, label)
                } catch (_: IllegalStateException) {
                    notice = context.getString(R.string.couldnt_open, label)
                }
            },
            onStartMove = { pkg ->
                dockEditing = true
                if (movingPackage == pkg) {
                    placeDock()
                } else {
                    dockSnapshot = dock
                    movingPackage = pkg
                }
            },
            onShift = { direction ->
                val pkg = movingPackage ?: return@Dock
                val from = dock.indexOf(pkg)
                val to = from + direction
                if (from < 0 || to !in dock.indices) return@Dock
                dock = moveDockItem(dock, from, to)
                store.setDock(dock)
            },
            onPlace = { placeDock() },
            onCancelMove = { cancelDockMove() },
            onRemove = { pkg ->
                if (pkg == CHANNELS_DOCK_ID) return@Dock
                dock = dock.filterNot { it == pkg }
                store.setDock(dock)
                placeDock()
            },
            onChannels = { openChannelsTile() },
            onChannelsPick = {
                showInputs = false
                showStations = false
                menuReturn = false
                showChannels = true
            },
            onOpenActions = { dockAction = it },
            onCloseActions = { dockAction = null },
            onEditing = { dockEditing = it },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 36.dp)
                .graphicsLayer { alpha = chromeAlpha }
                .onPreviewKeyEvent { event ->
                    if (dockAction != null) return@onPreviewKeyEvent false
                    if (movingPackage != null && event.key == Key.DirectionUp) {
                        return@onPreviewKeyEvent true
                    }
                    if (!showLibrary &&
                        movingPackage == null &&
                        event.type == KeyEventType.KeyDown &&
                        event.key == Key.DirectionUp
                    ) {
                        menuFocused = true
                        runCatching { menuFocus.requestFocus() }
                        true
                    } else {
                        false
                    }
                },
        )
        else if (playingUrl == null && showStations) {
            LocalStationRow(
                stations = localStations,
                onOpen = { openStation(it) },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .graphicsLayer { alpha = chromeAlpha }
                    .onPreviewKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp) {
                            showStations = false
                            true
                        } else {
                            false
                        }
                    },
            )
        }
        playingUrl?.let { stream ->
            ChannelPlayer(
                url = stream,
                onDone = { playingUrl = null },
                onFailed = {
                    playingUrl = null
                    notice = context.getString(R.string.channels_failed)
                },
            )
        }
        if (menuOpen && !showLibrary && !showSports && !showInputs && !showChannels && !showIdle && !showSleep) {
            HomeMenu(
                showInput = !tvSources.isNullOrEmpty(),
                wifiLabel = wifiLabel,
                idleDetail = idleChoiceLabel(idleDelay),
                sleepDetail = sleepMenuDetail(sleepEndsAt, sleepClock),
                onApps = { openFromMenu { showLibrary = true } },
                onInput = {
                    openFromMenu {
                        showChannels = false
                        showInputs = true
                    }
                },
                onSettings = {
                    menuOpen = false
                    menuReturn = false
                    try {
                        openDeviceSettings(context)
                    } catch (_: ActivityNotFoundException) {
                        notice = context.getString(R.string.settings_failed)
                    }
                },
                onWifi = {
                    menuOpen = false
                    menuReturn = false
                    try {
                        openWifiSettings(context)
                    } catch (_: ActivityNotFoundException) {
                        notice = context.getString(R.string.wifi_failed)
                    }
                },
                onSports = { openFromMenu { showSports = true } },
                onIdle = { openFromMenu { showIdle = true } },
                onSleep = { openFromMenu { showSleep = true } },
                versionLabel = if (installedVersion.isBlank()) {
                    stringResource(R.string.app_name)
                } else {
                    stringResource(R.string.version_quiet, installedVersion)
                },
                versionDetail = when (updateOffer) {
                    UpdateOffer.Checking -> stringResource(R.string.version_checking)
                    UpdateOffer.Current -> stringResource(R.string.version_current)
                    UpdateOffer.Unreachable -> stringResource(R.string.version_unavailable)
                    is UpdateOffer.Available -> null
                },
                updateDetail = (updateOffer as? UpdateOffer.Available)?.versionName,
                onUpdate = {
                    menuOpen = false
                    menuFocused = false
                    menuReturn = false
                    if (!canInstallUpdates(context)) {
                        try {
                            context.startActivity(installPermissionIntent(context))
                        } catch (_: ActivityNotFoundException) {
                            notice = context.getString(R.string.update_allow_failed)
                        }
                    } else {
                        val fraction = updateVisual.value.fraction
                            ?: updateFraction(UpdatePhase.Session, 0, 1)
                        updateVisual.value = UpdateVisual(active = true, fraction = fraction)
                    }
                },
                onClose = {
                    menuOpen = false
                    menuFocused = true
                },
            )
        }
        if (showChannels && !showLibrary && !showSports) {
            ChannelsPicker(
                apps = apps,
                failed = appsFailed,
                onPick = { app ->
                    channelsPackage = app.packageName
                    store.setChannelsApp(app.packageName)
                    showChannels = false
                    menuReturn = false
                },
                onClose = {
                    showChannels = false
                    backToMenu()
                },
            )
        }
        if (showInputs && !showLibrary && !showSports && !showChannels) {
            InputMenu(
                sources = tvSources,
                onPick = { source ->
                    showInputs = false
                    menuReturn = false
                    try {
                        openTvInput(context, source.id)
                    } catch (_: ActivityNotFoundException) {
                        notice = context.getString(R.string.input_failed)
                    }
                },
                onClose = {
                    showInputs = false
                    backToMenu()
                },
            )
        }
        if (showSports) {
            SportsScreen(
                followed = sportsTeams,
                onFollowed = { teams ->
                    sportsTeams = teams
                    store.setSportsTeams(teams)
                },
                onClose = {
                    showSports = false
                    backToMenu()
                },
            )
        } else if (showLibrary) {
            AppsLibrary(
                apps = apps,
                failed = appsFailed,
                dock = dock,
                query = appQuery,
                onQuery = {
                    pendingSpeech = null
                    appQuery = it
                },
                focusSearch = focusSearch,
                onRetry = { reloadApps() },
                onTogglePin = { pkg ->
                    dock = if (pkg in dock) {
                        dock.filterNot { it == pkg }
                    } else if (dockAppCount(dock) >= DOCK_LIMIT) {
                        notice = context.getString(R.string.dock_full)
                        dock
                    } else {
                        dock + pkg
                    }
                    store.setDock(dock)
                },
                onLaunch = { pkg, label ->
                    try {
                        launchTvApp(context, pkg)
                        launchedOnce = true
                        store.markLaunched()
                    } catch (_: ActivityNotFoundException) {
                        notice = context.getString(R.string.couldnt_open, label)
                    } catch (_: IllegalStateException) {
                        notice = context.getString(R.string.couldnt_open, label)
                    }
                },
                onSearchPlay = { words ->
                    val opened = playStoreSearchIntents(words).any { intent ->
                        runCatching { context.startActivity(intent) }.isSuccess
                    }
                    if (!opened) notice = context.getString(R.string.play_failed)
                },
                notice = notice,
                onUninstall = { pkg ->
                    try {
                        context.startActivity(uninstallIntent(pkg))
                    } catch (_: ActivityNotFoundException) {
                        notice = context.getString(R.string.uninstall_failed)
                    }
                },
            )
        }
        if (showIdle && !showLibrary && !showSports) {
            IdlePicker(
                selected = idleDelay,
                onPick = { choice ->
                    idleDelay = choice
                    store.setIdleMillis(choice)
                    showIdle = false
                    menuReturn = false
                },
                onClose = {
                    showIdle = false
                    backToMenu()
                },
            )
        }
        if (showSleep && !showLibrary && !showSports && sleepListening) {
            SleepListenCard(
                onCancel = {
                    sleepListening = false
                    SleepService.stopListening()
                },
            )
            LaunchedEffect(sleepListening) {
                delay(15_000)
                if (!sleepListening) return@LaunchedEffect
                sleepListening = false
                SleepService.stopListening()
                notice = context.getString(R.string.sleep_key_missed)
            }
        }
        if (showSleep && !showLibrary && !showSports && !sleepListening) {
            SleepPicker(
                remaining = sleepRemainingMillis(sleepEndsAt, sleepClock),
                remoteDetail = sleepKey?.let(::sleepKeyLabel) ?: stringResource(R.string.sleep_remote_unset),
                remoteSet = sleepKey != null,
                onPick = { choice ->
                    if (choice == null) {
                        SleepTimer.cancel(context, store)
                        sleepEndsAt = 0L
                        showSleep = false
                        menuReturn = false
                    } else if (!sleepServiceEnabled(context)) {
                        notice = context.getString(R.string.sleep_need_service)
                        showSleep = false
                        menuReturn = false
                        try {
                            openAccessibilitySettings(context)
                        } catch (_: ActivityNotFoundException) {
                            notice = context.getString(R.string.sleep_settings_failed)
                        }
                    } else {
                        SleepTimer.start(context, store, choice)
                        sleepEndsAt = store.sleepEndsAt()
                        sleepClock = System.currentTimeMillis()
                        showSleep = false
                        menuReturn = false
                    }
                },
                onRemote = {
                    if (!sleepServiceEnabled(context)) {
                        notice = context.getString(R.string.sleep_need_service_remote)
                        try {
                            openAccessibilitySettings(context)
                        } catch (_: ActivityNotFoundException) {
                            notice = context.getString(R.string.sleep_settings_failed)
                        }
                    } else {
                        val started = SleepService.listenForKey(
                            onReserved = {
                                notice = context.getString(R.string.sleep_key_reserved)
                            },
                            onKey = { code ->
                                sleepListening = false
                                if (code == null) return@listenForKey
                                store.setSleepKeyCode(code)
                                sleepKey = store.sleepKeyCode()
                            },
                        )
                        if (started) {
                            notice = null
                            sleepListening = true
                        } else {
                            notice = context.getString(R.string.sleep_need_service_remote)
                        }
                    }
                },
                onClearRemote = {
                    store.setSleepKeyCode(null)
                    sleepKey = null
                },
                onClose = {
                    showSleep = false
                    backToMenu()
                },
            )
        }
        if (showUpdatePrompt) {
            UpdateAllow(
                onAllow = {
                    try {
                        context.startActivity(installPermissionIntent(context))
                    } catch (_: ActivityNotFoundException) {
                        notice = context.getString(R.string.update_allow_failed)
                    }
                },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 156.dp),
            )
        }
        if (!chromeVisible) {
            Box(
                Modifier
                    .fillMaxSize()
                    .focusRequester(ambientFocus)
                    .focusable()
                    .pointerInput(Unit) {
                        detectTapGestures { noteInteraction() }
                    },
            )
            LaunchedEffect(Unit) {
                delay(50)
                runCatching { ambientFocus.requestFocus() }
            }
        }
        ZenBed(playing = !chromeVisible && homeStarted && !updating)
        if (updating) {
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) { detectTapGestures { } },
            )
            UpdateProgressCard(
                fraction = updateState.fraction,
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }
}

@Composable
private fun MenuPill(
    focusRequester: FocusRequester,
    enabled: Boolean,
    onOpen: () -> Unit,
    onDown: () -> Unit,
    onFocused: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    ShelfChip(
        label = stringResource(R.string.menu),
        selected = false,
        focusEnabled = enabled,
        onClick = onOpen,
        modifier = modifier
            .focusRequester(focusRequester)
            .onFocusChanged { onFocused(it.isFocused) }
            .onPreviewKeyEvent { event ->
                if (!enabled || event.type != KeyEventType.KeyDown || event.key != Key.DirectionDown) {
                    return@onPreviewKeyEvent false
                }
                onDown()
                true
            },
    )
}

private data class Choice(val label: String, val detail: String? = null, val selected: Boolean = false)

@Composable
private fun OptionCard(
    title: String,
    choices: List<Choice>,
    onPick: (Int) -> Unit,
    onClose: () -> Unit,
) {
    val focus = remember(title, choices.size) { List(choices.size) { FocusRequester() } }
    BackHandler(onBack = onClose)
    LaunchedEffect(title, choices.size) {
        if (focus.isEmpty()) return@LaunchedEffect
        delay(40)
        runCatching { focus.first().requestFocus() }
    }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f))) {
        Column(
            Modifier
                .align(Alignment.TopEnd)
                .padding(top = 88.dp, end = 48.dp)
                .width(340.dp)
                .heightIn(max = 560.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(Color(0xF0121214))
                .padding(horizontal = 14.dp, vertical = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            androidx.compose.foundation.text.BasicText(
                text = title,
                style = TextStyle(
                    color = Ink,
                    fontFamily = Inter,
                    fontWeight = FontWeight.Medium,
                    fontSize = 20.sp,
                ),
            )
            choices.forEachIndexed { index, choice ->
                ChoiceRow(
                    choice = choice,
                    onClick = { onPick(index) },
                    modifier = if (index < focus.size) Modifier.focusRequester(focus[index]) else Modifier,
                )
            }
        }
    }
}

@Composable
private fun ChoiceRow(
    choice: Choice,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bringIntoView = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier
            .fillMaxWidth()
            .bringIntoViewRequester(bringIntoView)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) scope.launch { bringIntoView.bringIntoView() }
            }
            .clip(shape)
            .border(
                width = if (choice.selected && !focused) 1.dp else 0.dp,
                color = Ink.copy(alpha = 0.7f),
                shape = shape,
            )
            .background(if (focused) Ink else Color.White.copy(alpha = 0.08f))
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        androidx.compose.foundation.text.BasicText(
            text = choice.label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(
                color = if (focused) Color.Black else Ink,
                fontFamily = Inter,
                fontWeight = FontWeight.Medium,
                fontSize = 16.sp,
            ),
        )
        val detail = choice.detail
        if (!detail.isNullOrBlank()) {
            androidx.compose.foundation.text.BasicText(
                text = detail,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(
                    color = if (focused) Color.Black.copy(alpha = 0.7f) else InkMuted,
                    fontFamily = Inter,
                    fontSize = 13.sp,
                ),
            )
        }
    }
}

@Composable
private fun HomeMenu(
    showInput: Boolean,
    wifiLabel: String,
    idleDetail: String,
    sleepDetail: String,
    onApps: () -> Unit,
    onInput: () -> Unit,
    onSettings: () -> Unit,
    onWifi: () -> Unit,
    onSports: () -> Unit,
    onIdle: () -> Unit,
    onSleep: () -> Unit,
    versionLabel: String,
    versionDetail: String?,
    updateDetail: String?,
    onUpdate: () -> Unit,
    onClose: () -> Unit,
) {
    val wifiTitle = stringResource(R.string.wifi_on)
    val entries = buildList {
        add(Choice(stringResource(R.string.tab_apps)) to onApps)
        if (showInput) add(Choice(stringResource(R.string.tab_input)) to onInput)
        add(Choice(stringResource(R.string.tab_settings)) to onSettings)
        add(Choice(wifiTitle, wifiLabel.takeIf { it != wifiTitle }) to onWifi)
        add(Choice(stringResource(R.string.sports)) to onSports)
        add(Choice(stringResource(R.string.idle_title), idleDetail) to onIdle)
        add(Choice(stringResource(R.string.sleep_title), sleepDetail) to onSleep)
        add(Choice(versionLabel, versionDetail) to {})
        if (updateDetail != null) {
            add(Choice(stringResource(R.string.version_update), updateDetail) to onUpdate)
        }
    }
    OptionCard(
        title = stringResource(R.string.menu),
        choices = entries.map { it.first },
        onPick = { entries[it].second() },
        onClose = onClose,
    )
}

@Composable
private fun InputMenu(
    sources: List<TvSource>?,
    onPick: (TvSource) -> Unit,
    onClose: () -> Unit,
) {
    val title = stringResource(R.string.tab_input)
    when {
        sources.isNullOrEmpty() -> OptionCard(
            title = title,
            choices = listOf(Choice(stringResource(R.string.input_empty))),
            onPick = { onClose() },
            onClose = onClose,
        )
        else -> OptionCard(
            title = title,
            choices = sources.map { Choice(it.label) },
            onPick = { onPick(sources[it]) },
            onClose = onClose,
        )
    }
}

@Composable
private fun ChannelsPicker(
    apps: List<TvApp>?,
    failed: Boolean,
    onPick: (TvApp) -> Unit,
    onClose: () -> Unit,
) {
    val title = stringResource(R.string.channels_pick_title)
    when {
        failed || apps?.isEmpty() == true -> OptionCard(
            title = title,
            choices = listOf(Choice(stringResource(R.string.apps_failed))),
            onPick = { onClose() },
            onClose = onClose,
        )
        apps == null -> OptionCard(
            title = title,
            choices = listOf(Choice(stringResource(R.string.loading))),
            onPick = { onClose() },
            onClose = onClose,
        )
        else -> OptionCard(
            title = title,
            choices = apps.map { Choice(it.label) },
            onPick = { onPick(apps[it]) },
            onClose = onClose,
        )
    }
}

@Composable
private fun ShelfChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: Int? = null,
    focusEnabled: Boolean = true,
    onLongClick: (() -> Unit)? = null,
) {
    var focused by remember { mutableStateOf(false) }
    var selectHeld by remember { mutableStateOf(false) }
    var longFired by remember { mutableStateOf(false) }
    var holdJob by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    val contentColor = if (focused) Color.Black else Ink
    Box(
        modifier
            .onFocusChanged {
                focused = it.isFocused
                if (!it.isFocused) {
                    holdJob?.cancel()
                    selectHeld = false
                    longFired = false
                }
            }
            .onPreviewKeyEvent { event ->
                if (onLongClick == null) return@onPreviewKeyEvent false
                if (event.type == KeyEventType.KeyDown &&
                    event.key == Key.Menu &&
                    event.nativeKeyEvent.repeatCount == 0
                ) {
                    onLongClick()
                    return@onPreviewKeyEvent true
                }
                val select = event.key == Key.DirectionCenter ||
                    event.key == Key.Enter ||
                    event.key == Key.NumPadEnter
                if (!select) return@onPreviewKeyEvent false
                when (event.type) {
                    KeyEventType.KeyDown -> {
                        val native = event.nativeKeyEvent
                        if (native.repeatCount == 0 && !native.isLongPress) {
                            selectHeld = true
                            longFired = false
                            holdJob?.cancel()
                            holdJob = scope.launch {
                                delay(ViewConfiguration.getLongPressTimeout().toLong())
                                if (selectHeld && !longFired) {
                                    longFired = true
                                    onLongClick()
                                }
                            }
                        } else if (!longFired) {
                            holdJob?.cancel()
                            longFired = true
                            onLongClick()
                        }
                        true
                    }
                    KeyEventType.KeyUp -> {
                        holdJob?.cancel()
                        val tap = selectHeld && !longFired
                        selectHeld = false
                        longFired = false
                        if (tap) onClick()
                        true
                    }
                    else -> false
                }
            }
            .clip(RoundedCornerShape(999.dp))
            .background(
                when {
                    focused -> Ink
                    selected -> Color.White.copy(alpha = 0.18f)
                    else -> Color.Transparent
                },
            )
            .focusProperties { canFocus = focusEnabled }
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = focusEnabled,
                onClick = { if (onLongClick == null || !longFired) onClick() },
                onLongClick = onLongClick,
            )
            .padding(horizontal = 18.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Image(
                    painter = androidx.compose.ui.res.painterResource(icon),
                    contentDescription = null,
                    colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(contentColor),
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(8.dp))
            }
            androidx.compose.foundation.text.BasicText(
                text = label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(
                    color = contentColor,
                    fontFamily = Inter,
                    fontWeight = FontWeight.Medium,
                    fontSize = 16.sp,
                ),
            )
        }
    }
}

@Composable
private fun WallpaperLayer(index: Int, photos: List<File>, clips: List<String>) {
    val context = LocalContext.current
    val cache = remember { WallpaperCache() }
    var front by remember { mutableStateOf<ImageBitmap?>(null) }
    var behind by remember { mutableStateOf<ImageBitmap?>(null) }
    val alpha = remember { Animatable(0f) }
    val usingPhotos = photos.isNotEmpty()
    var clipIndex by remember {
        mutableIntStateOf(randomOtherIndex(-1, clips.size.coerceAtLeast(1), Random.nextInt()))
    }
    val shownIndex = if (clips.isEmpty()) 0 else clipIndex.coerceIn(0, clips.lastIndex)
    val posterFile = backdropPoster(clips.getOrNull(shownIndex))
    val description = if (usingPhotos) {
        "Favorite photo"
    } else {
        WALLPAPERS.find { it.first == posterFile }?.second ?: "Nature"
    }
    val sourceKey = if (usingPhotos) {
        photos[index % photos.size].absolutePath
    } else {
        posterFile
    }

    LaunchedEffect(sourceKey) {
        val key = sourceKey ?: return@LaunchedEffect
        val bitmap = withContext(Dispatchers.IO) {
            if (usingPhotos) cache.getFile(key) else cache.get(context, key)
        }.asImageBitmap()
        if (front == null) {
            front = bitmap
            alpha.snapTo(0f)
            alpha.animateTo(1f, tween(700, easing = LinearEasing))
        } else if (bitmap != front) {
            behind = front
            front = bitmap
            alpha.snapTo(0f)
            alpha.animateTo(1f, tween(1400, easing = LinearEasing))
        }
        val next = if (usingPhotos && photos.size > 1) {
            photos[(index + 1) % photos.size].absolutePath
        } else {
            backdropPoster(clips.getOrNull((shownIndex + 1) % clips.size))
        }
        if (next != null && !usingPhotos) {
            withContext(Dispatchers.IO) { cache.get(context, next) }
        } else if (next != null) {
            withContext(Dispatchers.IO) { cache.getFile(next) }
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        behind?.let { image ->
            Image(
                bitmap = image,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
        front?.let { image ->
            Image(
                bitmap = image,
                contentDescription = description,
                modifier = Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha.value },
                contentScale = ContentScale.Crop,
            )
        }
        if (!usingPhotos) {
            VideoBackdrop(
                clips = clips,
                startIndex = shownIndex,
                onClip = { clipIndex = it },
            )
        }
    }
}

private class WallpaperCache {
    private val bitmaps = object : LinkedHashMap<String, Bitmap>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?) = size > 3
    }

    fun get(context: android.content.Context, name: String): Bitmap {
        synchronized(this) {
            bitmaps[name]?.let { return it }
        }
        val decoded = decodeWallpaper(context, "wallpapers/$name")
        synchronized(this) { bitmaps[name] = decoded }
        return decoded
    }

    fun getFile(path: String): Bitmap {
        val file = File(path)
        val key = path + ":" + file.lastModified()
        synchronized(this) {
            bitmaps[key]?.let { return it }
        }
        val decoded = decodeFile(file)
        synchronized(this) { bitmaps[key] = decoded }
        return decoded
    }
}

private fun decodeWallpaper(context: android.content.Context, path: String): Bitmap {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.assets.open(path).use { BitmapFactory.decodeStream(it, null, bounds) }
    val sample = sampleSize(bounds.outWidth, bounds.outHeight, 1920, 1080)
    val opts = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    return context.assets.open(path).use { BitmapFactory.decodeStream(it, null, opts) }
        ?: Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
}

private fun decodeFile(file: File): Bitmap {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    val sample = sampleSize(bounds.outWidth, bounds.outHeight, 1920, 1080)
    val opts = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    return BitmapFactory.decodeFile(file.absolutePath, opts)
        ?: Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
}

private fun sampleSize(width: Int, height: Int, reqWidth: Int, reqHeight: Int): Int {
    var sample = 1
    if (width <= 0 || height <= 0) return 1
    while (width / sample > reqWidth * 2 && height / sample > reqHeight * 2) {
        sample *= 2
    }
    return sample
}

@Composable
private fun Vignette() {
    Canvas(Modifier.fillMaxSize()) {
        drawRect(
            brush = Brush.verticalGradient(
                0f to Color.Black.copy(alpha = 0.38f),
                0.28f to Color.Transparent,
                0.58f to Color.Transparent,
                1f to Color.Black.copy(alpha = 0.62f),
            ),
        )
    }
}

@Composable
private fun ClockBlock(cards: List<ScoreCard>, weather: LocalWeather?, modifier: Modifier) {
    val context = LocalContext.current
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = LocalDateTime.now()
            delay((1000L - (System.currentTimeMillis() % 1000L)).coerceIn(200L, 1000L))
        }
    }
    val locale = Locale.getDefault()
    val is24 = DateFormat.is24HourFormat(context)
    val time = remember(now.hour, now.minute, is24) {
        now.format(DateTimeFormatter.ofPattern(if (is24) "H:mm" else "h:mm", locale))
    }
    val ampm = if (is24) null else now.format(DateTimeFormatter.ofPattern("a", locale))
    val date = remember(now.toLocalDate()) {
        now.format(DateTimeFormatter.ofPattern("EEEE, MMMM d", locale))
    }
    Column(modifier) {
        Row(verticalAlignment = Alignment.Bottom) {
            TextShadow(
                text = time,
                size = 72,
                weight = FontWeight.Light,
                color = Ink,
                letterSpacing = (-1.5).sp,
            )
            if (ampm != null) {
                Spacer(Modifier.width(8.dp))
                Box(Modifier.padding(bottom = 12.dp)) {
                    TextShadow(
                        text = ampm,
                        size = 18,
                        weight = FontWeight.Medium,
                        color = InkMuted,
                    )
                }
            }
        }
        Spacer(Modifier.height(2.dp))
        TextShadow(
            text = date,
            size = 20,
            weight = FontWeight.Normal,
            color = InkMuted,
        )
        if (weather != null) {
            Spacer(Modifier.height(6.dp))
            TextShadow(
                text = formatWeather(weather),
                size = 20,
                weight = FontWeight.Normal,
                color = InkMuted,
            )
        }
        ScoreStrip(cards)
    }
}

@Composable
internal fun TextShadow(
    text: String,
    size: Int,
    weight: FontWeight,
    color: Color,
    letterSpacing: androidx.compose.ui.unit.TextUnit = 0.sp,
) {
    androidx.compose.foundation.text.BasicText(
        text = text,
        style = TextStyle(
            color = color,
            fontFamily = Inter,
            fontWeight = weight,
            fontSize = size.sp,
            letterSpacing = letterSpacing,
            shadow = Shadow(
                color = Color.Black.copy(alpha = 0.45f),
                offset = androidx.compose.ui.geometry.Offset(0f, 1f),
                blurRadius = 12f,
            ),
        ),
    )
}

@Composable
private fun UpdateProgressCard(fraction: Float?, modifier: Modifier = Modifier) {
    Column(
        modifier
            .width(280.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(Color.Black.copy(alpha = 0.55f))
            .padding(horizontal = 24.dp, vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        androidx.compose.foundation.text.BasicText(
            text = stringResource(R.string.update_installing),
            style = TextStyle(
                color = Ink,
                fontFamily = Inter,
                fontSize = 18.sp,
                textAlign = TextAlign.Center,
            ),
        )
        Spacer(Modifier.height(14.dp))
        UpdateBar(
            fraction = fraction,
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp),
        )
    }
}

@Composable
private fun UpdateBar(fraction: Float?, modifier: Modifier = Modifier) {
    Box(
        modifier
            .clip(RoundedCornerShape(999.dp))
            .background(Ink.copy(alpha = 0.28f)),
    ) {
        if (fraction == null) {
            val transition = rememberInfiniteTransition(label = "update")
            val slide by transition.animateFloat(
                initialValue = -0.35f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 1200, easing = LinearEasing),
                ),
                label = "update-slide",
            )
            BoxWithConstraints(Modifier.fillMaxSize()) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .width(maxWidth * 0.35f)
                        .offset(x = maxWidth * slide)
                        .background(Ink),
                )
            }
        } else {
            Box(
                Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(fraction.coerceIn(0f, 1f))
                    .background(Ink),
            )
        }
    }
}

@Composable
private fun UpdateAllow(onAllow: () -> Unit, modifier: Modifier = Modifier) {
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier
            .clip(RoundedCornerShape(999.dp))
            .background(Color.Black.copy(alpha = 0.55f))
            .border(
                width = if (focused) 2.dp else 0.dp,
                color = Ink,
                shape = RoundedCornerShape(999.dp),
            )
            .onFocusChanged { focused = it.isFocused }
            .focusRequester(focus)
            .focusable()
            .onPreviewKeyEvent { event ->
                val select = event.key == Key.DirectionCenter ||
                    event.key == Key.Enter ||
                    event.key == Key.NumPadEnter
                if (!select || event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                if (event.nativeKeyEvent.repeatCount != 0) return@onPreviewKeyEvent true
                onAllow()
                true
            }
            .padding(horizontal = 18.dp, vertical = 10.dp),
    ) {
        androidx.compose.foundation.text.BasicText(
            text = stringResource(R.string.update_allow),
            style = TextStyle(color = Ink, fontFamily = Inter, fontSize = 16.sp),
        )
    }
    LaunchedEffect(Unit) {
        delay(60)
        runCatching { focus.requestFocus() }
    }
}

@Composable
private fun Notice(text: String, modifier: Modifier) {
    Box(
        modifier
            .clip(RoundedCornerShape(999.dp))
            .background(Color.Black.copy(alpha = 0.55f))
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        androidx.compose.foundation.text.BasicText(
            text = text,
            style = TextStyle(color = Ink, fontFamily = Inter, fontSize = 16.sp),
        )
    }
}

private fun FocusRequester.grab(): Boolean {
    return try {
        requestFocus()
        true
    } catch (_: IllegalStateException) {
        false
    } catch (_: IllegalArgumentException) {
        false
    }
}

@Composable
private fun Dock(
    dock: List<String>,
    apps: List<TvApp>,
    ready: Boolean,
    artwork: Map<String, LoadedAppArtwork>,
    showHint: Boolean,
    takeFocus: Boolean,
    movingPackage: String?,
    actionFor: String?,
    focusEnabled: Boolean,
    onOpenLibrary: () -> Unit,
    onLaunch: (String, String) -> Unit,
    onStartMove: (String) -> Unit,
    onShift: (Int) -> Unit,
    onPlace: () -> Unit,
    onCancelMove: () -> Unit,
    onRemove: (String) -> Unit,
    onChannels: () -> Unit,
    onChannelsPick: () -> Unit,
    onOpenActions: (String) -> Unit,
    onCloseActions: () -> Unit,
    onEditing: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val labels = remember(apps) { apps.associate { it.packageName to it.label } }
    val tileFocus = remember { mutableMapOf<String, FocusRequester>() }
    val libraryFocus = remember { FocusRequester() }
    val moveFocus = remember { FocusRequester() }
    fun tileRequester(id: String) = tileFocus.getOrPut(id) { FocusRequester() }
    val focusTarget = if (dock.isEmpty()) libraryFocus else tileRequester(dock.first())
    var keepOn by remember { mutableStateOf<String?>(null) }
    var keepOnApps by remember { mutableStateOf(false) }
    val tileCanFocus = focusEnabled && movingPackage == null && actionFor == null
    val moveLabel = stringResource(R.string.action_move)
    val removeLabel = stringResource(R.string.action_remove)
    val hint = when {
        movingPackage != null -> stringResource(R.string.hint_move)
        showHint -> stringResource(R.string.hint)
        else -> null
    }
    val shiftDock = { direction: Int ->
        movingPackage?.let { keepOn = it }
        onShift(direction)
    }
    val placeMoved = {
        keepOn = movingPackage
        onPlace()
    }
    val startMove = { pkg: String ->
        keepOn = pkg
        onStartMove(pkg)
    }
    val cancelMove = {
        keepOn = movingPackage
        onCancelMove()
    }
    val removeFromDock = { pkg: String ->
        val next = dockFocusAfterRemove(dock, pkg)
        if (next == null) keepOnApps = true else keepOn = next
        onRemove(pkg)
    }

    SideEffect {
        onEditing(movingPackage != null || keepOn != null || keepOnApps || actionFor != null)
    }
    LaunchedEffect(takeFocus, dock.firstOrNull(), ready) {
        if (!takeFocus || !ready) return@LaunchedEffect
        delay(60)
        runCatching { focusTarget.requestFocus() }
    }
    var restoreAction by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(actionFor, movingPackage) {
        if (actionFor != null) {
            restoreAction = actionFor
            return@LaunchedEffect
        }
        if (movingPackage != null) {
            restoreAction = null
            return@LaunchedEffect
        }
        val back = restoreAction ?: return@LaunchedEffect
        restoreAction = null
        val requester = if (back in dock) tileRequester(back) else focusTarget
        repeat(8) {
            if (requester.grab()) return@LaunchedEffect
            delay(16)
        }
    }
    LaunchedEffect(movingPackage, dock) {
        if (movingPackage == null) return@LaunchedEffect
        repeat(8) {
            if (moveFocus.grab()) return@LaunchedEffect
            delay(16)
        }
    }
    LaunchedEffect(dock, movingPackage, keepOn, keepOnApps) {
        if (movingPackage != null || (keepOn == null && !keepOnApps)) return@LaunchedEffect
        val stay = keepOn
        val requester = when {
            stay != null && stay in dock -> tileRequester(stay)
            dock.isEmpty() || keepOnApps -> libraryFocus
            else -> tileRequester(dock.first())
        }
        repeat(8) {
            if (requester.grab()) {
                keepOn = null
                keepOnApps = false
                return@LaunchedEffect
            }
            delay(16)
        }
    }

    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        if (!ready) {
            DockSkeleton(count = dock.size)
        } else if (dock.isEmpty()) {
            EmptyDock(onOpenLibrary, libraryFocus)
        } else {
            if (hint != null) {
                androidx.compose.foundation.text.BasicText(
                    text = hint,
                    style = TextStyle(
                        color = Ink.copy(alpha = 0.92f),
                        fontFamily = Inter,
                        fontSize = 14.sp,
                        shadow = Shadow(Color.Black.copy(0.65f), blurRadius = 8f),
                    ),
                    modifier = Modifier.padding(bottom = 14.dp),
                )
            }
            Box(
                Modifier
                    .onPreviewKeyEvent { event ->
                        if (movingPackage == null || event.type != KeyEventType.KeyDown) {
                            return@onPreviewKeyEvent false
                        }
                        val repeated = event.nativeKeyEvent.repeatCount > 0
                        when (event.key) {
                            Key.DirectionLeft -> {
                                shiftDock(-1)
                                true
                            }
                            Key.DirectionRight -> {
                                shiftDock(1)
                                true
                            }
                            Key.DirectionDown -> {
                                if (!repeated && movingPackage != CHANNELS_DOCK_ID) {
                                    removeFromDock(movingPackage)
                                }
                                true
                            }
                            Key.DirectionUp -> true
                            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                                if (!repeated) placeMoved()
                                true
                            }
                            Key.Back, Key.Escape -> {
                                if (!repeated) cancelMove()
                                true
                            }
                            else -> false
                        }
                    }
                    .fillMaxWidth()
                    .focusRequester(moveFocus)
                    .focusProperties { canFocus = movingPackage != null }
                    .focusable()
                    .horizontalScroll(rememberScrollState()),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Row(
                    Modifier.padding(horizontal = 40.dp),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    dock.forEachIndexed { index, pkg ->
                        val moving = movingPackage == pkg
                        if (pkg == CHANNELS_DOCK_ID) {
                            key(pkg) {
                                ChannelsDockTile(
                                    moving = moving,
                                    focusable = tileCanFocus,
                                    menuOpen = actionFor == pkg,
                                    onOpen = onChannels,
                                    onPick = onChannelsPick,
                                    onOpenMenu = { onOpenActions(pkg) },
                                    onCloseMenu = onCloseActions,
                                    onStartMove = { startMove(pkg) },
                                    onShift = shiftDock,
                                    onPlace = placeMoved,
                                    onCancelMove = cancelMove,
                                    modifier = Modifier.focusRequester(tileRequester(pkg)),
                                )
                            }
                            return@forEachIndexed
                        }
                        val label = displayAppLabel(labels[pkg], pkg)
                        key(pkg) {
                            var selectHeld by remember { mutableStateOf(false) }
                            var pickupHeld by remember { mutableStateOf(false) }
                            val tileScope = rememberCoroutineScope()
                            var holdJob by remember { mutableStateOf<Job?>(null) }
                            AppTile(
                                packageName = pkg,
                                label = label,
                                pinned = false,
                                showLabelWhenFocused = true,
                                wide = true,
                                artwork = artwork[pkg],
                                moving = moving,
                                focusable = tileCanFocus,
                                ensureVisible = if (moving) index else null,
                                actions = if (actionFor == pkg) listOf(moveLabel, removeLabel) else null,
                                onAction = { index ->
                                    onCloseActions()
                                    if (index == 0) startMove(pkg) else removeFromDock(pkg)
                                },
                                onDismissActions = onCloseActions,
                                onClick = { onLaunch(pkg, label) },
                                onLongClick = { onOpenActions(pkg) },
                                    modifier = Modifier
                                    .focusRequester(tileRequester(pkg))
                                    .onPreviewKeyEvent { event ->
                                        if (actionFor == pkg && !moving) return@onPreviewKeyEvent false
                                        val select = event.key == Key.DirectionCenter ||
                                            event.key == Key.Enter ||
                                            event.key == Key.NumPadEnter
                                        if (moving) {
                                            if (select && event.type == KeyEventType.KeyUp) {
                                                pickupHeld = false
                                                return@onPreviewKeyEvent true
                                            }
                                            if (event.type != KeyEventType.KeyDown) {
                                                return@onPreviewKeyEvent true
                                            }
                                            val repeated = event.nativeKeyEvent.repeatCount > 0
                                            when (event.key) {
                                                Key.DirectionLeft -> {
                                                    shiftDock(-1)
                                                    true
                                                }
                                                Key.DirectionRight -> {
                                                    shiftDock(1)
                                                    true
                                                }
                                                Key.DirectionDown -> {
                                                    if (!repeated) removeFromDock(pkg)
                                                    true
                                                }
                                                Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                                                    if (!pickupHeld && !repeated) placeMoved()
                                                    true
                                                }
                                                Key.Back, Key.Escape -> {
                                                    if (!repeated) cancelMove()
                                                    true
                                                }
                                                else -> true
                                            }
                                        } else if (select) {
                                            when (event.type) {
                                                KeyEventType.KeyDown -> {
                                                    val native = event.nativeKeyEvent
                                                    if (native.repeatCount == 0 && !native.isLongPress) {
                                                        selectHeld = true
                                                        holdJob?.cancel()
                                                        holdJob = tileScope.launch {
                                                            delay(ViewConfiguration.getLongPressTimeout().toLong())
                                                            if (selectHeld) {
                                                                pickupHeld = true
                                                                onOpenActions(pkg)
                                                            }
                                                        }
                                                    } else if (!pickupHeld) {
                                                        holdJob?.cancel()
                                                        pickupHeld = true
                                                        onOpenActions(pkg)
                                                    }
                                                    true
                                                }
                                                KeyEventType.KeyUp -> {
                                                    holdJob?.cancel()
                                                    val launch = selectHeld && !pickupHeld
                                                    selectHeld = false
                                                    pickupHeld = false
                                                    if (launch) onLaunch(pkg, label)
                                                    true
                                                }
                                                else -> false
                                            }
                                        } else {
                                            false
                                        }
                                    },
                            )
                        }
                    }
                    AppsButton(
                        onClick = onOpenLibrary,
                        wide = true,
                        focusable = tileCanFocus,
                        modifier = Modifier.focusRequester(libraryFocus),
                    )
                }
            }
        }
    }
}

@Composable
private fun ChannelsDockTile(
    moving: Boolean,
    focusable: Boolean,
    menuOpen: Boolean,
    onOpen: () -> Unit,
    onPick: () -> Unit,
    onOpenMenu: () -> Unit,
    onCloseMenu: () -> Unit,
    onStartMove: () -> Unit,
    onShift: (Int) -> Unit,
    onPlace: () -> Unit,
    onCancelMove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectHeld by remember { mutableStateOf(false) }
    var pickupHeld by remember { mutableStateOf(false) }
    var holdJob by remember { mutableStateOf<Job?>(null) }
    val tileScope = rememberCoroutineScope()
    val moveLabel = stringResource(R.string.action_move)
    val chooseLabel = stringResource(R.string.action_choose)
    AppTileFrame(
        label = stringResource(R.string.tab_channels),
        showLabelWhenFocused = true,
        wide = true,
        moving = moving,
        focusable = focusable,
        ensureVisible = if (moving) true else null,
        actions = if (menuOpen) listOf(moveLabel, chooseLabel) else null,
        onAction = { index ->
            onCloseMenu()
            if (index == 0) onStartMove() else onPick()
        },
        onDismissActions = onCloseMenu,
        onClick = onOpen,
        onLongClick = onOpenMenu,
        modifier = modifier.onPreviewKeyEvent { event ->
            if (menuOpen && !moving) return@onPreviewKeyEvent false
            val select = event.key == Key.DirectionCenter ||
                event.key == Key.Enter ||
                event.key == Key.NumPadEnter
            if (moving) {
                if (select && event.type == KeyEventType.KeyUp) {
                    pickupHeld = false
                    return@onPreviewKeyEvent true
                }
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent true
                val repeated = event.nativeKeyEvent.repeatCount > 0
                when (event.key) {
                    Key.DirectionLeft -> {
                        onShift(-1)
                        true
                    }
                    Key.DirectionRight -> {
                        onShift(1)
                        true
                    }
                    Key.DirectionDown -> true
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                        if (!pickupHeld && !repeated) onPlace()
                        true
                    }
                    Key.Back, Key.Escape -> {
                        if (!repeated) onCancelMove()
                        true
                    }
                    else -> true
                }
            } else if (select) {
                when (event.type) {
                    KeyEventType.KeyDown -> {
                        val native = event.nativeKeyEvent
                        if (native.repeatCount == 0 && !native.isLongPress) {
                            selectHeld = true
                            holdJob?.cancel()
                            holdJob = tileScope.launch {
                                delay(ViewConfiguration.getLongPressTimeout().toLong())
                                if (selectHeld) {
                                    pickupHeld = true
                                    onOpenMenu()
                                }
                            }
                        } else if (!pickupHeld) {
                            holdJob?.cancel()
                            pickupHeld = true
                            onOpenMenu()
                        }
                        true
                    }
                    KeyEventType.KeyUp -> {
                        holdJob?.cancel()
                        val launch = selectHeld && !pickupHeld
                        selectHeld = false
                        pickupHeld = false
                        if (launch) onOpen()
                        true
                    }
                    else -> false
                }
            } else {
                false
            }
        },
    ) { _ ->
        ChannelsGlyph(Modifier.size(34.dp))
    }
}

@Composable
private fun ChannelsGlyph(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val screenWidth = size.width * 0.62f
        val screenHeight = size.height * 0.40f
        val left = (size.width - screenWidth) / 2f
        val top = size.height * 0.34f
        drawRoundRect(
            color = androidx.compose.ui.graphics.Color.White,
            topLeft = androidx.compose.ui.geometry.Offset(left, top),
            size = androidx.compose.ui.geometry.Size(screenWidth, screenHeight),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(4f, 4f),
        )
        val center = size.width / 2f
        val mastTop = top - size.height * 0.16f
        drawLine(
            color = androidx.compose.ui.graphics.Color.White,
            start = androidx.compose.ui.geometry.Offset(center, top),
            end = androidx.compose.ui.geometry.Offset(center, mastTop),
            strokeWidth = 3f,
        )
        drawLine(
            color = androidx.compose.ui.graphics.Color.White,
            start = androidx.compose.ui.geometry.Offset(center, mastTop),
            end = androidx.compose.ui.geometry.Offset(center - size.width * 0.14f, mastTop - size.height * 0.12f),
            strokeWidth = 3f,
        )
        drawLine(
            color = androidx.compose.ui.graphics.Color.White,
            start = androidx.compose.ui.geometry.Offset(center, mastTop),
            end = androidx.compose.ui.geometry.Offset(center + size.width * 0.14f, mastTop - size.height * 0.12f),
            strokeWidth = 3f,
        )
    }
}

@Composable
private fun EmptyDock(onOpenLibrary: () -> Unit, focusRequester: FocusRequester) {
    var focused by remember { mutableStateOf(false) }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        TextShadow(
            text = stringResource(R.string.choose_title),
            size = 28,
            weight = FontWeight.Medium,
            color = Ink,
        )
        Spacer(Modifier.height(8.dp))
        androidx.compose.foundation.text.BasicText(
            text = stringResource(R.string.choose_body),
            style = TextStyle(
                color = InkMuted,
                fontFamily = Inter,
                fontSize = 16.sp,
                textAlign = TextAlign.Center,
            ),
            modifier = Modifier.width(560.dp),
        )
        Spacer(Modifier.height(22.dp))
        Box(
            Modifier
                .focusRequester(focusRequester)
                .onFocusChanged { focused = it.isFocused }
                .clip(RoundedCornerShape(999.dp))
                .background(if (focused) Ink else Color.White.copy(alpha = 0.16f))
                .combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onOpenLibrary,
                )
                .padding(horizontal = 22.dp, vertical = 12.dp),
        ) {
            androidx.compose.foundation.text.BasicText(
                text = stringResource(R.string.choose_button),
                style = TextStyle(
                    color = if (focused) Color.Black else Ink,
                    fontFamily = Inter,
                    fontWeight = FontWeight.Medium,
                    fontSize = 16.sp,
                ),
            )
        }
    }
}

@Composable
private fun AppsButton(
    onClick: () -> Unit,
    wide: Boolean,
    modifier: Modifier = Modifier,
    focusable: Boolean = true,
) {
    AppTileFrame(
        label = stringResource(R.string.all_apps),
        showLabelWhenFocused = true,
        wide = wide,
        focusable = focusable,
        onClick = onClick,
        onLongClick = {},
        modifier = modifier,
    ) { _ ->
        AppsGlyph(Modifier.size(if (wide) 34.dp else 28.dp))
    }
}

@Composable
private fun AppsGlyph(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val cell = size.minDimension / 2.6f
        val gap = cell * 0.35f
        val left = (size.width - (cell * 2 + gap)) / 2f
        val top = (size.height - (cell * 2 + gap)) / 2f
        val paint = Color.White
        for (row in 0..1) {
            for (col in 0..1) {
                drawRoundRect(
                    color = paint,
                    topLeft = androidx.compose.ui.geometry.Offset(
                        left + col * (cell + gap),
                        top + row * (cell + gap),
                    ),
                    size = androidx.compose.ui.geometry.Size(cell, cell),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(3f, 3f),
                )
            }
        }
    }
}

@Composable
private fun AppTile(
    packageName: String,
    label: String,
    pinned: Boolean,
    showLabelWhenFocused: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onDoubleClick: (() -> Unit)? = null,
    onLongPressFinished: () -> Unit = {},
    modifier: Modifier = Modifier,
    wide: Boolean = false,
    moving: Boolean = false,
    focusable: Boolean = true,
    ensureVisible: Any? = null,
    alwaysShowLabel: Boolean = false,
    artwork: LoadedAppArtwork? = null,
    actions: List<String>? = null,
    onAction: (Int) -> Unit = {},
    onDismissActions: () -> Unit = {},
) {
    var lightEdge by remember(packageName, wide) { mutableStateOf(artwork?.lightEdge == true) }
    AppTileFrame(
        label = label,
        showLabelWhenFocused = showLabelWhenFocused,
        alwaysShowLabel = alwaysShowLabel,
        wide = wide,
        moving = moving,
        focusable = focusable,
        ensureVisible = ensureVisible,
        lightEdge = lightEdge,
        onClick = onClick,
        onLongClick = onLongClick,
        onDoubleClick = onDoubleClick,
        onLongPressFinished = onLongPressFinished,
        modifier = modifier,
        actions = actions,
        onAction = onAction,
        onDismissActions = onDismissActions,
        pinnedMark = pinned,
    ) {
        AppMark(
            packageName,
            label,
            wide,
            Modifier.fillMaxSize(),
            preloaded = artwork,
            onLightEdge = { lightEdge = it },
        )
    }
}

@Composable
private fun AnchoredActions(
    actions: List<String>?,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Layout(
        modifier = modifier,
        content = {
            Box { content() }
            if (actions != null) TileActions(actions, onPick, onDismiss)
        },
    ) { measurables, constraints ->
        val tile = measurables[0].measure(constraints)
        val menu = measurables.getOrNull(1)?.measure(
            constraints.copy(minWidth = 0, maxWidth = Constraints.Infinity),
        )
        val gap = if (menu != null) 8.dp.roundToPx() else 0
        val menuHeight = menu?.height ?: 0
        layout(tile.width, tile.height + menuHeight + gap) {
            menu?.place((tile.width - menu.width) / 2, 0)
            tile.place(0, menuHeight + gap)
        }
    }
}

@Composable
private fun TileActions(
    labels: List<String>,
    onPick: (Int) -> Unit,
    onClose: () -> Unit,
) {
    val focus = remember(labels) { List(labels.size) { FocusRequester() } }
    var focusedIndex by remember { mutableIntStateOf(0) }
    BackHandler(onBack = onClose)
    LaunchedEffect(labels) {
        if (focus.isEmpty()) return@LaunchedEffect
        delay(40)
        runCatching { focus.first().requestFocus() }
    }
    Column(
        Modifier.onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (event.key) {
                Key.DirectionLeft, Key.DirectionRight -> true
                Key.DirectionUp -> focusedIndex == 0
                Key.DirectionDown -> focusedIndex == labels.lastIndex
                Key.Back, Key.Escape -> {
                    onClose()
                    true
                }
                else -> false
            }
        },
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        labels.forEachIndexed { index, label ->
            ShelfChip(
                label = label,
                selected = false,
                onClick = { onPick(index) },
                modifier = Modifier
                    .focusRequester(focus[index])
                    .onFocusChanged { if (it.isFocused) focusedIndex = index },
            )
        }
    }
}

@Composable
private fun AppTileFrame(
    label: String,
    showLabelWhenFocused: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onDoubleClick: (() -> Unit)? = null,
    onLongPressFinished: () -> Unit = {},
    modifier: Modifier = Modifier,
    wide: Boolean = false,
    moving: Boolean = false,
    focusable: Boolean = true,
    ensureVisible: Any? = null,
    actions: List<String>? = null,
    onAction: (Int) -> Unit = {},
    onDismissActions: () -> Unit = {},
    pinnedMark: Boolean = false,
    alwaysShowLabel: Boolean = false,
    lightEdge: Boolean = false,
    content: @Composable (focused: Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    var selectHeld by remember { mutableStateOf(false) }
    var longFired by remember { mutableStateOf(false) }
    var armedDouble by remember { mutableStateOf(false) }
    var holdJob by remember { mutableStateOf<Job?>(null) }
    var clickJob by remember { mutableStateOf<Job?>(null) }
    val bringIntoView = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    val shape = if (wide) DockTile else Tile
    val scale by animateFloatAsState(
        targetValue = when {
            moving -> 1.12f
            focused -> if (wide) 1.07f else 1.16f
            else -> 1f
        },
        animationSpec = tween(160),
        label = "scale",
    )
    LaunchedEffect(ensureVisible) {
        if (ensureVisible != null) bringIntoView.bringIntoView()
    }
    AnchoredActions(
        actions = actions,
        onPick = onAction,
        onDismiss = onDismissActions,
        modifier = modifier,
    ) {
        Column(
            Modifier.width(if (wide) DockTileWidth else 104.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
        if (showLabelWhenFocused && focused) {
            Box(
                Modifier
                    .height(if (wide) 38.dp else 26.dp)
                    .padding(bottom = if (wide) 10.dp else 0.dp),
                contentAlignment = Alignment.BottomCenter,
            ) {
                androidx.compose.foundation.text.BasicText(
                    text = label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(
                        color = Ink,
                        fontFamily = Inter,
                        fontWeight = FontWeight.Medium,
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center,
                        shadow = Shadow(Color.Black.copy(0.85f), blurRadius = 8f),
                    ),
                    modifier = Modifier.width(if (wide) DockTileWidth else 150.dp),
                )
            }
        }
        Box(
            Modifier
                .bringIntoViewRequester(bringIntoView)
                .onFocusChanged {
                    focused = it.isFocused
                    if (it.isFocused) {
                        scope.launch { bringIntoView.bringIntoView() }
                    } else {
                        val wasLong = longFired
                        clickJob?.cancel()
                        clickJob = null
                        armedDouble = false
                        holdJob?.cancel()
                        selectHeld = false
                        longFired = false
                        if (wasLong) onLongPressFinished()
                    }
                }
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown &&
                        event.key == Key.Menu &&
                        event.nativeKeyEvent.repeatCount == 0
                    ) {
                        onLongClick()
                        onLongPressFinished()
                        return@onPreviewKeyEvent true
                    }
                    val select = !wide && (
                        event.key == Key.DirectionCenter ||
                            event.key == Key.Enter ||
                            event.key == Key.NumPadEnter
                        )
                    if (!select) return@onPreviewKeyEvent false
                    when (event.type) {
                        KeyEventType.KeyDown -> {
                            val native = event.nativeKeyEvent
                            if (native.repeatCount == 0 && !native.isLongPress) {
                                if (clickJob != null) {
                                    clickJob?.cancel()
                                    clickJob = null
                                    armedDouble = true
                                }
                                selectHeld = true
                                longFired = false
                                holdJob?.cancel()
                                holdJob = scope.launch {
                                    delay(ViewConfiguration.getLongPressTimeout().toLong())
                                    if (selectHeld && !longFired) {
                                        longFired = true
                                        armedDouble = false
                                        onLongClick()
                                    }
                                }
                            } else if (!longFired) {
                                holdJob?.cancel()
                                longFired = true
                                onLongClick()
                            }
                            true
                        }
                        KeyEventType.KeyUp -> {
                            holdJob?.cancel()
                            val wasLong = longFired
                            val tap = selectHeld && !longFired
                            selectHeld = false
                            longFired = false
                            if (wasLong) onLongPressFinished()
                            when {
                                !tap -> armedDouble = false
                                onDoubleClick == null -> onClick()
                                armedDouble -> {
                                    armedDouble = false
                                    onDoubleClick()
                                }
                                else -> clickJob = scope.launch {
                                    delay(DOUBLE_CLICK_MS)
                                    clickJob = null
                                    onClick()
                                }
                            }
                            true
                        }
                        else -> false
                    }
                }
                .focusProperties { canFocus = focusable }
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationY = if (moving) -10f else 0f
                    shadowElevation = if (moving) 18f else 0f
                    this.shape = shape
                    clip = false
                }
                .size(
                    width = if (wide) DockTileWidth else 74.dp,
                    height = if (wide) DockTileHeight else 74.dp,
                )
                .border(
                    width = if (focused || moving) 2.dp else 0.dp,
                    color = (if (lightEdge) Color.Black else Color.White)
                        .copy(alpha = if (focused || moving) 0.92f else 0f),
                    shape = shape,
                )
                .clip(shape)
                .background(Color.White.copy(alpha = 0.08f))
                .combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    enabled = focusable,
                    onClick = onClick,
                    onLongClick = onLongClick,
                ),
            contentAlignment = Alignment.Center,
        ) {
            content(focused)
            if (pinnedMark) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(5.dp)
                        .size(18.dp)
                        .clip(RoundedCornerShape(99.dp))
                        .background(Color.Black.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center,
                ) {
                    MarkCheck(color = Ink, modifier = Modifier.size(12.dp))
                }
            }
        }
        if (alwaysShowLabel) {
            Spacer(Modifier.height(8.dp))
            androidx.compose.foundation.text.BasicText(
                text = label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(
                    color = Ink,
                    fontFamily = Inter,
                    fontWeight = FontWeight.Medium,
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center,
                    shadow = Shadow(Color.Black.copy(0.85f), blurRadius = 8f),
                ),
                modifier = Modifier.width(if (wide) DockTileWidth else 104.dp),
            )
        }
        }
    }
}

internal data class LoadedAppArtwork(
    val bitmap: Bitmap? = null,
    val banner: Boolean = false,
    val lightEdge: Boolean = false,
    val settled: Boolean = false,
)

internal fun loadAppArtwork(
    pm: PackageManager,
    packageName: String,
    wide: Boolean,
): LoadedAppArtwork {
    val art = if (wide) tvBanner(pm, packageName) else null
    val drawable = art ?: runCatching { pm.getApplicationIcon(packageName) }.getOrNull()
    val bitmap = drawable?.let { icon ->
        runCatching {
            if (art != null) icon.toBitmap(492, 276) else icon.toBitmap(160, 160)
        }.getOrNull()
    }
    val isBanner = art != null && bitmap != null
    val lightEdge = if (bitmap != null && (!wide || isBanner)) {
        artworkEdgeIsLight(bitmap.width, bitmap.height) { x, y -> bitmap.getPixel(x, y) }
    } else {
        false
    }
    return LoadedAppArtwork(
        bitmap = bitmap,
        banner = isBanner,
        lightEdge = lightEdge,
        settled = bitmap != null,
    )
}

@Composable
private fun AppMark(
    packageName: String,
    label: String,
    wide: Boolean,
    modifier: Modifier,
    preloaded: LoadedAppArtwork? = null,
    onLightEdge: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    var image by remember(packageName, wide, preloaded?.bitmap) {
        mutableStateOf(preloaded?.bitmap?.asImageBitmap())
    }
    var banner by remember(packageName, wide, preloaded?.banner) {
        mutableStateOf(preloaded?.banner == true)
    }
    var settled by remember(packageName, wide, preloaded?.settled) {
        mutableStateOf(preloaded?.settled == true)
    }
    LaunchedEffect(packageName, wide, preloaded?.bitmap, preloaded?.settled) {
        if (preloaded?.bitmap != null) {
            image = preloaded.bitmap.asImageBitmap()
            banner = preloaded.banner
            settled = true
            onLightEdge(preloaded.lightEdge)
            return@LaunchedEffect
        }
        if (preloaded?.settled == true) {
            image = null
            banner = false
            settled = true
            onLightEdge(false)
            return@LaunchedEffect
        }
        var waitMs = APPS_RETRY_START_MS
        val deadline = SystemClock.elapsedRealtime() + APPS_READY_TIMEOUT_MS
        while (isActive) {
            val loaded = withContext(Dispatchers.IO) {
                loadAppArtwork(context.packageManager, packageName, wide)
            }
            if (loaded.bitmap != null || SystemClock.elapsedRealtime() >= deadline) {
                image = loaded.bitmap?.asImageBitmap()
                banner = loaded.banner
                settled = true
                onLightEdge(loaded.lightEdge)
                return@LaunchedEffect
            }
            delay(waitMs)
            waitMs = (waitMs * 2).coerceAtMost(APPS_RETRY_MAX_MS)
        }
    }
    if (image != null) {
        Image(
            bitmap = image!!,
            contentDescription = label,
            modifier = if (wide && !banner) modifier.padding(16.dp) else modifier,
            contentScale = if (wide && !banner) ContentScale.Fit else ContentScale.Crop,
        )
    } else if (settled) {
        Box(
            modifier.background(monogramColor(packageName)),
            contentAlignment = Alignment.Center,
        ) {
            androidx.compose.foundation.text.BasicText(
                text = label.take(1).uppercase(Locale.getDefault()),
                style = TextStyle(
                    color = Ink,
                    fontFamily = Inter,
                    fontWeight = FontWeight.Medium,
                    fontSize = 26.sp,
                ),
            )
        }
    } else {
        Box(modifier)
    }
}

/**
 * True when the middle of each outer edge is opaque and near white.
 * Transparent edges stay dark behind the tile, so they keep the white ring.
 * Rounded corners are left out of the sample.
 */
internal fun artworkEdgeIsLight(
    width: Int,
    height: Int,
    argb: (x: Int, y: Int) -> Int,
): Boolean {
    if (width < 1 || height < 1) return false
    var samples = 0
    var opaque = 0
    var nearWhite = 0
    fun consider(x: Int, y: Int) {
        samples++
        val pixel = argb(x, y)
        if ((pixel ushr 24) and 0xFF < 128) return
        opaque++
        val red = (pixel ushr 16) and 0xFF
        val green = (pixel ushr 8) and 0xFF
        val blue = pixel and 0xFF
        if (red >= 220 && green >= 220 && blue >= 220) nearWhite++
    }
    val left = width / 4
    val right = width - 1 - width / 4
    val top = height / 4
    val bottom = height - 1 - height / 4
    for (x in left..right) {
        consider(x, 0)
        consider(x, height - 1)
    }
    for (y in top..bottom) {
        consider(0, y)
        consider(width - 1, y)
    }
    if (samples == 0 || opaque * 2 < samples) return false
    return nearWhite * 2 > opaque
}

private fun monogramColor(packageName: String): Color {
    val hue = (packageName.hashCode() and 0x7fffffff) % 360
    return Color.hsl(hue.toFloat(), 0.28f, 0.32f)
}

@Composable
private fun idleChoiceLabel(delay: Long?): String {
    if (delay == null) return stringResource(R.string.idle_off)
    if (delay >= 60_000L && delay % 60_000L == 0L) {
        return stringResource(R.string.minutes, (delay / 60_000L).toInt())
    }
    return stringResource(R.string.idle_seconds, (delay / 1000L).toInt())
}

@Composable
private fun IdlePicker(
    selected: Long?,
    onPick: (Long?) -> Unit,
    onClose: () -> Unit,
) {
    val choices = IDLE_CHOICES_MS.map { idleDelayMillis(it) }
    OptionCard(
        title = stringResource(R.string.idle_title),
        choices = choices.map { choice ->
            Choice(idleChoiceLabel(choice), selected = choice == selected)
        },
        onPick = { onPick(choices[it]) },
        onClose = onClose,
    )
}

@Composable
private fun sleepMenuDetail(endsAt: Long, now: Long): String {
    val remaining = sleepRemainingMillis(endsAt, now) ?: return stringResource(R.string.idle_off)
    return stringResource(R.string.minutes, sleepRemainingMinutes(remaining))
}

@Composable
private fun SleepPicker(
    remaining: Long?,
    remoteDetail: String,
    remoteSet: Boolean,
    onPick: (Long?) -> Unit,
    onRemote: () -> Unit,
    onClearRemote: () -> Unit,
    onClose: () -> Unit,
) {
    val choices = SLEEP_CHOICES_MS.map { sleepDurationMillis(it) }
    val remoteLabel = stringResource(R.string.sleep_remote)
    val clearLabel = stringResource(R.string.sleep_remote_clear)
    OptionCard(
        title = stringResource(R.string.sleep_title),
        choices = buildList {
            choices.forEach { choice ->
                add(
                    Choice(
                        if (choice == null) stringResource(R.string.idle_off) else stringResource(
                            R.string.minutes,
                            (choice / 60_000L).toInt(),
                        ),
                        selected = if (choice == null) remaining == null else false,
                    ),
                )
            }
            add(Choice(remoteLabel, remoteDetail))
            if (remoteSet) add(Choice(clearLabel))
        },
        onPick = { index ->
            when {
                index < choices.size -> onPick(choices[index])
                index == choices.size -> onRemote()
                else -> onClearRemote()
            }
        },
        onClose = onClose,
    )
}

@Composable
private fun SleepListenCard(onCancel: () -> Unit) {
    OptionCard(
        title = stringResource(R.string.sleep_listen),
        choices = listOf(Choice(stringResource(R.string.sleep_listen_cancel))),
        onPick = { onCancel() },
        onClose = onCancel,
    )
}

@Composable
private fun AppsLibrary(
    apps: List<TvApp>?,
    failed: Boolean,
    dock: List<String>,
    query: String,
    onQuery: (String) -> Unit,
    focusSearch: Boolean,
    onRetry: () -> Unit,
    onTogglePin: (String) -> Unit,
    onLaunch: (String, String) -> Unit,
    onSearchPlay: (String) -> Unit,
    onUninstall: (String) -> Unit,
    notice: String?,
) {
    var uninstalling by remember { mutableStateOf<TvApp?>(null) }
    var actionApp by remember { mutableStateOf<String?>(null) }
    var holdReleased by remember { mutableStateOf(true) }
    val searchFocus = remember { FocusRequester() }
    val playFocus = remember { FocusRequester() }
    val firstFocus = remember { FocusRequester() }
    val storeQuery = appSearchText(query)
    BackHandler(enabled = uninstalling != null) { uninstalling = null }
    BackHandler(enabled = actionApp == null && uninstalling == null && query.isNotBlank()) { onQuery("") }
    BackHandler(enabled = actionApp != null) { actionApp = null }
    LaunchedEffect(focusSearch, apps == null) {
        if (apps == null) return@LaunchedEffect
        delay(40)
        val nothingInstalled = storeQuery.isNotEmpty() &&
            matchAppQuery(query, orderTvApps(apps, dock)).shown.isEmpty()
        val target = when {
            focusSearch -> searchFocus
            nothingInstalled -> playFocus
            else -> firstFocus
        }
        runCatching { target.requestFocus() }
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.82f))
            .padding(horizontal = 48.dp, vertical = 32.dp),
    ) {
        Column(Modifier.fillMaxSize()) {
            androidx.compose.foundation.text.BasicText(
                text = stringResource(R.string.library_title),
                style = TextStyle(
                    color = Ink,
                    fontFamily = Inter,
                    fontWeight = FontWeight.Medium,
                    fontSize = 22.sp,
                ),
            )
            if (!notice.isNullOrBlank()) {
                Spacer(Modifier.height(4.dp))
                androidx.compose.foundation.text.BasicText(
                    text = notice,
                    style = TextStyle(
                        color = InkMuted,
                        fontFamily = Inter,
                        fontWeight = FontWeight.Normal,
                        fontSize = 14.sp,
                    ),
                )
            }
            Spacer(Modifier.height(16.dp))
            AppSearchField(
                query = query,
                onQuery = onQuery,
                focusRequester = searchFocus,
                startEditing = focusSearch,
            )
            if (storeQuery.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                PlaySearchRow(
                    label = stringResource(R.string.search_play, storeQuery),
                    enabled = uninstalling == null && actionApp == null,
                    focusRequester = playFocus,
                    onClick = { onSearchPlay(storeQuery) },
                )
            }
            Spacer(Modifier.height(16.dp))
            when {
                failed -> Column {
                    androidx.compose.foundation.text.BasicText(
                        text = stringResource(R.string.apps_failed),
                        style = TextStyle(color = Ink, fontFamily = Inter, fontSize = 18.sp),
                    )
                    Spacer(Modifier.height(12.dp))
                    QuietButton(stringResource(R.string.retry), onRetry)
                }
                apps == null -> LibrarySkeleton()
                else -> {
                    val shown = matchAppQuery(query, orderTvApps(apps, dock)).shown
                    if (query.isNotBlank() && shown.isEmpty()) {
                        androidx.compose.foundation.text.BasicText(
                            text = stringResource(R.string.search_empty),
                            style = TextStyle(color = Ink, fontFamily = Inter, fontSize = 18.sp),
                        )
                    } else {
                        AppGrid(
                            apps = shown,
                            dock = dock,
                            focusable = uninstalling == null && actionApp == null,
                            actionPackage = actionApp,
                            firstFocus = firstFocus,
                            onOpenActions = { actionApp = it.packageName },
                            onCloseActions = { actionApp = null },
                            onTogglePin = onTogglePin,
                            onLaunch = onLaunch,
                            onUninstall = {
                                holdReleased = true
                                actionApp = null
                                uninstalling = it
                            },
                            onHoldFinished = { holdReleased = true },
                        )
                    }
                }
            }
        }
        uninstalling?.let { app ->
            UninstallPrompt(
                app = app,
                ready = holdReleased,
                onConfirm = {
                    uninstalling = null
                    holdReleased = true
                    onUninstall(app.packageName)
                },
                onDismiss = {
                    uninstalling = null
                    holdReleased = true
                },
            )
        }
    }
}

private const val DOUBLE_CLICK_MS = 400L

private fun uninstallIntent(packageName: String): Intent {
    return Intent(Intent.ACTION_DELETE, Uri.parse("package:$packageName"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}

private fun canUninstall(context: android.content.Context, packageName: String): Boolean {
    if (packageName == context.packageName) return false
    val info = runCatching { context.packageManager.getApplicationInfo(packageName, 0) }.getOrNull()
        ?: return false
    val system = info.flags and ApplicationInfo.FLAG_SYSTEM != 0
    val updated = info.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP != 0
    return !system || updated
}

@Composable
private fun UninstallPrompt(
    app: TvApp,
    ready: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val allowed = remember(app.packageName) { canUninstall(context, app.packageName) }
    val quiet = app.packageName == context.packageName
    val actionFocus = remember { FocusRequester() }
    LaunchedEffect(ready) {
        if (!ready) return@LaunchedEffect
        delay(40)
        runCatching { actionFocus.requestFocus() }
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.78f)),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            androidx.compose.foundation.text.BasicText(
                text = if (allowed) {
                    stringResource(R.string.uninstall_title, app.label)
                } else if (quiet) {
                    stringResource(R.string.uninstall_quiet)
                } else {
                    stringResource(R.string.uninstall_system)
                },
                style = TextStyle(
                    color = Ink,
                    fontFamily = Inter,
                    fontWeight = FontWeight.Medium,
                    fontSize = 22.sp,
                    textAlign = TextAlign.Center,
                ),
                modifier = Modifier.width(520.dp),
            )
            Spacer(Modifier.height(22.dp))
            if (allowed) {
                QuietButton(
                    text = stringResource(R.string.uninstall),
                    onClick = onConfirm,
                    modifier = Modifier.focusRequester(actionFocus),
                )
            } else {
                QuietButton(
                    text = stringResource(R.string.done),
                    onClick = onDismiss,
                    modifier = Modifier.focusRequester(actionFocus),
                )
            }
        }
    }
}

@Composable
private fun QuietButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier
            .onFocusChanged { focused = it.isFocused }
            .clip(RoundedCornerShape(999.dp))
            .background(if (focused) Ink else Color.White.copy(alpha = 0.14f))
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 18.dp, vertical = 10.dp),
    ) {
        androidx.compose.foundation.text.BasicText(
            text = text,
            style = TextStyle(
                color = if (focused) Color.Black else Ink,
                fontFamily = Inter,
                fontWeight = FontWeight.Medium,
                fontSize = 18.sp,
            ),
        )
    }
}

@Composable
private fun PlaySearchRow(
    label: String,
    enabled: Boolean,
    focusRequester: FocusRequester,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(999.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .focusRequester(focusRequester)
            .onFocusChanged { focused = it.isFocused }
            .focusProperties { canFocus = enabled }
            .clip(shape)
            .background(if (focused) Ink else Color.White.copy(alpha = 0.08f))
            .border(
                width = if (focused) 2.dp else 0.dp,
                color = Color.White.copy(alpha = if (focused) 0.92f else 0f),
                shape = shape,
            )
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { if (enabled) onClick() },
            )
            .padding(horizontal = 18.dp, vertical = 12.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        androidx.compose.foundation.text.BasicText(
            text = label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(
                color = if (focused) Color.Black else Ink,
                fontFamily = Inter,
                fontWeight = FontWeight.Medium,
                fontSize = 18.sp,
            ),
        )
    }
}

@Composable
private fun AppSearchField(
    query: String,
    onQuery: (String) -> Unit,
    focusRequester: FocusRequester,
    startEditing: Boolean,
) {
    var focused by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(startEditing) }
    var editorHadFocus by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val shape = RoundedCornerShape(999.dp)
    val textStyle = TextStyle(
        color = Ink,
        fontFamily = Inter,
        fontWeight = FontWeight.Medium,
        fontSize = 18.sp,
    )
    LaunchedEffect(startEditing) {
        if (startEditing) editing = true
    }
    LaunchedEffect(editing) {
        if (!editing) {
            keyboard?.hide()
            return@LaunchedEffect
        }
        delay(40)
        runCatching { focusRequester.requestFocus() }
        keyboard?.show()
    }
    val chrome = Modifier
        .fillMaxWidth()
        .clip(shape)
        .background(Color.White.copy(alpha = if (focused) 0.16f else 0.08f))
        .border(
            width = if (focused) 2.dp else 0.dp,
            color = Color.White.copy(alpha = if (focused) 0.92f else 0f),
            shape = shape,
        )
        .padding(horizontal = 18.dp, vertical = 12.dp)
    if (!editing) {
        Box(
            chrome
                .focusRequester(focusRequester)
                .onFocusChanged { focused = it.isFocused }
                .onPreviewKeyEvent { event ->
                    val select = event.key == Key.DirectionCenter ||
                        event.key == Key.Enter ||
                        event.key == Key.NumPadEnter
                    if (!select || event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    if (event.nativeKeyEvent.repeatCount != 0) return@onPreviewKeyEvent true
                    editing = true
                    true
                }
                .focusable(),
            contentAlignment = Alignment.CenterStart,
        ) {
            androidx.compose.foundation.text.BasicText(
                text = query.ifEmpty { stringResource(R.string.search_hint) },
                style = if (query.isEmpty()) textStyle.copy(color = Ink.copy(alpha = 0.72f)) else textStyle,
            )
        }
    } else {
        BasicTextField(
            value = query,
            onValueChange = onQuery,
            singleLine = true,
            textStyle = textStyle,
            cursorBrush = SolidColor(Ink),
            modifier = chrome
                .focusRequester(focusRequester)
                .onFocusChanged {
                    focused = it.isFocused
                    if (it.isFocused) {
                        editorHadFocus = true
                    } else if (editorHadFocus) {
                        editorHadFocus = false
                        editing = false
                    }
                },
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        androidx.compose.foundation.text.BasicText(
                            text = stringResource(R.string.search_hint),
                            style = textStyle.copy(color = Ink.copy(alpha = 0.72f)),
                        )
                    }
                    inner()
                }
            },
        )
    }
}

private fun isVolumeKey(event: androidx.compose.ui.input.key.KeyEvent): Boolean {
    return when (event.nativeKeyEvent.keyCode) {
        android.view.KeyEvent.KEYCODE_VOLUME_UP,
        android.view.KeyEvent.KEYCODE_VOLUME_DOWN,
        android.view.KeyEvent.KEYCODE_VOLUME_MUTE,
        android.view.KeyEvent.KEYCODE_MUTE -> true
        else -> false
    }
}

private fun isMicKey(event: androidx.compose.ui.input.key.KeyEvent): Boolean {
    if (event.key == Key.Search || event.key == Key.VoiceAssist) return true
    val code = event.nativeKeyEvent.keyCode
    return code == android.view.KeyEvent.KEYCODE_SEARCH ||
        code == android.view.KeyEvent.KEYCODE_VOICE_ASSIST
}

@Composable
private fun ColumnScope.AppGrid(
    apps: List<TvApp>,
    dock: List<String>,
    focusable: Boolean,
    actionPackage: String?,
    firstFocus: FocusRequester,
    onOpenActions: (TvApp) -> Unit,
    onCloseActions: () -> Unit,
    onTogglePin: (String) -> Unit,
    onLaunch: (String, String) -> Unit,
    onUninstall: (TvApp) -> Unit,
    onHoldFinished: () -> Unit,
) {
    val context = LocalContext.current
    val pin = stringResource(R.string.action_pin)
    val unpin = stringResource(R.string.action_unpin)
    val uninstallLabel = stringResource(R.string.uninstall)
    BoxWithConstraints(Modifier.weight(1f)) {
        val columns = ((maxWidth / 118.dp).toInt()).coerceIn(4, 8)
        val rows = apps.chunked(columns)
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(top = 20.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            rows.forEachIndexed { rowIndex, row ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    row.forEachIndexed { index, app ->
                        val open = actionPackage == app.packageName
                        val actions: List<String>? = if (open) {
                            val labels = mutableListOf(if (app.packageName in dock) unpin else pin)
                            if (canUninstall(context, app.packageName)) labels += uninstallLabel
                            labels
                        } else {
                            null
                        }
                        AppTile(
                            packageName = app.packageName,
                            label = app.label,
                            pinned = app.packageName in dock,
                            showLabelWhenFocused = false,
                            alwaysShowLabel = true,
                            actions = actions,
                            onAction = { choice ->
                                onCloseActions()
                                if (choice == 0) onTogglePin(app.packageName) else onUninstall(app)
                            },
                            onDismissActions = onCloseActions,
                            onClick = { onLaunch(app.packageName, app.label) },
                            onLongClick = { onOpenActions(app) },
                            onLongPressFinished = onHoldFinished,
                            focusable = focusable,
                            modifier = if (rowIndex == 0 && index == 0) {
                                Modifier.focusRequester(firstFocus)
                            } else {
                                Modifier
                            },
                        )
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SkeletonBlock(
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape,
) {
    val transition = rememberInfiniteTransition(label = "skeleton")
    val slide by transition.animateFloat(
        initialValue = -0.45f,
        targetValue = 1.45f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = LinearEasing),
        ),
        label = "skeleton-slide",
    )
    BoxWithConstraints(
        modifier
            .clip(shape)
            .background(Color.White.copy(alpha = 0.08f)),
    ) {
        Box(
            Modifier
                .fillMaxHeight()
                .width(maxWidth * 0.45f)
                .offset(x = maxWidth * slide)
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color.White.copy(alpha = 0.16f),
                            Color.Transparent,
                        ),
                    ),
                ),
        )
    }
}

@Composable
private fun DockSkeleton(count: Int) {
    val loading = stringResource(R.string.loading)
    val tiles = if (count <= 0) 4 else count
    Row(
        Modifier
            .semantics { contentDescription = loading }
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 40.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        repeat(tiles + 1) {
            SkeletonBlock(
                modifier = Modifier.size(width = DockTileWidth, height = DockTileHeight),
                shape = DockTile,
            )
        }
    }
}

@Composable
private fun ColumnScope.LibrarySkeleton() {
    val loading = stringResource(R.string.loading)
    BoxWithConstraints(
        Modifier
            .weight(1f)
            .semantics { contentDescription = loading },
    ) {
        val columns = ((maxWidth / 118.dp).toInt()).coerceIn(4, 8)
        Column(
            Modifier.padding(top = 20.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            repeat(2) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    repeat(columns) {
                        Column(
                            Modifier.width(104.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            SkeletonBlock(
                                modifier = Modifier.size(74.dp),
                                shape = Tile,
                            )
                            Spacer(Modifier.height(8.dp))
                            SkeletonBlock(
                                modifier = Modifier
                                    .width(64.dp)
                                    .height(12.dp),
                                shape = RoundedCornerShape(6.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
