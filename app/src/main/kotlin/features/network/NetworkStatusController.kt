// Copyright 2026, AsteriskNET contributors
// SPDX-License-Identifier: GPL-3.0

package features.network

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class NetworkStatusState(
    val publicProbe: PublicNetworkProbeState = PublicNetworkProbeState(),
    val local: LocalNetworkSnapshot = LocalNetworkSnapshot(),
    val history: List<ProbeHistoryEntry> = emptyList(),
    val historyLoaded: Boolean = false,
    val lastProbeCompletedAtMillis: Long = 0L,
)

/**
 * Owns the probes, the connectivity observer and the address history for the
 * single screen. Results are only replaced once a refresh settles, so cards do
 * not flicker between the old and new probe values.
 */
internal class NetworkStatusController(context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val probeClient = PublicNetworkProbeClient()
    private val networkMonitor = AndroidLocalNetworkMonitor(context)
    private val historyStore = ProbeHistoryStore(context)
    private val mutableState = MutableStateFlow(NetworkStatusState())
    private var probeJob: Job? = null
    private var started = false

    // Bumped when the user clears history so an in-flight probe cannot add an
    // entry the user just deleted.
    private var historyGeneration = 0L

    val state: StateFlow<NetworkStatusState> = mutableState.asStateFlow()

    fun start() {
        if (started) return
        started = true
        mutableState.update { it.copy(local = networkMonitor.snapshot()) }
        scope.launch {
            networkMonitor.snapshots().collect { snapshot ->
                mutableState.update { it.copy(local = snapshot) }
            }
        }
        scope.launch {
            val entries = historyStore.load()
            mutableState.update { it.copy(history = entries, historyLoaded = true) }
            // Load history first so the first probe records against persisted data.
            probe(null)
        }
    }

    fun refreshAll() = probe(null)

    fun refreshFamily(family: AddressFamily) = probe(family)

    /**
     * Called when the screen resumes. A quick rotation should not re-probe, but
     * returning after a while (or after the app was reused) should.
     */
    fun refreshIfStale(maxAgeMillis: Long = ProbeRefreshStaleMillis) {
        if (!started) return
        val current = mutableState.value
        if (current.publicProbe.refreshing) return
        val last = current.lastProbeCompletedAtMillis
        if (last != 0L && System.currentTimeMillis() - last < maxAgeMillis) return
        probe(null)
    }

    fun clearHistory() {
        historyGeneration += 1L
        scope.launch {
            historyStore.clear()
            mutableState.update { it.copy(history = emptyList()) }
        }
    }

    fun close() {
        probeJob?.cancel()
        scope.cancel()
    }

    private fun probe(family: AddressFamily?) {
        probeJob?.cancel()
        val families = family?.let(::listOf) ?: AddressFamily.entries
        mutableState.update { current ->
            current.copy(publicProbe = current.publicProbe.copy(refreshingFamilies = families))
        }
        val historyGenerationAtProbe = historyGeneration
        probeJob = scope.launch {
            val before = mutableState.value.publicProbe
            val next = try {
                if (family == null) {
                    applyPublicProbeAttempts(probeClient.probe())
                } else {
                    applyPublicProbeAttempt(before, family, probeClient.probe(family))
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                before.withFailure(families)
            }.copy(refreshingFamilies = emptyList())
            mutableState.update {
                it.copy(
                    publicProbe = next,
                    lastProbeCompletedAtMillis = System.currentTimeMillis(),
                )
            }
            recordHistory(family, next, historyGenerationAtProbe)
        }
    }

    private suspend fun recordHistory(
        family: AddressFamily?,
        probe: PublicNetworkProbeState,
        generation: Long,
    ) {
        if (generation != historyGeneration) return
        val families = family?.let(::listOf) ?: AddressFamily.entries
        val now = System.currentTimeMillis()
        var entries = mutableState.value.history
        var changed = false
        families.forEach { current ->
            if (generation != historyGeneration) return
            val entry = historyEntry(current, probe, now) ?: return@forEach
            if (entries.firstOrNull { it.family == entry.family }?.address == entry.address) return@forEach
            entries = historyStore.record(entry)
            changed = true
        }
        if (changed && generation == historyGeneration) {
            mutableState.update { it.copy(history = entries) }
        }
    }

    private fun historyEntry(
        family: AddressFamily,
        probe: PublicNetworkProbeState,
        now: Long,
    ): ProbeHistoryEntry? {
        val target = when {
            probe.result(family, ProbeTarget.General).address.isNotBlank() -> ProbeTarget.General
            probe.result(family, ProbeTarget.Cloudflare).address.isNotBlank() -> ProbeTarget.Cloudflare
            else -> return null
        }
        val result = probe.result(family, target)
        return ProbeHistoryEntry(
            observedAtMillis = now,
            family = family.name,
            source = target.name,
            address = result.address,
            country = result.country,
            countryCode = result.countryCode,
            region = result.region,
            city = result.city,
            isp = result.isp,
            asn = result.asn,
            colo = result.colo,
        )
    }
}

private fun PublicNetworkProbeState.withFailure(families: List<AddressFamily>): PublicNetworkProbeState {
    var next = this
    families.forEach { family ->
        val failure = PublicAddressProbeResult(error = PublicProbeError.Network)
        next = when (family) {
            AddressFamily.Ipv4 -> next.copy(ipv4 = failure, cloudflareIpv4 = failure)
            AddressFamily.Ipv6 -> next.copy(ipv6 = failure, cloudflareIpv6 = failure)
        }
    }
    return next.copy(refreshingFamilies = emptyList())
}

private const val ProbeRefreshStaleMillis = 60_000L
