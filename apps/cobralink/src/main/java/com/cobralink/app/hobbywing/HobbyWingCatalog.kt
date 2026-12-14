package com.cobralink.app.hobbywing

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class HobbyWingParamItem(
    val index: Int,
    val name: String,
    val min: Int = 0,
    val max: Int = 0,
    val options: List<String> = emptyList()
)

@Serializable
data class HobbyWingEscProfile(
    val id: String,
    val displayName: String,
    val items: List<HobbyWingParamItem> = emptyList()
)

@Serializable
data class HobbyWingCatalogFile(
    val source: String = "HW Link V2",
    val profiles: List<HobbyWingEscProfile> = emptyList()
)

object HobbyWingCatalog {

    private val json = Json { ignoreUnknownKeys = true }

    @Volatile
    private var cachedProfiles: List<HobbyWingEscProfile>? = null

    fun loadProfiles(context: Context): List<HobbyWingEscProfile> {
        cachedProfiles?.let { return it }
        return synchronized(this) {
            cachedProfiles?.let { return it }
            val loaded = runCatching {
                context.assets.open("hobbywing_car_catalog.json").bufferedReader().use { reader ->
                    json.decodeFromString<HobbyWingCatalogFile>(reader.readText()).profiles
                }
            }.getOrDefault(emptyList())
            val combined = builtInDemoProfiles + loaded
            cachedProfiles = combined
            combined
        }
    }

    fun findBestMatch(profiles: List<HobbyWingEscProfile>, hardwareId: String): HobbyWingEscProfile? {
        val norm = hardwareId.trim().uppercase()
        if (norm.isEmpty()) return null
        profiles.firstOrNull { it.id.equals(norm, ignoreCase = true) }?.let { return it }
        profiles.firstOrNull {
            norm.contains(it.id.uppercase()) || it.id.uppercase().contains(norm)
        }?.let { return it }
        return null
    }

    val builtInDemoProfiles: List<HobbyWingEscProfile> = listOf(
        HobbyWingEscProfile(
            id = "DEMO_MAX6_G2",
            displayName = "EZRUN MAX6 G2 (Bench Demo)",
            items = listOf(
                HobbyWingParamItem(1, "Running Mode", 0, 1, listOf("Fwd/Brake", "Fwd/Rev/Brake")),
                HobbyWingParamItem(2, "LiPo Cells", 0, 5, listOf("Auto Calc", "3S", "4S", "5S", "6S", "8S")),
                HobbyWingParamItem(3, "Cutoff Voltage", 0, 3, listOf("Disabled", "Low (3.0V)", "Intermediate (3.2V)", "High (3.4V)")),
                HobbyWingParamItem(4, "Motor Rotation", 0, 1, listOf("CCW", "CW")),
                HobbyWingParamItem(5, "BEC Voltage", 0, 2, listOf("6.0V", "7.4V", "8.4V")),
                HobbyWingParamItem(6, "Max. Brake Force", 0, 6, listOf("25%", "37.5%", "50%", "62.5%", "75%", "87.5%", "100%")),
                HobbyWingParamItem(7, "Max. Reverse Force", 0, 3, listOf("25%", "50%", "75%", "100%")),
                HobbyWingParamItem(8, "Punch", 0, 8, listOf("Level 1", "Level 2", "Level 3", "Level 4", "Level 5", "Level 6", "Level 7", "Level 8", "Level 9")),
                HobbyWingParamItem(9, "Drag Brake Force", 0, 7, listOf("0%", "5%", "10%", "20%", "40%", "60%", "80%", "100%")),
                HobbyWingParamItem(10, "ESC Thermal Protection", 0, 1, listOf("Disabled", "Enabled (105°C)")),
                HobbyWingParamItem(11, "Motor Thermal Protection", 0, 1, listOf("Disabled", "Enabled (105°C)")),
                HobbyWingParamItem(12, "Turbo Timing", 0, 5, listOf("0°", "4°", "8°", "12°", "16°", "24°"))
            )
        ),
        HobbyWingEscProfile(
            id = "DEMO_XR8_G2S",
            displayName = "XERUN XR8 Plus G2S (Bench Demo)",
            items = listOf(
                HobbyWingParamItem(1, "Running Mode", 0, 2, listOf("Fwd/Brake", "Fwd/Rev/Brake", "Fwd/Rev")),
                HobbyWingParamItem(2, "Cutoff Voltage", 0, 4, listOf("Disabled", "Auto (Low)", "Auto (Med)", "Auto (High)", "Custom 3.4V")),
                HobbyWingParamItem(3, "BEC Voltage", 0, 2, listOf("6.0V", "7.4V", "8.4V")),
                HobbyWingParamItem(4, "Drag Brake Force", 0, 7, listOf("0%", "5%", "10%", "20%", "40%", "60%", "80%", "100%")),
                HobbyWingParamItem(5, "Max. Brake Force", 0, 5, listOf("25%", "50%", "62.5%", "75%", "87.5%", "100%")),
                HobbyWingParamItem(6, "Punch", 0, 8, listOf("Level 1", "Level 2", "Level 3", "Level 4", "Level 5", "Level 6", "Level 7", "Level 8", "Level 9")),
                HobbyWingParamItem(7, "Boost Timing", 0, 6, listOf("0°", "8°", "16°", "24°", "32°", "40°", "48°")),
                HobbyWingParamItem(8, "Turbo Timing", 0, 5, listOf("0°", "8°", "16°", "24°", "32°", "40°")),
                HobbyWingParamItem(9, "PWM Drive Frequency", 0, 4, listOf("2K", "4K", "8K", "16K", "24K")),
                HobbyWingParamItem(10, "Softening Value", 0, 4, listOf("0%", "5%", "10%", "15%", "20%"))
            )
        )
    )
}
