@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package tv.quiet.home

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.media.tv.TvContract
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

const val YOUTUBE_TV_PACKAGE = "com.google.android.youtube.tvunplugged"
const val YOUTUBE_TV_LIVE = "https://tv.youtube.com/live"

private val CardShape = RoundedCornerShape(16.dp)

data class LiveStation(
    val name: String,
    val number: String,
    val title: String,
    val startMillis: Long,
    val endMillis: Long,
    val artworkUri: String?,
    val watchUri: String?,
)

fun isYouTubeTvSource(packageName: String?, inputId: String?, appLink: String?): Boolean {
    val blob = listOfNotNull(packageName, inputId, appLink).joinToString(" ").lowercase()
    return "tvunplugged" in blob || "tv.youtube.com" in blob
}

fun airingFraction(now: Long, start: Long, end: Long): Float {
    if (end <= start) return 0f
    return ((now - start).toFloat() / (end - start).toFloat()).coerceIn(0f, 1f)
}

fun loadYouTubeTvStations(context: Context, nowMillis: Long): List<LiveStation> {
    val resolver = context.contentResolver
    val channels = resolver.query(
        TvContract.Channels.CONTENT_URI,
        arrayOf(
            TvContract.Channels._ID,
            TvContract.Channels.COLUMN_DISPLAY_NAME,
            TvContract.Channels.COLUMN_DISPLAY_NUMBER,
            TvContract.Channels.COLUMN_PACKAGE_NAME,
            TvContract.Channels.COLUMN_INPUT_ID,
            TvContract.Channels.COLUMN_APP_LINK_INTENT_URI,
        ),
        null,
        null,
        null,
    )
    val stations = ArrayList<Pair<Long, LiveStation>>()
    channels?.use { cursor ->
        val idCol = cursor.getColumnIndex(TvContract.Channels._ID)
        val nameCol = cursor.getColumnIndex(TvContract.Channels.COLUMN_DISPLAY_NAME)
        val numberCol = cursor.getColumnIndex(TvContract.Channels.COLUMN_DISPLAY_NUMBER)
        val packageCol = cursor.getColumnIndex(TvContract.Channels.COLUMN_PACKAGE_NAME)
        val inputCol = cursor.getColumnIndex(TvContract.Channels.COLUMN_INPUT_ID)
        val linkCol = cursor.getColumnIndex(TvContract.Channels.COLUMN_APP_LINK_INTENT_URI)
        while (cursor.moveToNext()) {
            if (idCol < 0) continue
            val packageName = cursor.text(packageCol)
            val inputId = cursor.text(inputCol)
            val appLink = cursor.text(linkCol)
            if (!isYouTubeTvSource(packageName, inputId, appLink)) continue
            val channelId = cursor.getLong(idCol)
            stations += channelId to LiveStation(
                name = cursor.text(nameCol).ifBlank { "YouTube TV" },
                number = cursor.text(numberCol),
                title = "",
                startMillis = 0L,
                endMillis = 0L,
                artworkUri = null,
                watchUri = appLink.ifBlank { null },
            )
        }
    }
    if (stations.isEmpty()) return emptyList()
    val programs = currentPrograms(context, nowMillis)
    return stations
        .map { (channelId, station) ->
            val program = programs[channelId] ?: return@map station
            station.copy(
                title = program.title,
                startMillis = program.startMillis,
                endMillis = program.endMillis,
                artworkUri = program.artworkUri,
            )
        }
        .sortedWith(compareBy<LiveStation> { it.number.toIntOrNull() ?: Int.MAX_VALUE }.thenBy { it.name })
        .take(60)
}

internal data class Airing(
    val title: String,
    val startMillis: Long,
    val endMillis: Long,
    val artworkUri: String?,
)

internal fun currentPrograms(context: Context, nowMillis: Long): Map<Long, Airing> {
    val found = HashMap<Long, Airing>()
    val cursor = context.contentResolver.query(
        TvContract.Programs.CONTENT_URI,
        arrayOf(
            TvContract.Programs.COLUMN_CHANNEL_ID,
            TvContract.Programs.COLUMN_TITLE,
            TvContract.Programs.COLUMN_START_TIME_UTC_MILLIS,
            TvContract.Programs.COLUMN_END_TIME_UTC_MILLIS,
            TvContract.Programs.COLUMN_POSTER_ART_URI,
            TvContract.Programs.COLUMN_THUMBNAIL_URI,
        ),
        "${TvContract.Programs.COLUMN_START_TIME_UTC_MILLIS}<=? AND ${TvContract.Programs.COLUMN_END_TIME_UTC_MILLIS}>=?",
        arrayOf(nowMillis.toString(), nowMillis.toString()),
        null,
    ) ?: return found
    cursor.use {
        val channelCol = it.getColumnIndex(TvContract.Programs.COLUMN_CHANNEL_ID)
        val titleCol = it.getColumnIndex(TvContract.Programs.COLUMN_TITLE)
        val startCol = it.getColumnIndex(TvContract.Programs.COLUMN_START_TIME_UTC_MILLIS)
        val endCol = it.getColumnIndex(TvContract.Programs.COLUMN_END_TIME_UTC_MILLIS)
        val posterCol = it.getColumnIndex(TvContract.Programs.COLUMN_POSTER_ART_URI)
        val thumbCol = it.getColumnIndex(TvContract.Programs.COLUMN_THUMBNAIL_URI)
        while (it.moveToNext()) {
            if (channelCol < 0) continue
            val artwork = it.text(posterCol).ifBlank { it.text(thumbCol) }.ifBlank { null }
            found[it.getLong(channelCol)] = Airing(
                title = it.text(titleCol),
                startMillis = if (startCol >= 0) it.getLong(startCol) else 0L,
                endMillis = if (endCol >= 0) it.getLong(endCol) else 0L,
                artworkUri = artwork,
            )
        }
    }
    return found
}

internal fun android.database.Cursor.text(index: Int): String {
    if (index < 0 || isNull(index)) return ""
    return getString(index)?.trim().orEmpty()
}

fun openYouTubeTv(context: Context, watchUri: String?) {
    val intent = watchIntent(watchUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(YOUTUBE_TV_LIVE))
                .setPackage(YOUTUBE_TV_PACKAGE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

internal fun watchIntent(watchUri: String?): Intent {
    if (!watchUri.isNullOrBlank()) {
        val parsed = runCatching {
            if (watchUri.startsWith("intent:")) {
                Intent.parseUri(watchUri, Intent.URI_INTENT_SCHEME)
            } else {
                Intent(Intent.ACTION_VIEW, Uri.parse(watchUri))
            }
        }.getOrNull()
        if (parsed != null) {
            parsed.setPackage(YOUTUBE_TV_PACKAGE)
            return parsed
        }
    }
    return Intent(Intent.ACTION_VIEW, Uri.parse(YOUTUBE_TV_LIVE)).setPackage(YOUTUBE_TV_PACKAGE)
}

@Composable
fun LiveShelf(
    stations: List<LiveStation>?,
    failed: Boolean,
    takeFocus: Boolean,
    onOpenGuide: () -> Unit,
    onOpenStation: (LiveStation) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth().padding(horizontal = 58.dp)) {
        if (!stations.isNullOrEmpty()) {
            androidx.compose.foundation.text.BasicText(
                text = stringResource(R.string.live_heading),
                style = TextStyle(
                    color = Color(0xFFF5F5F7),
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Medium,
                    shadow = Shadow(Color.Black.copy(0.55f), blurRadius = 8f),
                ),
            )
            Spacer(Modifier.height(14.dp))
        }
        when {
            failed -> GuidePrompt(
                title = stringResource(R.string.live_failed),
                body = stringResource(R.string.live_empty_body),
                takeFocus = takeFocus,
                onOpen = onOpenGuide,
            )
            stations == null -> androidx.compose.foundation.text.BasicText(
                text = stringResource(R.string.live_loading),
                style = TextStyle(color = Color(0xC7F5F5F7), fontSize = 18.sp),
            )
            stations.isEmpty() -> GuidePrompt(
                title = stringResource(R.string.live_empty_title),
                body = stringResource(R.string.live_empty_body),
                takeFocus = takeFocus,
                onOpen = onOpenGuide,
            )
            else -> StationRow(stations, takeFocus, onOpenStation)
        }
    }
}

@Composable
private fun StationRow(
    stations: List<LiveStation>,
    takeFocus: Boolean,
    onOpenStation: (LiveStation) -> Unit,
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(takeFocus, stations) {
        if (!takeFocus) return@LaunchedEffect
        kotlinx.coroutines.delay(40)
        runCatching { first.requestFocus() }
    }
    Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
        androidx.compose.foundation.layout.Row(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            stations.forEachIndexed { index, station ->
                StationCard(
                    station = station,
                    onClick = { onOpenStation(station) },
                    modifier = if (index == 0) Modifier.focusRequester(first) else Modifier,
                )
            }
        }
    }
}

@Composable
private fun StationCard(
    station: LiveStation,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val bringIntoView = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    val fraction = airingFraction(System.currentTimeMillis(), station.startMillis, station.endMillis)
    Column(modifier.width(280.dp)) {
        Box(
            Modifier
                .bringIntoViewRequester(bringIntoView)
                .onFocusChanged {
                    focused = it.isFocused
                    if (it.isFocused) scope.launch { bringIntoView.bringIntoView() }
                }
                .width(280.dp)
                .height(158.dp)
                .clip(CardShape)
                .border(
                    width = if (focused) 3.dp else 0.dp,
                    color = Color.White,
                    shape = CardShape,
                )
                .background(Color.White.copy(alpha = 0.08f))
                .combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onClick,
                ),
        ) {
            StationArt(station.artworkUri, station.name)
            Box(
                Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            0.45f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.72f),
                        ),
                    ),
            )
            Column(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                androidx.compose.foundation.text.BasicText(
                    text = station.title.ifBlank { station.name },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                )
                val label = listOf(station.number, station.name).filter { it.isNotBlank() }.distinct().joinToString("  ")
                if (station.title.isNotBlank() && label.isNotBlank()) {
                    androidx.compose.foundation.text.BasicText(
                        text = label,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(color = Color(0xD9FFFFFF), fontSize = 14.sp),
                    )
                }
            }
            if (station.endMillis > station.startMillis) {
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth(fraction.coerceAtLeast(0.04f))
                        .height(3.dp)
                        .background(Color.White),
                )
            }
        }
    }
}

@Composable
private fun BoxScope.StationArt(uri: String?, name: String) {
    val context = LocalContext.current
    var image by remember(uri) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(uri) {
        image = null
        if (uri.isNullOrBlank()) return@LaunchedEffect
        val bitmap = withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openInputStream(Uri.parse(uri))?.use {
                    BitmapFactory.decodeStream(it)
                }
            }.getOrNull()
        }
        image = bitmap?.asImageBitmap()
    }
    if (image != null) {
        Image(
            bitmap = image!!,
            contentDescription = name,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
        )
    } else {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            androidx.compose.foundation.text.BasicText(
                text = name,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(
                    color = Color.White,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Medium,
                ),
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}

@Composable
private fun GuidePrompt(
    title: String,
    body: String,
    takeFocus: Boolean,
    onOpen: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(takeFocus) {
        if (!takeFocus) return@LaunchedEffect
        kotlinx.coroutines.delay(40)
        runCatching { focus.requestFocus() }
    }
    Column(
        Modifier
            .width(720.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(Color.Black.copy(alpha = 0.62f))
            .padding(horizontal = 28.dp, vertical = 22.dp),
    ) {
        androidx.compose.foundation.text.BasicText(
            text = title,
            style = TextStyle(color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Medium),
        )
        Spacer(Modifier.height(8.dp))
        androidx.compose.foundation.text.BasicText(
            text = body,
            style = TextStyle(color = Color(0xE6F5F5F7), fontSize = 16.sp),
        )
        Spacer(Modifier.height(18.dp))
        Box(
            Modifier
                .focusRequester(focus)
                .onFocusChanged { focused = it.isFocused }
                .clip(RoundedCornerShape(999.dp))
                .background(if (focused) Color(0xFFF5F5F7) else Color.White.copy(alpha = 0.16f))
                .combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onOpen,
                )
                .padding(horizontal = 22.dp, vertical = 12.dp),
        ) {
            androidx.compose.foundation.text.BasicText(
                text = stringResource(R.string.live_open),
                style = TextStyle(
                    color = if (focused) Color.Black else Color.White,
                    fontWeight = FontWeight.Medium,
                    fontSize = 16.sp,
                ),
            )
        }
    }
}
