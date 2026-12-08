package xyz.x91m0n.sne.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import xyz.x91m0n.sne.R
import xyz.x91m0n.sne.model.*
import kotlin.math.roundToInt

private val AccentPalette = listOf("#D71921", "#22C55E", "#3B82F6", "#F59E0B", "#A855F7", "#EC4899")

private fun parseColorHex(hex: String, fallback: Color): Color =
    runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(fallback)

private fun cardIconVector(icon: CardIcon): ImageVector = when (icon) {
    CardIcon.HOME -> Icons.Rounded.Home
    CardIcon.UNIVERSITY -> Icons.Rounded.School
    CardIcon.WORK -> Icons.Rounded.Work
    CardIcon.KEY -> Icons.Rounded.Key
    CardIcon.TRANSPORT -> Icons.Rounded.DirectionsBus
    CardIcon.CARD -> Icons.Rounded.CreditCard
}

@Composable
fun MainScreen(
    viewModel: MainViewModel,
    onRequestLocationPermissions: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onExportJson: () -> Unit,
    onImportJson: () -> Unit
) {
    val cards by viewModel.cards.collectAsState()
    val zones by viewModel.zones.collectAsState()
    val activeCardId by viewModel.activeCardId.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val busy by viewModel.busy.collectAsState()
    val scanModeActive by viewModel.scanModeActive.collectAsState()
    val statusBanner by viewModel.statusBanner.collectAsState()
    val lastLog by viewModel.lastLog.collectAsState()
    val moduleStatus by viewModel.moduleStatus.collectAsState()
    val eventLog by viewModel.eventLog.collectAsState()
    val scannedTag by viewModel.scannedTag.collectAsState()

    val visuals = LocalSneVisuals.current
    val cs = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    val snackbarHostState = remember { SnackbarHostState() }
    val uiScope = rememberCoroutineScope()

    val newCardDefaultName = stringResource(R.string.new_card_default_name)
    val reportCopiedMsg = stringResource(R.string.snackbar_report_copied)
    val debugOnMsg = stringResource(R.string.snackbar_debug_on)
    val debugOffMsg = stringResource(R.string.snackbar_debug_off)

    if (!settings.onboardingCompleted) {
        OnboardingScreen(
            currentTheme = settings.themeMode,
            onSelectTheme = { viewModel.updateSettings(settings.copy(themeMode = it)) },
            onFinish = viewModel::completeOnboarding
        )
        return
    }

    var selectedTab by remember { mutableIntStateOf(0) }
    var editingCard by remember { mutableStateOf<NfcCard?>(null) }
    var showCardDialog by remember { mutableStateOf(false) }

    val activeCard = remember(cards, activeCardId) { cards.firstOrNull { it.id == activeCardId } }
    val dotColor by animateColorAsState(if (activeCard != null) visuals.activeIndicator else cs.primary, label = "status_dot")

    LaunchedEffect(scannedTag) {
        val tag = scannedTag ?: return@LaunchedEffect
        if (!showCardDialog) {
            editingCard = NfcCard(name = newCardDefaultName, uidHex = tag.first, sakHex = "")
            showCardDialog = true
        }
    }

    Scaffold(
        containerColor = cs.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(cs.background)
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = if (selectedTab == 1) 8.dp else 11.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(9.dp).clip(CircleShape).background(dotColor))
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = if (visuals.isMatrixStyle) "SNE // ${moduleStatus?.detectedVendor?.shortCode ?: "NFC"}" else "Smart NFC Emulator",
                            color = cs.onBackground,
                            fontFamily = visuals.displayFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = if (visuals.isMatrixStyle) 19.sp else 20.sp,
                            maxLines = 1
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (settings.debugMode) {
                            Surface(color = cs.primaryContainer, shape = RoundedCornerShape(6.dp)) {
                                Text("DBG", color = cs.primary, fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                            }
                        }
                        if (busy) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = cs.primary)
                        } else {
                            Surface(
                                color = cs.surfaceVariant,
                                shape = RoundedCornerShape(999.dp),
                                border = if (visuals.borderWidth > 0.dp) BorderStroke(1.dp, cs.outlineVariant) else null
                            ) {
                                Text(
                                    text = activeCard?.formattedUid() ?: "STOCK",
                                    color = if (activeCard != null) visuals.activeIndicator else cs.onSurfaceVariant,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
                if (selectedTab != 1) {
                    Spacer(Modifier.height(3.dp))
                    Text(statusBanner, color = cs.onSurfaceVariant, fontSize = 12.sp, maxLines = 1)
                }
            }
        },
        bottomBar = {
            NavigationBar(containerColor = cs.surface, tonalElevation = if (visuals.isMatrixStyle) 0.dp else 3.dp) {
                NavigationBarItem(selected = selectedTab == 0, onClick = { selectedTab = 0 }, icon = { Icon(Icons.Rounded.CreditCard, null) }, label = { Text(stringResource(R.string.tab_cards)) })
                NavigationBarItem(selected = selectedTab == 1, onClick = { selectedTab = 1 }, icon = { Icon(Icons.Rounded.Map, null) }, label = { Text(stringResource(R.string.tab_zones)) })
                NavigationBarItem(selected = selectedTab == 2, onClick = { selectedTab = 2; viewModel.refreshModuleStatus() }, icon = { Icon(Icons.Rounded.Memory, null) }, label = { Text(stringResource(R.string.tab_module)) })
                NavigationBarItem(selected = selectedTab == 3, onClick = { selectedTab = 3 }, icon = { Icon(Icons.Rounded.Tune, null) }, label = { Text(stringResource(R.string.tab_settings)) })
            }
        },
        floatingActionButton = {
            if (selectedTab == 0) {
                FloatingActionButton(
                    onClick = { editingCard = null; showCardDialog = true },
                    containerColor = cs.primary,
                    contentColor = cs.onPrimary,
                    shape = if (visuals.isMatrixStyle) RoundedCornerShape(16.dp) else FloatingActionButtonDefaults.shape
                ) { Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.cd_add_card)) }
            }
        }
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            when (selectedTab) {
                0 -> Box(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                    CardsTab(cards, activeCard, busy, scanModeActive, viewModel::toggleScanMode, viewModel::activateCard, { editingCard = it; showCardDialog = true }, viewModel::deleteCard, viewModel::restoreStockNfc)
                }
                1 -> ZonesMapTab(
                    zones = zones, cards = cards, darkMapTiles = settings.darkMapTiles,
                    onToggleDarkTiles = { viewModel.updateSettings(settings.copy(darkMapTiles = !settings.darkMapTiles)) },
                    onSaveZone = viewModel::saveZone, onDeleteZone = viewModel::deleteZone,
                    onToggleZone = { viewModel.saveZone(it.copy(enabled = !it.enabled)) },
                    onRequestLocation = { onC, onE -> viewModel.fetchSingleLocation(onC, onE) },
                    onSync = viewModel::syncGeofences, onRequestPerms = onRequestLocationPermissions, onOpenBattery = onOpenBatterySettings
                )
                2 -> Box(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                    ModuleTab(
                        moduleStatus, settings, busy, lastLog, eventLog,
                        { viewModel.installUniversalModule(true) }, viewModel::disableLegacyModules, viewModel::removeOwnModule,
                        viewModel::rebootDevice, viewModel::refreshModuleStatus, viewModel::setAsDefaultWallet,
                        viewModel::updateSettings, viewModel::clearLogs
                    ) {
                        clipboard.setText(AnnotatedString(viewModel.buildGithubDebugReport()))
                        uiScope.launch { snackbarHostState.showSnackbar(reportCopiedMsg) }
                    }
                }
                3 -> Box(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                    SettingsTab(
                        settings, viewModel::updateSettings,
                        { viewModel.updateSettings(settings.copy(onboardingCompleted = false)) },
                        onExportJson, onImportJson
                    ) { enabled ->
                        uiScope.launch { snackbarHostState.showSnackbar(if (enabled) debugOnMsg else debugOffMsg) }
                    }
                }
            }
        }
    }

    if (showCardDialog) {
        CardEditorDialog(
            initial = editingCard, scannedTag = scannedTag, debugMode = settings.debugMode,
            onDismiss = { showCardDialog = false; viewModel.clearScannedTag() },
            onSave = { card -> viewModel.saveCard(card); showCardDialog = false; viewModel.clearScannedTag() }
        )
    }
}

@Composable
private fun StyledCard(
    modifier: Modifier = Modifier,
    highlightedBorder: Color? = null,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    content: @Composable ColumnScope.() -> Unit
) {
    val visuals = LocalSneVisuals.current
    val cs = MaterialTheme.colorScheme
    val border = when {
        highlightedBorder != null -> BorderStroke(1.5.dp, highlightedBorder)
        visuals.borderWidth > 0.dp -> BorderStroke(visuals.borderWidth, cs.outline)
        else -> null
    }
    Surface(
        color = containerColor,
        shape = RoundedCornerShape(visuals.cardCorner),
        border = border,
        tonalElevation = if (visuals.isMatrixStyle) 0.dp else 2.dp,
        modifier = modifier.fillMaxWidth()
    ) { Column(modifier = Modifier.padding(16.dp), content = content) }
}

@Composable
private fun CardsTab(
    cards: List<NfcCard>,
    activeCard: NfcCard?,
    busy: Boolean,
    scanModeActive: Boolean,
    onToggleScanMode: () -> Unit,
    onActivate: (NfcCard) -> Unit,
    onEdit: (NfcCard) -> Unit,
    onDelete: (String) -> Unit,
    onRestoreStock: () -> Unit
) {
    val visuals = LocalSneVisuals.current
    val cs = MaterialTheme.colorScheme

    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(top = 6.dp, bottom = 92.dp)) {
        item {
            StyledCard(
                highlightedBorder = if (activeCard != null) visuals.activeIndicator else null,
                containerColor = if (visuals.isMatrixStyle) cs.surface else cs.primaryContainer.copy(alpha = 0.42f)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(if (activeCard != null) R.string.active_card_header else R.string.stock_nfc_header),
                            color = if (activeCard != null) visuals.activeIndicator else cs.onSurfaceVariant,
                            fontFamily = visuals.displayFont,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(activeCard?.name ?: stringResource(R.string.emulation_off), color = cs.onSurface, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        Spacer(Modifier.height(2.dp))
                        Text(activeCard?.let { "UID // ${it.formattedUid()}" } ?: stringResource(R.string.stock_uid_desc), color = cs.onSurfaceVariant, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                    }
                    if (activeCard != null) {
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(onClick = onRestoreStock, enabled = !busy, shape = RoundedCornerShape(12.dp), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
                            Icon(Icons.Rounded.Stop, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.btn_stop), fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        item {
            Surface(
                color = if (scanModeActive) cs.primaryContainer else cs.surfaceVariant,
                shape = RoundedCornerShape(visuals.cardCorner),
                border = BorderStroke(1.dp, if (scanModeActive) cs.primary else cs.outline),
                modifier = Modifier.fillMaxWidth().clickable { onToggleScanMode() }
            ) {
                Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.Nfc, null, tint = if (scanModeActive) cs.primary else cs.onSurface)
                        Spacer(Modifier.width(12.dp))
                        Text(stringResource(if (scanModeActive) R.string.scan_prompt_active else R.string.scan_prompt_idle), color = cs.onSurface, fontSize = 13.sp)
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(if (scanModeActive) R.string.btn_scan_stop else R.string.btn_scan_start), color = cs.primary, fontFamily = visuals.displayFont, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1)
                }
            }
        }

        if (cards.isEmpty()) {
            item {
                StyledCard { Text(stringResource(R.string.cards_empty), color = cs.onSurfaceVariant, fontSize = 13.sp) }
            }
        }

        items(cards, key = { it.id }) { card ->
            val isActive = card.id == activeCard?.id
            val cardAccent = parseColorHex(card.accentHex, cs.primary)

            StyledCard(highlightedBorder = if (isActive) visuals.activeIndicator else null) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(44.dp).clip(RoundedCornerShape(13.dp)).background(cardAccent.copy(alpha = 0.16f))) {
                            Icon(cardIconVector(card.icon), null, tint = cardAccent)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(card.name, color = cs.onSurface, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, maxLines = 1)
                            Text(card.formattedUid(), color = if (isActive) visuals.activeIndicator else cs.onSurfaceVariant, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                        }
                    }
                    Row {
                        IconButton(onClick = { onEdit(card) }) { Icon(Icons.Rounded.Edit, stringResource(R.string.cd_edit), tint = cs.onSurfaceVariant) }
                        IconButton(onClick = { onDelete(card.id) }) { Icon(Icons.Rounded.Delete, stringResource(R.string.cd_delete), tint = cs.onSurfaceVariant) }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = { onActivate(card) },
                    enabled = !busy,
                    colors = ButtonDefaults.buttonColors(containerColor = if (isActive) visuals.activeIndicator else cs.primary, contentColor = if (isActive) Color.Black else cs.onPrimary),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(if (isActive) Icons.Rounded.CheckCircle else Icons.Rounded.LockOpen, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(if (isActive) R.string.btn_active else R.string.btn_emulate), fontFamily = visuals.displayFont, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun ModuleTab(
    moduleStatus: ModuleStatus?,
    settings: AppSettings,
    busy: Boolean,
    lastLog: String,
    eventLog: List<String>,
    onInstallModule: () -> Unit,
    onDisableLegacy: () -> Unit,
    onRemoveModule: () -> Unit,
    onReboot: () -> Unit,
    onRefresh: () -> Unit,
    onSetDefaultWallet: () -> Unit,
    onUpdateSettings: (AppSettings) -> Unit,
    onClearLogs: () -> Unit,
    onCopyGithubReport: () -> Unit
) {
    val visuals = LocalSneVisuals.current
    val cs = MaterialTheme.colorScheme
    val vendorText = moduleStatus?.detectedVendor?.let { stringResource(it.labelRes) } ?: stringResource(R.string.module_searching)

    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 6.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        StyledCard(
            highlightedBorder = when {
                moduleStatus?.ownModuleActive == true -> visuals.activeIndicator
                moduleStatus?.ownModulePendingReboot == true -> WarningAmber
                else -> null
            }
        ) {
            Text(stringResource(R.string.module_title), color = cs.onSurface, fontFamily = visuals.displayFont, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.module_desc, vendorText), color = cs.onSurfaceVariant, fontSize = 13.sp)
            Spacer(Modifier.height(12.dp))

            val statusText = when {
                moduleStatus == null -> stringResource(R.string.module_status_checking)
                !moduleStatus.rootAvailable -> stringResource(R.string.module_status_no_root)
                moduleStatus.ownModuleActive -> stringResource(R.string.module_status_active)
                moduleStatus.ownModulePendingReboot -> stringResource(R.string.module_status_pending_reboot)
                else -> stringResource(R.string.module_status_not_installed)
            }
            val statusColor = when {
                moduleStatus?.ownModuleActive == true -> visuals.activeIndicator
                moduleStatus?.ownModulePendingReboot == true -> WarningAmber
                else -> cs.primary
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(9.dp).clip(CircleShape).background(statusColor))
                Spacer(Modifier.width(8.dp))
                Text(statusText, color = statusColor, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            }

            Spacer(Modifier.height(14.dp))
            Button(onClick = onInstallModule, enabled = !busy, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.BuildCircle, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(if (moduleStatus?.ownModuleInstalled == true) R.string.module_btn_rebuild else R.string.module_btn_install), fontFamily = visuals.displayFont, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1)
            }

            if (moduleStatus?.ownModulePendingReboot == true) {
                Spacer(Modifier.height(8.dp))
                Button(onClick = onReboot, colors = ButtonDefaults.buttonColors(containerColor = WarningAmber, contentColor = Color.Black), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.RestartAlt, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.module_btn_reboot), fontFamily = visuals.displayFont, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1)
                }
            }

            if (moduleStatus != null && moduleStatus.legacyModulesFound.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = onDisableLegacy, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.module_btn_disable_legacy, moduleStatus.legacyModulesFound.joinToString()), fontSize = 12.sp)
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onSetDefaultWallet, enabled = !busy, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.module_btn_wallet), fontSize = 12.sp, maxLines = 1) }
                OutlinedButton(onClick = onRefresh, enabled = !busy, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.module_btn_refresh), fontSize = 12.sp, maxLines = 1) }
                if (moduleStatus?.ownModuleInstalled == true) {
                    OutlinedButton(onClick = onRemoveModule, enabled = !busy, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.module_btn_remove), fontSize = 12.sp, color = cs.primary, maxLines = 1) }
                }
            }
        }

        if (settings.debugMode) {
            StyledCard(highlightedBorder = cs.primary.copy(alpha = 0.5f)) {
                Text(stringResource(R.string.debug_chip_title), color = cs.primary, fontFamily = visuals.displayFont, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Spacer(Modifier.height(6.dp))
                ChipVendor.entries.forEach { v ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { onUpdateSettings(settings.copy(chipVendor = v)) }.padding(vertical = 2.dp)) {
                        RadioButton(selected = settings.chipVendor == v, onClick = { onUpdateSettings(settings.copy(chipVendor = v)) })
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(v.labelRes), color = cs.onSurface, fontSize = 13.sp)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Button(onClick = onCopyGithubReport, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.ContentCopy, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.debug_copy_github), fontSize = 13.sp)
                }
            }

            if (lastLog.isNotBlank()) TerminalBox(stringResource(R.string.terminal_last_op), lastLog)
            if (moduleStatus != null) TerminalBox(stringResource(R.string.terminal_hw_diag), moduleStatus.rawLog)
            if (eventLog.isNotEmpty()) TerminalBox(stringResource(R.string.terminal_history), eventLog.joinToString("\n"), onClear = onClearLogs)
        } else {
            StyledCard(containerColor = cs.surfaceVariant) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Info, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.module_debug_hint), color = cs.onSurfaceVariant, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun SettingsTab(
    settings: AppSettings,
    onUpdateSettings: (AppSettings) -> Unit,
    onReplayOnboarding: () -> Unit,
    onExportJson: () -> Unit,
    onImportJson: () -> Unit,
    onDebugToggled: (Boolean) -> Unit
) {
    val visuals = LocalSneVisuals.current
    val cs = MaterialTheme.colorScheme
    var versionTaps by remember { mutableIntStateOf(0) }

    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 6.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        StyledCard {
            Text(stringResource(R.string.settings_language), color = cs.onSurface, fontFamily = visuals.displayFont, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppLanguage.entries.forEach { lang ->
                    FilterChip(
                        selected = settings.language == lang,
                        onClick = { onUpdateSettings(settings.copy(language = lang)) },
                        label = { Text(stringResource(lang.labelRes), fontSize = 12.sp, maxLines = 1) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        StyledCard {
            Text(stringResource(R.string.settings_appearance), color = cs.onSurface, fontFamily = visuals.displayFont, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Spacer(Modifier.height(8.dp))
            AppThemeMode.entries.forEach { mode ->
                ThemeOptionRow(mode = mode, selected = settings.themeMode == mode, onClick = { onUpdateSettings(settings.copy(themeMode = mode)) })
            }
        }

        StyledCard {
            Text(stringResource(R.string.settings_behavior), color = cs.onSurface, fontFamily = visuals.displayFont, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.settings_auto_wallet), color = cs.onSurface, fontSize = 14.sp)
                    Text(stringResource(R.string.settings_auto_wallet_desc), color = cs.onSurfaceVariant, fontSize = 11.sp)
                }
                Switch(checked = settings.autoSetDefaultWallet, onCheckedChange = { onUpdateSettings(settings.copy(autoSetDefaultWallet = it)) })
            }
            Spacer(Modifier.height(6.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.settings_notify_swap), color = cs.onSurface, fontSize = 14.sp)
                Switch(checked = settings.notifyOnAutoSwitch, onCheckedChange = { onUpdateSettings(settings.copy(notifyOnAutoSwitch = it)) })
            }

            if (settings.debugMode) {
                HorizontalDivider(color = cs.outline, modifier = Modifier.padding(vertical = 10.dp))
                Text(stringResource(R.string.settings_debounce, settings.geofenceDebounceSec), color = cs.onSurface, fontSize = 13.sp)
                Slider(value = settings.geofenceDebounceSec.toFloat(), onValueChange = { onUpdateSettings(settings.copy(geofenceDebounceSec = (it / 15f).roundToInt() * 15)) }, valueRange = 0f..300f)
                Text(stringResource(R.string.settings_flp_window, settings.geofenceResponsivenessSec), color = cs.onSurface, fontSize = 13.sp)
                Slider(value = settings.geofenceResponsivenessSec.toFloat(), onValueChange = { onUpdateSettings(settings.copy(geofenceResponsivenessSec = (it / 5f).roundToInt() * 5)) }, valueRange = 5f..180f)
            }
        }

        StyledCard {
            Text(stringResource(R.string.settings_backup), color = cs.onSurface, fontFamily = visuals.displayFont, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onExportJson, modifier = Modifier.weight(1f)) { Icon(Icons.Rounded.UploadFile, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.btn_export)) }
                OutlinedButton(onClick = onImportJson, modifier = Modifier.weight(1f)) { Icon(Icons.Rounded.Download, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.btn_import)) }
            }
        }

        StyledCard {
            Text(stringResource(R.string.settings_system), color = cs.onSurface, fontFamily = visuals.displayFont, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.settings_debug_mode), color = cs.onSurface, fontSize = 14.sp)
                    Text(stringResource(R.string.settings_debug_desc), color = cs.onSurfaceVariant, fontSize = 11.sp)
                }
                Switch(checked = settings.debugMode, onCheckedChange = { onUpdateSettings(settings.copy(debugMode = it)); onDebugToggled(it) })
            }
            Spacer(Modifier.height(10.dp))
            OutlinedButton(onClick = onReplayOnboarding, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.settings_replay_onboarding))
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = "Smart NFC Emulator (SNE) v1.0.3 • GNU GPLv3",
                color = cs.onSurfaceVariant,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                modifier = Modifier.clickable {
                    versionTaps++
                    if (versionTaps >= 5) {
                        versionTaps = 0
                        val next = !settings.debugMode
                        onUpdateSettings(settings.copy(debugMode = next))
                        onDebugToggled(next)
                    }
                }
            )
        }
    }
}

@Composable
private fun TerminalBox(title: String, content: String, onClear: (() -> Unit)? = null) {
    val visuals = LocalSneVisuals.current
    val cs = MaterialTheme.colorScheme
    Surface(color = visuals.terminalBg, shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, cs.outline), modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = cs.primary, fontFamily = FontFamily.Monospace, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                if (onClear != null) {
                    TextButton(onClick = onClear, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) { Text(stringResource(R.string.btn_clear), fontSize = 11.sp) }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(content, color = cs.onSurface, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
        }
    }
}

@Composable
private fun CardEditorDialog(initial: NfcCard?, scannedTag: Pair<String, String>?, debugMode: Boolean, onDismiss: () -> Unit, onSave: (NfcCard) -> Unit) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var uid by remember { mutableStateOf(initial?.formattedUid() ?: "") }
    var sak by remember { mutableStateOf(initial?.sakHex ?: "") }
    var icon by remember { mutableStateOf(initial?.icon ?: CardIcon.HOME) }
    var accentHex by remember { mutableStateOf(initial?.accentHex ?: AccentPalette.first()) }
    var error by remember { mutableStateOf<String?>(null) }

    val errEnterName = stringResource(R.string.err_enter_name)
    val errUidLen = stringResource(R.string.err_uid_length)

    LaunchedEffect(scannedTag) { if (scannedTag != null) uid = scannedTag.first }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (initial == null) R.string.card_dialog_new else R.string.card_dialog_edit)) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text(stringResource(R.string.card_dialog_name_label)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = uid, onValueChange = { uid = it.uppercase(); error = null }, label = { Text(stringResource(R.string.card_dialog_uid_label)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (debugMode || sak.isNotBlank()) {
                    OutlinedTextField(value = sak, onValueChange = { sak = it.uppercase() }, label = { Text(stringResource(R.string.card_dialog_sak_label)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                Text(stringResource(R.string.card_dialog_icon), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(CardIcon.entries) { item ->
                        FilterChip(selected = icon == item, onClick = { icon = item }, label = { Text(stringResource(item.labelRes), fontSize = 11.sp) }, leadingIcon = { Icon(cardIconVector(item), null, Modifier.size(16.dp)) })
                    }
                }
                Text(stringResource(R.string.card_dialog_color), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AccentPalette.forEach { hex ->
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(30.dp).clip(CircleShape).background(parseColorHex(hex, NothingRed)).clickable { accentHex = hex }) {
                            if (accentHex == hex) Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(16.dp))
                        }
                    }
                }
                if (error != null) Text(error!!, color = MaterialTheme.colorScheme.primary, fontSize = 12.sp)
            }
        },
        confirmButton = {
            Button(onClick = {
                val clean = uid.replace(Regex("[^0-9A-Fa-f]"), "")
                if (name.isBlank()) error = errEnterName
                else if (clean.length !in setOf(8, 14, 20)) error = errUidLen
                else onSave(NfcCard(initial?.id ?: java.util.UUID.randomUUID().toString(), name.trim(), clean.chunked(2).joinToString(":"), sak.replace(Regex("[^0-9A-Fa-f]"), "").take(2), icon, accentHex))
            }) { Text(stringResource(R.string.btn_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.btn_cancel)) } }
    )
}

@Composable
fun CardPickerDropdown(label: String, cards: List<NfcCard>, selectedCardId: String?, onSelect: (String?) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val noChangeText = stringResource(R.string.dropdown_no_change)
    val selectedName = cards.firstOrNull { it.id == selectedCardId }?.name ?: noChangeText
    val cs = MaterialTheme.colorScheme

    Box(modifier = Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = selectedName, onValueChange = {}, readOnly = true, label = { Text(label) },
            trailingIcon = { Icon(Icons.Rounded.ArrowDropDown, null) }, modifier = Modifier.fillMaxWidth(), enabled = false,
            colors = OutlinedTextFieldDefaults.colors(disabledTextColor = cs.onSurface, disabledBorderColor = cs.outline, disabledLabelColor = cs.onSurfaceVariant, disabledTrailingIconColor = cs.onSurfaceVariant)
        )
        Box(modifier = Modifier.matchParentSize().clickable { expanded = true })
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(text = { Text(noChangeText) }, onClick = { onSelect(null); expanded = false })
            cards.forEach { card ->
                DropdownMenuItem(text = { Text("${card.name} (${card.formattedUid()})") }, onClick = { onSelect(card.id); expanded = false })
            }
        }
    }
}
