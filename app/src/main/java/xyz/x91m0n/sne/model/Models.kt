package xyz.x91m0n.sne.model

import androidx.annotation.StringRes
import xyz.x91m0n.sne.R
import java.util.UUID

enum class AppLanguage(val tag: String, @StringRes val labelRes: Int) {
    SYSTEM("", R.string.lang_system),
    EN("en", R.string.lang_en),
    RU("ru", R.string.lang_ru)
}

enum class CardIcon(@StringRes val labelRes: Int) {
    HOME(R.string.icon_home),
    UNIVERSITY(R.string.icon_university),
    WORK(R.string.icon_work),
    KEY(R.string.icon_key),
    TRANSPORT(R.string.icon_transport),
    CARD(R.string.icon_card)
}

data class NfcCard(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val uidHex: String,
    val sakHex: String = "",
    val icon: CardIcon = CardIcon.CARD,
    val accentHex: String = "#D71921",
    val note: String = ""
) {
    fun normalizedUidBytes(): List<Int> {
        val clean = uidHex.replace(Regex("[^0-9A-Fa-f]"), "").uppercase()
        require(clean.length in setOf(8, 14, 20)) {
            "UID must be 4, 7, or 10 bytes (8, 14, or 20 hex chars)"
        }
        return clean.chunked(2).map { it.toInt(16) }
    }

    fun formattedUid(): String =
        uidHex.replace(Regex("[^0-9A-Fa-f]"), "")
            .uppercase()
            .chunked(2)
            .joinToString(":")

    fun sakByteOrNull(): Int? {
        val clean = sakHex.replace(Regex("[^0-9A-Fa-f]"), "")
        return if (clean.length == 2) clean.toInt(16) else null
    }
}

enum class ZoneShape(@StringRes val labelRes: Int) {
    CIRCLE(R.string.shape_circle),
    POLYGON(R.string.shape_polygon)
}

data class GeoPointDto(val lat: Double, val lon: Double)

data class GeoZone(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val shape: ZoneShape = ZoneShape.CIRCLE,
    val latitude: Double,
    val longitude: Double,
    val radiusMeters: Float = 800f,
    val polygonPoints: List<GeoPointDto> = emptyList(),
    val colorHex: String = "#D71921",
    val enterCardId: String? = null,
    val exitCardId: String? = null,
    val enabled: Boolean = true
)

enum class ChipVendor(@StringRes val labelRes: Int, val shortCode: String) {
    AUTO(R.string.vendor_auto, "AUTO"),
    ST_MICRO(R.string.vendor_st, "ST54"),
    NXP(R.string.vendor_nxp, "NXP"),
    BROADCOM_SEC(R.string.vendor_brcm_sec, "SEC"),
    GENERIC_NCI(R.string.vendor_generic, "NCI")
}

enum class AppThemeMode(
    val label: String,
    @StringRes val subtitleRes: Int,
    val previewBg: Long,
    val previewSurface: Long,
    val previewAccent: Long
) {
    NOTHING_DARK("Nothing OS Dark", R.string.theme_nothing_dark_sub, 0xFF000000, 0xFF131317, 0xFFD71921),
    NOTHING_LIGHT("Nothing OS Light", R.string.theme_nothing_light_sub, 0xFFF3F3F5, 0xFFFFFFFF, 0xFFD71921),
    MATERIAL_YOU("Material You", R.string.theme_material_you_sub, 0xFF191C22, 0xFF282D38, 0xFFA8C7FA),
    CYBER_TERMINAL("Cyber Terminal", R.string.theme_cyber_terminal_sub, 0xFF000000, 0xFF0A120D, 0xFF00E676),
    NORD_FROST("Nord Frost", R.string.theme_nord_frost_sub, 0xFF1A1E26, 0xFF252B36, 0xFF88C0D0),
    TOKYO_EMBER("Tokyo Ember", R.string.theme_tokyo_ember_sub, 0xFF110E1B, 0xFF1D182C, 0xFFFF6B4A)
}

data class AppSettings(
    val language: AppLanguage = AppLanguage.SYSTEM,
    val themeMode: AppThemeMode = AppThemeMode.NOTHING_DARK,
    val chipVendor: ChipVendor = ChipVendor.AUTO,
    val autoSetDefaultWallet: Boolean = false,
    val notifyOnAutoSwitch: Boolean = true,
    val geofenceResponsivenessSec: Int = 15,
    val geofenceDebounceSec: Int = 30,
    val debugMode: Boolean = false,
    val onboardingCompleted: Boolean = false,
    val darkMapTiles: Boolean = true
)

data class ModuleStatus(
    val rootAvailable: Boolean,
    val ownModuleInstalled: Boolean,
    val ownModuleActive: Boolean,
    val ownModulePendingReboot: Boolean,
    val legacyModulesFound: List<String>,
    val detectedVendor: ChipVendor,
    val targetFiles: List<String>,
    val mountedFiles: List<String>,
    val halServices: List<String>,
    val walletPackage: String,
    val rawLog: String
)
