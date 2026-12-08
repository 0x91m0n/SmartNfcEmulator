package xyz.x91m0n.sne.nfc

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import xyz.x91m0n.sne.R
import xyz.x91m0n.sne.model.AppSettings
import xyz.x91m0n.sne.model.ChipVendor
import xyz.x91m0n.sne.model.NfcCard
import xyz.x91m0n.sne.tile.SneTileService
import xyz.x91m0n.sne.util.LocaleHelper
import xyz.x91m0n.sne.widget.SneWidgetProvider

object RootNfcController {

    private const val OWN_PACKAGE = "xyz.x91m0n.sne"
    private const val OWN_SERVICE = "xyz.x91m0n.sne.nfc.SneCardService"
    private const val D = "$"

    data class ShellResult(val exitCode: Int, val stdout: String, val stderr: String) {
        val isSuccess: Boolean get() = exitCode == 0
    }

    data class ActionResult(val success: Boolean, val message: String, val details: String = "")

    suspend fun runRoot(command: String): ShellResult = withContext(Dispatchers.IO) {
        val attempts = listOf(arrayOf("su", "-mm", "-c", command), arrayOf("su", "--mount-master", "-c", command), arrayOf("su", "-c", command))
        var lastResult = ShellResult(-1, "", "Root unavailable")
        for (cmd in attempts) {
            val res = execProcess(cmd)
            if (res.exitCode == 0) return@withContext res
            lastResult = res
            if (res.stderr.contains("No such file") || res.stderr.contains("Permission denied")) break
        }
        lastResult
    }

    suspend fun findActiveModuleConfigs(vendor: ChipVendor): List<String> = withContext(Dispatchers.IO) {
        val raw = runRoot(
            "for d in '${ModuleInstaller.OWN_MODULE_DIR}' /data/adb/modules/*; do " +
                "[ -d \"${D}d\" ] || continue; " +
                "[ -f \"${D}d/disable\" ] && continue; " +
                "[ -f \"${D}d/remove\" ] && continue; " +
                "found=\$(find \"${D}d/system\" -type f -name 'libnfc*.conf' 2>/dev/null | sort); " +
                "if [ -n \"${D}found\" ]; then echo \"${D}found\"; break; fi; " +
                "done"
        ).stdout
        val files = raw.lines().map { it.trim() }.filter { it.startsWith("/") }
        if (vendor == ChipVendor.ST_MICRO) {
            val st = files.filter { it.lowercase().contains("hal-st") }
            if (st.isNotEmpty()) return@withContext st
        }
        files
    }

    suspend fun applyCard(context: Context, card: NfcCard, settings: AppSettings): ActionResult = withContext(Dispatchers.IO) {
        val ctx = LocaleHelper.localizedContext(context, settings.language)
        val logs = StringBuilder()
        try {
            val uidBytes = card.normalizedUidBytes()
            val sakByte = card.sakByteOrNull()
            val idRes = runRoot("id")
            if (!idRes.isSuccess) return@withContext ActionResult(false, ctx.getString(R.string.root_no_access), idRes.stderr)

            val resolvedVendor = if (settings.chipVendor == ChipVendor.AUTO) ModuleInstaller.detectVendor() else settings.chipVendor
            logs.appendLine("Chip engine: ${resolvedVendor.shortCode}")

            val moduleFiles = findActiveModuleConfigs(resolvedVendor)
            if (moduleFiles.isEmpty()) return@withContext ActionResult(false, ctx.getString(R.string.root_no_module), ctx.getString(R.string.root_no_module_hint))

            var patchedCount = 0
            val systemMirrors = mutableListOf<String>()
            for (modFile in moduleFiles) {
                val fileName = modFile.substringAfterLast('/')
                val readRes = runRoot("cat \"$modFile\"")
                if (!readRes.isSuccess || readRes.stdout.isBlank()) continue
                val patchRes = NfcConfigPatcher.patchFileForVendor(fileName, readRes.stdout, uidBytes, sakByte, resolvedVendor)
                logs.appendLine("[$fileName] ${patchRes.summary}")
                if (patchRes.modified) {
                    writeInPlace(modFile, patchRes.content)
                    patchedCount++
                    systemMirrors.add(moduleFileToLiveSystemPath(modFile))
                }
            }
            if (patchedCount == 0) return@withContext ActionResult(false, ctx.getString(R.string.root_no_config_matched), logs.toString())

            val restartRes = restartNfcStack(settings.autoSetDefaultWallet)
            logs.appendLine("Restart NFC + HAL: exit=${restartRes.exitCode}")

            val uidComma = uidBytes.joinToString(",") { "%02X".format(it) }
            val uidColon = uidBytes.joinToString(":") { "%02X".format(it) }
            val uidSpaced = uidBytes.joinToString(", ") { "%02X".format(it) }
            val verifyTarget = systemMirrors.firstOrNull().orEmpty()
            val liveContent = if (verifyTarget.isNotBlank()) runRoot("cat \"$verifyTarget\" 2>/dev/null").stdout else ""
            val verified = liveContent.contains(uidComma, true) || liveContent.contains(uidColon, true) || liveContent.contains(uidSpaced, true)

            logs.appendLine("Verify $verifyTarget: ${if (verified) "OK" else "FAIL (reboot required)"}")
            notifySurfaces(context)

            if (restartRes.isSuccess && verified) ActionResult(true, ctx.getString(R.string.root_card_active, card.name, card.formattedUid()), logs.toString())
            else ActionResult(false, if (!verified) ctx.getString(R.string.root_module_not_mounted) else ctx.getString(R.string.root_restart_failed), logs.toString())
        } catch (e: Exception) {
            ActionResult(false, ctx.getString(R.string.root_exception, e.message ?: ""), logs.toString())
        }
    }

    suspend fun restoreStock(context: Context, settings: AppSettings): ActionResult = withContext(Dispatchers.IO) {
        val ctx = LocaleHelper.localizedContext(context, settings.language)
        val logs = StringBuilder()
        try {
            val resolvedVendor = if (settings.chipVendor == ChipVendor.AUTO) ModuleInstaller.detectVendor() else settings.chipVendor
            val moduleFiles = findActiveModuleConfigs(resolvedVendor)
            if (moduleFiles.isEmpty()) return@withContext ActionResult(false, ctx.getString(R.string.root_module_files_missing), "")

            for (modFile in moduleFiles) {
                val safeBackupName = moduleFileToLiveSystemPath(modFile).trimStart('/').replace('/', '_')
                val stockFile = "${ModuleInstaller.STOCK_BACKUP_DIR}/$safeBackupName"
                if (runRoot("[ -f \"$stockFile\" ] && echo YES || echo NO").stdout.trim() == "YES") {
                    val res = runRoot("cat \"$stockFile\" > \"$modFile\"")
                    logs.appendLine("[${modFile.substringAfterLast('/')}] Restored from stock backup (exit=${res.exitCode})")
                } else if (modFile.lowercase().contains("hal-st")) {
                    val cur = runRoot("cat \"$modFile\"").stdout
                    val patched = NfcConfigPatcher.patchSt54jFallbackRestore(cur, modFile.lowercase().contains("felica"))
                    if (patched.modified) {
                        writeInPlace(modFile, patched.content)
                        logs.appendLine("[${modFile.substringAfterLast('/')}] Reset (33,00)")
                    }
                }
            }
            val restartRes = restartNfcStack(autoWallet = false)
            notifySurfaces(context)
            ActionResult(restartRes.isSuccess, ctx.getString(R.string.root_stock_restored), logs.toString())
        } catch (e: Exception) {
            ActionResult(false, ctx.getString(R.string.root_restore_err, e.message ?: ""), logs.toString())
        }
    }

    suspend fun setAsDefaultWallet(ctx: Context): ActionResult = withContext(Dispatchers.IO) {
        val res = runRoot(
            "cmd role add-role-holder --user 0 android.app.role.WALLET $OWN_PACKAGE 2>&1 || true; " +
                "settings put secure nfc_payment_default_component $OWN_PACKAGE/$OWN_SERVICE"
        )
        ActionResult(res.isSuccess, if (res.isSuccess) ctx.getString(R.string.root_wallet_set) else ctx.getString(R.string.root_error), res.stderr)
    }

    private suspend fun restartNfcStack(autoWallet: Boolean): ShellResult {
        val script = buildString {
            appendLine("svc nfc disable")
            appendLine("sleep 0.3")
            appendLine("RUNNING_HALS=\$(getprop | grep -E '\\[init\\.svc\\.[^]]*nfc[^]]*\\]: \\[running\\]' | sed -E 's/\\[init\\.svc\\.([^]]*)\\].*/\\1/')")
            appendLine("for s in ${D}RUNNING_HALS; do stop \"${D}s\" 2>/dev/null || true; done")
            appendLine("killall com.android.nfc 2>/dev/null || true")
            appendLine("sleep 0.4")
            appendLine("for s in ${D}RUNNING_HALS; do start \"${D}s\" 2>/dev/null || true; done")
            appendLine("sleep 0.6")
            appendLine("svc nfc enable")
            if (autoWallet) {
                appendLine("settings put secure nfc_payment_default_component $OWN_PACKAGE/$OWN_SERVICE")
                appendLine("cmd role add-role-holder --user 0 android.app.role.WALLET $OWN_PACKAGE 2>/dev/null || true")
            }
        }
        return runRoot(script)
    }

    private fun moduleFileToLiveSystemPath(modFile: String): String {
        val idx = modFile.indexOf("/system/")
        if (idx < 0) return modFile
        val sub = modFile.substring(idx + "/system".length)
        return if (sub.startsWith("/vendor/")) sub else "/system$sub"
    }

    private suspend fun writeInPlace(path: String, content: String) {
        val encoded = Base64.encodeToString(content.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        val res = runRoot("printf '%s' '$encoded' | base64 -d > \"$path\"")
        if (!res.isSuccess) throw IllegalStateException("Write failed $path: ${res.stderr}")
    }

    fun notifySurfaces(context: Context) {
        runCatching { SneWidgetProvider.updateAllWidgets(context) }
        runCatching { SneTileService.requestTileRefresh(context) }
    }

    private fun execProcess(cmd: Array<String>): ShellResult = try {
        val proc = ProcessBuilder(*cmd).start()
        var stderrText = ""
        val errThread = Thread {
            stderrText = runCatching { proc.errorStream.bufferedReader().use { it.readText() } }.getOrDefault("")
        }.apply { start() }
        val stdoutText = runCatching { proc.inputStream.bufferedReader().use { it.readText() } }.getOrDefault("")
        val finished = proc.waitFor(12, java.util.concurrent.TimeUnit.SECONDS)
        if (!finished) {
            proc.destroyForcibly()
            errThread.join(1_000)
            ShellResult(-1, stdoutText, "Command timed out")
        } else {
            errThread.join(1_000)
            ShellResult(proc.exitValue(), stdoutText, stderrText)
        }
    } catch (e: Exception) { ShellResult(-1, "", e.message ?: "exec error") }
}
