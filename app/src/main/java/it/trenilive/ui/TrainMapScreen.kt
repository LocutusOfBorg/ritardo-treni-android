package it.trenilive.ui

import android.content.Context
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.draw.clip
import it.trenilive.R
import it.trenilive.api.TreniRepository
import it.trenilive.domain.GeoPoint
import it.trenilive.domain.StopState
import it.trenilive.domain.Station
import it.trenilive.domain.TrainRef
import it.trenilive.domain.TrainStatus
import it.trenilive.domain.TrainStop
import it.trenilive.domain.stopStates
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint as OsmPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline

private val PassedColor = Color(0xFF9E9E9E)
private val UpcomingColor = Color(0xFF66BB6A)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TrainMapScreen(repo: TreniRepository, ref: TrainRef, onBack: () -> Unit, onOpenStation: (Station) -> Unit) {
    var refreshKey by remember { mutableStateOf(0) }
    AutoRefresh { refreshKey++ }
    val data = rememberLoad(ref.number, ref.originCode, ref.departureMillis, refresh = refreshKey) {
        val status = repo.trainStatus(ref)
        status to repo.stopLocations(status.stops)
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        ScreenHeader(
            stringResource(R.string.map_title, ref.number),
            onBack = onBack,
            onRefresh = { refreshKey++ },
        )
        when (val d = data) {
            Load.Loading -> CenteredProgress()
            is Load.Failed -> ErrorText(d.message)
            is Load.Ok -> TrainMapContent(d.value.first, d.value.second, onOpenStation)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TrainMapContent(status: TrainStatus, locations: List<GeoPoint?>, onOpenStation: (Station) -> Unit) {
    val states = status.stopStates()
    val lastIndex = status.stops.indexOfLast { it.station == status.lastStation }
    val located = locations.mapIndexedNotNull { index, point -> point?.let { index to it } }
    var focus by remember { mutableStateOf<MapFocus?>(null) }
    val scroll = rememberScrollState()
    // A station tapped in the list brings the map back into view.
    LaunchedEffect(focus) {
        if (focus != null) scroll.animateScrollTo(0)
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(scroll),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (located.isEmpty()) {
            Text(stringResource(R.string.map_no_positions), style = MaterialTheme.typography.bodyMedium)
        } else {
            RouteMap(status, located, states, lastIndex, focus)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            LegendDot(PassedColor)
            Text(stringResource(R.string.map_legend_passed), style = MaterialTheme.typography.bodySmall)
            LegendDot(UpcomingColor)
            Text(stringResource(R.string.map_legend_upcoming), style = MaterialTheme.typography.bodySmall)
        }
        if (lastIndex >= 0) {
            Text(
                stringResource(R.string.map_last_detected, status.stops[lastIndex].station),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Text(stringResource(R.string.map_note), style = MaterialTheme.typography.bodySmall)

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            status.stops.forEachIndexed { index, stop ->
                Card(
                    Modifier.fillMaxWidth().combinedClickable(
                        enabled = locations.getOrNull(index) != null || stop.code != null,
                        onClick = {
                            if (locations.getOrNull(index) != null) focus = MapFocus(index, System.nanoTime())
                        },
                        onLongClick = { stop.code?.let { onOpenStation(Station(stop.station, it)) } },
                    ),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(stop.station, fontWeight = FontWeight.SemiBold)
                            StopDetails(stop)
                            if (locations.getOrNull(index) == null) {
                                Text(
                                    stringResource(R.string.map_no_position_stop),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                        if (!stop.suppressed) DelayChip(states[index].delayMin, Modifier.width(96.dp))
                    }
                }
            }
        }
    }
}

/** OpenStreetMap basemap with the route drawn over it. Tiles need no API key. */
@Composable
private fun RouteMap(
    status: TrainStatus,
    located: List<Pair<Int, GeoPoint>>,
    states: List<StopState>,
    lastIndex: Int,
    focus: MapFocus?,
) {
    val appliedFocus = remember { arrayOfNulls<MapFocus>(1) }
    AndroidView(
        modifier = Modifier.fillMaxWidth().height(320.dp).clip(RoundedCornerShape(12.dp)),
        factory = { context ->
            Configuration.getInstance().userAgentValue = context.packageName
            MapView(context).apply {
                setTileSource(TileSourceFactory.MAPNIK)
                setMultiTouchControls(true)
                zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            }
        },
        update = { map ->
            map.overlays.clear()
            val points = located.map { (_, p) -> OsmPoint(p.lat, p.lon) }
            located.zipWithNext().forEach { (from, to) ->
                val line = Polyline(map).apply {
                    setPoints(listOf(OsmPoint(from.second.lat, from.second.lon), OsmPoint(to.second.lat, to.second.lon)))
                    outlinePaint.color = colorArgb(if (states[to.first].passed) PassedColor else UpcomingColor)
                    outlinePaint.strokeWidth = 12f
                    // Only station markers should respond to taps; the route line has no info to show.
                    setOnClickListener { _, _, _ -> true }
                }
                map.overlays.add(line)
            }
            located.forEach { (index, point) ->
                val isLast = index == lastIndex
                val size = if (isLast) 40 else 26
                val color = when {
                    isLast -> delayColor(states[index].delayMin)
                    states[index].passed -> PassedColor
                    else -> UpcomingColor
                }
                map.overlays.add(
                    Marker(map).apply {
                        position = OsmPoint(point.lat, point.lon)
                        relatedObject = index
                        icon = circleIcon(map.context, color, size)
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                        title = status.stops[index].station
                        snippet = stopSnippet(map.context, status.stops[index], states[index].delayMin)
                        setOnMarkerClickListener { marker, _ ->
                            marker.showInfoWindow()
                            true
                        }
                    },
                )
            }
            if (points.size == 1) {
                map.controller.setZoom(13.0)
                map.controller.setCenter(points.first())
            } else if (points.size > 1) {
                map.post { map.zoomToBoundingBox(BoundingBox.fromGeoPoints(points), false, 80) }
            }
            // Applies a station tapped in the list once; later recompositions must not reopen its bubble.
            if (focus != null && focus != appliedFocus[0]) {
                appliedFocus[0] = focus
                map.overlays.filterIsInstance<Marker>().firstOrNull { it.relatedObject == focus.index }?.let { marker ->
                    map.controller.animateTo(marker.position)
                    marker.showInfoWindow()
                }
            }
            map.invalidate()
        },
    )
}

/** A station picked in the stop list. The nonce makes each tap a new request, even for the same station. */
private data class MapFocus(val index: Int, val nonce: Long)

private fun circleIcon(context: Context, color: Color, diameterDp: Int): Drawable {
    val px = (diameterDp * context.resources.displayMetrics.density).toInt()
    return GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(colorArgb(color))
        setStroke((3 * context.resources.displayMetrics.density).toInt(), android.graphics.Color.WHITE)
        setSize(px, px)
    }
}

private fun colorArgb(color: Color): Int = color.toArgb()

/** Text shown in a station's map bubble: its time and delay, matching the stop list. */
private fun stopSnippet(context: Context, stop: TrainStop, delayMin: Int?): String {
    val time = when {
        stop.suppressed -> context.getString(R.string.stop_cancelled)
        stop.actualMillis != null -> context.getString(
            R.string.stop_actual_scheduled,
            formatTime(stop.actualMillis),
            formatTime(stop.scheduledMillis),
        )
        else -> context.getString(R.string.stop_scheduled, formatTime(stop.scheduledMillis))
    }
    val delay = when {
        delayMin == null -> context.getString(R.string.not_available)
        delayMin <= 0 -> context.getString(R.string.delay_on_time)
        else -> context.getString(R.string.delay_minutes, delayMin)
    }
    if (stop.suppressed) return time
    val platform = context.getString(
        R.string.platforms_expected_actual,
        stop.platformScheduled ?: context.getString(R.string.not_available),
        stop.platformActual ?: context.getString(R.string.not_available),
    ).replace("\n", "<br>")
    return "$time · $delay<br>$platform"
}

@Composable
private fun LegendDot(color: Color) {
    Box(Modifier.size(10.dp).background(color, CircleShape))
}
