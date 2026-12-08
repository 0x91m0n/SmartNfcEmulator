package xyz.x91m0n.sne.geo

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import xyz.x91m0n.sne.R
import xyz.x91m0n.sne.data.AppRepository
import xyz.x91m0n.sne.model.ZoneShape
import xyz.x91m0n.sne.util.LocaleHelper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

class NfcSwitchWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val notif = GeofenceActionExecutor.buildStatusNotification(
            applicationContext,
            "Smart NFC Emulator",
            "Switching NFC card…"
        )
        return ForegroundInfo(GeofenceActionExecutor.NOTIF_ID, notif)
    }

    override suspend fun doWork(): Result {
        val repo = AppRepository.getInstance(applicationContext)
        val settings = repo.settings.value
        val ctx = LocaleHelper.localizedContext(applicationContext, settings.language)

        if (inputData.getBoolean(KEY_RESTORE_STOCK, false)) {
            val reason = inputData.getString(KEY_REASON) ?: ctx.getString(R.string.widget_reason_stop)
            val outcome = GeofenceActionExecutor.executeRestoreStock(applicationContext, reason)
            return if (outcome == GeofenceActionExecutor.SwitchOutcome.RETRY_NEEDED && runAttemptCount < 2) Result.retry() else Result.success()
        }

        if (inputData.getBoolean(KEY_POLYGON_RECHECK, false)) {
            return handlePolygonRecheck(repo, ctx)
        }

        val cardId = inputData.getString(KEY_CARD_ID) ?: return Result.failure()
        val zoneId = inputData.getString(KEY_ZONE_ID)
        val isEnter = inputData.getBoolean(KEY_IS_ENTER, true)
        val bypassDebounce = inputData.getBoolean(KEY_BYPASS_DEBOUNCE, false)
        val reason = inputData.getString(KEY_REASON) ?: ctx.getString(R.string.geo_default_reason)

        val outcome = GeofenceActionExecutor.executeCardSwitch(
            context = applicationContext,
            cardId = cardId,
            reason = reason,
            zoneId = zoneId,
            isEnter = isEnter,
            bypassDebounce = bypassDebounce
        )

        return if (outcome == GeofenceActionExecutor.SwitchOutcome.RETRY_NEEDED && runAttemptCount < 2) {
            Result.retry()
        } else {
            Result.success()
        }
    }

    private suspend fun handlePolygonRecheck(repo: AppRepository, ctx: Context): Result {
        val zoneId = inputData.getString(KEY_ZONE_ID) ?: return Result.success()
        val attempt = inputData.getInt(KEY_RECHECK_ATTEMPT, 1)
        val zone = repo.getZoneById(zoneId) ?: return Result.success()
        if (!zone.enabled || zone.shape != ZoneShape.POLYGON || zone.polygonPoints.size < 3) return Result.success()

        val loc = GeofenceActionExecutor.fetchFreshOrCachedLocation(
            applicationContext,
            highAccuracy = true,
            maxCacheAgeMs = 15_000L,
            timeoutMs = 7_000L
        ) ?: return Result.success()

        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        if (GeoMath.isPointInPolygon(loc.latitude, loc.longitude, zone.polygonPoints)) {
            val enterCardId = zone.enterCardId
            if (enterCardId != null) {
                val reason = "${ctx.getString(R.string.geo_enter)}: ${zone.name}"
                GeofenceActionExecutor.executeCardSwitch(
                    context = applicationContext,
                    cardId = enterCardId,
                    reason = reason,
                    zoneId = zone.id,
                    isEnter = true,
                    bypassDebounce = false
                )
            } else {
                repo.setOccupiedZoneId(zone.id)
            }
            return Result.success()
        }

        // If user is still inside the outer bounding circle, check up to 3 times (25s apart)
        if (attempt < 3 && GeofenceActionExecutor.isInsideZoneBoundingCircle(loc.latitude, loc.longitude, zone)) {
            val nextData = Data.Builder()
                .putBoolean(KEY_POLYGON_RECHECK, true)
                .putString(KEY_ZONE_ID, zoneId)
                .putInt(KEY_RECHECK_ATTEMPT, attempt + 1)
                .build()
            val nextReq = OneTimeWorkRequestBuilder<NfcSwitchWorker>()
                .setInitialDelay(25, TimeUnit.SECONDS)
                .setInputData(nextData)
                .build()
            WorkManager.getInstance(applicationContext)
                .enqueueUniqueWork("poly_recheck_$zoneId", ExistingWorkPolicy.REPLACE, nextReq)
        } else {
            repo.appendEventLog("[$time] ${zone.name} -> polygon re-check done (outside)")
        }
        return Result.success()
    }

    companion object {
        const val KEY_CARD_ID = "card_id"
        const val KEY_ZONE_ID = "zone_id"
        const val KEY_IS_ENTER = "is_enter"
        const val KEY_REASON = "reason"
        const val KEY_BYPASS_DEBOUNCE = "bypass_debounce"
        const val KEY_RESTORE_STOCK = "restore_stock"
        const val KEY_POLYGON_RECHECK = "polygon_recheck"
        const val KEY_RECHECK_ATTEMPT = "recheck_attempt"
    }
}
