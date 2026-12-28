package it.trenilive.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import it.trenilive.R
import it.trenilive.data.StationCatalogue
import it.trenilive.domain.GeoPoint
import it.trenilive.domain.LocatedStation
import it.trenilive.domain.Station
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.tan
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint as OsmPoint
import org.osmdroid.util.TileSystem
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker

private const val CLUSTER_SIZE_DP = 56f
private const val CHOOSE_CLUSTER_ZOOM = 15.0
private const val MAP_UPDATE_DELAY_MS = 120L

/** Groups nearby visible stations in world-pixel cells so clusters split as the map is zoomed in. */
internal fun stationClusters(
    stations: List<LocatedStation>,
    zoom: Double,
    tileSize: Int,
    cellSize: Float,
): List<List<LocatedStation>> {
    val world = tileSize * 2.0.pow(zoom)
    fun pixel(point: GeoPoint): Pair<Double, Double> {
        val lat = point.lat.coerceIn(-85.05112878, 85.05112878) * PI / 180.0
        val x = (point.lon + 180.0) / 360.0
        val y = (1.0 - ln(tan(PI / 4.0 + lat / 2.0)) / PI) / 2.0
        return x * world to y * world
    }
    val groups = stations.groupBy { station ->
        val (x, y) = pixel(station.location)
        floor(x / cellSize).toLong() to floor(y / cellSize).toLong()
    }.values.map { it.toMutableList() }.toMutableList()
    fun center(group: List<LocatedStation>): Pair<Double, Double> {
        val points = group.map { pixel(it.location) }
        return points.map { it.first }.average() to points.map { it.second }.average()
    }
    var changed = true
    while (changed) {
        changed = false
        loop@ for (i in groups.indices) {
            val (x, y) = center(groups[i])
            for (j in i + 1 until groups.size) {
                val (otherX, otherY) = center(groups[j])
                val dx = x - otherX
                val dy = y - otherY
                if (dx * dx + dy * dy < (cellSize * 0.8).pow(2)) {
                    groups[i].addAll(groups.removeAt(j))
                    changed = true
                    break@loop
                }
            }
        }
    }
    return groups
}

@Composable
fun StationsMapScreen(onBack: () -> Unit, onPick: (Station) -> Unit) {
    val context = LocalContext.current
    val catalogue = remember { StationCatalogue(context) }
    val stations = rememberLoad { catalogue.locatedStations() }
    var choices by remember { mutableStateOf<List<Station>?>(null) }

    choices?.let { list ->
        AlertDialog(
            onDismissRequest = { choices = null },
            title = { Text(stringResource(R.string.stations_map_choose)) },
            text = {
                LazyColumn {
                    items(list, key = { it.code }) { station ->
                        Text(
                            station.name,
                            modifier = Modifier.fillMaxWidth().clickable {
                                choices = null
                                onPick(station)
                            }.padding(vertical = 12.dp),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { choices = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ScreenHeader(stringResource(R.string.stations_map_title), onBack = onBack)
        when (val state = stations) {
            Load.Loading -> CenteredProgress()
            is Load.Failed -> ErrorText(state.message)
            is Load.Ok -> {
                StationsMap(
                    stations = state.value,
                    onPick = onPick,
                    onChoose = { choices = it },
                    modifier = Modifier.fillMaxWidth().weight(1f).clipToBounds(),
                )
                Text(stringResource(R.string.map_attribution), style = MaterialTheme.typography.labelSmall)
                Text(stringResource(R.string.stations_map_note), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun StationsMap(
    stations: List<LocatedStation>,
    onPick: (Station) -> Unit,
    onChoose: (List<Station>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val currentPick by rememberUpdatedState(onPick)
    val currentChoose by rememberUpdatedState(onChoose)
    val map = remember(context) {
        Configuration.getInstance().userAgentValue = context.packageName
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            controller.setZoom(6.0)
            controller.setCenter(OsmPoint(42.8, 12.5))
        }
    }
    DisposableEffect(map, stations) {
        val density = context.resources.displayMetrics.density
        val icons = mutableMapOf<Int, BitmapDrawable>()
        var disposed = false
        val render = Runnable {
            val bounds = map.boundingBox.increaseByScale(1.3f)
            val visible = stations.filter { bounds.contains(it.location.lat, it.location.lon) }
            val clusters = stationClusters(visible, map.zoomLevelDouble, TileSystem.getTileSize(), CLUSTER_SIZE_DP * density)
            map.overlays.clear()
            clusters.forEach { group ->
                val location = GeoPoint(group.map { it.location.lat }.average(), group.map { it.location.lon }.average())
                val marker = Marker(map).apply {
                    position = OsmPoint(location.lat, location.lon)
                    icon = icons.getOrPut(group.size) { stationMarkerIcon(map, group.size) }
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                    title = if (group.size == 1) group.single().station.name
                        else context.getString(R.string.stations_map_cluster, group.size)
                    setOnMarkerClickListener { _, _ ->
                        when {
                            group.size == 1 -> currentPick(group.single().station)
                            map.zoomLevelDouble >= CHOOSE_CLUSTER_ZOOM ->
                                currentChoose(group.map { it.station }.sortedBy { it.name })
                            else -> map.controller.animateTo(position, map.zoomLevelDouble + 2.0, 400L)
                        }
                        true
                    }
                }
                map.overlays.add(marker)
            }
            map.invalidate()
        }
        fun scheduleRender() {
            if (disposed) return
            map.removeCallbacks(render)
            map.postDelayed(render, MAP_UPDATE_DELAY_MS)
        }
        val listener = object : MapListener {
            override fun onScroll(event: ScrollEvent?): Boolean {
                scheduleRender()
                return false
            }

            override fun onZoom(event: ZoomEvent?): Boolean {
                scheduleRender()
                return false
            }
        }
        map.addMapListener(listener)
        map.post {
            if (!disposed && stations.isNotEmpty()) {
                val points = stations.map { OsmPoint(it.location.lat, it.location.lon) }
                map.zoomToBoundingBox(BoundingBox.fromGeoPoints(points), false, 40)
            }
            scheduleRender()
        }
        onDispose {
            disposed = true
            map.removeCallbacks(render)
            map.removeMapListener(listener)
            map.onDetach()
        }
    }
    AndroidView(factory = { map }, modifier = modifier)
}

private fun stationMarkerIcon(map: MapView, count: Int): BitmapDrawable {
    val density = map.resources.displayMetrics.density
    val size = ((if (count == 1) 28 else 40) * density).toInt()
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.color = Color.WHITE
    canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint)
    paint.color = Color.rgb(0, 102, 51)
    canvas.drawCircle(size / 2f, size / 2f, size / 2f - 2 * density, paint)
    if (count > 1) {
        paint.color = Color.WHITE
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = (if (count < 100) 14 else 11) * density
        paint.isFakeBoldText = true
        canvas.drawText(count.toString(), size / 2f, size / 2f - (paint.ascent() + paint.descent()) / 2f, paint)
    }
    return BitmapDrawable(map.resources, bitmap)
}
