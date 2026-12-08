package xyz.x91m0n.sne.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import xyz.x91m0n.sne.R
import xyz.x91m0n.sne.model.*
import xyz.x91m0n.sne.util.LocaleHelper

class AppRepository private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _cards = MutableStateFlow(loadCards())
    val cards: StateFlow<List<NfcCard>> = _cards.asStateFlow()

    private val _zones = MutableStateFlow(loadZones())
    val zones: StateFlow<List<GeoZone>> = _zones.asStateFlow()

    private val _activeCardId = MutableStateFlow(prefs.getString(KEY_ACTIVE_CARD_ID, null))
    val activeCardId: StateFlow<String?> = _activeCardId.asStateFlow()

    private val _eventLog = MutableStateFlow(loadEventLog())
    val eventLog: StateFlow<List<String>> = _eventLog.asStateFlow()

    fun saveCard(card: NfcCard) {
        val current = _cards.value.toMutableList()
        val idx = current.indexOfFirst { it.id == card.id }
        if (idx >= 0) current[idx] = card else current.add(card)
        persistCards(current)
    }

    fun deleteCard(cardId: String) {
        persistCards(_cards.value.filterNot { it.id == cardId })
        if (_activeCardId.value == cardId) setActiveCardId(null)
        persistZones(_zones.value.map { z ->
            z.copy(
                enterCardId = if (z.enterCardId == cardId) null else z.enterCardId,
                exitCardId = if (z.exitCardId == cardId) null else z.exitCardId
            )
        })
    }

    fun getCardById(cardId: String?): NfcCard? = if (cardId == null) null else _cards.value.firstOrNull { it.id == cardId }
    fun getActiveCard(): NfcCard? = getCardById(_activeCardId.value)

    fun getNextCardInCycle(): NfcCard? {
        val list = _cards.value
        if (list.isEmpty()) return null
        val activeId = _activeCardId.value ?: return list.first()
        val idx = list.indexOfFirst { it.id == activeId }
        return if (idx < 0 || idx + 1 >= list.size) list.first() else list[idx + 1]
    }

    fun setActiveCardId(cardId: String?) {
        prefs.edit().putString(KEY_ACTIVE_CARD_ID, cardId).apply()
        _activeCardId.value = cardId
    }

    fun saveZone(zone: GeoZone) {
        val current = _zones.value.toMutableList()
        val idx = current.indexOfFirst { it.id == zone.id }
        if (idx >= 0) current[idx] = zone else current.add(zone)
        persistZones(current)
    }

    fun deleteZone(zoneId: String) {
        persistZones(_zones.value.filterNot { it.id == zoneId })
        if (getOccupiedZoneId() == zoneId) setOccupiedZoneId(null)
    }

    fun getZoneById(zoneId: String): GeoZone? = _zones.value.firstOrNull { it.id == zoneId }

    fun updateSettings(newSettings: AppSettings) {
        val obj = JSONObject().apply {
            put("language", newSettings.language.name)
            put("themeMode", newSettings.themeMode.name)
            put("chipVendor", newSettings.chipVendor.name)
            put("autoSetDefaultWallet", newSettings.autoSetDefaultWallet)
            put("notifyOnAutoSwitch", newSettings.notifyOnAutoSwitch)
            put("geofenceResponsivenessSec", newSettings.geofenceResponsivenessSec)
            put("geofenceDebounceSec", newSettings.geofenceDebounceSec)
            put("debugMode", newSettings.debugMode)
            put("onboardingCompleted", newSettings.onboardingCompleted)
            put("darkMapTiles", newSettings.darkMapTiles)
        }
        prefs.edit().putString(KEY_SETTINGS, obj.toString()).apply()
        _settings.value = newSettings
    }

    fun getLastGeoSwitchMs(): Long = prefs.getLong(KEY_LAST_GEO_SWITCH_MS, 0L)
    fun setLastGeoSwitchMs(ts: Long) { prefs.edit().putLong(KEY_LAST_GEO_SWITCH_MS, ts).apply() }

    fun getOccupiedZoneId(): String? = prefs.getString(KEY_OCCUPIED_ZONE_ID, null)
    fun setOccupiedZoneId(zoneId: String?) {
        if (zoneId == null) prefs.edit().remove(KEY_OCCUPIED_ZONE_ID).apply()
        else prefs.edit().putString(KEY_OCCUPIED_ZONE_ID, zoneId).apply()
    }

    fun getLastTriggeredZoneId(): String? = prefs.getString(KEY_LAST_TRIGGERED_ZONE_ID, null)
    fun setLastTriggeredZoneId(zoneId: String?) {
        if (zoneId == null) prefs.edit().remove(KEY_LAST_TRIGGERED_ZONE_ID).apply()
        else prefs.edit().putString(KEY_LAST_TRIGGERED_ZONE_ID, zoneId).apply()
    }

    fun getLastGeofenceSyncMs(): Long = prefs.getLong(KEY_LAST_GEO_SYNC_MS, 0L)
    fun setLastGeofenceSyncMs(ts: Long) { prefs.edit().putLong(KEY_LAST_GEO_SYNC_MS, ts).apply() }

    @Synchronized
    fun appendEventLog(message: String) {
        val existing = prefs.getString(KEY_EVENT_LOG, "") ?: ""
        val lines = (listOf(message) + existing.lines().filter { it.isNotBlank() }).take(80)
        prefs.edit().putString(KEY_EVENT_LOG, lines.joinToString("\n")).apply()
        _eventLog.value = lines
    }

    fun getEventLog(): List<String> = _eventLog.value

    @Synchronized
    fun clearEventLog() {
        prefs.edit().remove(KEY_EVENT_LOG).apply()
        _eventLog.value = emptyList()
    }

    private fun loadEventLog(): List<String> =
        (prefs.getString(KEY_EVENT_LOG, "") ?: "").lines().filter { it.isNotBlank() }

    fun exportBackupJson(): String {
        val s = _settings.value
        val root = JSONObject().apply {
            put("format", "SmartNfcEmulatorBackup")
            put("version", 1)
            put("cards", encodeCardsArray(_cards.value))
            put("zones", encodeZonesArray(_zones.value))
            put("settings", JSONObject().apply {
                put("language", s.language.name)
                put("themeMode", s.themeMode.name)
                put("chipVendor", s.chipVendor.name)
                put("autoSetDefaultWallet", s.autoSetDefaultWallet)
                put("notifyOnAutoSwitch", s.notifyOnAutoSwitch)
                put("geofenceResponsivenessSec", s.geofenceResponsivenessSec)
                put("geofenceDebounceSec", s.geofenceDebounceSec)
                put("debugMode", s.debugMode)
                put("darkMapTiles", s.darkMapTiles)
            })
        }
        return root.toString(2)
    }

    fun importBackupJson(rawJson: String): Pair<Int, Int> {
        val root = JSONObject(rawJson)
        val importedCards = decodeCardsArray(root.optJSONArray("cards") ?: JSONArray())
        val importedZones = decodeZonesArray(root.optJSONArray("zones") ?: JSONArray())
        if (importedCards.isNotEmpty()) persistCards(importedCards)
        persistZones(importedZones)
        root.optJSONObject("settings")?.let { o -> updateSettings(parseSettingsObj(o).copy(onboardingCompleted = true)) }
        return importedCards.size to importedZones.size
    }

    private fun persistCards(list: List<NfcCard>) {
        prefs.edit().putString(KEY_CARDS, encodeCardsArray(list).toString()).apply()
        _cards.value = list
    }

    private fun encodeCardsArray(list: List<NfcCard>): JSONArray = JSONArray().apply {
        list.forEach { card ->
            put(JSONObject().apply {
                put("id", card.id)
                put("name", card.name)
                put("uidHex", card.formattedUid())
                put("sakHex", card.sakHex)
                put("icon", card.icon.name)
                put("accentHex", card.accentHex)
                put("note", card.note)
            })
        }
    }

    private fun decodeCardsArray(arr: JSONArray): List<NfcCard> = (0 until arr.length()).map { i ->
        val o = arr.getJSONObject(i)
        NfcCard(
            id = o.getString("id"),
            name = o.getString("name"),
            uidHex = o.getString("uidHex"),
            sakHex = o.optString("sakHex", ""),
            icon = runCatching { CardIcon.valueOf(o.optString("icon", CardIcon.CARD.name)) }.getOrDefault(CardIcon.CARD),
            accentHex = o.optString("accentHex", "#D71921"),
            note = o.optString("note", "")
        )
    }

    private fun loadCards(): List<NfcCard> {
        val raw = prefs.getString(KEY_CARDS, null) ?: return defaultDemoCards()
        return runCatching { decodeCardsArray(JSONArray(raw)) }.getOrDefault(emptyList())
    }

    private fun defaultDemoCards(): List<NfcCard> {
        val ctx = LocaleHelper.localizedContext(appContext, _settings.value.language)
        val demo = listOf(
            NfcCard(id = "demo-home", name = ctx.getString(R.string.demo_card_home), uidHex = "AA:BB:CC:DD", icon = CardIcon.HOME, accentHex = "#D71921"),
            NfcCard(id = "demo-uni", name = ctx.getString(R.string.demo_card_uni), uidHex = "11:22:33:44", icon = CardIcon.UNIVERSITY, accentHex = "#3B82F6")
        )
        persistCards(demo)
        return demo
    }

    private fun persistZones(list: List<GeoZone>) {
        prefs.edit().putString(KEY_ZONES, encodeZonesArray(list).toString()).apply()
        _zones.value = list
    }

    private fun encodeZonesArray(list: List<GeoZone>): JSONArray = JSONArray().apply {
        list.forEach { z ->
            val ptsArr = JSONArray().apply {
                z.polygonPoints.forEach { pt -> put(JSONObject().apply { put("lat", pt.lat); put("lon", pt.lon) }) }
            }
            put(JSONObject().apply {
                put("id", z.id)
                put("name", z.name)
                put("shape", z.shape.name)
                put("latitude", z.latitude)
                put("longitude", z.longitude)
                put("radiusMeters", z.radiusMeters.toDouble())
                put("polygonPoints", ptsArr)
                put("colorHex", z.colorHex)
                put("enterCardId", z.enterCardId ?: JSONObject.NULL)
                put("exitCardId", z.exitCardId ?: JSONObject.NULL)
                put("enabled", z.enabled)
            })
        }
    }

    private fun decodeZonesArray(arr: JSONArray): List<GeoZone> = (0 until arr.length()).map { i ->
        val o = arr.getJSONObject(i)
        val ptsJson = o.optJSONArray("polygonPoints") ?: JSONArray()
        GeoZone(
            id = o.getString("id"),
            name = o.getString("name"),
            shape = runCatching { ZoneShape.valueOf(o.optString("shape", ZoneShape.CIRCLE.name)) }.getOrDefault(ZoneShape.CIRCLE),
            latitude = o.getDouble("latitude"),
            longitude = o.getDouble("longitude"),
            radiusMeters = o.getDouble("radiusMeters").toFloat(),
            polygonPoints = (0 until ptsJson.length()).map { j ->
                val po = ptsJson.getJSONObject(j)
                GeoPointDto(po.getDouble("lat"), po.getDouble("lon"))
            },
            colorHex = o.optString("colorHex", "#D71921"),
            enterCardId = if (o.isNull("enterCardId")) null else o.optString("enterCardId", null),
            exitCardId = if (o.isNull("exitCardId")) null else o.optString("exitCardId", null),
            enabled = o.optBoolean("enabled", true)
        )
    }

    private fun loadZones(): List<GeoZone> {
        val raw = prefs.getString(KEY_ZONES, null) ?: return emptyList()
        return runCatching { decodeZonesArray(JSONArray(raw)) }.getOrDefault(emptyList())
    }

    private fun parseSettingsObj(o: JSONObject): AppSettings = AppSettings(
        language = runCatching { AppLanguage.valueOf(o.optString("language", AppLanguage.SYSTEM.name)) }.getOrDefault(AppLanguage.SYSTEM),
        themeMode = runCatching { AppThemeMode.valueOf(o.optString("themeMode", AppThemeMode.NOTHING_DARK.name)) }.getOrDefault(AppThemeMode.NOTHING_DARK),
        chipVendor = runCatching { ChipVendor.valueOf(o.optString("chipVendor", ChipVendor.AUTO.name)) }.getOrDefault(ChipVendor.AUTO),
        autoSetDefaultWallet = o.optBoolean("autoSetDefaultWallet", false),
        notifyOnAutoSwitch = o.optBoolean("notifyOnAutoSwitch", true),
        geofenceResponsivenessSec = o.optInt("geofenceResponsivenessSec", 15),
        geofenceDebounceSec = o.optInt("geofenceDebounceSec", 30),
        debugMode = o.optBoolean("debugMode", false),
        onboardingCompleted = o.optBoolean("onboardingCompleted", false),
        darkMapTiles = o.optBoolean("darkMapTiles", true)
    )

    private fun loadSettings(): AppSettings {
        val raw = prefs.getString(KEY_SETTINGS, null) ?: return AppSettings()
        return runCatching { parseSettingsObj(JSONObject(raw)) }.getOrDefault(AppSettings())
    }

    companion object {
        private const val PREFS_NAME = "sne_prefs_v1"
        private const val KEY_CARDS = "cards_json"
        private const val KEY_ZONES = "zones_json"
        private const val KEY_ACTIVE_CARD_ID = "active_card_id"
        private const val KEY_SETTINGS = "settings_json"
        private const val KEY_EVENT_LOG = "event_log"
        private const val KEY_LAST_GEO_SWITCH_MS = "last_geo_switch_ms"
        private const val KEY_OCCUPIED_ZONE_ID = "occupied_zone_id"
        private const val KEY_LAST_TRIGGERED_ZONE_ID = "last_triggered_zone_id"
        private const val KEY_LAST_GEO_SYNC_MS = "last_geo_sync_ms"

        @Volatile
        private var instance: AppRepository? = null

        fun getInstance(context: Context): AppRepository =
            instance ?: synchronized(this) {
                instance ?: AppRepository(context.applicationContext).also { instance = it }
            }
    }
}
