package com.cobralink.app.decoder

import com.cobralink.app.ble.CastlePackets
import java.util.Locale

enum class SettingEditKind {
    OPTION_LIST,
    NUMERIC_PRESET_SLIDER,
    MOTOR_TYPE_533,
    BITMASK_105,
    DATA_LOG_MASK_534,
    READ_ONLY_CALIBRATION
}

data class DecodedSetting(
    val id: String,
    val title: String,
    val categoryName: String,
    val address: Int,
    val size: Int,
    val settingType: Int,
    val rawInt: Int,
    val rawHex: String,
    val displayValue: String,
    val defaultValue: String?,
    val isModifiedFromDefault: Boolean,
    val helpText: String,
    val editKind: SettingEditKind = SettingEditKind.OPTION_LIST,
    val options: List<SettingOptionDef> = emptyList(),
    val isStagedEdit: Boolean = false,
    val baselineDisplayValue: String? = null
) {
    val isEditable: Boolean
        get() = editKind != SettingEditKind.READ_ONLY_CALIBRATION && options.isNotEmpty()
}

data class DecodedSettingGroup(
    val name: String,
    val settings: List<DecodedSetting>
)

data class SettingDiff(
    val id: String,
    val title: String,
    val categoryName: String,
    val address: Int,
    val size: Int,
    val oldRawInt: Int,
    val newRawInt: Int,
    val oldDisplay: String,
    val newDisplay: String
)

object CobraSettingsDecoder {

    private val INTERNAL_MARKER_REGEX = Regex("^[A-Z0-9_]+$")

    private fun isInternalMarker(label: String): Boolean {
        val t = label.trim()
        if (t.isEmpty()) return true
        if (t == "DATALOGSIZE") return true
        return t.contains('_') && INTERNAL_MARKER_REGEX.matches(t)
    }

    /** Fixes double-encoded UTF-8 sequences and typos present in Castle's upstream SQLite DB. */
    internal fun sanitizeText(raw: String): String = raw
        .replace("Â°", "°")
        .replace("â„¢", "™")
        .replace("â€¢", "•")
        .replace("â€™", "'")
        .replace("â€˜", "'")
        .replace("â€œ", "\"")
        .replace("â€\u009D", "\"")
        .replace("â€“", "–")
        .replace("â€”", "—")
        .replace("the the ", "the ")
        .replace("willrun", "will run")
        .trim()

    /**
     * Castle's upstream SQLite DB truncates ~20 long help descriptions at 320 characters mid-word
     * (e.g. `...the car may appear to "stutter" at sta`). When a help string does not end with
     * proper sentence punctuation, trim cleanly back to the last complete sentence so no description
     * ever cuts off awkwardly in the UI.
     */
    internal fun cleanTruncatedHelp(raw: String): String {
        val clean = sanitizeText(raw)
        if (clean.isEmpty()) return ""
        val lastChar = clean.last()
        if (lastChar == '.' || lastChar == '!' || lastChar == '?' || lastChar == ')') {
            return clean
        }
        // Find the last complete sentence boundary (`.`, `!`, `?` followed by space, quote, or paren)
        var bestCut = -1
        for (i in clean.length - 1 downTo 24) {
            val c = clean[i]
            if (c == '.' || c == '!' || c == '?') {
                val next = clean.getOrNull(i + 1)
                if (next == null || next == ' ' || next == '"' || next == '\'' || next == ')') {
                    bestCut = if (next == '"' || next == '\'' || next == ')') i + 2 else i + 1
                    break
                }
            }
        }
        if (bestCut >= 24) {
            return clean.substring(0, bestCut).trim()
        }
        // Fallback: if single run-on sentence with no period, trim to last full word and add period
        val lastSpace = clean.lastIndexOf(' ')
        return if (lastSpace > 16) clean.substring(0, lastSpace).trimEnd(',', ';', ':', '-') + "." else clean
    }

    private fun friendlyTitle(rawTitle: String): String = when (rawTitle.trim()) {
        "MinCalLabel" -> "Tx Min Calibration (Full Reverse)"
        "MidCalLabel" -> "Tx Mid Calibration (Neutral)"
        "MaxCalLabel" -> "Tx Max Calibration (Full Forward)"
        else -> sanitizeText(rawTitle)
    }

    private fun classifyEditKind(def: SettingDef, options: List<SettingOptionDef>): SettingEditKind = when {
        def.type == 510 -> SettingEditKind.READ_ONLY_CALIBRATION
        def.type == 534 -> SettingEditKind.DATA_LOG_MASK_534
        def.type == 105 -> SettingEditKind.BITMASK_105
        def.type == 533 -> SettingEditKind.MOTOR_TYPE_533
        def.type == 503 && options.size >= 2 -> SettingEditKind.NUMERIC_PRESET_SLIDER
        else -> SettingEditKind.OPTION_LIST
    }

    fun decode(
        eeprom: ByteArray,
        groupDef: SettingGroupDef,
        baselineEeprom: ByteArray? = null
    ): List<DecodedSettingGroup> {
        val outGroups = mutableListOf<DecodedSettingGroup>()

        for (cat in groupDef.groups) {
            val decodedList = mutableListOf<DecodedSetting>()
            for (s in cat.settings.sortedBy { it.order }) {
                if (s.memoryArea != 0) continue
                // Skip non-EEPROM UI header labels (e.g. TransmitterCalLabel: type=100, size=0)
                if (s.size <= 0 || s.type == 100) continue
                if (s.address < 0 || s.address >= eeprom.size) continue

                // Data Log Enabled (type 534) is stored as a 2-byte LITTLE-ENDIAN bitmask at addr 0..1
                // even though the upstream DB metadata reports size=1 (real Cobra 5HV EEPROM: FF 1F -> 0x1FFF)
                val isDataLogBitmask = s.type == 534 && s.address + 2 <= eeprom.size
                val actualSize = if (isDataLogBitmask) 2 else s.size.coerceIn(1, minOf(4, eeprom.size - s.address))
                val slice = eeprom.copyOfRange(s.address, s.address + actualSize)

                val rawInt = if (isDataLogBitmask) readUnsignedLE(slice) else readUnsignedBE(slice)
                val realOptions = s.options
                    .filter { !isInternalMarker(it.label) }
                    .map { it.copy(label = sanitizeText(it.label), unit = sanitizeText(it.unit)) }
                val defaultOpt = realOptions.firstOrNull { it.isDefault }

                val (displayValue, defaultLabel, isModified) = decodeValue(s, rawInt, realOptions, defaultOpt)
                val cleanHelp = s.help
                    .takeIf { it.isNotBlank() && !it.equals("na", ignoreCase = true) }
                    ?.let { cleanTruncatedHelp(it) }
                    ?: ""

                var isStaged = false
                var baselineDisplay: String? = null
                if (baselineEeprom != null && s.address + actualSize <= baselineEeprom.size) {
                    val baseSlice = baselineEeprom.copyOfRange(s.address, s.address + actualSize)
                    val baseRaw = if (isDataLogBitmask) readUnsignedLE(baseSlice) else readUnsignedBE(baseSlice)
                    if (baseRaw != rawInt) {
                        isStaged = true
                        baselineDisplay = decodeValue(s, baseRaw, realOptions, defaultOpt).value
                    }
                }

                decodedList.add(
                    DecodedSetting(
                        id = s.id.ifBlank { "A${s.address}" },
                        title = friendlyTitle(s.title),
                        categoryName = sanitizeText(cat.name),
                        address = s.address,
                        size = actualSize,
                        settingType = s.type,
                        rawInt = rawInt,
                        rawHex = CastlePackets.toHex(slice, 8),
                        displayValue = displayValue,
                        defaultValue = defaultLabel,
                        isModifiedFromDefault = isModified,
                        helpText = cleanHelp,
                        editKind = classifyEditKind(s, realOptions),
                        options = realOptions,
                        isStagedEdit = isStaged,
                        baselineDisplayValue = baselineDisplay
                    )
                )
            }
            if (decodedList.isNotEmpty()) {
                outGroups.add(DecodedSettingGroup(sanitizeText(cat.name), decodedList))
            }
        }
        return outGroups
    }

    /**
     * Pure encoder: copies [eeprom] and patches ONLY the exact byte slice of [setting],
     * leaving every untouched, reserved, and transmitter-calibration byte bit-for-bit identical.
     */
    fun encodeSettingValue(
        eeprom: ByteArray,
        setting: DecodedSetting,
        newRawInt: Int
    ): ByteArray {
        require(setting.isEditable) { "Setting '${setting.title}' is read-only" }
        require(setting.address >= 0 && setting.address + setting.size <= eeprom.size) {
            "Setting '${setting.title}' range [${setting.address}..${setting.address + setting.size - 1}] exceeds ${eeprom.size}B EEPROM"
        }
        val out = eeprom.copyOf()
        if (setting.settingType == 534 && setting.size == 2) {
            // Data Log Enabled: 2-byte LITTLE-ENDIAN bitmask
            out[setting.address] = (newRawInt and 0xFF).toByte()
            out[setting.address + 1] = ((newRawInt ushr 8) and 0xFF).toByte()
        } else {
            // All other Cobra 5HV settings: BIG-ENDIAN (1B, 2B, or 3B)
            for (i in 0 until setting.size) {
                val shift = (setting.size - 1 - i) * 8
                out[setting.address + i] = ((newRawInt ushr shift) and 0xFF).toByte()
            }
        }
        return out
    }

    /**
     * Formats a preview label for an arbitrary candidate raw integer (e.g., while dragging a slider).
     */
    fun formatCandidateValue(setting: DecodedSetting, candidateRaw: Int): String {
        val syntheticDef = SettingDef(
            id = setting.id,
            type = setting.settingType,
            address = setting.address,
            size = setting.size,
            title = setting.title,
            options = setting.options
        )
        val defaultOpt = setting.options.firstOrNull { it.isDefault }
        return decodeValue(syntheticDef, candidateRaw, setting.options, defaultOpt).value
    }

    /**
     * Computes an exact human-readable list of setting differences between [baselineEeprom]
     * and [draftEeprom] for the pre-write confirmation dialog.
     */
    fun computeSettingDiffs(
        baselineEeprom: ByteArray,
        draftEeprom: ByteArray,
        groupDef: SettingGroupDef
    ): List<SettingDiff> {
        if (baselineEeprom.contentEquals(draftEeprom)) return emptyList()
        val baseGroups = decode(baselineEeprom, groupDef).flatMap { it.settings }
        val draftGroups = decode(draftEeprom, groupDef).flatMap { it.settings }
        val baseByKey = baseGroups.associateBy { "${it.id}_${it.address}" }
        val diffs = mutableListOf<SettingDiff>()
        for (draft in draftGroups) {
            val base = baseByKey["${draft.id}_${draft.address}"] ?: continue
            if (base.rawInt != draft.rawInt) {
                diffs.add(
                    SettingDiff(
                        id = draft.id,
                        title = draft.title,
                        categoryName = draft.categoryName,
                        address = draft.address,
                        size = draft.size,
                        oldRawInt = base.rawInt,
                        newRawInt = draft.rawInt,
                        oldDisplay = base.displayValue,
                        newDisplay = draft.displayValue
                    )
                )
            }
        }
        return diffs
    }

    /**
     * Resets all editable settings to their Castle DB factory defaults while preserving
     * Tx calibration (type=510) and all untouched/reserved bytes from [currentEeprom].
     */
    fun applyFactoryDefaultsPreservingCalibration(
        currentEeprom: ByteArray,
        groupDef: SettingGroupDef
    ): ByteArray {
        val out = currentEeprom.copyOf()
        for (cat in groupDef.groups) {
            for (s in cat.settings) {
                if (s.memoryArea != 0 || s.size <= 0 || s.type == 100 || s.type == 510) continue
                if (s.address < 0) continue
                val realOptions = s.options.filter { !isInternalMarker(it.label) }
                if (s.type == 534 && s.address + 2 <= out.size) {
                    val defMask = realOptions
                        .filter { it.isDefault && it.value in 1..0xFFFF }
                        .fold(0) { acc, o -> acc or o.value }
                    out[s.address] = (defMask and 0xFF).toByte()
                    out[s.address + 1] = ((defMask ushr 8) and 0xFF).toByte()
                    continue
                }
                if (s.address + s.size > out.size) continue
                if (s.type == 105) {
                    val defMask = realOptions.filter { it.isDefault }.fold(0) { acc, o -> acc or o.value }
                    out[s.address] = (defMask and 0xFF).toByte()
                    continue
                }
                val defOpt = realOptions.firstOrNull { it.isDefault } ?: continue
                val v = defOpt.value
                for (i in 0 until s.size) {
                    val shift = (s.size - 1 - i) * 8
                    out[s.address + i] = ((v ushr shift) and 0xFF).toByte()
                }
            }
        }
        return out
    }

    /**
     * Applies a saved tuning profile's EEPROM bytes onto [currentEeprom] by copying ONLY the
     * exact byte slices of editable settings (memoryArea == 0, type != 100, type != 510).
     * Strictly preserves ALL transmitter calibration bytes (2..7) AND all reserved/unknown
     * EEPROM bytes (e.g., byte 39) from [currentEeprom] bit-for-bit!
     */
    fun applyProfilePreservingCalibration(
        currentEeprom: ByteArray,
        profileEeprom: ByteArray,
        groupDef: SettingGroupDef
    ): ByteArray {
        require(profileEeprom.size == currentEeprom.size) {
            "Profile EEPROM size (${profileEeprom.size}B) does not match ESC (${currentEeprom.size}B)"
        }
        val out = currentEeprom.copyOf()
        for (cat in groupDef.groups) {
            for (s in cat.settings) {
                if (s.memoryArea != 0 || s.size <= 0 || s.type == 100 || s.type == 510) continue
                if (s.address < 0 || s.address >= out.size) continue
                val actualSize = if (s.type == 534 && s.address + 2 <= out.size) {
                    2
                } else {
                    s.size.coerceIn(1, minOf(4, out.size - s.address))
                }
                for (off in 0 until actualSize) {
                    out[s.address + off] = profileEeprom[s.address + off]
                }
            }
        }
        return out
    }

    private fun readUnsignedBE(bytes: ByteArray): Int {
        var v = 0
        for (b in bytes) {
            v = (v shl 8) or (b.toInt() and 0xFF)
        }
        return v
    }

    private fun readUnsignedLE(bytes: ByteArray): Int {
        var v = 0
        for (idx in bytes.indices) {
            v = v or ((bytes[idx].toInt() and 0xFF) shl (idx * 8))
        }
        return v
    }

    private data class DecodedTriple(
        val value: String,
        val defaultText: String?,
        val modified: Boolean
    )

    private fun decodeValue(
        def: SettingDef,
        raw: Int,
        options: List<SettingOptionDef>,
        defaultOpt: SettingOptionDef?
    ): DecodedTriple {
        // 1. Motor Type + Sensor Lost Warning checkbox (type 533)
        if (def.type == 533) {
            val baseVal = raw and 0x7F
            val sensorWarning = (raw and 0x80) != 0
            val baseOpt = options.firstOrNull { it.value == baseVal }
            val baseText = baseOpt?.label ?: "Mode $baseVal"
            val display = if (sensorWarning) "$baseText + Sensor Lost Warning" else baseText
            val defText = defaultOpt?.label
            val modified = defaultOpt != null && raw != defaultOpt.value
            return DecodedTriple(display, defText, modified)
        }

        // 2. Tx Calibration 2-byte values (type 510)
        if (def.type == 510 && def.size == 2) {
            val defVal = defaultOpt?.value
            val defText = defVal?.let { "$it (Factory)" }
            val modified = defVal != null && raw != defVal
            return DecodedTriple("$raw raw (0x%04X)".format(raw), defText, modified)
        }

        // 3. Bitfield flags (type 534 Data Log Enabled 2-byte LE mask, or type 105)
        // Note: Motor RPM uses 2 bits (192 = 0x00C0), so check `(raw and opt.value) == opt.value`!
        val isBitfield = def.type == 534 || def.type == 105 ||
            (def.address == 0 && def.title.contains("Data Log", ignoreCase = true))
        if (isBitfield && options.isNotEmpty()) {
            val maskOpts = options.filter { it.value in 1..0xFFFF }
            if (maskOpts.isNotEmpty()) {
                val active = maskOpts.filter { (raw and it.value) == it.value }
                val defOpts = maskOpts.filter { it.isDefault }
                val defMask = defOpts.fold(0) { acc, o -> acc or o.value }
                val knownMask = maskOpts.fold(0) { acc, o -> acc or o.value }
                val display = if (def.type == 534) {
                    when {
                        active.isEmpty() -> "Disabled (0x%04X)".format(raw)
                        active.size == maskOpts.size -> "All ${maskOpts.size} Channels Enabled (0x%04X)".format(raw)
                        else -> "${active.size}/${maskOpts.size}: ${active.joinToString(", ") { it.label }}"
                    }
                } else {
                    if (active.isEmpty()) "None enabled (0)" else active.joinToString(", ") { it.label }
                }
                val defText = when {
                    defOpts.isEmpty() -> "None"
                    defOpts.size == maskOpts.size -> "All ${maskOpts.size} Channels"
                    else -> defOpts.joinToString(", ") { it.label }
                }
                val modified = (raw and knownMask) != (defMask and knownMask)
                return DecodedTriple(display, defText, modified)
            }
        }

        // 4. Exact option match
        val exact = options.firstOrNull { it.value == raw }
        if (exact != null) {
            val defText = defaultOpt?.label
            val modified = defaultOpt != null && defaultOpt.value != raw
            return DecodedTriple(exact.label, defText, modified)
        }

        // 5. Linear numeric interpolation / unit formatting when value sits between preset options
        val numericOpts = options.sortedBy { it.value }
        if (numericOpts.size >= 2) {
            val unit = numericOpts.firstOrNull { it.unit.isNotBlank() }?.unit ?: ""
            val parsedPairs = numericOpts.mapNotNull { o ->
                val num = Regex("-?\\d+(\\.\\d+)?").find(o.label)?.value?.toDoubleOrNull()
                if (num != null) o.value to num else null
            }
            if (parsedPairs.size >= 2) {
                val first = parsedPairs.first()
                val last = parsedPairs.last()
                if (last.first != first.first && raw in first.first..last.first) {
                    val frac = (raw - first.first).toDouble() / (last.first - first.first).toDouble()
                    val interp = first.second + frac * (last.second - first.second)
                    val formatted = if (interp % 1.0 == 0.0) {
                        String.format(Locale.US, "%.0f%s (custom)", interp, unit)
                    } else {
                        String.format(Locale.US, "%.1f%s (custom)", interp, unit)
                    }
                    return DecodedTriple(formatted, defaultOpt?.label, defaultOpt != null && raw != defaultOpt.value)
                }
            }
        }

        // 6. Fallback raw display
        val fallback = if (def.size == 1) "$raw (0x%02X)".format(raw) else "$raw (0x%X)".format(raw)
        return DecodedTriple(fallback, defaultOpt?.label, defaultOpt != null && raw != defaultOpt.value)
    }

    /**
     * Generates a synthetic factory-default EEPROM byte array from a SettingGroupDef
     * (useful for unit tests and schema validation).
     */
    fun buildDefaultEeprom(groupDef: SettingGroupDef): ByteArray {
        val out = ByteArray(groupDef.settingsMemSize.coerceAtLeast(40))
        for (cat in groupDef.groups) {
            for (s in cat.settings) {
                if (s.memoryArea != 0 || s.size <= 0 || s.type == 100) continue
                if (s.address < 0) continue
                val realOptions = s.options.filter { !isInternalMarker(it.label) }
                if (s.type == 534 && s.address + 2 <= out.size) {
                    val defMask = realOptions
                        .filter { it.isDefault && it.value in 1..0xFFFF }
                        .fold(0) { acc, o -> acc or o.value }
                    out[s.address] = (defMask and 0xFF).toByte()
                    out[s.address + 1] = ((defMask ushr 8) and 0xFF).toByte()
                    continue
                }
                if (s.address + s.size > out.size) continue
                val defOpt = realOptions.firstOrNull { it.isDefault } ?: continue
                val v = defOpt.value
                for (i in 0 until s.size) {
                    val shift = (s.size - 1 - i) * 8
                    out[s.address + i] = ((v ushr shift) and 0xFF).toByte()
                }
            }
        }
        return out
    }
}
