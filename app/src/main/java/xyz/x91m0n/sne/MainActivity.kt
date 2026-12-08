package xyz.x91m0n.sne

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.NfcA
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import xyz.x91m0n.sne.ui.MainScreen
import xyz.x91m0n.sne.ui.MainViewModel
import xyz.x91m0n.sne.ui.SneTheme
import xyz.x91m0n.sne.util.LocaleHelper

class MainActivity : ComponentActivity(), NfcAdapter.ReaderCallback {

    private val viewModel: MainViewModel by viewModels()
    private var nfcAdapter: NfcAdapter? = null
    private var isResumed = false

    private val backgroundLocationLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) viewModel.syncGeofences()
    }

    private val permissionsLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        if (results[Manifest.permission.ACCESS_FINE_LOCATION] == true && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            backgroundLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        }
    }

    private val exportLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) viewModel.exportBackupToUri(uri)
    }

    private val importLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importBackupFromUri(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        nfcAdapter = NfcAdapter.getDefaultAdapter(this)

        lifecycleScope.launch {
            viewModel.scanModeActive.collect { active -> updateReaderMode(active && isResumed) }
        }

        setContent {
            val settings by viewModel.settings.collectAsState()
            val baseConfig = LocalConfiguration.current
            val localizedContext = remember(settings.language, baseConfig) {
                LocaleHelper.localizedContext(this@MainActivity, settings.language)
            }

            LaunchedEffect(settings.language) {
                LocaleHelper.applySystemAppLocale(this@MainActivity, settings.language)
            }

            CompositionLocalProvider(
                LocalContext provides localizedContext,
                LocalConfiguration provides localizedContext.resources.configuration
            ) {
                SneTheme(themeMode = settings.themeMode) {
                    MainScreen(
                        viewModel = viewModel,
                        onRequestLocationPermissions = ::requestRequiredPermissions,
                        onOpenBatterySettings = ::openAppBatterySettings,
                        onExportJson = { exportLauncher.launch("sne_backup.json") },
                        onImportJson = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }
                    )
                }
            }
        }
    }

    override fun onResume() { super.onResume(); isResumed = true; updateReaderMode(viewModel.scanModeActive.value) }
    override fun onPause() { super.onPause(); isResumed = false; updateReaderMode(false) }

    private fun updateReaderMode(enable: Boolean) {
        val adapter = nfcAdapter ?: return
        if (enable) {
            adapter.enableReaderMode(
                this, this,
                NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V or NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK,
                null
            )
        } else {
            runCatching { adapter.disableReaderMode(this) }
        }
    }

    override fun onTagDiscovered(tag: Tag) {
        val uidHex = tag.id.joinToString(":") { "%02X".format(it) }
        val sakHex = runCatching { NfcA.get(tag)?.sak?.toInt()?.and(0xFF)?.let { "%02X".format(it) } ?: "" }.getOrDefault("")
        runOnUiThread { viewModel.onPhysicalTagScanned(uidHex, sakHex) }
    }

    private fun requestRequiredPermissions() {
        val perms = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) perms.add(Manifest.permission.POST_NOTIFICATIONS)
        permissionsLauncher.launch(perms.toTypedArray())
    }

    private fun openAppBatterySettings() {
        runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply { data = Uri.fromParts("package", packageName, null) }) }
    }
}
