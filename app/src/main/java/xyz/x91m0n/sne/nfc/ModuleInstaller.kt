package xyz.x91m0n.sne.nfc

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import xyz.x91m0n.sne.R
import xyz.x91m0n.sne.model.ChipVendor
import xyz.x91m0n.sne.model.ModuleStatus

object ModuleInstaller {

    const val OWN_MODULE_ID = "SmartNfcEmulator"
    const val OWN_MODULE_DIR = "/data/adb/modules/$OWN_MODULE_ID"
    const val STOCK_BACKUP_DIR = "$OWN_MODULE_DIR/stock_backup"
    val LEGACY_MODULE_IDS = listOf("NFC_Card_Emulator", "GeoNfcEmu", "GeoNfcEmu_ST54J")

    private const val D = "$"

    suspend fun detectVendor(): ChipVendor = withContext(Dispatchers.IO) {
        val files = RootNfcController.runRoot("find /vendor/etc /odm/etc /system/etc /product/etc -maxdepth 2 -name 'libnfc*.conf' 2>/dev/null").stdout.lowercase()
        val props = RootNfcController.runRoot("getprop | grep -iE 'nfc.*(vendor|extn|mode|chip|hal)' || true").stdout.lowercase()
        when {
            files.contains("libnfc-hal-st") || props.contains("st21") || props.contains("st54") || props.contains("_st.so") -> ChipVendor.ST_MICRO
            files.contains("libnfc-nxp") || props.contains("nxp") || props.contains("sn100") || props.contains("sn220") -> ChipVendor.NXP
            files.contains("libnfc-brcm") || files.contains("libnfc-sec") || props.contains("sec_nfc") -> ChipVendor.BROADCOM_SEC
            else -> ChipVendor.GENERIC_NCI
        }
    }

    suspend fun inspectStatus(): ModuleStatus = withContext(Dispatchers.IO) {
        val idRes = RootNfcController.runRoot("id")
        if (!idRes.isSuccess) {
            return@withContext ModuleStatus(false, false, false, false, emptyList(), ChipVendor.AUTO, emptyList(), emptyList(), emptyList(), "", "Root denied: ${idRes.stderr}")
        }

        val vendor = detectVendor()
        val ownExists = RootNfcController.runRoot("[ -d '$OWN_MODULE_DIR' ] && [ ! -f '$OWN_MODULE_DIR/remove' ] && echo YES || echo NO").stdout.trim() == "YES"
        val ownDisabled = RootNfcController.runRoot("[ -f '$OWN_MODULE_DIR/disable' ] && echo YES || echo NO").stdout.trim() == "YES"

        val activeLegacy = LEGACY_MODULE_IDS.filter { legId ->
            RootNfcController.runRoot("[ -d '/data/adb/modules/$legId' ] && [ ! -f '/data/adb/modules/$legId/disable' ] && [ ! -f '/data/adb/modules/$legId/remove' ] && echo YES || echo NO").stdout.trim() == "YES"
        }

        val activeTargets = RootNfcController.findActiveModuleConfigs(vendor)
        val mounted = RootNfcController.runRoot("mount | grep -iE 'libnfc.*\\.conf' || true").stdout.lines().map { it.trim() }.filter { it.isNotBlank() }
        val halServices = RootNfcController.runRoot("getprop | grep -iE 'init\\.svc\\.[^\\]]*nfc[^\\]]*' || true").stdout.lines().map { it.trim() }.filter { it.isNotBlank() }
        val wallet = RootNfcController.runRoot("dumpsys nfc 2>/dev/null | grep -E 'Wallet role package:|Preferred payment service:' | head -n 4").stdout.trim()

        val ownActive = ownExists && !ownDisabled && mounted.isNotEmpty() && activeTargets.any { it.startsWith(OWN_MODULE_DIR) }
        val pendingReboot = ownExists && !ownDisabled && !ownActive

        val raw = buildString {
            appendLine("=== DEVICE & ROOT ===")
            appendLine(idRes.stdout.trim())
            appendLine("Detected chip: ${vendor.shortCode}")
            appendLine("\n=== SMART NFC EMULATOR (SNE) MODULE ===")
            appendLine("Installed: $ownExists | Active: $ownActive | Pending reboot: $pendingReboot")
            if (activeLegacy.isNotEmpty()) appendLine("Active legacy modules: ${activeLegacy.joinToString()}")
            appendLine("\n=== TARGET MODULE FILES ===")
            if (activeTargets.isEmpty()) appendLine("(none found)") else activeTargets.forEach { appendLine(it) }
            appendLine("\n=== ACTIVE MOUNTS ===")
            if (mounted.isEmpty()) appendLine("(no active bind-mounts)") else mounted.forEach { appendLine(it) }
            appendLine("\n=== NFC HAL SERVICES ===")
            halServices.forEach { appendLine(it) }
            appendLine("\n=== DEFAULT WALLET ===")
            appendLine(wallet.ifBlank { "(no data)" })
        }

        ModuleStatus(true, ownExists, ownActive, pendingReboot, activeLegacy, vendor, activeTargets, mounted, halServices, wallet, raw)
    }

    suspend fun buildAndInstallOnDevice(ctx: Context, disableLegacy: Boolean = true): RootNfcController.ActionResult = withContext(Dispatchers.IO) {
        val logs = StringBuilder()
        val idRes = RootNfcController.runRoot("id")
        if (!idRes.isSuccess) return@withContext RootNfcController.ActionResult(false, ctx.getString(R.string.root_no_access), idRes.stderr)

        val vendor = detectVendor()
        logs.appendLine("Detected NFC chip: ${vendor.shortCode}")

        val allFound = RootNfcController.runRoot("find /vendor/etc /odm/etc /system/etc -maxdepth 2 -type f -name 'libnfc*.conf' 2>/dev/null | sort -u")
            .stdout.lines().map { it.trim() }.filter { it.startsWith("/") }
        val candidates = selectConfigsForVendor(allFound, vendor)
        if (candidates.isEmpty()) return@withContext RootNfcController.ActionResult(false, ctx.getString(R.string.mod_no_configs), "")

        val prepRes = RootNfcController.runRoot(
            "rm -f '$OWN_MODULE_DIR/remove' '$OWN_MODULE_DIR/disable' && " +
                "mkdir -p '$OWN_MODULE_DIR/system/vendor/etc' '$OWN_MODULE_DIR/system/etc' '$STOCK_BACKUP_DIR'"
        )
        if (!prepRes.isSuccess) return@withContext RootNfcController.ActionResult(false, ctx.getString(R.string.mod_create_err), prepRes.stderr)

        val copiedList = mutableListOf<String>()
        for (srcPath in candidates) {
            val modRelative = toModuleRelativePath(srcPath)
            val destPath = "$OWN_MODULE_DIR/$modRelative"
            val destDir = destPath.substringBeforeLast('/')
            val backupPath = "$STOCK_BACKUP_DIR/${srcPath.trimStart('/').replace('/', '_')}"

            val contentRes = RootNfcController.runRoot("cat \"$srcPath\"")
            if (!contentRes.isSuccess || contentRes.stdout.isBlank()) continue

            var stockContent = contentRes.stdout
            if (vendor == ChipVendor.ST_MICRO && srcPath.contains("hal-st", ignoreCase = true)) {
                val cleaned = NfcConfigPatcher.patchSt54jFallbackRestore(stockContent, srcPath.contains("felica", ignoreCase = true))
                if (cleaned.modified) stockContent = cleaned.content
            }

            RootNfcController.runRoot("mkdir -p \"$destDir\"")
            writeFileBase64(destPath, stockContent)
            writeFileBase64(backupPath, stockContent)

            RootNfcController.runRoot(
                "chmod 644 \"$destPath\" && chown root:root \"$destPath\" && " +
                    "(chcon --reference=\"$srcPath\" \"$destPath\" 2>/dev/null || chcon u:object_r:vendor_configs_file:s0 \"$destPath\" 2>/dev/null || true)"
            )
            copiedList.add(modRelative)
            logs.appendLine("  [+] $modRelative")
        }

        if (copiedList.isEmpty()) return@withContext RootNfcController.ActionResult(false, ctx.getString(R.string.mod_copy_err), logs.toString())

        val moduleProp = buildString {
            appendLine("id=$OWN_MODULE_ID")
            appendLine("name=Smart NFC Emulator (SNE) Overlay")
            appendLine("version=v1.0.3 (${vendor.shortCode})")
            appendLine("versionCode=103")
            appendLine("author=Smart NFC Emulator (GPLv3)")
            appendLine("description=Auto-generated writable NFC config overlay for ${vendor.shortCode}. Safe across APK updates.")
        }
        writeFileBase64("$OWN_MODULE_DIR/module.prop", moduleProp)

        val postFsScript = buildString {
            appendLine("#!/system/bin/sh")
            appendLine("MODDIR=${D}{0%/*}")
            appendLine("for f in \"${D}MODDIR\"/system/vendor/etc/libnfc*.conf \"${D}MODDIR\"/system/etc/libnfc*.conf; do")
            appendLine("  [ -f \"${D}f\" ] || continue")
            appendLine("  rel=\"${D}{f#${D}MODDIR/system}\"")
            appendLine("  [ -f \"${D}rel\" ] || continue")
            appendLine("  chmod 644 \"${D}f\" 2>/dev/null || true")
            appendLine("  chcon --reference=\"${D}rel\" \"${D}f\" 2>/dev/null || true")
            appendLine("done")
        }
        writeFileBase64("$OWN_MODULE_DIR/post-fs-data.sh", postFsScript)
        RootNfcController.runRoot("chmod 755 '$OWN_MODULE_DIR/post-fs-data.sh' && chmod 644 '$OWN_MODULE_DIR/module.prop'")

        if (disableLegacy) {
            for (legId in LEGACY_MODULE_IDS) {
                val disRes = RootNfcController.runRoot("if [ -d '/data/adb/modules/$legId' ]; then touch '/data/adb/modules/$legId/disable'; echo DISABLED; fi")
                if (disRes.stdout.contains("DISABLED")) logs.appendLine("Disabled legacy module: $legId")
            }
        }

        RootNfcController.ActionResult(true, ctx.getString(R.string.mod_built_reboot, copiedList.size, vendor.shortCode), logs.toString())
    }

    suspend fun disableAllLegacyModules(ctx: Context): RootNfcController.ActionResult = withContext(Dispatchers.IO) {
        val cmds = LEGACY_MODULE_IDS.joinToString("; ") { leg -> "[ -d '/data/adb/modules/$leg' ] && touch '/data/adb/modules/$leg/disable' || true" }
        val res = RootNfcController.runRoot(cmds)
        RootNfcController.ActionResult(res.isSuccess, if (res.isSuccess) ctx.getString(R.string.mod_legacy_disabled) else ctx.getString(R.string.root_error), res.stderr)
    }

    suspend fun removeOwnModule(ctx: Context): RootNfcController.ActionResult = withContext(Dispatchers.IO) {
        val res = RootNfcController.runRoot("touch '$OWN_MODULE_DIR/remove'")
        RootNfcController.ActionResult(res.isSuccess, if (res.isSuccess) ctx.getString(R.string.mod_marked_remove) else ctx.getString(R.string.root_error), res.stderr)
    }

    suspend fun rebootDevice(ctx: Context): RootNfcController.ActionResult = withContext(Dispatchers.IO) {
        val res = RootNfcController.runRoot("svc power reboot || reboot")
        RootNfcController.ActionResult(res.isSuccess, if (res.isSuccess) ctx.getString(R.string.mod_rebooting) else ctx.getString(R.string.mod_reboot_err), res.stderr)
    }

    private fun selectConfigsForVendor(allFound: List<String>, vendor: ChipVendor): List<String> {
        val noRf = allFound.filterNot { val l = it.lowercase(); l.contains("_rf") || l.contains("rf.conf") || l.contains("rf_config") }
        return when (vendor) {
            ChipVendor.ST_MICRO -> noRf.filter { it.lowercase().contains("hal-st") }.ifEmpty { noRf }
            ChipVendor.NXP -> noRf.filter { it.lowercase().contains("nxp") || it.lowercase().contains("libnfc-nci") }.ifEmpty { noRf }
            ChipVendor.BROADCOM_SEC, ChipVendor.GENERIC_NCI, ChipVendor.AUTO -> noRf
        }
    }

    private fun toModuleRelativePath(absPath: String): String = when {
        absPath.startsWith("/vendor/") -> "system$absPath"
        absPath.startsWith("/odm/") -> "system/vendor/${absPath.removePrefix("/odm/")}"
        absPath.startsWith("/system/") -> absPath.removePrefix("/")
        else -> "system/$absPath".replace("//", "/")
    }

    private suspend fun writeFileBase64(path: String, content: String) {
        val encoded = Base64.encodeToString(content.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        val res = RootNfcController.runRoot("printf '%s' '$encoded' | base64 -d > \"$path\"")
        if (!res.isSuccess) throw IllegalStateException("Write failed $path: ${res.stderr}")
    }
}
