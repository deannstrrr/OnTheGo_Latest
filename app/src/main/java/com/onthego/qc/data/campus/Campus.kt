package com.onthego.qc.data.campus

import android.content.Context
import android.location.Geocoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.osmdroid.util.GeoPoint
import java.util.Locale

/** The two fixed OnTheGo destinations (addresses from https://www.ciit.edu.ph/contact-us/). */
enum class Campus(val title: String, val shortName: String, val address: String, internal val query: String) {
    INTERWEAVE("CIIT Interweave", "Interweave", "94 Kamuning Rd, Quezon City", "94 Kamuning Road, Quezon City, Philippines"),
    GLITCH_TOWER("CIIT Glitch Tower", "Glitch Tower", "65 Kamuning Rd, Quezon City", "65 Kamuning Road, Quezon City, Philippines");

    companion object {
        fun fromTitle(title: String?): Campus? = entries.firstOrNull { it.title == title }
    }
}

/**
 * Resolves campus addresses through Android's Geocoder. Successful lookups are kept on the device
 * so later searches do not depend on the geocoder (a campus address is not personal data).
 * No coordinate is ever invented: if lookup fails and nothing is stored, the result is null.
 */
class CampusLocator(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("campus_points", Context.MODE_PRIVATE)

    fun cached(campus: Campus): GeoPoint? {
        val lat = prefs.getFloat("${campus.name}_lat", Float.NaN)
        val lon = prefs.getFloat("${campus.name}_lon", Float.NaN)
        return if (lat.isNaN() || lon.isNaN()) null else GeoPoint(lat.toDouble(), lon.toDouble())
    }

    suspend fun resolve(campus: Campus): GeoPoint? {
        cached(campus)?.let { return it }
        val point = withContext(Dispatchers.IO) {
            runCatching {
                if (!Geocoder.isPresent()) return@runCatching null
                @Suppress("DEPRECATION")
                Geocoder(appContext, Locale("en", "PH")).getFromLocationName(campus.query, 1)?.firstOrNull()
                    ?.takeIf { it.hasLatitude() && it.hasLongitude() && it.latitude in 14.55..14.80 && it.longitude in 120.95..121.16 }
                    ?.let { GeoPoint(it.latitude, it.longitude) }
            }.getOrNull()
        }
        if (point != null) {
            prefs.edit()
                .putFloat("${campus.name}_lat", point.latitude.toFloat())
                .putFloat("${campus.name}_lon", point.longitude.toFloat())
                .apply()
        }
        return point
    }
}
