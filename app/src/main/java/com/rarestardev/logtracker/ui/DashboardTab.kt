package com.rarestardev.logtracker.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rarestardev.logrelay.compose.logRelayTrackScreen
import com.rarestardev.logrelay.core.LogTracker
import com.rarestardev.logtracker.ui.theme.Amber500
import com.rarestardev.logtracker.ui.theme.Emerald500
import com.rarestardev.logtracker.ui.theme.Indigo500
import com.rarestardev.logtracker.ui.theme.MonoCodeStyle
import com.rarestardev.logtracker.ui.theme.Rose500
import java.util.Locale

@Composable
fun DashboardTab(
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentUser by LogTracker.currentUserFlow.collectAsState()
    val trackingEnabled by LogTracker.trackingEnabledFlow.collectAsState()
    val queueStats by LogTracker.queueStatsFlow.collectAsState()
    var metadata by remember { mutableStateOf(LogTracker.getDeviceMetadata()) }

    val sessionId = remember { LogTracker.getSessionId() }
    val installId = remember { LogTracker.getInstallId() }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .logRelayTrackScreen("dashboard"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 1. Session & Install Identifiers
        item {
            SectionCard(
                title = "Session & Install Identity",
                subtitle = "Play-compliant UUID v4 identifiers (zero hardware IDs)",
                trailing = {
                    StatusBadge(
                        label = if (trackingEnabled) "ACTIVE" else "PAUSED",
                        color = if (trackingEnabled) Emerald500 else Amber500,
                    )
                },
            ) {
                IdentifierBox(label = "session_id (per-launch)", value = sessionId)
                IdentifierBox(label = "install_id (app-scoped)", value = installId)
            }
        }

        // 2. User Context (Login / Logout Simulation)
        item {
            SectionCard(
                title = "User Context",
                subtitle = "Live user binding with automatic PII scrubbing on attributes",
                trailing = {
                    StatusBadge(
                        label = if (currentUser != null) "SIGNED IN" else "ANONYMOUS",
                        color = if (currentUser != null) Indigo500 else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
            ) {
                if (currentUser != null) {
                    KeyValueRow(label = "user_id", value = currentUser!!.userId, mono = true)
                    currentUser!!.attributes.forEach { (k, v) ->
                        KeyValueRow(label = "attr.$k", value = v?.toString() ?: "null", mono = true)
                    }
                } else {
                    Text(
                        text = "No user attached. Simulate login to bind userId and watch sensitive attributes (phone, token) get redacted.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = {
                            LogTracker.setUser(
                                userId = "usr_84920",
                                attributes = mapOf(
                                    "plan" to "premium_tv",
                                    "region" to "IR",
                                    "phone" to "+989123456789",
                                    "token" to "eyJhbGciOiJIUzI1NiJ9.secretUserToken",
                                ),
                            )
                            LogTracker.trackEvent("user_signed_in", mapOf("method" to "demo_button"))
                            onNotify("User usr_84920 attached (sensitive attributes scrubbed)")
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text("Simulate Login")
                    }
                    OutlinedButton(
                        onClick = {
                            LogTracker.clearUser()
                            LogTracker.trackEvent("user_signed_out")
                            onNotify("User context cleared")
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text("Logout")
                    }
                }
            }
        }

        // 3. Families Policy / Tracking Toggle
        item {
            SectionCard(
                title = "Privacy & Families Policy",
                subtitle = "Disable telemetry instantly for Kids / Families profiles",
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = if (trackingEnabled) "Telemetry Enabled" else "Telemetry Disabled (Kids Safe)",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "LogTracker.setTrackingEnabled(${!trackingEnabled})",
                            style = MonoCodeStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = trackingEnabled,
                        onCheckedChange = { enabled ->
                            LogTracker.setTrackingEnabled(enabled)
                            onNotify(if (enabled) "Telemetry resumed" else "Telemetry paused (Families Policy)")
                        },
                    )
                }
            }
        }

        // 4. Offline Queue Status
        item {
            val usageRatio = if (queueStats.maxQueueBytes > 0L) {
                (queueStats.pendingBytes.toFloat() / queueStats.maxQueueBytes.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
            val usedKb = String.format(Locale.US, "%.1f KB", queueStats.pendingBytes / 1024.0)
            val maxMb = String.format(Locale.US, "%.1f MB", queueStats.maxQueueBytes / (1024.0 * 1024.0))

            SectionCard(
                title = "Offline Disk Queue",
                subtitle = "Room-backed bounded queue with Gzip batching & backoff",
                trailing = {
                    StatusBadge(
                        label = "${queueStats.pendingCount} QUEUED",
                        color = if (queueStats.pendingCount > 0) Indigo500 else Emerald500,
                    )
                },
            ) {
                LinearProgressIndicator(
                    progress = { usageRatio },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp)),
                )
                KeyValueRow(label = "Disk Usage", value = "$usedKb / $maxMb", mono = true)
                KeyValueRow(
                    label = "Last Flush",
                    value = when (queueStats.lastFlushSuccess) {
                        true -> "Success (${queueStats.lastFlushTimestampUtc ?: "just now"})"
                        false -> "Deferred / Offline"
                        null -> "Not flushed yet"
                    },
                )
                KeyValueRow(
                    label = "Dropped (Rate / Cap)",
                    value = "${queueStats.droppedByRateLimit} / ${queueStats.droppedByQueueCap}",
                    mono = true,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            metadata = LogTracker.getDeviceMetadata()
                            onNotify("Live queue & device telemetry refreshed")
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text("Refresh")
                    }
                    OutlinedButton(
                        onClick = {
                            LogTracker.clearAllLogs()
                            onNotify("Offline queue cleared")
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Rose500),
                        border = BorderStroke(1.dp, Rose500.copy(alpha = 0.4f)),
                    ) {
                        Text("Clear Queue")
                    }
                }
            }
        }

        // 5. Device, Display & Network Metadata
        item {
            SectionCard(
                title = "Device, Display & Network",
                subtitle = "Attached automatically to every v2 telemetry record",
                trailing = {
                    val m = metadata
                    StatusBadge(
                        label = (m?.platform ?: "mobile").uppercase(Locale.US),
                        color = Emerald500,
                    )
                },
            ) {
                val m = metadata
                if (m == null) {
                    Text(
                        text = "Device metadata unavailable.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    KeyValueRow(label = "Device", value = "${m.manufacturer} ${m.model} (${m.brand})")
                    KeyValueRow(label = "Android / API", value = "Android ${m.androidVersion} (API ${m.apiLevel})", mono = true)
                    KeyValueRow(label = "ABI", value = m.abi, mono = true)
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    KeyValueRow(label = "Display (px / dp)", value = "${m.screenPx} | ${m.screenDp}", mono = true)
                    KeyValueRow(label = "Density / Orient", value = "${m.densityDpi} dpi · ${m.orientation}", mono = true)
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    KeyValueRow(label = "RAM (Free / Total)", value = "${m.ramFreeMb} MB / ${m.ramTotalMb} MB", mono = true)
                    KeyValueRow(label = "Storage Free", value = "${m.storageFreeMb} MB", mono = true)
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    KeyValueRow(label = "Network / VPN", value = "${m.networkType} · vpn=${m.vpnActive}", mono = true)
                    KeyValueRow(label = "App Version", value = "${m.appVersionName} (${m.appVersionCode}) · ${m.buildFlavor}", mono = true)
                    KeyValueRow(label = "Locale / TZ", value = "${m.locale} · ${m.timezone}", mono = true)
                    KeyValueRow(label = "Foreground", value = m.isForeground.toString(), mono = true)
                }
            }
        }
    }
}

@Composable
private fun IdentifierBox(label: String, value: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = value,
                style = MonoCodeStyle.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}