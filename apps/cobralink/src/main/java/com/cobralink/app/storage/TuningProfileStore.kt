package com.cobralink.app.storage

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class TuningProfile(
    val id: String,
    val name: String,
    val controllerName: String = "Cobra 5HV",
    val firmwareId: String = "",
    val createdAtMs: Long = System.currentTimeMillis(),
    val settingsHex: String,
    val curvesHex: String? = null,
    val summary: String = ""
) {
    fun settingsBytes(): ByteArray = TuningProfileStore.hexToBytes(settingsHex)
    fun curvesBytes(): ByteArray? = curvesHex?.takeIf { it.isNotBlank() }?.let { TuningProfileStore.hexToBytes(it) }
    val hasCurves: Boolean get() = !curvesHex.isNullOrBlank()
}

object TuningProfileStore {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun listProfiles(profilesDir: File): List<TuningProfile> {
        profilesDir.mkdirs()
        return profilesDir.listFiles { f -> f.isFile && f.name.endsWith(".json") }
            ?.mapNotNull { file ->
                try {
                    json.decodeFromString(TuningProfile.serializer(), file.readText())
                } catch (_: Exception) {
                    null
                }
            }
            ?.sortedByDescending { it.createdAtMs }
            ?: emptyList()
    }

    fun saveProfile(profilesDir: File, profile: TuningProfile): File {
        profilesDir.mkdirs()
        val file = File(profilesDir, "${profile.id}.json")
        file.writeText(json.encodeToString(TuningProfile.serializer(), profile))
        return file
    }

    fun deleteProfile(profilesDir: File, id: String): Boolean {
        return File(profilesDir, "$id.json").delete()
    }

    fun encodeProfileJson(profile: TuningProfile): String =
        json.encodeToString(TuningProfile.serializer(), profile)

    fun decodeProfileJson(rawJson: String): TuningProfile {
        val parsed = json.decodeFromString(TuningProfile.serializer(), rawJson)
        require(parsed.name.isNotBlank()) { "Profile JSON is missing a name" }
        val settings = parsed.settingsBytes()
        require(settings.size in 8..128 && settings.size % 8 == 0) {
            "Invalid profile settings size (${settings.size} B)"
        }
        parsed.curvesBytes()?.let { curves ->
            require(curves.size >= 512 && curves.size % 8 == 0) {
                "Invalid profile curves size (${curves.size} B)"
            }
        }
        return parsed
    }

    fun bytesToCompactHex(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            sb.append("%02X".format(b.toInt() and 0xFF))
        }
        return sb.toString()
    }

    fun hexToBytes(hex: String): ByteArray {
        val clean = hex.filter { !it.isWhitespace() }
        require(clean.length % 2 == 0) { "Invalid hex length (${clean.length})" }
        return ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }
}
