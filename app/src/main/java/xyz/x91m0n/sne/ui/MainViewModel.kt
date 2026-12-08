package xyz.x91m0n.sne.ui

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import xyz.x91m0n.sne.R
import xyz.x91m0n.sne.data.AppRepository
import xyz.x91m0n.sne.geo.GeofenceActionExecutor
import xyz.x91m0n.sne.geo.GeofenceManager
import xyz.x91m0n.sne.model.AppSettings
import xyz.x91m0n.sne.model.GeoZone
import xyz.x91m0n.sne.model.ModuleStatus
import xyz.x91m0n.sne.model.NfcCard
import xyz.x91m0n.sne.nfc.ModuleInstaller
import xyz.x91m0n.sne.nfc.RootNfcController
import xyz.x91m0n.sne.util.LocaleHelper

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = AppRepository.getInstance(app)
    private val geofenceManager = GeofenceManager(app)
    private val fusedLocation = LocationServices.getFusedLocationProviderClient(app)

    val cards = repo.cards
    val zones = repo.zones
    val activeCardId = repo.activeCardId
    val settings = repo.settings
    val eventLog = repo.eventLog

    private fun ctx(): Context = LocaleHelper.localizedContext(getApplication(), settings.value.language)
    private fun str(resId: Int, vararg args: Any): String = ctx().getString(resId, *args)

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _scanModeActive = MutableStateFlow(false)
    val scanModeActive: StateFlow<Boolean> = _scanModeActive.asStateFlow()

    private val _statusBanner = MutableStateFlow(str(R.string.status_ready))
    val statusBanner: StateFlow<String> = _statusBanner.asStateFlow()

    private val _lastLog = MutableStateFlow("")
    val lastLog: StateFlow<String> = _lastLog.asStateFlow()

    private val _moduleStatus = MutableStateFlow<ModuleStatus?>(null)
    val moduleStatus: StateFlow<ModuleStatus?> = _moduleStatus.asStateFlow()

    private val _scannedTag = MutableStateFlow<Pair<String, String>?>(null)
    val scannedTag: StateFlow<Pair<String, String>?> = _scannedTag.asStateFlow()

    init {
        refreshModuleStatus()
        // Silently ensure geofences & watchdog are registered whenever the app opens
        if (zones.value.any { it.enabled && (it.enterCardId != null || it.exitCardId != null) }) {
            geofenceManager.syncZones(
                zones = zones.value,
                responsivenessSec = settings.value.geofenceResponsivenessSec,
                initialTriggerEnter = false
            )
        }
    }

    fun toggleScanMode() {
        val next = !_scanModeActive.value
        _scanModeActive.value = next
        _statusBanner.value = if (next) str(R.string.status_scan_on) else str(R.string.status_scan_off)
    }

    fun onPhysicalTagScanned(uidHex: String, sakHex: String) {
        _scanModeActive.value = false
        _scannedTag.value = uidHex to sakHex
        _statusBanner.value = str(R.string.status_uid_scanned, uidHex)
    }

    fun clearScannedTag() { _scannedTag.value = null }

    fun saveCard(card: NfcCard) {
        repo.saveCard(card)
        RootNfcController.notifySurfaces(getApplication())
        _statusBanner.value = str(R.string.status_card_saved, card.name)
    }

    fun deleteCard(cardId: String) {
        repo.deleteCard(cardId)
        syncGeofences()
        RootNfcController.notifySurfaces(getApplication())
        _statusBanner.value = str(R.string.status_card_deleted)
    }

    fun activateCard(card: NfcCard) {
        if (_busy.value) return
        _scanModeActive.value = false
        viewModelScope.launch {
            _busy.value = true
            _statusBanner.value = str(R.string.status_activating, card.name)
            val res = RootNfcController.applyCard(getApplication(), card, settings.value)
            _lastLog.value = res.details
            if (res.success) {
                repo.setActiveCardId(card.id)
                repo.appendEventLog("${str(R.string.log_manual)} -> ${card.name} (${card.formattedUid()})")
                RootNfcController.notifySurfaces(getApplication())
            }
            _statusBanner.value = res.message
            _busy.value = false
        }
    }

    fun restoreStockNfc() {
        if (_busy.value) return
        viewModelScope.launch {
            _busy.value = true
            _statusBanner.value = str(R.string.status_restoring_stock)
            val res = RootNfcController.restoreStock(getApplication(), settings.value)
            if (res.success) {
                repo.setActiveCardId(null)
                RootNfcController.notifySurfaces(getApplication())
            }
            _lastLog.value = res.details
            _statusBanner.value = res.message
            _busy.value = false
        }
    }

    fun setAsDefaultWallet() {
        if (_busy.value) return
        viewModelScope.launch {
            _busy.value = true
            val res = RootNfcController.setAsDefaultWallet(ctx())
            _lastLog.value = res.details
            _statusBanner.value = res.message
            _busy.value = false
            refreshModuleStatus()
        }
    }

    fun refreshModuleStatus() {
        viewModelScope.launch {
            _busy.value = true
            _moduleStatus.value = ModuleInstaller.inspectStatus()
            _busy.value = false
        }
    }

    fun installUniversalModule(disableLegacy: Boolean = true) {
        if (_busy.value) return
        viewModelScope.launch {
            _busy.value = true
            _statusBanner.value = str(R.string.status_building_module)
            val res = ModuleInstaller.buildAndInstallOnDevice(ctx(), disableLegacy)
            _lastLog.value = res.details
            _statusBanner.value = res.message
            _moduleStatus.value = ModuleInstaller.inspectStatus()
            _busy.value = false
        }
    }

    fun disableLegacyModules() {
        if (_busy.value) return
        viewModelScope.launch {
            _busy.value = true
            val res = ModuleInstaller.disableAllLegacyModules(ctx())
            _statusBanner.value = res.message
            _moduleStatus.value = ModuleInstaller.inspectStatus()
            _busy.value = false
        }
    }

    fun removeOwnModule() {
        if (_busy.value) return
        viewModelScope.launch {
            _busy.value = true
            val res = ModuleInstaller.removeOwnModule(ctx())
            _statusBanner.value = res.message
            _moduleStatus.value = ModuleInstaller.inspectStatus()
            _busy.value = false
        }
    }

    fun rebootDevice() { viewModelScope.launch { ModuleInstaller.rebootDevice(ctx()) } }

    fun saveZone(zone: GeoZone) { repo.saveZone(zone); syncGeofences(); _statusBanner.value = str(R.string.status_zone_saved, zone.name) }
    fun deleteZone(zoneId: String) { repo.deleteZone(zoneId); syncGeofences(); _statusBanner.value = str(R.string.status_zone_deleted) }

    fun syncGeofences() {
        geofenceManager.syncZones(
            zones = zones.value,
            responsivenessSec = settings.value.geofenceResponsivenessSec,
            initialTriggerEnter = true
        ) { ok, msg ->
            _statusBanner.value = msg
            if (ok && zones.value.any { it.enabled }) {
                viewModelScope.launch(Dispatchers.IO) {
                    val loc = GeofenceActionExecutor.fetchFreshOrCachedLocation(getApplication(), highAccuracy = false)
                    if (loc != null) {
                        GeofenceActionExecutor.evaluateLocationSnapshot(
                            context = getApplication(),
                            lat = loc.latitude,
                            lon = loc.longitude,
                            accuracyMeters = loc.accuracy,
                            sourceTag = "Sync"
                        )
                    }
                }
            }
        }
    }

    fun updateSettings(newSettings: AppSettings) {
        val langChanged = newSettings.language != settings.value.language
        val geoChanged = newSettings.geofenceResponsivenessSec != settings.value.geofenceResponsivenessSec
        repo.updateSettings(newSettings)
        if (langChanged) {
            _statusBanner.value = str(R.string.status_ready)
            RootNfcController.notifySurfaces(getApplication())
        }
        if (geoChanged) syncGeofences()
    }

    fun completeOnboarding() { repo.updateSettings(settings.value.copy(onboardingCompleted = true)) }
    fun clearLogs() { repo.clearEventLog(); _lastLog.value = "" }

    fun buildGithubDebugReport(): String {
        val st = _moduleStatus.value
        val uidMaskRegex = Regex("""\b([0-9A-Fa-f]{2}[:,\s]){3,9}[0-9A-Fa-f]{2}\b""")
        val maskedLog = _lastLog.value.replace(uidMaskRegex, "XX:XX:XX:XX")
        return buildString {
            appendLine("### Smart NFC Emulator (SNE) Diagnostic Report")
            appendLine("- **App:** v1.0.3 (GPLv3)")
            appendLine("- **Device:** ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})")
            appendLine("- **Android:** ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            appendLine("- **Chip Vendor (auto / selected):** ${st?.detectedVendor?.shortCode ?: "?"} / ${settings.value.chipVendor.shortCode}")
            appendLine("- **Module active:** ${st?.ownModuleActive} (installed=${st?.ownModuleInstalled}, pendingReboot=${st?.ownModulePendingReboot})")
            appendLine("- **Occupied zone:** ${repo.getOccupiedZoneId() ?: "none"} | **Zones:** ${zones.value.size}")
            appendLine("\n```text")
            appendLine(st?.rawLog?.replace(uidMaskRegex, "XX:XX:XX:XX") ?: "(no diagnostic run)")
            if (maskedLog.isNotBlank()) { appendLine("\n=== LAST PATCH LOG ==="); appendLine(maskedLog) }
            if (eventLog.value.isNotEmpty()) {
                appendLine("\n=== RECENT EVENTS ===")
                eventLog.value.take(25).forEach { appendLine(it.replace(uidMaskRegex, "XX:XX:XX:XX")) }
            }
            appendLine("```")
        }
    }

    fun exportBackupToUri(uri: Uri) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val json = repo.exportBackupJson()
                    getApplication<Application>().contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                        ?: error(str(R.string.err_open_file))
                }
            }
            _statusBanner.value = result.fold(
                onSuccess = { str(R.string.status_backup_exported) },
                onFailure = { str(R.string.status_backup_export_err, it.message ?: "") }
            )
        }
    }

    fun importBackupFromUri(uri: Uri) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val text = getApplication<Application>().contentResolver.openInputStream(uri)?.use { it.bufferedReader().readText() }
                        ?: error(str(R.string.err_read_file))
                    repo.importBackupJson(text)
                }
            }
            result.fold(
                onSuccess = { (c, z) ->
                    syncGeofences()
                    RootNfcController.notifySurfaces(getApplication())
                    _statusBanner.value = str(R.string.status_backup_imported, c, z)
                },
                onFailure = { _statusBanner.value = str(R.string.status_backup_import_err, it.message ?: "") }
            )
        }
    }

    @SuppressLint("MissingPermission")
    fun fetchSingleLocation(onCoords: (Double, Double, Float) -> Unit, onError: (String) -> Unit) {
        fusedLocation.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, CancellationTokenSource().token)
            .addOnSuccessListener { loc ->
                if (loc != null) {
                    onCoords(loc.latitude, loc.longitude, loc.accuracy)
                } else {
                    fusedLocation.lastLocation
                        .addOnSuccessListener { last ->
                            if (last != null) onCoords(last.latitude, last.longitude, last.accuracy)
                            else onError(str(R.string.err_location_unavailable))
                        }
                        .addOnFailureListener { e -> onError(str(R.string.err_location_failed, e.message ?: "")) }
                }
            }
            .addOnFailureListener { e -> onError(str(R.string.err_location_failed, e.message ?: "")) }
    }
}
