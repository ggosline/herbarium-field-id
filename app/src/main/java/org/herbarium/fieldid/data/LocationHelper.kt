package org.herbarium.fieldid.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import androidx.core.content.ContextCompat
import java.util.Locale
import kotlin.math.abs

data class GpsFix(
    val latitude: Double,
    val longitude: Double,
    val altitudeM: Double?,
    val accuracyM: Float
) {
    fun formatShort(): String {
        val ns = if (latitude >= 0) "N" else "S"
        val ew = if (longitude >= 0) "E" else "W"
        val altStr = altitudeM?.let { " · ${it.toInt()}m" } ?: ""
        return "%.3f°%s, %.3f°%s%s (±%dm)".format(
            Locale.US, abs(latitude), ns, abs(longitude), ew, altStr, accuracyM.toInt()
        )
    }
}

/**
 * Pure Android LocationManager GPS reader — works 100% offline with zero Google Play Services.
 */
object LocationHelper {
    @SuppressLint("MissingPermission")
    fun getBestLastKnownFix(context: Context): GpsFix? {
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) return null

        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        val candidates = mutableListOf<Location>()
        for (provider in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)) {
            try {
                lm.getLastKnownLocation(provider)?.let { candidates.add(it) }
            } catch (_: Exception) {}
        }
        val best = candidates.maxByOrNull { it.time } ?: return null
        return GpsFix(
            latitude = best.latitude,
            longitude = best.longitude,
            altitudeM = if (best.hasAltitude()) best.altitude else null,
            accuracyM = best.accuracy
        )
    }
}
