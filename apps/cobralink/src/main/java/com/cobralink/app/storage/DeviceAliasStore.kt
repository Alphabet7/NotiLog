package com.cobralink.app.storage

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

@Serializable
data class DeviceAlias(
    val nickname: String,
    val note: String = ""
)

/**
 * Lightweight, zero-overhead JSON codec for per-B-Link custom rig nicknames & gearing notes.
 */
object DeviceAliasStore {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val mapSerializer = MapSerializer(String.serializer(), DeviceAlias.serializer())

    fun normalizeAddress(address: String): String = address.trim().uppercase()

    fun decode(raw: String?): Map<String, DeviceAlias> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            json.decodeFromString(mapSerializer, raw)
        }.getOrDefault(emptyMap())
    }

    fun encode(aliases: Map<String, DeviceAlias>): String =
        json.encodeToString(mapSerializer, aliases)
}
