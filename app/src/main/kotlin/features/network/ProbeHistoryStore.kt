// Copyright 2026, AsteriskNET contributors
// SPDX-License-Identifier: GPL-3.0

package features.network

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
internal data class ProbeHistoryEntry(
    val observedAtMillis: Long,
    val family: String,
    val source: String,
    val address: String,
    val country: String = "",
    val countryCode: String = "",
    val region: String = "",
    val city: String = "",
    val isp: String = "",
    val asn: String = "",
    val colo: String = "",
)

/**
 * Newest first. A family keeps a single stream: a new entry is appended only
 * when that family's exit address actually changes.
 */
internal fun appendProbeHistory(
    entries: List<ProbeHistoryEntry>,
    entry: ProbeHistoryEntry,
    maxEntries: Int = ProbeHistoryMaxEntries,
): List<ProbeHistoryEntry> {
    if (entry.address.isBlank()) return entries
    val latestForFamily = entries.firstOrNull { it.family == entry.family }
    if (latestForFamily?.address == entry.address) return entries
    return (listOf(entry) + entries).take(maxEntries)
}

internal class ProbeHistoryStore(
    context: Context,
    private val file: File = File(context.applicationContext.filesDir, HistoryFileName),
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    suspend fun load(): List<ProbeHistoryEntry> = withContext(Dispatchers.IO) { read() }

    suspend fun record(entry: ProbeHistoryEntry): List<ProbeHistoryEntry> = withContext(Dispatchers.IO) {
        val current = read()
        val next = appendProbeHistory(current, entry)
        if (next !== current) write(next)
        next
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        runCatching { file.delete() }
    }

    private fun read(): List<ProbeHistoryEntry> {
        if (!file.isFile) return emptyList()
        return runCatching {
            json.decodeFromString<List<ProbeHistoryEntry>>(file.readText(Charsets.UTF_8))
                .filter { it.address.isNotBlank() && it.family in HistoryFamilies }
                .sortedByDescending(ProbeHistoryEntry::observedAtMillis)
                .take(ProbeHistoryMaxEntries)
        }.getOrDefault(emptyList())
    }

    private fun write(entries: List<ProbeHistoryEntry>) {
        runCatching {
            val payload = json.encodeToString(entries)
            val temp = File(file.parentFile, "${file.name}.tmp")
            temp.writeText(payload, Charsets.UTF_8)
            if (!temp.renameTo(file)) {
                file.writeText(payload, Charsets.UTF_8)
                temp.delete()
            }
        }
    }
}

private val HistoryFamilies = setOf(AddressFamily.Ipv4.name, AddressFamily.Ipv6.name)
private const val HistoryFileName = "probe-history.json"
internal const val ProbeHistoryMaxEntries = 40
