package it.trenilive.ui

import android.Manifest
import android.content.Context
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import it.trenilive.data.StationCatalogue
import it.trenilive.data.hasLocationPermission
import it.trenilive.data.watchLocation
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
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
import it.trenilive.domain.TrackPosition
import it.trenilive.domain.lastDetectedIndex
import it.trenilive.domain.nearestTrackPosition
import it.trenilive.domain.travelledThrough
import it.trenilive.domain.stopStates
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint as OsmPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline


@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun TrainMapScreen(
    repo: TreniRepository,
    ref: TrainRef,
    isFavourite: Boolean,
    onToggleFavourite: () -> Unit,
    onBack: () -> Unit,
    onOpenStation: (Station) -> Unit,
) {
    val context = LocalContext.current
    val refresher = rememberRefresher()
    AutoRefresh { refresher.refresh() }
    val catalogue = remember { StationCatalogue(context) }
    val data = rememberLoad(ref.number, ref.originCode, ref.departureMillis, refresher = refresher) {
        val status = repo.trainStatus(ref)
        val locations = repo.stopLocations(status.stops)
        val legs = repo.railLegs(locations.filterNotNull())
        // The last detection can be a station that is not in the stop list; it is then placed from the catalogue.
        val detected = status.lastStation?.takeIf { status.lastDetectedIndex() < 0 }?.let { catalogue.location(it) }
        MapLoad(status, locations, legs, rememberNonStops("${ref.number}/${ref.departureMillis}", status, detected, legs))
    }

    // Own position is live while the map is open, once permission is granted. A null update clears the dot.
    var locateKey by remember { mutableStateOf(0) }
    var myPosition by remember { mutableStateOf<GeoPoint?>(null) }
    DisposableEffect(locateKey) {
        if (hasLocationPermission(context)) {
            val stop = watchLocation(context) { myPosition = it }
            onDispose(stop)
        } else {
            myPosition = null
            onDispose {}
        }
    }
    val locationPermissions = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { granted ->
        if (granted.values.any { it }) locateKey++
    }

    PullToRefreshBox(
        isRefreshing = refresher.busy && refresher.pulled && data !is Load.Loading,
        onRefresh = { refresher.pull() },
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
    ) {
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(
            stringResource(R.string.map_title, ref.number),
            onBack = onBack,
            onRefresh = { refresher.refresh() },
            refreshing = refresher.busy,
            isFavourite = isFavourite,
            onToggleFavourite = onToggleFavourite,
        )
        when (val d = data) {
            Load.Loading -> CenteredProgress()
            is Load.Failed -> ErrorText(d.message)
            is Load.Ok -> TrainMapContent(
                status = d.value.status,
                locations = d.value.locations,
                legs = d.value.legs,
                detections = d.value.detections,
                me = myPosition,
                onLocate = {
                    if (hasLocationPermission(context)) {
                        locateKey++
                    } else {
                        locationPermissions.launch(
                            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                        )
                    }
                },
                onOpenStation = onOpenStation,
            )
        }
    }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TrainMapContent(
    status: TrainStatus,
    locations: List<GeoPoint?>,
    legs: List<List<GeoPoint>?>,
    detections: List<DetectedStation>,
    me: GeoPoint?,
    onLocate: () -> Unit,
    onOpenStation: (Station) -> Unit,
) {
    val states = status.stopStates()
    val lastIndex = status.lastDetectedIndex()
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
            RouteMap(status, located, states, lastIndex, focus, legs, detections, me)
            Text(stringResource(R.string.map_attribution), style = MaterialTheme.typography.labelSmall)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            LegendDot(PassedStopColor)
            Text(stringResource(R.string.map_legend_passed), style = MaterialTheme.typography.bodySmall)
            LegendDot(UpcomingStopColor)
            Text(stringResource(R.string.map_legend_upcoming), style = MaterialTheme.typography.bodySmall)
            if (me != null) {
                LegendDot(MyPositionColor)
                Text(stringResource(R.string.map_legend_me), style = MaterialTheme.typography.bodySmall)
            }
        }
        OutlinedButton(onClick = onLocate) { Text(stringResource(R.string.map_locate_me)) }
        status.lastStation?.let { last ->
            Text(
                stringResource(R.string.last_detection, last, formatTime(status.lastDetectionMillis)),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Text(stringResource(R.string.map_note), style = MaterialTheme.typography.bodySmall)

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            status.stops.forEachIndexed { index, stop ->
                val located = locations.getOrNull(index) != null
                StopCard(
                    stop = stop,
                    passed = states[index].passed,
                    delayMin = states[index].delayMin,
                    onClick = if (located) ({ focus = MapFocus(index, System.nanoTime()) }) else null,
                    onLongClick = stop.code?.let { code -> { onOpenStation(Station(stop.station, code)) } },
                    note = if (located) null else stringResource(R.string.map_no_position_stop),
                    notDeparted = status.notDeparted,
                )
            }
        }
    }
}

/** How far the green line runs past a detected station that is not a listed stop. */
private const val PastDetectedKm = 0.3

/** A station between two listed stops, placed on the track at the nearest vertex. */
private data class DetectedStation(val point: GeoPoint, val position: TrackPosition, val name: String, val detectedMillis: Long?)

/**
 * Non-stop stations detected while the app runs, per train. Keeps earlier ones on the map after a later
 * detection replaces the last one. Lost when the app restarts.
 */
private val seenNonStops = HashMap<String, LinkedHashMap<String, DetectedStation>>()

private fun rememberNonStops(
    key: String,
    status: TrainStatus,
    point: GeoPoint?,
    legs: List<List<GeoPoint>?>,
): List<DetectedStation> = synchronized(seenNonStops) {
    val seen = seenNonStops.getOrPut(key) { LinkedHashMap() }
    val name = status.lastStation
    if (name != null && point != null && status.lastDetectedIndex() < 0) {
        nearestTrackPosition(legs, point)?.let { seen[name] = DetectedStation(point, it, name, status.lastDetectionMillis) }
    }
    seen.values.toList()
}

private data class MapLoad(
    val status: TrainStatus,
    val locations: List<GeoPoint?>,
    val legs: List<List<GeoPoint>?>,
    val detections: List<DetectedStation>,
)

/** OpenStreetMap basemap with the route drawn over it. Tiles need no API key. */
@Composable
private fun RouteMap(
    status: TrainStatus,
    located: List<Pair<Int, GeoPoint>>,
    states: List<StopState>,
    lastIndex: Int,
    focus: MapFocus?,
    legs: List<List<GeoPoint>?>,
    detections: List<DetectedStation>,
    me: GeoPoint?,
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
            located.zipWithNext().forEachIndexed { leg, (from, to) ->
                // Follows the rail track when known; otherwise the line joins the two stations directly.
                val track = legs.getOrNull(leg) ?: listOf(from.second, to.second)
                val line = Polyline(map).apply {
                    setPoints(track.map { OsmPoint(it.lat, it.lon) })
                    outlinePaint.color = colorArgb(if (states[to.first].passed) PassedStopColor else UpcomingStopColor)
                    outlinePaint.strokeWidth = 12f
                    // Only station markers should respond to taps; the route line has no info to show.
                    setOnClickListener { _, _, _ -> true }
                }
                map.overlays.add(line)
                // The leg leaving the last departed station starts green for its first tenth, showing the train is on it.
                // A detected non-stop station on this leg already sets how far the train has got, so the half is skipped.
                val departed = from.first == lastIndex && status.stops[from.first].departureActualMillis != null
                if (departed && to.first > lastIndex && detections.none { it.position.leg == leg }) {
                    val travelled = Polyline(map).apply {
                        setPoints(track.take(maxOf(2, track.size / 10)).map { OsmPoint(it.lat, it.lon) })
                        outlinePaint.color = colorArgb(PassedStopColor)
                        outlinePaint.strokeWidth = 12f
                        setOnClickListener { _, _, _ -> true }
                    }
                    map.overlays.add(travelled)
                }
                // Between listed stops the detected stations are on the track: green runs up to each of them.
                detections.filter { it.position.leg == leg }.forEach { between ->
                    val upToStation = travelledThrough(track, between.position.vertex, between.point, PastDetectedKm)
                    map.overlays.add(
                        Polyline(map).apply {
                            setPoints(upToStation.map { OsmPoint(it.lat, it.lon) })
                            outlinePaint.color = colorArgb(PassedStopColor)
                            outlinePaint.strokeWidth = 12f
                            setOnClickListener { _, _, _ -> true }
                        },
                    )
                }
            }
            located.forEach { (index, point) ->
                val isLast = index == lastIndex
                val size = if (isLast) 40 else 26
                val color = when {
                    states[index].passed -> PassedStopColor
                    else -> UpcomingStopColor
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
            detections.forEach { station ->
                map.overlays.add(
                    Marker(map).apply {
                        position = OsmPoint(station.point.lat, station.point.lon)
                        icon = ringIcon(map.context, PassedStopColor, 20)
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                        title = station.name
                        snippet = map.context.getString(R.string.map_not_a_stop, formatTime(station.detectedMillis))
                        setOnMarkerClickListener { marker, _ ->
                            marker.showInfoWindow()
                            true
                        }
                    },
                )
            }
            // Drawn last so the user's own position stays visible above the stop markers.
            me?.let { point ->
                map.overlays.add(
                    Marker(map).apply {
                        position = OsmPoint(point.lat, point.lon)
                        icon = circleIcon(map.context, MyPositionColor, 18)
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                        setOnMarkerClickListener { _, _ -> true }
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

/** Hollow ring: marks a station the train passes without stopping at. */
private fun ringIcon(context: Context, color: Color, diameterDp: Int): Drawable {
    val density = context.resources.displayMetrics.density
    val px = (diameterDp * density).toInt()
    return GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(android.graphics.Color.WHITE)
        setStroke((3 * density).toInt(), colorArgb(color))
        setSize(px, px)
    }
}

/** Blue, distinct from the green and orange stop colours. */
private val MyPositionColor = Color(0xFF1E88E5)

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
