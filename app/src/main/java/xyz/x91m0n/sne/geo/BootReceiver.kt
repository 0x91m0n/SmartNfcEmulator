package xyz.x91m0n.sne.geo

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.location.LocationManager
import xyz.x91m0n.sne.data.AppRepository
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val handled = action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == LocationManager.PROVIDERS_CHANGED_ACTION ||
            action == LocationManager.MODE_CHANGED_ACTION

        if (!handled) return

        val appCtx = context.applicationContext
        val repo = AppRepository.getInstance(appCtx)
        val hasActiveZones = repo.zones.value.any { it.enabled && (it.enterCardId != null || it.exitCardId != null) }
        if (!hasActiveZones) return

        // On location provider change, only re-register if location is actually enabled now
        if (action == LocationManager.PROVIDERS_CHANGED_ACTION || action == LocationManager.MODE_CHANGED_ACTION) {
            val lm = appCtx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            if (lm != null && !lm.isLocationEnabled) return
        }

        val pendingResult = goAsync()
        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        GeofenceManager(appCtx).syncFromRepository(initialTriggerEnter = (action == Intent.ACTION_BOOT_COMPLETED)) { ok, msg ->
            if (!ok) repo.appendEventLog("[$time] Recovery ($action) ERR: $msg")
            runCatching { pendingResult.finish() }
        }
    }
}
