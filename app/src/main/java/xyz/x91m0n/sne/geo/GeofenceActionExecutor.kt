package xyz.x91m0n.sne.geo

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import xyz.x91m0n.sne.R
import xyz.x91m0n.sne.data.AppRepository
import xyz.x91m0n.sne.model.GeoZone
import xyz.x91m0n.sne.model.ZoneShape
import xyz.x91m0n.sne.nfc.RootNfcController
import xyz.x91m0n.sne.util.LocaleHelper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume

object GeofenceActionExecutor {

    private const val CHANNEL_ID = "sne_auto_switch"
    const val NOTIF_ID = 9102

    private val switchMutex = Mutex()

    enum class SwitchOutcome {
        SWITCHED,
        SKIPPED,
        RETRY_NEEDED
    }

    private fun nowTime(): String = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())

    suspend fun executeRestoreStock(context: Context, reason: String): SwitchOutcome = switchMutex.withLock {
        val appCtx = context.applicationContext
        val repo = AppRepository.getInstance(appCtx)
        val settings = repo.settings.value
        val time = nowTime()

        val res = RootNfcController.restoreStock(appCtx, settings)
        if (res.success) {
            repo.setActiveCardId(null)
            repo.appendEventLog("[$time] $reason -> STOCK")
            RootNfcController.notifySurfaces(appCtx)
            SwitchOutcome.SWITCHED
        } else {
            repo.appendEventLog("[$time] $reason -> STOCK ERR: ${res.message}")
            SwitchOutcome.RETRY_NEEDED
        }
    }

    suspend fun executeCardSwitch(
        context: Context,
        cardId: String,
        reason: String,
        zoneId: String? = null,
        isEnter: Boolean = true,
        bypassDebounce: Boolean = false
    ): SwitchOutcome = switchMutex.withLock {
        val appCtx = context.applicationContext
        val repo = AppRepository.getInstance(appCtx)
        val settings = repo.settings.value
        val ctx = LocaleHelper.localizedContext(appCtx, settings.language)
        val time = nowTime()

        val card = repo.getCardById(cardId) ?: run {
            repo.appendEventLog("[$time] $reason -> card not found")
            return@withLock SwitchOutcome.SKIPPED
        }

        if (zoneId != null) {
            if (isEnter) repo.setOccupiedZoneId(zoneId)
            else if (repo.getOccupiedZoneId() == zoneId) repo.setOccupiedZoneId(null)
        }

        if (repo.activeCardId.value == card.id) {
            repo.appendEventLog("[$time] $reason -> ${card.name} already active")
            return@withLock SwitchOutcome.SKIPPED
        }

        if (!bypassDebounce && settings.geofenceDebounceSec > 0) {
            val elapsedSec = (System.currentTimeMillis() - repo.getLastGeoSwitchMs()) / 1000L
            val lastZoneId = repo.getLastTriggeredZoneId()
            val sameZone = zoneId != null && zoneId == lastZoneId
            // Only apply full debounce for repeated triggers on the same zone;
            // allow switching to a different zone after a tiny 8s anti-flap window.
            val effectiveDebounce = if (sameZone || lastZoneId == null) settings.geofenceDebounceSec else minOf(settings.geofenceDebounceSec, 8)
            if (elapsedSec < effectiveDebounce) {
                repo.appendEventLog("[$time] $reason -> debounce (${elapsedSec}s/${effectiveDebounce}s)")
                return@withLock SwitchOutcome.SKIPPED
            }
        }

        val res = RootNfcController.applyCard(appCtx, card, settings)
        if (res.success) {
            repo.setActiveCardId(card.id)
            if (!bypassDebounce) {
                repo.setLastGeoSwitchMs(System.currentTimeMillis())
                repo.setLastTriggeredZoneId(zoneId)
            }
            repo.appendEventLog("[$time] $reason -> OK: ${card.name} (${card.formattedUid()})")
            // Always notify widget & tile AFTER activeCardId has been persisted
            RootNfcController.notifySurfaces(appCtx)
            if (settings.notifyOnAutoSwitch) {
                showNotification(appCtx, ctx, "SNE: ${card.name}", "$reason • UID ${card.formattedUid()}")
            }
            SwitchOutcome.SWITCHED
        } else {
            repo.appendEventLog("[$time] $reason -> ERR: ${res.message}")
            SwitchOutcome.RETRY_NEEDED
        }
    }

    /**
     * Evaluates a single location snapshot against all enabled zones.
     * Used by GeofenceWatchdogWorker (15-min safety net) and manual Sync.
     * Respects manual user overrides while remaining inside the same occupied zone.
     */
    suspend fun evaluateLocationSnapshot(
        context: Context,
        lat: Double,
        lon: Double,
        accuracyMeters: Float,
        sourceTag: String
    ): SwitchOutcome {
        val appCtx = context.applicationContext
        val repo = AppRepository.getInstance(appCtx)
        val ctx = LocaleHelper.localizedContext(appCtx, repo.settings.value.language)
        val enabledZones = repo.zones.value.filter { it.enabled && (it.enterCardId != null || it.exitCardId != null) }
        if (enabledZones.isEmpty()) return SwitchOutcome.SKIPPED

        // Pick the smallest (most specific) zone containing the coordinate
        val matchingZone = enabledZones
            .filter { GeoMath.isPointInZone(lat, lon, it) }
            .minByOrNull { it.radiusMeters }

        val prevZoneId = repo.getOccupiedZoneId()

        if (matchingZone != null) {
            if (matchingZone.id == prevZoneId) {
                return SwitchOutcome.SKIPPED
            }
            val enterCardId = matchingZone.enterCardId
            if (enterCardId != null) {
                val reason = "$sourceTag (${ctx.getString(R.string.geo_enter)}: ${matchingZone.name})"
                return executeCardSwitch(
                    context = appCtx,
                    cardId = enterCardId,
                    reason = reason,
                    zoneId = matchingZone.id,
                    isEnter = true,
                    bypassDebounce = false
                )
            } else {
                repo.setOccupiedZoneId(matchingZone.id)
                return SwitchOutcome.SKIPPED
            }
        } else if (prevZoneId != null) {
            val prevZone = enabledZones.firstOrNull { it.id == prevZoneId }
            if (prevZone == null) {
                repo.setOccupiedZoneId(null)
                return SwitchOutcome.SKIPPED
            }
            // Prevent false exits from coarse indoor cell-tower jitter
            val distFromCenter = GeoMath.distanceMeters(lat, lon, prevZone.latitude, prevZone.longitude)
            val margin = accuracyMeters.coerceIn(25f, 120f)
            if (distFromCenter <= prevZone.radiusMeters + margin) {
                return SwitchOutcome.SKIPPED
            }
            val exitCardId = prevZone.exitCardId
            if (exitCardId != null) {
                val reason = "$sourceTag (${ctx.getString(R.string.geo_exit)}: ${prevZone.name})"
                return executeCardSwitch(
                    context = appCtx,
                    cardId = exitCardId,
                    reason = reason,
                    zoneId = prevZone.id,
                    isEnter = false,
                    bypassDebounce = false
                )
            } else {
                repo.setOccupiedZoneId(null)
                return SwitchOutcome.SKIPPED
            }
        }

        return SwitchOutcome.SKIPPED
    }

    @SuppressLint("MissingPermission")
    suspend fun fetchFreshOrCachedLocation(
        context: Context,
        highAccuracy: Boolean = false,
        maxCacheAgeMs: Long = 180_000L,
        timeoutMs: Long = 7_000L
    ): Location? {
        val appCtx = context.applicationContext
        val hasFine = ContextCompat.checkSelfPermission(appCtx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(appCtx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!hasFine && !hasCoarse) return null

        val fused = LocationServices.getFusedLocationProviderClient(appCtx)

        val cached = withTimeoutOrNull(2_000L) {
            suspendCancellableCoroutine<Location?> { cont ->
                fused.lastLocation
                    .addOnSuccessListener { if (cont.isActive) cont.resume(it) }
                    .addOnFailureListener { if (cont.isActive) cont.resume(null) }
            }
        }

        val now = System.currentTimeMillis()
        if (cached != null && !highAccuracy && (now - cached.time) in 0..maxCacheAgeMs && cached.accuracy <= 150f) {
            return cached
        }

        val priority = if (highAccuracy && hasFine) Priority.PRIORITY_HIGH_ACCURACY else Priority.PRIORITY_BALANCED_POWER_ACCURACY
        val cts = CancellationTokenSource()
        val fresh = withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine<Location?> { cont ->
                cont.invokeOnCancellation { cts.cancel() }
                fused.getCurrentLocation(priority, cts.token)
                    .addOnSuccessListener { if (cont.isActive) cont.resume(it) }
                    .addOnFailureListener { if (cont.isActive) cont.resume(null) }
            }
        }
        if (fresh == null) cts.cancel()
        return fresh ?: cached
    }

    fun isInsideZoneBoundingCircle(lat: Double, lon: Double, zone: GeoZone): Boolean =
        GeoMath.distanceMeters(lat, lon, zone.latitude, zone.longitude) <= (zone.radiusMeters + 50f)

    fun buildStatusNotification(appCtx: Context, title: String, body: String): Notification {
        val repo = AppRepository.getInstance(appCtx)
        val ctx = LocaleHelper.localizedContext(appCtx, repo.settings.value.language)
        val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, ctx.getString(R.string.notif_channel_name), NotificationManager.IMPORTANCE_LOW)
        )
        return NotificationCompat.Builder(appCtx, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_nfc_tile)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .build()
    }

    private fun showNotification(appCtx: Context, ctx: Context, title: String, body: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(appCtx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        }
        val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, ctx.getString(R.string.notif_channel_name), NotificationManager.IMPORTANCE_LOW)
        )
        val notif = NotificationCompat.Builder(appCtx, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_nfc_tile)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .build()
        nm.notify(NOTIF_ID, notif)
    }
}
