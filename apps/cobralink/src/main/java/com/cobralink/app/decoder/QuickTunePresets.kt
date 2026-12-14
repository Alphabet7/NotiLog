package com.cobralink.app.decoder

import java.util.Locale

enum class QuickTunePreset(
    val id: String,
    val label: String,
    val subtitle: String
) {
    BASHER_BALANCED(
        id = "basher_balanced",
        label = "Basher Balanced",
        subtitle = "Punch 30% · Brake 50% · Drag 10% · 3.4V LVC"
    ),
    MAX_POWER_SPEED(
        id = "max_power_speed",
        label = "Max Power / Speed",
        subtitle = "Punch 0% · Brake 40% · Drag 0% · 3.2V LVC"
    ),
    LOOSE_DIRT(
        id = "loose_dirt",
        label = "Loose Dirt / Grip",
        subtitle = "Punch 60% · Brake 40% · Drag 15%"
    ),
    BEGINNER_KID(
        id = "beginner_kid",
        label = "Beginner / Kid Mode",
        subtitle = "Max Power 50% · Punch 70% · Reverse 30%"
    )
}

/**
 * Resolves curated 1-tap Quick Tunes against any decoded Castle ESC setting schema.
 * Always skips read-only calibration settings and returns only valid staged edits.
 */
object QuickTunePresets {

    fun resolveChanges(
        preset: QuickTunePreset,
        groups: List<DecodedSettingGroup>
    ): List<Pair<DecodedSetting, Int>> {
        val editable = groups.flatMap { it.settings }.filter { it.isEditable }
        if (editable.isEmpty()) return emptyList()

        val targets: List<Pair<(DecodedSetting) -> Boolean, (DecodedSetting) -> Int?>> = when (preset) {
            QuickTunePreset.BASHER_BALANCED -> listOf(
                { s: DecodedSetting -> "punch" in s.titleLower } to { s -> findNumericOption(s, 30) },
                { s: DecodedSetting -> "brake amount" in s.titleLower } to { s -> findNumericOption(s, 50) },
                { s: DecodedSetting -> "drag brake" in s.titleLower } to { s -> findNumericOption(s, 10) },
                { s: DecodedSetting -> "auto-lipo" in s.titleLower && "volt" in s.titleLower } to { s -> findOptionContaining(s, "3.4") }
            )
            QuickTunePreset.MAX_POWER_SPEED -> listOf(
                { s: DecodedSetting -> "punch" in s.titleLower } to { s -> findOptionContaining(s, "disabled") ?: findNumericOption(s, 0) },
                { s: DecodedSetting -> "brake amount" in s.titleLower } to { s -> findNumericOption(s, 40) },
                { s: DecodedSetting -> "drag brake" in s.titleLower } to { s -> findOptionContaining(s, "disabled") ?: findNumericOption(s, 0) },
                { s: DecodedSetting -> "auto-lipo" in s.titleLower && "volt" in s.titleLower } to { s -> findOptionContaining(s, "3.2") }
            )
            QuickTunePreset.LOOSE_DIRT -> listOf(
                { s: DecodedSetting -> "punch" in s.titleLower } to { s -> findNumericOption(s, 60) },
                { s: DecodedSetting -> "brake amount" in s.titleLower } to { s -> findNumericOption(s, 40) },
                { s: DecodedSetting -> "drag brake" in s.titleLower } to { s -> findNumericOption(s, 15) }
            )
            QuickTunePreset.BEGINNER_KID -> listOf(
                { s: DecodedSetting -> "max forward" in s.titleLower || "max power" in s.titleLower } to { s -> findNumericOption(s, 50) },
                { s: DecodedSetting -> "punch" in s.titleLower } to { s -> findNumericOption(s, 70) },
                { s: DecodedSetting -> "reverse" in s.titleLower && ("amount" in s.titleLower || "power" in s.titleLower || "max" in s.titleLower) } to { s -> findNumericOption(s, 30) }
            )
        }

        val out = mutableListOf<Pair<DecodedSetting, Int>>()
        val usedIds = mutableSetOf<String>()
        for ((matcher, valuePicker) in targets) {
            val setting = editable.firstOrNull { it.id !in usedIds && matcher(it) } ?: continue
            val rawVal = valuePicker(setting) ?: continue
            usedIds.add(setting.id)
            out.add(setting to rawVal)
        }
        return out
    }

    private val DecodedSetting.titleLower: String
        get() = title.lowercase(Locale.US)

    private fun findOptionContaining(setting: DecodedSetting, needle: String): Int? {
        val n = needle.lowercase(Locale.US)
        return setting.options.firstOrNull { it.label.lowercase(Locale.US).contains(n) }?.value
    }

    private fun findNumericOption(setting: DecodedSetting, targetPct: Int): Int? {
        if (setting.options.isEmpty()) return null
        // 1. Exact label match like "30%" or "30 %"
        val exact = setting.options.firstOrNull { opt ->
            val digits = Regex("""(\d+)""").find(opt.label)?.groupValues?.get(1)?.toIntOrNull()
            digits == targetPct && !opt.label.contains(".")
        }
        if (exact != null) return exact.value

        // 2. Closest numeric percentage option
        val numericOpts = setting.options.mapNotNull { opt ->
            val num = Regex("""(\d+)""").find(opt.label)?.groupValues?.get(1)?.toIntOrNull()
            if (num != null && !opt.label.contains(".")) opt to num else null
        }
        if (numericOpts.isNotEmpty()) {
            return numericOpts.minByOrNull { kotlin.math.abs(it.second - targetPct) }?.first?.value
        }

        // 3. Direct raw value fallback if in option bounds
        val sorted = setting.options.sortedBy { it.value }
        return targetPct.coerceIn(sorted.first().value, sorted.last().value)
    }
}
