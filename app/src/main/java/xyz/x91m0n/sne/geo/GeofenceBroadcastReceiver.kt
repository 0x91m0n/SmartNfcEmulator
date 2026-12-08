package xyz.x91m0n.sne.geo

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofenceStatusCodes
import com.google.android.gms.location.GeofencingEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import xyz.x91m0n.sne.R
import xyz.x91m0n.sne.data.AppRepository
import xyz.x91m0n.sne.model.ZoneShape
import xyz.x91m0n.sne.util.LocaleHelper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

class GeofenceBroadcastReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val appCtx = context.applicationContext
        val event = GeofencingEvent.fromIntent(intent) ?: return
        val repo = AppRepository.getInstance(appCtx)
        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())

        if (event.hasError()) {
            val errName = GeofenceStatusCodes.getStatusCodeString(event.errorCode)
            repo.appendEventLog("[$time] Geofence event ERR: $errName (${event.errorCode})")
            if (event.errorCode == GeofenceStatusCodes.GEOFENCE_NOT_AVAILABLE) {
                val pending = goAsync()
                GeofenceManager(appCtx).syncFromRepository(initialTriggerEnter = false) { _, _ ->
                    runCatching { pending.finish() }
                }
            }
            return
        }

        val transition = event.geofenceTransition
        val triggering = event.triggeringGeofences ?: return
        val loc = event.triggeringLocation
        val isEnter = transition == Geofence.GEOFENCE_TRANSITION_ENTER || transition == Geofence.GEOFENCE_TRANSITION_DWELL
        val isExit = transition == Geofence.GEOFENCE_TRANSITION_EXIT
        if (!isEnter && !isExit) return

        val pendingResult = goAsync()
        val pm = appCtx.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val wakeLock = runCatching {
            pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sne:geofence_switch")?.apply {
                setReferenceCounted(false)
                acquire(15_000L)
            }
        }.getOrNull()

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val ctx = LocaleHelper.localizedContext(appCtx, repo.settings.value.language)
                val zones = triggering.mapNotNull { repo.getZoneById(it.requestId) }
                    .filter { it.enabled }
                    .sortedBy { it.radiusMeters }

                for (zone in zones) {
                    if (isEnter) {
                        if (zone.shape == ZoneShape.POLYGON && zone.polygonPoints.size >= 3) {
                            val checkLoc = loc ?: GeofenceActionExecutor.fetchFreshOrCachedLocation(appCtx, highAccuracy = true, timeoutMs = 3_500L)
                            if (checkLoc != null && !GeoMath.isPointInPolygon(checkLoc.latitude, checkLoc.longitude, zone.polygonPoints)) {
                                repo.appendEventLog("[$time] ${zone.name} -> outside polygon, scheduling re-check")
                                schedulePolygonRecheck(appCtx, zone.id, attempt = 1)
                                continue
                            }
                        }

                        val targetCardId = zone.enterCardId
                        if (targetCardId == null) {
                            repo.setOccupiedZoneId(zone.id)
                            continue
                        }

                        val label = ctx.getString(R.string.geo_enter)
                        val reason = "$label: ${zone.name}"
                        val outcome = withTimeoutOrNull(8_500L) {
                            GeofenceActionExecutor.executeCardSwitch(
                                context = appCtx,
                                cardId = targetCardId,
                                reason = reason,
                                zoneId = zone.id,
                                isEnter = true,
                                bypassDebounce = false
                            )
                        }
                        if (outcome == null || outcome == GeofenceActionExecutor.SwitchOutcome.RETRY_NEEDED) {
                            enqueueFallbackWorker(appCtx, targetCardId, zone.id, true, reason)
                        }
                        break
                    } else if (isExit) {
                        val targetCardId = zone.exitCardId
                        if (targetCardId == null) {
                            if (repo.getOccupiedZoneId() == zone.id) repo.setOccupiedZoneId(null)
                            continue
                        }

                        val label = ctx.getString(R.string.geo_exit)
                        val reason = "$label: ${zone.name}"
                        val outcome = withTimeoutOrNull(8_500L) {
                            GeofenceActionExecutor.executeCardSwitch(
                                context = appCtx,
                                cardId = targetCardId,
                                reason = reason,
                                zoneId = zone.id,
                                isEnter = false,
                                bypassDebounce = false
                            )
                        }
                        if (outcome == null || outcome == GeofenceActionExecutor.SwitchOutcome.RETRY_NEEDED) {
                            enqueueFallbackWorker(appCtx, targetCardId, zone.id, false, reason)
                        }
                        break
                    }
                }
            } finally {
                runCatching { if (wakeLock?.isHeld == true) wakeLock.release() }
                runCatching { pendingResult.finish() }
            }
        }
    }

    private fun enqueueFallbackWorker(context: Context, cardId: String, zoneId: String, isEnter: Boolean, reason: String) {
        val data = Data.Builder()
            .putString(NfcSwitchWorker.KEY_CARD_ID, cardId)
            .putString(NfcSwitchWorker.KEY_ZONE_ID, zoneId)
            .putBoolean(NfcSwitchWorker.KEY_IS_ENTER, isEnter)
            .putString(NfcSwitchWorker.KEY_REASON, reason)
            .putBoolean(NfcSwitchWorker.KEY_BYPASS_DEBOUNCE, false)
            .build()
        val req = OneTimeWorkRequestBuilder<NfcSwitchWorker>()
            .setInputData(data)
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()
        WorkManager.getInstance(context)
            .enqueueUniqueWork("geo_nfc_switch", ExistingWorkPolicy.REPLACE, req)
    }

    private fun schedulePolygonRecheck(context: Context, zoneId: String, attempt: Int) {
        val data = Data.Builder()
            .putBoolean(NfcSwitchWorker.KEY_POLYGON_RECHECK, true)
            .putString(NfcSwitchWorker.KEY_ZONE_ID, zoneId)
            .putInt(NfcSwitchWorker.KEY_RECHECK_ATTEMPT, attempt)
            .build()
        val req = OneTimeWorkRequestBuilder<NfcSwitchWorker>()
            .setInitialDelay(25, TimeUnit.SECONDS)
            .setInputData(data)
            .build()
        WorkManager.getInstance(context)
            .enqueueUniqueWork("poly_recheck_$zoneId", ExistingWorkPolicy.REPLACE, req)
    }
}
