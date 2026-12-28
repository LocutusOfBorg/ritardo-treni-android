package it.trenilive.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.CancellationSignal
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import it.trenilive.domain.GeoPoint
import it.trenilive.domain.LocatedStation
import it.trenilive.domain.NearbyStation
import it.trenilive.domain.catalogueLocation
import it.trenilive.domain.nearestStations
import it.trenilive.domain.parseStationCatalogue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

/** Station names and available coordinates bundled in assets/stations.csv, parsed on first use. */
class StationCatalogue(private val context: Context) {
    private val catalogue by lazy {
        parseStationCatalogue(context.assets.open(FILE).bufferedReader().use { it.readText() })
    }

    suspend fun nearest(from: GeoPoint, limit: Int): List<NearbyStation> = withContext(Dispatchers.Default) {
        nearestStations(catalogue.located, from, limit)
    }

    suspend fun location(name: String): GeoPoint? = withContext(Dispatchers.Default) {
        catalogueLocation(catalogue.located, name)
    }

    suspend fun namesByCode(): Map<String, String> = withContext(Dispatchers.Default) {
        catalogue.namesByCode
    }

    suspend fun locatedStations(): List<LocatedStation> = withContext(Dispatchers.Default) {
        catalogue.located
    }

    private companion object {
        const val FILE = "stations.csv"
    }
}

fun hasLocationPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED

/** False on phones with no location hardware at all (some older or budget devices); location features are then hidden. */
fun hasLocationHardware(context: Context): Boolean =
    context.packageManager.hasSystemFeature(PackageManager.FEATURE_LOCATION)

private const val WATCH_INTERVAL_MS = 3_000L
private const val WATCH_DISTANCE_M = 5f

/**
 * Calls [onChange] with each new position while the map is open. Null means no provider is on.
 * Returns a function that stops the updates. Callers must check [hasLocationPermission] first.
 */
@SuppressLint("MissingPermission")
fun watchLocation(context: Context, onChange: (GeoPoint?) -> Unit): () -> Unit {
    val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
    val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) = onChange(GeoPoint(location.latitude, location.longitude))

        override fun onProviderDisabled(provider: String) {
            if (providers.none { manager.isProviderEnabled(it) }) onChange(null)
        }
    }
    val enabled = providers.filter { manager.isProviderEnabled(it) }
    if (enabled.isEmpty()) onChange(null)
    enabled.forEach { manager.requestLocationUpdates(it, WATCH_INTERVAL_MS, WATCH_DISTANCE_M, listener, Looper.getMainLooper()) }
    return { manager.removeUpdates(listener) }
}

/** True when GPS or network location is switched on in the system settings. */
fun locationEnabled(context: Context): Boolean {
    val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    return listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).any { manager.isProviderEnabled(it) }
}

/** The newest position the system has cached for an enabled provider, or null. Callers must check [hasLocationPermission] first. */
@SuppressLint("MissingPermission")
fun lastKnownLocation(context: Context): GeoPoint? {
    val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    return listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
        .filter { manager.isProviderEnabled(it) }
        .firstNotNullOfOrNull { manager.getLastKnownLocation(it) }
        ?.let { GeoPoint(it.latitude, it.longitude) }
}

/**
 * The phone's current position, or null when no location provider is switched on or none is available.
 * Callers must check [hasLocationPermission] first.
 */
@SuppressLint("MissingPermission")
suspend fun currentLocation(context: Context): GeoPoint? {
    val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    val provider = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
        .firstOrNull { manager.isProviderEnabled(it) } ?: return null
    return suspendCancellableCoroutine { cont ->
        val cancel = CancellationSignal()
        cont.invokeOnCancellation { cancel.cancel() }
        LocationManagerCompat.getCurrentLocation(
            manager,
            provider,
            cancel,
            ContextCompat.getMainExecutor(context),
        ) { location: Location? ->
            if (cont.isActive) cont.resume(location?.let { GeoPoint(it.latitude, it.longitude) })
        }
    }
}
