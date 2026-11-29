package com.example.service

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.exifinterface.media.ExifInterface
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume

private const val TAG = "ReceiptMetadata"

data class ReceiptMetadata(
    val dateLabel: String,
    val timeLabel: String,
    val locationLabel: String?,
    val latitude: Double?,
    val longitude: Double?,
    val locationPermissionGranted: Boolean,
    val dateFromExif: Boolean = false
)

class ReceiptMetadataExtractor {

    suspend fun extractInBackground(context: Context, imageUri: Uri): ReceiptMetadata =
        withContext(Dispatchers.IO) {
            val now = Date()
            var dateLabel = SimpleDateFormat("MMM d, yyyy", Locale.US).format(now)
            var timeLabel = SimpleDateFormat("h:mm a", Locale.US).format(now)
            var dateFromExif = false
            var exifLat: Double? = null
            var exifLng: Double? = null

            // 1. Inspect photo EXIF metadata for original capture time & GPS if present (gallery photos)
            try {
                context.contentResolver.openInputStream(imageUri)?.use { stream ->
                    val exif = ExifInterface(stream)
                    val rawDate = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                        ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
                    if (!rawDate.isNullOrBlank()) {
                        val parsed = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).parse(rawDate)
                        if (parsed != null) {
                            dateLabel = SimpleDateFormat("MMM d, yyyy", Locale.US).format(parsed)
                            timeLabel = SimpleDateFormat("h:mm a", Locale.US).format(parsed)
                            dateFromExif = true
                        }
                    }
                    val latLong = exif.latLong
                    if (latLong != null && latLong.size == 2) {
                        exifLat = latLong[0]
                        exifLng = latLong[1]
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "EXIF extraction skipped: ${e.message}")
            }

            // 2. Foreground location resolution when user granted Coarse or Fine location permission
            val hasLocationPermission = hasForegroundLocationPermission(context)
            var lat = exifLat
            var lng = exifLng
            if (lat == null && hasLocationPermission) {
                val loc = fetchCurrentLocationSafe(context)
                if (loc != null) {
                    lat = loc.latitude
                    lng = loc.longitude
                }
            }

            // 3. Reverse-geocode lat/lng into a clean readable place label
            val placeLabel = if (lat != null && lng != null) {
                reverseGeocode(context, lat, lng)
                    ?: String.format(Locale.US, "%.4f, %.4f", lat, lng)
            } else {
                null
            }

            ReceiptMetadata(
                dateLabel = dateLabel,
                timeLabel = timeLabel,
                locationLabel = placeLabel,
                latitude = lat,
                longitude = lng,
                locationPermissionGranted = hasLocationPermission,
                dateFromExif = dateFromExif
            )
        }

    fun hasForegroundLocationPermission(context: Context): Boolean {
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return coarse || fine
    }

    @SuppressLint("MissingPermission")
    private suspend fun fetchCurrentLocationSafe(context: Context): Location? {
        return try {
            val client = LocationServices.getFusedLocationProviderClient(context)
            // Try instant cached location first (~15ms) if recent (within 15 minutes)
            val cached = withTimeoutOrNull(800L) {
                client.lastLocation.await()
            }
            if (cached != null && (System.currentTimeMillis() - cached.time) <= 15 * 60 * 1000L) {
                return cached
            }
            val cts = CancellationTokenSource()
            val fresh = withTimeoutOrNull(2_500L) {
                client.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, cts.token).await()
            }
            fresh ?: cached
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Unable to fetch foreground location: ${e.message}")
            null
        }
    }

    @Suppress("DEPRECATION")
    private suspend fun reverseGeocode(context: Context, lat: Double, lng: Double): String? {
        if (!Geocoder.isPresent()) return null
        return try {
            val geocoder = Geocoder(context, Locale.getDefault())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                withTimeoutOrNull(2_000L) {
                    suspendCancellableCoroutine { cont ->
                        geocoder.getFromLocation(lat, lng, 1) { addresses ->
                            val first = addresses.firstOrNull()
                            cont.resume(formatAddress(first))
                        }
                    }
                }
            } else {
                val first = geocoder.getFromLocation(lat, lng, 1)?.firstOrNull()
                formatAddress(first)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Reverse geocoding failed: ${e.message}")
            null
        }
    }

    private fun formatAddress(address: android.location.Address?): String? {
        if (address == null) return null
        val parts = listOfNotNull(
            address.thoroughfare?.takeIf { it.isNotBlank() },
            address.locality?.takeIf { it.isNotBlank() } ?: address.subAdminArea?.takeIf { it.isNotBlank() },
            address.adminArea?.takeIf { it.isNotBlank() }
        ).distinct()
        return parts.joinToString(", ").take(140).ifBlank { null }
    }
}
