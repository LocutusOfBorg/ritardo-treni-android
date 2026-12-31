package it.trenilive.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.view.MotionEvent
import android.view.View
import android.widget.TextView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import it.trenilive.data.StationCatalogue
import it.trenilive.data.hasLocationHardware
import it.trenilive.data.hasLocationPermission
import it.trenilive.data.locationEnabled
import it.trenilive.data.watchLocation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.res.painterResource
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
import org.osmdroid.views.overlay.infowindow.MarkerInfoWindow


@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun TrainMapScreen(
    repo: TreniRepository,
    ref: TrainRef,
    isFavourite: Boolean,
    onToggleFavourite: () -> Unit,
    isTracked: Boolean,
    onToggleTracked: () -> Unit,
    onBack: () -> Unit,
    onOpenStation: (Station) -> Unit,
) {
    val context = LocalContext.current
    val refresher = rememberRefresher()
    AutoRefresh { refresher.refresh() }
    val catalogue = remember { StationCatalogue(context) }
    val data = rememberLoad(ref.number, ref.originCode, ref.departureMillis, refresher = refresher) {
        val status = repo.trainStatus(ref)
        val locations = repo.stopLocations(status.stops, catalogue.locatedStations())
        val legs = if (status.boardRouteUnavailable) emptyList() else repo.railLegs(locations.filterNotNull())
        // The last detection can be a station that is not in the stop list; it is then placed from the catalogue.
        val detected = status.lastStation?.takeIf { status.lastDetectedIndex() < 0 }?.let { catalogue.location(it) }
        MapLoad(status, locations, legs, rememberNonStops("${ref.number}/${ref.departureMillis}", status, detected, legs))
    }

    // The own-position dot is live once the locate button has been tapped. A null update clears the dot.
    var tracking by remember { mutableStateOf(false) }
    var myPosition by remember { mutableStateOf<GeoPoint?>(null) }
    var askForGps by remember { mutableStateOf(false) }
    DisposableEffect(tracking) {
        if (tracking && hasLocationPermission(context)) {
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
        if (granted.values.any { it }) tracking = true
    }
    val onLocate: () -> Unit = {
        when {
            !locationEnabled(context) -> askForGps = true
            hasLocationPermission(context) -> tracking = true
            else -> locationPermissions.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }
    }
    if (askForGps) {
        AlertDialog(
            onDismissRequest = { askForGps = false },
            title = { Text(stringResource(R.string.map_gps_off_title)) },
            text = { Text(stringResource(R.string.map_gps_off_message)) },
            confirmButton = {
                TextButton(onClick = {
                    askForGps = false
                    context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                }) { Text(stringResource(R.string.map_gps_open_settings)) }
            },
            dismissButton = {
                TextButton(onClick = { askForGps = false }) { Text(stringResource(R.string.map_gps_cancel)) }
            },
        )
    }

    PullToRefreshBox(
        isRefreshing = refresher.busy && refresher.pulled && data !is Load.Loading,
        onRefresh = { refresher.pull() },
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
    ) {
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(
            stringResource(R.string.train_title, ref.number),
            onBack = onBack,
            onRefresh = { refresher.refresh() },
            refreshing = refresher.busy,
            isFavourite = isFavourite,
            onToggleFavourite = onToggleFavourite,
            isTracked = isTracked,
            onToggleTracked = onToggleTracked,
            compact = true,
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
                onLocate = onLocate,
                onOpenStation = onOpenStation,
            )
        }
    }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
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
    // Each tap on the locate button is a new request, so the map recentres once per tap.
    var locateNonce by remember { mutableStateOf(0L) }
    val locate: () -> Unit = {
        locateNonce++
        onLocate()
    }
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
            Box {
                RouteMap(status, located, states, lastIndex, focus, legs, detections, me, locateNonce, onOpenStation)
                if (hasLocationHardware(LocalContext.current)) IconButton(
                    onClick = locate,
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(40.dp)
                        .background(MaterialTheme.colorScheme.surface, CircleShape),
                ) {
                    Icon(
                        painterResource(R.drawable.ic_my_location),
                        contentDescription = stringResource(R.string.map_locate_me),
                        tint = MyPositionColor,
                    )
                }
            }
            Text(stringResource(R.string.map_attribution), style = MaterialTheme.typography.labelSmall)
        }
        Text(
            stringResource(R.string.map_legend_title),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            MapLegendItem(PassedStopColor, stringResource(R.string.map_legend_passed))
            MapLegendItem(UpcomingStopColor, stringResource(R.string.map_legend_upcoming))
            MapLegendItem(CancelledStopColor, stringResource(R.string.map_legend_cancelled))
            MapLegendItem(MyPositionColor, stringResource(R.string.map_legend_me))
        }
        Text(stringResource(R.string.map_legend_lines), style = MaterialTheme.typography.bodySmall)
        status.partialCancellation?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }
        if (status.boardForecast) {
            Text(stringResource(R.string.italo_board_forecast), style = MaterialTheme.typography.bodySmall)
        }
        if (status.boardRouteUnavailable) {
            Text(stringResource(R.string.italo_board_route_unavailable), style = MaterialTheme.typography.bodySmall)
        }
        status.lastStation?.let { last ->
            Text(
                stringResource(R.string.train_title, status.number),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                if (status.arrived) {
                    stringResource(R.string.arrived_at_station, last, formatTime(status.lastDetectionMillis))
                } else {
                    stringResource(R.string.last_detection, last, formatTime(status.lastDetectionMillis))
                },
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
                    cancelled = states[index].cancelled,
                )
            }
        }
    }
}

@Composable
private fun MapLegendItem(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        LegendDot(color)
        Text(label, style = MaterialTheme.typography.bodySmall)
    }
}

/** How far the green line runs past a detected station that is not a listed stop. */
private const val PastDetectedKm = 0.3

/** A station between two listed stops, placed on the track at the nearest vertex. */
internal data class DetectedStation(val point: GeoPoint, val position: TrackPosition, val name: String, val detectedMillis: Long?)

internal data class RouteLine(
    val points: List<GeoPoint>,
    val passed: Boolean,
    val approximate: Boolean = false,
    val cancelled: Boolean = false,
)

internal fun routeLines(
    located: List<Pair<Int, GeoPoint>>,
    states: List<StopState>,
    legs: List<List<GeoPoint>?>,
    departedIndex: Int,
    detections: List<DetectedStation>,
    cancelledSection: IntRange? = null,
    cancelled: Boolean = false,
): List<RouteLine> {
    val lines = mutableListOf<RouteLine>()
    val lastPassedIndex = states.indexOfLast { it.passed }
    located.zipWithNext().forEachIndexed { leg, (from, to) ->
        val railTrack = legs.getOrNull(leg)
        val track = railTrack ?: listOf(from.second, to.second)
        val cancelledLeg = cancelled || (cancelledSection != null &&
            from.first >= cancelledSection.first && to.first <= cancelledSection.last)
        lines += RouteLine(track, passed = !cancelledLeg && to.first <= lastPassedIndex, approximate = railTrack == null, cancelled = cancelledLeg)
        if (cancelledLeg) return@forEachIndexed
        if (from.first == departedIndex && detections.none { it.position.leg == leg }) {
            lines += RouteLine(track.take(maxOf(2, track.size / 10)), passed = true)
        }
        detections.filter { it.position.leg == leg }.forEach { between ->
            lines += RouteLine(travelledThrough(track, between.position.vertex, PastDetectedKm), passed = true)
        }
    }
    return lines.sortedBy { if (it.passed) 1 else 0 }
}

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
    locateNonce: Long,
    onOpenStation: (Station) -> Unit,
) {
    val appliedFocus = remember { arrayOfNulls<MapFocus>(1) }
    val fitted = remember { booleanArrayOf(false) }
    val appliedLocate = remember { longArrayOf(0L) }
    val recentreWhenFixed = remember { booleanArrayOf(false) }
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
            val popup = object : MarkerInfoWindow(R.layout.map_station_bubble, map) {
                override fun onOpen(item: Any) {
                    super.onOpen(item)
                    val description = view.findViewById<TextView>(R.id.bubble_description)
                    description.visibility = if (description.text.isEmpty()) View.GONE else View.VISIBLE
                }
            }
            val points = located.map { (_, p) -> OsmPoint(p.lat, p.lon) }
            val departedIndex = status.stops.indexOfLast { it.departureActualMillis != null }
            val lines = if (status.boardRouteUnavailable) emptyList()
                else routeLines(located, states, legs, departedIndex, detections, status.cancelledSection, status.cancelled)
            lines.forEach { segment ->
                val color = when {
                    segment.cancelled -> CancelledStopColor
                    segment.passed -> PassedTrackColor
                    else -> UpcomingTrackColor
                }
                listOf(Color.White to 18f, color to 12f).forEach { (lineColor, width) ->
                    val line = Polyline(map).apply {
                        usePath(true)
                        setPoints(segment.points.map { OsmPoint(it.lat, it.lon) })
                        outlinePaint.color = colorArgb(lineColor)
                        outlinePaint.strokeWidth = width
                        outlinePaint.strokeCap = Paint.Cap.ROUND
                        outlinePaint.strokeJoin = Paint.Join.ROUND
                        if (segment.approximate) outlinePaint.pathEffect = DashPathEffect(floatArrayOf(24f, 18f), 0f)
                        // Only station markers should respond to taps; the route line has no info to show.
                        setOnClickListener { _, _, _ -> true }
                    }
                    map.overlays.add(line)
                }
            }
            located.forEach { (index, point) ->
                val isLast = index == lastIndex
                val isFocused = index == focus?.index
                val size = if (isLast || isFocused) 40 else 26
                val color = when {
                    states[index].cancelled -> CancelledStopColor
                    states[index].passed -> PassedStopColor
                    else -> UpcomingStopColor
                }
                map.overlays.add(
                    object : Marker(map) {
                        override fun onLongPress(event: MotionEvent, mapView: MapView): Boolean {
                            if (!hitTest(event, mapView)) return false
                            val stop = status.stops[index]
                            val code = stop.code ?: return super.onLongPress(event, mapView)
                            onOpenStation(Station(stop.station, code))
                            return true
                        }
                    }.apply {
                        position = OsmPoint(point.lat, point.lon)
                        relatedObject = index
                        icon = dotIcon(map.context, color, size)
                        title = status.stops[index].station
                        infoWindow = popup
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                        setOnMarkerClickListener { marker, _ ->
                            map.controller.animateTo(marker.position)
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
                        icon = dotIcon(map.context, PassedStopColor, 20, filled = false)
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                        title = station.name
                        infoWindow = popup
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
                        icon = dotIcon(map.context, MyPositionColor, 18)
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                        title = map.context.getString(R.string.map_legend_me)
                        infoWindow = popup
                        setOnMarkerClickListener { marker, _ ->
                            map.controller.animateTo(position)
                            marker.showInfoWindow()
                            true
                        }
                    },
                )
            }
            // Frames the route once; later updates (such as the live position dot) must keep the user's zoom and pan.
            if (!fitted[0]) {
                fitted[0] = true
                if (points.size == 1) {
                    map.controller.setZoom(13.0)
                    map.controller.setCenter(points.first())
                } else if (points.size > 1) {
                    map.post { map.zoomToBoundingBox(BoundingBox.fromGeoPoints(points), false, 80) }
                }
            }
            // Applies a station tapped in the list once; later recompositions must not reopen its bubble.
            if (focus != null && focus != appliedFocus[0]) {
                appliedFocus[0] = focus
                map.overlays.filterIsInstance<Marker>().firstOrNull { it.relatedObject == focus.index }?.let { marker ->
                    map.controller.animateTo(marker.position)
                    marker.showInfoWindow()
                }
            }
            // A locate tap centres on the live dot; if the first fix has not arrived yet, centring waits for it.
            if (locateNonce != appliedLocate[0]) {
                appliedLocate[0] = locateNonce
                recentreWhenFixed[0] = true
            }
            if (recentreWhenFixed[0] && me != null) {
                recentreWhenFixed[0] = false
                map.controller.animateTo(OsmPoint(me.lat, me.lon))
            }
            map.invalidate()
        },
    )
}

/** A station picked in the stop list. The nonce makes each tap a new request, even for the same station. */
private data class MapFocus(val index: Int, val nonce: Long)

/** Filled dot for a stop; hollow ring (white inside) for a station the train passes without stopping at. */
private fun dotIcon(context: Context, color: Color, diameterDp: Int, filled: Boolean = true): Drawable {
    val density = context.resources.displayMetrics.density
    val px = (diameterDp * density).toInt()
    return GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(if (filled) colorArgb(color) else android.graphics.Color.WHITE)
        setStroke((3 * density).toInt(), if (filled) android.graphics.Color.WHITE else colorArgb(color))
        setSize(px, px)
    }
}

private fun colorArgb(color: Color): Int = color.toArgb()

private val PassedTrackColor = Color(0xFF006633)
private val UpcomingTrackColor = Color(0xFF6A35A5)

/** Blue, distinct from the route colours. */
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
