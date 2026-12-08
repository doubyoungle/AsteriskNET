// Copyright 2026, AsteriskNET contributors
// SPDX-License-Identifier: GPL-3.0

package features.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import system.AndroidNetworks
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

internal class AndroidLocalNetworkMonitor(context: Context) {
    private val connectivityManager = context.applicationContext.getSystemService(ConnectivityManager::class.java)
    private val networks = AndroidNetworks.get(context)

    fun snapshot(): LocalNetworkSnapshot = connectivityManager.readLocalNetworkSnapshot(networks.snapshot())

    fun snapshots(): Flow<LocalNetworkSnapshot> = callbackFlow {
        val knownNetworks = mutableSetOf<Network>()
        connectivityManager.activeNetwork?.let(knownNetworks::add)

        fun publish() {
            val current = synchronized(knownNetworks) { knownNetworks.toList() }
            trySend(connectivityManager.readLocalNetworkSnapshot(current))
        }

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                synchronized(knownNetworks) { knownNetworks += network }
                publish()
            }

            override fun onLost(network: Network) {
                synchronized(knownNetworks) { knownNetworks -= network }
                publish()
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                synchronized(knownNetworks) { knownNetworks += network }
                publish()
            }

            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                synchronized(knownNetworks) { knownNetworks += network }
                publish()
            }
        }
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        runCatching { connectivityManager.registerNetworkCallback(request, callback) }
            .onFailure { close(it) }
        publish()
        awaitClose {
            runCatching { connectivityManager.unregisterNetworkCallback(callback) }
        }
    }.conflate()
}

private fun ConnectivityManager.readLocalNetworkSnapshot(networks: List<Network>): LocalNetworkSnapshot {
    val selected = networks
        .mapNotNull { network ->
            val capabilities = getNetworkCapabilities(network) ?: return@mapNotNull null
            val linkProperties = getLinkProperties(network) ?: return@mapNotNull null
            NetworkCandidate(
                network = network,
                capabilities = capabilities,
                linkProperties = linkProperties,
            )
        }
        .filter { candidate ->
            candidate.capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }
        .maxWithOrNull(
            compareBy<NetworkCandidate> { candidate ->
                !candidate.capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            }.thenBy { candidate ->
                candidate.capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            }.thenBy { candidate ->
                candidate.network == activeNetwork
            },
        )
        ?: return LocalNetworkSnapshot(updatedAtMillis = System.currentTimeMillis())

    val capabilities = selected.capabilities
    val linkProperties = selected.linkProperties
    val addresses = linkProperties.linkAddresses
        .mapNotNull { linkAddress -> linkAddress.address.toLocalAddressOrNull() }
        .distinct()
    return LocalNetworkSnapshot(
        transport = capabilities.toNetworkTransport(),
        networkAvailable = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
        internetValidated = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
        interfaceName = linkProperties.interfaceName.orEmpty(),
        ipv4Addresses = addresses.filter { address -> address.contains('.') },
        ipv6Addresses = addresses.filter { address -> address.contains(':') },
        gateways = linkProperties.routes
            .asSequence()
            .filter { route -> route.isDefaultRoute }
            .mapNotNull { route -> route.gateway?.toLocalAddressOrNull() }
            .distinct()
            .toList(),
        dnsServers = linkProperties.dnsServers.mapNotNull(InetAddress::toLocalAddressOrNull).distinct(),
        updatedAtMillis = System.currentTimeMillis(),
    )
}

private fun NetworkCapabilities.toNetworkTransport(): NetworkTransport = when {
    hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetworkTransport.Wifi
    hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetworkTransport.Cellular
    hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> NetworkTransport.Ethernet
    hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) -> NetworkTransport.Bluetooth
    hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> NetworkTransport.Vpn
    else -> NetworkTransport.Other
}

private fun InetAddress.toLocalAddressOrNull(): String? {
    if (this !is Inet4Address && this !is Inet6Address) return null
    if (isAnyLocalAddress || isLoopbackAddress || isMulticastAddress) return null
    return hostAddress?.substringBefore('%')?.takeIf(String::isNotBlank)
}

private data class NetworkCandidate(
    val network: Network,
    val capabilities: NetworkCapabilities,
    val linkProperties: LinkProperties,
)
