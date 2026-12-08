package xyz.x91m0n.sne.geo

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import xyz.x91m0n.sne.data.AppRepository
import kotlin.coroutines.resume

class GeofenceWatchdogWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val appCtx = applicationContext
        val repo = AppRepository.getInstance(appCtx)
        val activeZones = repo.zones.value.filter { it.enabled && (it.enterCardId != null || it.exitCardId != null) }
        if (activeZones.isEmpty()) return Result.success()

        // 1. Check current cached/balanced location against zones (catches missed Play Services triggers)
        val loc = GeofenceActionExecutor.fetchFreshOrCachedLocation(
            context = appCtx,
            highAccuracy = false,
            maxCacheAgeMs = 240_000L,
            timeoutMs = 7_000L
        )
        if (loc != null) {
            GeofenceActionExecutor.evaluateLocationSnapshot(
                context = appCtx,
                lat = loc.latitude,
                lon = loc.longitude,
                accuracyMeters = loc.accuracy,
                sourceTag = "AutoCheck"
            )
        }

        // 2. Periodically refresh Play Services geofence registration every 3 hours
        //    so silent Play Services updates or Doze wipes never leave geofences dead
        val hoursSinceSync = (System.currentTimeMillis() - repo.getLastGeofenceSyncMs()) / 3_600_000L
        if (hoursSinceSync >= 3L) {
            withTimeoutOrNull(8_000L) {
                suspendCancellableCoroutine<Unit> { cont ->
                    GeofenceManager(appCtx).syncFromRepository(initialTriggerEnter = false) { _, _ ->
                        if (cont.isActive) cont.resume(Unit)
                    }
                }
            }
        }

        return Result.success()
    }
}
