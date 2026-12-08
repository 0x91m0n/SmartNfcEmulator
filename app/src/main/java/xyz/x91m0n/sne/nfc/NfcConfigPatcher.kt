package xyz.x91m0n.sne.nfc

import xyz.x91m0n.sne.model.ChipVendor

object NfcConfigPatcher {

    private const val TAG_LA_SEL_INFO = 0x32
    private const val TAG_LA_NFCID1 = 0x33

    data class Tlv(val tag: Int, val value: List<Int>)
    data class PatchResult(val content: String, val modified: Boolean, val summary: String)

    private val coreConfPropRegex = Regex("""(?ms)^(\s*CORE_CONF_PROP\s*=\s*\{)([^}]*)(\})""")
    private val nxpCoreConfRegex = Regex("""(?ms)^(\s*NXP_CORE_CONF\s*=\s*\{)([^}]*)(\})""")
    private val nfaStartupCfgRegex = Regex("""(?ms)^(\s*NFA_DM_START_UP_CFG\s*=\s*\{)([^}]*)(\})""")
    private val defaultRouteRegex = Regex("""(?m)^(\s*DEFAULT_[A-Z0-9_]*ROUTE[A-Z0-9_]*\s*=\s*)(0x[0-9A-Fa-f]+)""")
    private val hexByteRegex = Regex("""\b[0-9A-Fa-f]{2}\b""")

    fun patchFileForVendor(fileName: String, configText: String, uidBytes: List<Int>, sakByte: Int?, vendor: ChipVendor): PatchResult {
        val lower = fileName.lowercase()
        if (vendor == ChipVendor.ST_MICRO || (vendor == ChipVendor.AUTO && (lower.contains("hal-st") || configText.contains("CORE_CONF_PROP")))) {
            if (configText.contains("CORE_CONF_PROP")) return patchSt54j(configText, uidBytes, sakByte)
            if (vendor == ChipVendor.ST_MICRO || lower.contains("libnfc-nci")) return PatchResult(configText, false, "ST mode: skip $fileName")
        }
        if (vendor == ChipVendor.NXP || (vendor == ChipVendor.AUTO && (lower.contains("nxp") || configText.contains("NXP_CORE_CONF")))) {
            if (configText.contains("NXP_CORE_CONF")) return patchNxp(configText, uidBytes, sakByte)
        }
        val isGenericTarget = lower.contains("brcm") || lower.contains("sec") || lower.contains("nci")
        if (vendor == ChipVendor.BROADCOM_SEC || vendor == ChipVendor.GENERIC_NCI || (vendor == ChipVendor.AUTO && isGenericTarget)) {
            return patchGenericNci(configText, uidBytes, sakByte, appendIfMissing = true)
        }
        return PatchResult(configText, false, "Skip $fileName (${vendor.shortCode})")
    }

    fun patchSt54j(configText: String, uidBytes: List<Int>, sakByte: Int? = null): PatchResult {
        if (!coreConfPropRegex.containsMatchIn(configText)) return PatchResult(configText, false, "CORE_CONF_PROP not found")
        val patched = patch2002Block(routeAllToHost(configText), coreConfPropRegex, uidBytes, sakByte, compact = true)
        return if (!patched.modified) patched else patched.copy(content = stampUidHeader(patched.content, uidBytes))
    }

    fun patchNxp(configText: String, uidBytes: List<Int>, sakByte: Int? = null): PatchResult {
        if (!nxpCoreConfRegex.containsMatchIn(configText)) return PatchResult(configText, false, "NXP_CORE_CONF not found")
        val patched = patch2002Block(routeAllToHost(configText), nxpCoreConfRegex, uidBytes, sakByte, compact = false)
        return if (!patched.modified) patched else patched.copy(content = stampUidHeader(patched.content, uidBytes))
    }

    fun patchGenericNci(configText: String, uidBytes: List<Int>, sakByte: Int? = null, appendIfMissing: Boolean = true): PatchResult {
        val routed = routeAllToHost(configText)
        val match = nfaStartupCfgRegex.find(routed)
        if (match == null) {
            if (!appendIfMissing) return PatchResult(configText, false, "NFA_DM_START_UP_CFG not found")
            val tlvs = mutableListOf(Tlv(TAG_LA_NFCID1, uidBytes))
            if (sakByte != null) tlvs.add(Tlv(TAG_LA_SEL_INFO, listOf(sakByte)))
            val encoded = encodeTlvs(tlvs)
            val allBytes = listOf(encoded.size) + encoded
            val block = "\n# Patched by Smart NFC Emulator (SNE)\nNFA_DM_START_UP_CFG={${allBytes.joinToString(":") { it.toHex() }}}\n"
            return PatchResult(stampUidHeader(routed.trimEnd() + "\n" + block, uidBytes), true, "NFA_DM appended")
        }
        val sep = if (match.groupValues[2].contains(':')) ":" else ", "
        val rawBytes = extractHexBytes(match.groupValues[2])
        if (rawBytes.isEmpty()) return PatchResult(configText, false, "Empty NFA_DM_START_UP_CFG")
        val tlvs = parseTlvs(rawBytes.drop(1)).toMutableList()
        upsertTlv(tlvs, TAG_LA_NFCID1, uidBytes)
        if (sakByte != null) upsertTlv(tlvs, TAG_LA_SEL_INFO, listOf(sakByte))
        val encoded = encodeTlvs(tlvs)
        require(encoded.size <= 0xFF) { "NFA_DM length overflow (${encoded.size} > 255)" }
        val newBody = (listOf(encoded.size) + encoded).joinToString(sep) { it.toHex() }
        val patched = routed.replaceRange(match.range, "${match.groupValues[1]}$newBody${match.groupValues[3]}")
        return PatchResult(stampUidHeader(patched, uidBytes), true, "NFA_DM updated")
    }

    fun patchSt54jFallbackRestore(configText: String, isFelicaFile: Boolean): PatchResult {
        val stockRoute = if (isFelicaFile) "0x86" else "0x81"
        val withRoutes = defaultRouteRegex.replace(configText) { m -> "${m.groupValues[1]}$stockRoute" }
        val patched = patch2002Block(withRoutes, coreConfPropRegex, emptyList(), null, compact = true)
        return if (!patched.modified) patched else patched.copy(content = stampUidHeader(patched.content, emptyList()))
    }

    private fun routeAllToHost(text: String): String = defaultRouteRegex.replace(text) { m -> "${m.groupValues[1]}0x00" }

    private fun stampUidHeader(text: String, uidBytes: List<Int>): String {
        val header = if (uidBytes.isEmpty()) "#SNE_STOCK" else "#${uidBytes.joinToString(":") { it.toHex() }}"
        val lines = text.lines().toMutableList()
        if (lines.isNotEmpty() && lines[0].startsWith("#")) lines[0] = header else lines.add(0, header)
        return lines.joinToString("\n")
    }

    private fun patch2002Block(text: String, regex: Regex, uidBytes: List<Int>, sakByte: Int?, compact: Boolean): PatchResult {
        val match = regex.find(text) ?: return PatchResult(text, false, "NCI block not found")
        val rawBytes = extractHexBytes(match.groupValues[2])
        if (rawBytes.size < 4 || rawBytes[0] != 0x20 || rawBytes[1] != 0x02) return PatchResult(text, false, "Unexpected NCI header")
        val tlvs = parseTlvs(rawBytes.drop(4)).toMutableList()
        upsertTlv(tlvs, TAG_LA_NFCID1, uidBytes)
        if (sakByte != null) upsertTlv(tlvs, TAG_LA_SEL_INFO, listOf(sakByte))
        val encodedTlvs = encodeTlvs(tlvs)
        val payloadLen = 1 + encodedTlvs.size
        require(payloadLen <= 0xFF) { "NCI payload overflow ($payloadLen > 255)" }
        val finalBytes = mutableListOf(0x20, 0x02, payloadLen, tlvs.size).apply { addAll(encodedTlvs) }
        val formattedBody = if (compact) {
            finalBytes.joinToString(",") { it.toHex() }
        } else {
            val h = finalBytes.take(4).joinToString(", ") { it.toHex() }
            val r = finalBytes.drop(4).chunked(12).joinToString(",\n    ") { c -> c.joinToString(", ") { it.toHex() } }
            " $h,\n    $r\n"
        }
        val uidStr = if (uidBytes.isEmpty()) "STOCK(33,00)" else uidBytes.joinToString(":") { it.toHex() }
        return PatchResult(text.replaceRange(match.range, "${match.groupValues[1]}$formattedBody${match.groupValues[3]}"), true, "OK: $uidStr")
    }

    private fun extractHexBytes(block: String): List<Int> {
        val noComments = block.lines().joinToString("\n") { line ->
            val idx = line.indexOf('#')
            if (idx >= 0) line.substring(0, idx) else line
        }
        return hexByteRegex.findAll(noComments).map { it.value.toInt(16) }.toList()
    }

    private fun parseTlvs(bytes: List<Int>): List<Tlv> {
        val result = mutableListOf<Tlv>()
        var i = 0
        while (i + 1 < bytes.size) {
            val tag = bytes[i]; val len = bytes[i + 1]; val end = i + 2 + len
            if (end > bytes.size) break
            result.add(Tlv(tag, bytes.subList(i + 2, end).toList()))
            i = end
        }
        return result
    }

    private fun upsertTlv(tlvs: MutableList<Tlv>, tag: Int, value: List<Int>) {
        val idx = tlvs.indexOfFirst { it.tag == tag }
        if (idx >= 0) tlvs[idx] = Tlv(tag, value) else tlvs.add(Tlv(tag, value))
    }

    private fun encodeTlvs(tlvs: List<Tlv>): List<Int> = buildList {
        for (tlv in tlvs) { add(tlv.tag); add(tlv.value.size); addAll(tlv.value) }
    }

    private fun Int.toHex(): String = "%02X".format(this and 0xFF)
}
