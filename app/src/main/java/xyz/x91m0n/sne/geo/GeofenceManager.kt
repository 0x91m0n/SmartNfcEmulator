package xyz.x91m0n.sne.geo

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingRequest
import com.google.android.gms.location.LocationServices
import xyz.x91m0n.sne.R
import xyz.x91m0n.sne.data.AppRepository
import xyz.x91m0n.sne.model.GeoZone
import xyz.x91m0n.sne.util.LocaleHelper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

class GeofenceManager(private val context: Context) {

    private val appCtx = context.applicationContext
    private val client = LocationServices.getGeofencingClient(appCtx)

    private fun localizedCtx(): Context {
        val lang = AppRepository.getInstance(appCtx).settings.value.language
        return LocaleHelper.localizedContext(appCtx, lang)
    }

    private fun buildPendingIntent(): PendingIntent {
        val intent = Intent(appCtx, GeofenceBroadcastReceiver::class.java).apply {
            action = ACTION_GEOFENCE_EVENT
            setPackage(appCtx.packageName)
        }
        return PendingIntent.getBroadcast(
            appCtx,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )
    }

    @SuppressLint("MissingPermission")
    fun syncZones(
        zones: List<GeoZone>,
        responsivenessSec: Int = 15,
        initialTriggerEnter: Boolean = true,
        onResult: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        val repo = AppRepository.getInstance(appCtx)
        val pendingIntent = buildPendingIntent()
        val activeZones = zones.filter { it.enabled && (it.enterCardId != null || it.exitCardId != null) }

        if (activeZones.isEmpty()) {
            cancelWatchdog()
            client.removeGeofences(pendingIntent).addOnCompleteListener {
                onResult(true, localizedCtx().getString(R.string.geo_no_active))
            }
            return
        }

        val hasFine = ContextCompat.checkSelfPermission(appCtx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!hasFine) {
            onResult(false, localizedCtx().getString(R.string.geo_sync_err, "ACCESS_FINE_LOCATION"))
            return
        }

        scheduleWatchdog()

        client.removeGeofences(pendingIntent).addOnCompleteListener {
            // Subscribe to ENTER + DWELL + EXIT for every active zone:
            // - DWELL (15s) gives a reliable second chance for polygon zones after crossing the bounding circle
            // - EXIT keeps occupiedZoneId accurate even when exitCardId is null
            val transitions = Geofence.GEOFENCE_TRANSITION_ENTER or
                Geofence.GEOFENCE_TRANSITION_DWELL or
                Geofence.GEOFENCE_TRANSITION_EXIT

            val geofences = activeZones.map { zone ->
                Geofence.Builder()
                    .setRequestId(zone.id)
                    .setCircularRegion(zone.latitude, zone.longitude, zone.radiusMeters.coerceAtLeast(100f))
                    .setExpirationDuration(Geofence.NEVER_EXPIRE)
                    .setTransitionTypes(transitions)
                    .setLoiteringDelay(15_000)
                    .setNotificationResponsiveness((responsivenessSec * 1000).coerceIn(5_000, 180_000))
                    .build()
            }

            val initialTrigger = if (initialTriggerEnter) {
                GeofencingRequest.INITIAL_TRIGGER_ENTER or GeofencingRequest.INITIAL_TRIGGER_DWELL
            } else {
                0
            }

            val request = GeofencingRequest.Builder()
                .setInitialTrigger(initialTrigger)
                .addGeofences(geofences)
                .build()

            client.addGeofences(request, pendingIntent)
                .addOnSuccessListener {
                    repo.setLastGeofenceSyncMs(System.currentTimeMillis())
                    onResult(true, localizedCtx().getString(R.string.geo_synced, activeZones.size))
                }
                .addOnFailureListener { e ->
                    val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
                    repo.appendEventLog("[$time] Geofence sync ERR: ${e.message}")
                    onResult(false, localizedCtx().getString(R.string.geo_sync_err, e.message ?: ""))
                }
        }
    }

    fun syncFromRepository(
        initialTriggerEnter: Boolean = false,
        onResult: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        val repo = AppRepository.getInstance(appCtx)
        syncZones(repo.zones.value, repo.settings.value.geofenceResponsivenessSec, initialTriggerEnter, onResult)
    }

    private fun scheduleWatchdog() {
        val req = PeriodicWorkRequestBuilder<GeofenceWatchdogWorker>(15, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(appCtx).enqueueUniquePeriodicWork(
            WATCHDOG_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            req
        )
    }

    private fun cancelWatchdog() {
        WorkManager.getInstance(appCtx).cancelUniqueWork(WATCHDOG_WORK_NAME)
    }

    companion object {
        private const val REQUEST_CODE = 9101
        const val ACTION_GEOFENCE_EVENT = "xyz.x91m0n.sne.ACTION_GEOFENCE_EVENT"
        private const val WATCHDOG_WORK_NAME = "sne_geofence_watchdog"
    }
}
