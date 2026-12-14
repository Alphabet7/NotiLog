package com.cobralink.app.decoder

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class CobraDbRoot(
    val dbVersion: String = "",
    val controllers: List<ControllerEntry> = emptyList(),
    val settingGroups: Map<String, SettingGroupDef> = emptyMap()
)

@Serializable
data class ControllerEntry(
    val id: String,
    val name: String,
    val category: String = "",
    val firmwares: List<FirmwareEntry> = emptyList()
)

@Serializable
data class FirmwareEntry(
    val prefix: String,
    val version: String,
    val sgk: String,
    val isPsoc: Boolean = true
)

@Serializable
data class SettingGroupDef(
    val settingsMemSize: Int = 40,
    val throttleMemSize: Int = 0,
    val logFactors: DbLogFactors = DbLogFactors(),
    val groups: List<SettingCategoryDef> = emptyList()
)

@Serializable
data class DbLogFactors(
    val voltageFactor: Double = 0.2571,
    val becVoltageFactor: Double = 0.0404,
    val currentFactor: Double = 0.0003,
    val tempMeasType: Int = 0,
    val ntcPullupResistance: Double = 10200.0,
    val tempLinearSlope: Double = 0.0,
    val excessiveVoltage: Double = 0.0,
    val excessiveRipple: Double = 0.0,
    val excessiveCurrent: Double = 350.0,
    val excessiveTemp: Double = 0.0,
    val excessiveSpeed: Double = 0.0,
    val excessiveMotorTemp: Double = 0.0
) {
    fun toCalibrationFactors(): LogCalibrationFactors = LogCalibrationFactors(
        voltageFactor = if (voltageFactor > 0.0) voltageFactor else 0.2571,
        becVoltageFactor = if (becVoltageFactor > 0.0) becVoltageFactor else 0.0404,
        currentFactor = if (currentFactor > 0.0) currentFactor else 0.0003,
        ntcPullupResistance = if (ntcPullupResistance > 0.0) ntcPullupResistance else 10200.0,
        tempLinearSlope = tempLinearSlope,
        excessiveCurrent = if (excessiveCurrent > 0.0) excessiveCurrent else 350.0
    )
}

@Serializable
data class SettingCategoryDef(
    val id: String = "",
    val name: String = "",
    val settings: List<SettingDef> = emptyList()
)

@Serializable
data class SettingDef(
    val id: String = "",
    val type: Int = 0,
    val memoryArea: Int = 0,
    val address: Int = 0,
    val size: Int = 1,
    val dataType: Int = 0,
    val order: Int = 0,
    val title: String = "",
    val help: String = "",
    val options: List<SettingOptionDef> = emptyList()
)

@Serializable
data class SettingOptionDef(
    val value: Int = 0,
    val label: String = "",
    val unit: String = "",
    val isDefault: Boolean = false
)

data class MatchedController(
    val controller: ControllerEntry,
    val firmware: FirmwareEntry,
    val settingGroup: SettingGroupDef,
    val exactMatch: Boolean
)

class CobraDatabase(private val root: CobraDbRoot) {

    val dbVersion: String get() = root.dbVersion

    /**
     * Matches an ESC bootloader/firmware string (e.g. "CH00142" or "CH00142\u0000")
     * against bundled Cobra models. Falls back cleanly to 4-char hardware prefix
     * (e.g. "CH00" -> latest Cobra 5HV schema) so newer firmware revisions still decode cleanly!
     */
    fun matchFirmware(firmwareId: String): MatchedController? {
        val clean = firmwareId.trim().uppercase()
        if (clean.length < 4) return defaultCobra5Hv()

        // 1. Exact 7-char prefix match
        val prefix7 = clean.take(7)
        for (ctrl in root.controllers) {
            val fw = ctrl.firmwares.firstOrNull { it.prefix.equals(prefix7, ignoreCase = true) }
            if (fw != null) {
                val sg = root.settingGroups[fw.sgk] ?: continue
                return MatchedController(ctrl, fw, sg, exactMatch = true)
            }
        }

        // 2. Hardware family 4-char prefix match (e.g., "CH00" -> latest Cobra 5HV)
        val prefix4 = clean.take(4)
        for (ctrl in root.controllers) {
            val familyFws = ctrl.firmwares.filter { it.prefix.startsWith(prefix4, ignoreCase = true) }
            if (familyFws.isNotEmpty()) {
                val latest = familyFws.maxByOrNull { it.prefix } ?: familyFws.last()
                val sg = root.settingGroups[latest.sgk] ?: continue
                return MatchedController(ctrl, latest, sg, exactMatch = false)
            }
        }

        return defaultCobra5Hv()
    }

    fun defaultCobra5Hv(): MatchedController? {
        val ctrl = root.controllers.firstOrNull { it.id == "C656" || it.name.contains("Cobra 5HV", ignoreCase = true) }
            ?: root.controllers.firstOrNull()
            ?: return null
        val latest = ctrl.firmwares.maxByOrNull { it.prefix } ?: ctrl.firmwares.firstOrNull() ?: return null
        val sg = root.settingGroups[latest.sgk] ?: return null
        return MatchedController(ctrl, latest, sg, exactMatch = false)
    }

    companion object {
        private val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

        fun loadFromAssets(context: Context): CobraDatabase {
            val raw = context.assets.open("cobra_db.json").bufferedReader().use { it.readText() }
            return loadFromJson(raw)
        }

        fun loadFromJson(rawJson: String): CobraDatabase {
            val parsed = json.decodeFromString(CobraDbRoot.serializer(), rawJson)
            return CobraDatabase(parsed)
        }
    }
}
