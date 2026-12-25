// Copyright 2026, AsteriskNET contributors
// SPDX-License-Identifier: GPL-3.0

package features.network

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.R
import kotlinx.coroutines.launch
import ui.components.NetworkSectionCard
import ui.components.NetworkStatusScaffold
import ui.components.NetworkValueRow
import ui.components.PageContentModifier
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
internal fun NetworkStatusScreen() {
    val context = LocalContext.current.applicationContext
    val controller = remember { NetworkStatusController(context) }
    val state by controller.state.collectAsState()
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val clipboard = remember(context) { context.getSystemService(ClipboardManager::class.java) }
    val copiedMessage = stringResource(R.string.network_copied)
    val clearedMessage = stringResource(R.string.network_history_cleared)
    var showClearDialog by remember { mutableStateOf(false) }
    var historyExpanded by rememberSaveable { mutableStateOf(false) }

    DisposableEffect(controller) {
        controller.start()
        onDispose { controller.close() }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        controller.refreshIfStale()
    }

    fun copy(label: String, value: String) {
        if (value.isBlank()) return
        clipboard?.setPrimaryClip(ClipData.newPlainText(label, value))
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(copiedMessage, duration = SnackbarDuration.Short)
        }
    }

    NetworkStatusScaffold(
        refreshing = state.publicProbe.refreshing,
        onRefresh = controller::refreshAll,
        snackbarHostState = snackbarHostState,
    ) { outerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = outerPadding.calculateTopPadding() + 8.dp,
                bottom = outerPadding.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item("public") {
                PublicAddressesCard(
                    probe = state.publicProbe,
                    onCopy = ::copy,
                    onRetryFamily = controller::refreshFamily,
                )
            }
            item("local") {
                LocalNetworkCard(local = state.local, onCopy = ::copy)
            }
            item("history") {
                HistoryCard(
                    entries = state.history,
                    loaded = state.historyLoaded,
                    expanded = historyExpanded,
                    onToggleExpanded = { historyExpanded = !historyExpanded },
                    onCopy = ::copy,
                    onClear = { showClearDialog = true },
                )
            }
            item("privacy") {
                PrivacyCard()
            }
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text(stringResource(R.string.network_history_clear_title)) },
            text = { Text(stringResource(R.string.network_history_clear_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearDialog = false
                        controller.clearHistory()
                        scope.launch {
                            snackbarHostState.currentSnackbarData?.dismiss()
                            snackbarHostState.showSnackbar(clearedMessage, duration = SnackbarDuration.Short)
                        }
                    },
                ) {
                    Text(stringResource(R.string.network_history_clear))
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}

@Composable
private fun PublicAddressesCard(
    probe: PublicNetworkProbeState,
    onCopy: (String, String) -> Unit,
    onRetryFamily: (AddressFamily) -> Unit,
) {
    NetworkSectionCard(
        title = stringResource(R.string.network_public),
        modifier = PageContentModifier,
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val sideBySide = maxWidth >= 620.dp * LocalDensity.current.fontScale
            if (sideBySide) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AddressFamily.entries.forEach { family ->
                        PublicAddressFamilyCard(
                            family = family,
                            general = probe.result(family, ProbeTarget.General),
                            cloudflare = probe.result(family, ProbeTarget.Cloudflare),
                            refreshing = family in probe.refreshingFamilies,
                            onRetry = { onRetryFamily(family) },
                            onCopy = onCopy,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AddressFamily.entries.forEach { family ->
                        PublicAddressFamilyCard(
                            family = family,
                            general = probe.result(family, ProbeTarget.General),
                            cloudflare = probe.result(family, ProbeTarget.Cloudflare),
                            refreshing = family in probe.refreshingFamilies,
                            onRetry = { onRetryFamily(family) },
                            onCopy = onCopy,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PublicAddressFamilyCard(
    family: AddressFamily,
    general: PublicAddressProbeResult,
    cloudflare: PublicAddressProbeResult,
    refreshing: Boolean,
    onRetry: () -> Unit,
    onCopy: (String, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val familyLabel = familyLabel(family)
    val retryable = general.hasRetryableError || cloudflare.hasRetryableError
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = MaterialTheme.shapes.large,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 28.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = familyLabel,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                when {
                    refreshing -> Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    }

                    retryable -> TextButton(onClick = onRetry) {
                        Text(stringResource(R.string.network_retry))
                    }
                }
            }

            PublicAddressSection(
                title = stringResource(R.string.network_probe_general),
                result = general,
                family = family,
                onCopy = { onCopy(familyLabel, it) },
            )
            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                modifier = Modifier.padding(vertical = 2.dp),
            )
            PublicAddressSection(
                title = stringResource(R.string.network_probe_cloudflare),
                result = cloudflare,
                family = family,
                onCopy = { onCopy(familyLabel, it) },
            )
        }
    }
}

@Composable
private fun PublicAddressSection(
    title: String,
    result: PublicAddressProbeResult,
    family: AddressFamily,
    onCopy: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ProbeSectionTitle(title)
        PublicAddressValues(result, family, onCopy)
    }
}

@Composable
private fun ProbeSectionTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun PublicAddressValues(
    result: PublicAddressProbeResult,
    family: AddressFamily,
    onCopy: (String) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (result.error == PublicProbeError.Unavailable || result.address.isBlank()) {
            val unavailable = if (family == AddressFamily.Ipv6) {
                R.string.network_probe_unallocated_ipv6
            } else {
                R.string.network_probe_unallocated_ipv4
            }
            Text(
                text = if (result.error == PublicProbeError.Unavailable) stringResource(unavailable) else "—",
                style = typography.bodyMedium,
                color = scheme.onSurfaceVariant,
            )
        } else {
            CopyableProbeText(
                value = result.address,
                style = typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold, color = scheme.onSurface),
                onCopy = onCopy,
            )
        }

        val location = result.locationSummary(formatCloudflareColo(result.colo)).ifBlank { result.countryCode }
        val flag = countryCodeToEmoji(result.countryCode)
        CopyableProbeText(
            value = location,
            style = typography.bodyMedium.copy(color = scheme.primary),
            onCopy = onCopy,
            label = listOf(flag, location).filter(String::isNotBlank).joinToString(" "),
        )

        val detailStyle = typography.bodyMedium.copy(color = scheme.onSurfaceVariant)
        CopyableProbeText(value = result.asn, style = detailStyle, onCopy = onCopy)
        CopyableProbeText(value = result.isp, style = detailStyle, onCopy = onCopy)
        if (result.warp.equals("on", ignoreCase = true)) {
            Text("WARP", style = detailStyle)
        }
        result.durationMillis?.let { duration ->
            Text(
                text = stringResource(R.string.network_request_duration, duration),
                style = typography.bodySmall,
                color = scheme.onSurfaceVariant,
            )
        }
        val error = result.error
        if (error != null && error != PublicProbeError.Unavailable) {
            Text(
                text = result.errorMessage.ifBlank { publicProbeErrorLabel(error) },
                style = typography.bodySmall,
                color = scheme.error,
            )
        }
    }
}

@Composable
private fun CopyableProbeText(
    value: String,
    style: TextStyle,
    onCopy: (String) -> Unit,
    label: String = value,
) {
    if (value.isBlank()) return
    Text(
        text = label,
        modifier = Modifier.clickable(
            onClickLabel = stringResource(R.string.network_copy_value),
            onClick = { onCopy(value) },
        ),
        style = style,
    )
}

@Composable
private fun LocalNetworkCard(
    local: LocalNetworkSnapshot,
    onCopy: (String, String) -> Unit,
) {
    NetworkSectionCard(
        title = stringResource(R.string.network_local),
        modifier = PageContentModifier,
    ) {
        CopyableRows(
            label = stringResource(R.string.network_local_ipv4),
            values = local.ipv4Addresses,
            onCopy = onCopy,
        )
        CopyableRows(
            label = stringResource(R.string.network_local_ipv6),
            values = local.ipv6Addresses,
            onCopy = onCopy,
        )
        CopyableRows(
            label = stringResource(R.string.network_gateway),
            values = local.gateways,
            onCopy = onCopy,
        )
        CopyableRows(
            label = stringResource(R.string.network_dns),
            values = local.dnsServers,
            onCopy = onCopy,
        )
        CopyableRows(
            label = stringResource(R.string.network_interface),
            values = listOfNotNull(local.interfaceName.takeIf { it.isNotBlank() }),
            onCopy = onCopy,
        )
    }
}

@Composable
private fun CopyableRows(
    label: String,
    values: List<String>,
    onCopy: (String, String) -> Unit,
) {
    if (values.isEmpty()) {
        NetworkValueRow(
            label = label,
            value = "—",
            verticalAlignment = Alignment.CenterVertically,
            trailing = { Spacer(Modifier.size(48.dp)) },
        )
    } else {
        values.forEach { value ->
            NetworkValueRow(
                label = label,
                value = value,
                verticalAlignment = Alignment.CenterVertically,
                trailing = {
                    IconButton(onClick = { onCopy(label, value) }) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = stringResource(R.string.network_copy_value),
                        )
                    }
                },
            )
        }
    }
}

@Composable
private fun HistoryCard(
    entries: List<ProbeHistoryEntry>,
    loaded: Boolean,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onCopy: (String, String) -> Unit,
    onClear: () -> Unit,
) {
    NetworkSectionCard(
        title = stringResource(R.string.network_history),
        modifier = PageContentModifier,
        headerContent = {
            TextButton(onClick = onClear, enabled = entries.isNotEmpty()) {
                Text(stringResource(R.string.network_history_clear))
            }
            IconButton(onClick = onToggleExpanded) {
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = stringResource(
                        if (expanded) R.string.network_history_collapse else R.string.network_history_expand,
                    ),
                )
            }
        },
    ) {
        if (expanded) {
            when {
                !loaded -> Unit

                entries.isEmpty() -> Text(
                    text = stringResource(R.string.network_history_empty),
                    modifier = Modifier.padding(vertical = 8.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                else -> {
                    Text(
                        text = stringResource(R.string.network_history_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    entries.forEachIndexed { index, entry ->
                        if (index > 0) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                            )
                        }
                        HistoryRow(entry = entry, onCopy = onCopy)
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryRow(
    entry: ProbeHistoryEntry,
    onCopy: (String, String) -> Unit,
) {
    val familyLabel = historyFamilyLabel(entry.family)
    val location = historyLocation(entry)
    val flag = countryCodeToEmoji(entry.countryCode)
    val locationLine = listOf(flag, location).filter(String::isNotBlank).joinToString(" ")
    val detailLine = listOf(
        historySourceLabel(entry.source),
        formatHistoryTime(entry.observedAtMillis),
    ).joinToString(" · ")
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            FamilyPill(familyLabel)
            Spacer(Modifier.width(8.dp))
            Text(
                text = entry.address,
                modifier = Modifier.weight(1f).clickable(
                    onClickLabel = stringResource(R.string.network_copy_value),
                    onClick = { onCopy(familyLabel, entry.address) },
                ),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (locationLine.isNotBlank()) {
            Text(
                text = locationLine,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Text(
            text = detailLine,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun FamilyPill(label: String) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shape = CircleShape,
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

@Composable
private fun PrivacyCard() {
    NetworkSectionCard(
        title = stringResource(R.string.network_privacy),
        modifier = PageContentModifier,
    ) {
        Text(
            text = stringResource(
                R.string.network_privacy_body,
                DefaultPublicProbeEndpoints.joinToString { it.host },
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun historyLocation(entry: ProbeHistoryEntry): String {
    val parts = mutableListOf<String>()
    if (entry.country.isNotBlank()) parts += entry.country
    val regionAndCity = listOf(entry.region, entry.city)
        .filter { it.isNotBlank() && !it.equals(entry.country, ignoreCase = true) }
        .distinct()
        .joinToString(" ")
    if (regionAndCity.isNotBlank()) parts += regionAndCity
    if (entry.colo.isNotBlank()) parts += formatCloudflareColo(entry.colo)
    return parts.joinToString(" · ")
}

@Composable
private fun historyFamilyLabel(family: String): String = stringResource(
    if (family == AddressFamily.Ipv6.name) R.string.network_ipv6 else R.string.network_ipv4,
)

@Composable
private fun familyLabel(family: AddressFamily): String = stringResource(
    if (family == AddressFamily.Ipv6) R.string.network_ipv6 else R.string.network_ipv4,
)

@Composable
private fun historySourceLabel(source: String): String = stringResource(
    if (source == ProbeTarget.Cloudflare.name) {
        R.string.network_history_source_cloudflare
    } else {
        R.string.network_history_source_general
    },
)

@Composable
private fun publicProbeErrorLabel(error: PublicProbeError): String = stringResource(
    when (error) {
        PublicProbeError.Timeout -> R.string.network_error_timeout
        PublicProbeError.Network -> R.string.network_error_request
        PublicProbeError.InvalidResponse -> R.string.network_error_response
        PublicProbeError.Unavailable -> R.string.network_error_unavailable
    },
)

@Composable
internal fun formatCloudflareColo(colo: String): String {
    val code = colo.trim().uppercase(Locale.ROOT)
    if (code.isEmpty()) return ""
    val cityResource = when (code) {
        "AMS" -> R.string.network_colo_ams
        "CDG" -> R.string.network_colo_cdg
        "DFW" -> R.string.network_colo_dfw
        "EWR" -> R.string.network_colo_ewr
        "FRA" -> R.string.network_colo_fra
        "HKG" -> R.string.network_colo_hkg
        "IAD" -> R.string.network_colo_iad
        "ICN" -> R.string.network_colo_icn
        "KHH" -> R.string.network_colo_khh
        "KIX" -> R.string.network_colo_kix
        "LAX" -> R.string.network_colo_lax
        "LHR" -> R.string.network_colo_lhr
        "MEL" -> R.string.network_colo_mel
        "NRT" -> R.string.network_colo_nrt
        "ORD" -> R.string.network_colo_ord
        "SEA" -> R.string.network_colo_sea
        "SFO" -> R.string.network_colo_sfo
        "SIN" -> R.string.network_colo_sin
        "SJC" -> R.string.network_colo_sjc
        "SYD" -> R.string.network_colo_syd
        "TPE" -> R.string.network_colo_tpe
        else -> null
    }
    return if (cityResource != null) {
        stringResource(R.string.network_colo_named, stringResource(cityResource), code)
    } else {
        stringResource(R.string.network_colo_unknown, code)
    }
}

private val HistoryTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

private fun formatHistoryTime(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(HistoryTimeFormatter)

private val PublicAddressProbeResult.hasRetryableError: Boolean
    get() = error != null && error != PublicProbeError.Unavailable
