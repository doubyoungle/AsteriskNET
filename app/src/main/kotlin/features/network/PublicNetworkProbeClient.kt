// Copyright 2026, AsteriskNET contributors
// SPDX-License-Identifier: GPL-3.0

package features.network

import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI
import kotlin.time.Duration.Companion.milliseconds

internal class PublicNetworkProbeClient(
    private val endpoints: List<PublicProbeEndpoint> = DefaultPublicProbeEndpoints,
) {
    suspend fun probe(): PublicProbeBatch = coroutineScope {
        val ipv4Endpoint = endpoints.first { it.family == AddressFamily.Ipv4 && it.target == ProbeTarget.General }
        val ipv6Endpoint = endpoints.first { it.family == AddressFamily.Ipv6 && it.target == ProbeTarget.General }
        val cfIpv4Endpoint = endpoints.first { it.family == AddressFamily.Ipv4 && it.target == ProbeTarget.Cloudflare }
        val cfIpv6Endpoint = endpoints.first { it.family == AddressFamily.Ipv6 && it.target == ProbeTarget.Cloudflare }
        val ipv4 = async { probeOne(ipv4Endpoint) }
        val ipv6 = async { probeOne(ipv6Endpoint) }
        val cfIpv4 = async { probeOne(cfIpv4Endpoint) }
        val cfIpv6 = async { probeOne(cfIpv6Endpoint) }
        PublicProbeBatch(
            ipv4 = ipv4.await(),
            ipv6 = ipv6.await(),
            cloudflareIpv4 = cfIpv4.await(),
            cloudflareIpv6 = cfIpv6.await(),
        )
    }

    suspend fun probe(family: AddressFamily): FamilyProbeBatch = coroutineScope {
        val generalEndpoint = endpoints.first { it.family == family && it.target == ProbeTarget.General }
        val cfEndpoint = endpoints.first { it.family == family && it.target == ProbeTarget.Cloudflare }
        val general = async { probeOne(generalEndpoint) }
        val cf = async { probeOne(cfEndpoint) }
        FamilyProbeBatch(
            general = general.await(),
            cloudflare = cf.await(),
        )
    }

    private suspend fun probeOne(endpoint: PublicProbeEndpoint): PublicProbeAttempt {
        return try {
            withTimeout(PublicProbeOverallTimeoutMillis.milliseconds) {
                withContext(Dispatchers.IO) { executeRequest(endpoint) }
            }
        } catch (_: TimeoutCancellationException) {
            PublicProbeAttempt.Failure(PublicProbeError.Timeout, "")
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            PublicProbeAttempt.Failure(
                error = PublicProbeError.Network,
                message = error.message?.take(160).orEmpty(),
            )
        }
    }

    private fun executeRequest(endpoint: PublicProbeEndpoint): PublicProbeAttempt {
        val startedAt = SystemClock.elapsedRealtime()
        val connection = try {
            (URI(endpoint.url).toURL().openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = PublicProbeSocketTimeoutMillis
                readTimeout = PublicProbeSocketTimeoutMillis
                instanceFollowRedirects = true
                useCaches = false
                setRequestProperty("Accept", "application/json, text/plain")
                setRequestProperty("User-Agent", UserAgent)
            }
        } catch (error: Exception) {
            return PublicProbeAttempt.Failure(
                error = PublicProbeError.Network,
                message = error.message?.take(160).orEmpty(),
            )
        }
        return try {
            val status = connection.responseCode
            if (status !in 200..299) {
                return PublicProbeAttempt.Failure(PublicProbeError.Network, "HTTP $status")
            }
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                reader.readLimited(PublicProbeMaxResponseChars)
            }
            when (val outcome = parsePublicProbeOutcome(body, endpoint.family, endpoint.target)) {
                is PublicProbeParseOutcome.Success -> {
                    val parsed = outcome.parsed
                    PublicProbeAttempt.Success(
                        address = parsed.address,
                        durationMillis = SystemClock.elapsedRealtime() - startedAt,
                        country = parsed.country,
                        countryCode = parsed.countryCode,
                        region = parsed.region,
                        city = parsed.city,
                        isp = parsed.isp,
                        asn = parsed.asn,
                        colo = parsed.colo,
                        warp = parsed.warp,
                    )
                }

                PublicProbeParseOutcome.FamilyUnavailable -> {
                    PublicProbeAttempt.Failure(PublicProbeError.Unavailable, "")
                }

                PublicProbeParseOutcome.Invalid -> {
                    PublicProbeAttempt.Failure(PublicProbeError.InvalidResponse, "")
                }
            }
        } catch (_: SocketTimeoutException) {
            PublicProbeAttempt.Failure(PublicProbeError.Timeout, "")
        } catch (error: IOException) {
            PublicProbeAttempt.Failure(
                error = PublicProbeError.Network,
                message = error.message?.take(160).orEmpty(),
            )
        } finally {
            connection.disconnect()
        }
    }
}

private fun java.io.Reader.readLimited(maxChars: Int): String {
    val result = StringBuilder(maxChars.coerceAtMost(256))
    val buffer = CharArray(256)
    while (result.length <= maxChars) {
        val count = read(buffer, 0, minOf(buffer.size, maxChars + 1 - result.length))
        if (count < 0) break
        result.appendRange(buffer, 0, count)
    }
    if (result.length > maxChars) error("Response too large")
    return result.toString()
}

private const val UserAgent = "AsteriskNET/1.0.0"
private const val PublicProbeSocketTimeoutMillis = 15_000
private const val PublicProbeOverallTimeoutMillis = 15_000L
private const val PublicProbeMaxResponseChars = 8_192
