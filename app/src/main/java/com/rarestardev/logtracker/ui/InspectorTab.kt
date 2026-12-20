package com.rarestardev.logtracker.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rarestardev.logrelay.compose.logRelayTrackScreen
import com.rarestardev.logrelay.core.LogTracker
import com.rarestardev.logrelay.database.LogEntity
import com.rarestardev.logrelay.model.Breadcrumb
import com.rarestardev.logtracker.ui.theme.Emerald500
import com.rarestardev.logtracker.ui.theme.Indigo500
import com.rarestardev.logtracker.ui.theme.MonoCodeStyle
import org.json.JSONObject

@Composable
fun InspectorTab(
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val latestJson by LogTracker.latestPayloadJson.collectAsState()
    val breadcrumbs by LogTracker.breadcrumbsFlow.collectAsState()
    val queuedLogs by LogTracker.getAllLogs().collectAsState(initial = emptyList())

    val prettyJson = remember(latestJson) {
        latestJson?.let { raw ->
            runCatching { JSONObject(raw).toString(2) }.getOrDefault(raw)
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .logRelayTrackScreen("inspector"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 1. Live JSON Payload Inspector
        item {
            SectionCard(
                title = "Live JSON Payload Inspector",
                subtitle = "Exact schema v2 JSON queued for upload",
                trailing = {
                    StatusBadge(label = "PII REDACTED", color = Emerald500)
                },
            ) {
                if (prettyJson.isNullOrBlank()) {
                    Text(
                        text = "No payload emitted yet. Trigger a sample API error containing a JWT token and OTP to inspect live redaction.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = {
                            LogTracker.logApiError(
                                endpoint = "https://api.example.com/v2/auth/otp?token=eyJhbGciOiJIUzI1NiJ9.secret&otp=482910",
                                httpMethod = "POST",
                                httpStatus = 401,
                                durationMs = 315L,
                                errorSnippet = "Invalid Authorization: Bearer sk_live_abc123456; otp=482910",
                            )
                            onNotify("Generated PII-scrubbed API error payload")
                        },
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text("Trigger PII Redaction Sample")
                    }
                } else {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Text(
                            text = prettyJson,
                            style = MonoCodeStyle,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .horizontalScroll(rememberScrollState())
                                .padding(12.dp),
                        )
                    }
                }
            }
        }

        // 2. Breadcrumbs Timeline
        item {
            SectionCard(
                title = "Breadcrumbs Timeline (${breadcrumbs.size})",
                subtitle = "In-memory ring buffer attached to WARN / ERROR / CRASH",
                trailing = {
                    if (breadcrumbs.isNotEmpty()) {
                        TextButton(onClick = {
                            LogTracker.clearBreadcrumbs()
                            onNotify("Breadcrumbs cleared")
                        }) {
                            Text("Clear")
                        }
                    }
                },
            ) {
                if (breadcrumbs.isEmpty()) {
                    Text(
                        text = "No breadcrumbs yet. Navigate tabs or trigger actions in the Simulator tab.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        breadcrumbs.asReversed().take(15).forEach { crumb ->
                            BreadcrumbRow(crumb)
                        }
                    }
                }
            }
        }

        // 3. Queued Room Records
        item {
            SectionCard(
                title = "Offline Queue Records (${queuedLogs.size})",
                subtitle = "Most recent persisted records waiting for batch upload",
                trailing = {
                    StatusBadge(label = "ROOM DB", color = Indigo500)
                },
            ) {
                if (queuedLogs.isEmpty()) {
                    Text(
                        text = "Offline queue is empty.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val preview = queuedLogs.take(12)
                        preview.forEachIndexed { idx, entity ->
                            QueuedLogRow(entity)
                            if (idx < preview.lastIndex) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BreadcrumbRow(crumb: Breadcrumb) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StatusBadge(label = crumb.category, color = Indigo500)
                    StatusBadge(label = crumb.level, color = levelColor(crumb.level))
                }
                Text(
                    text = crumb.timestampUtc.substringAfter("T").substringBefore("Z"),
                    style = MonoCodeStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = crumb.message,
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (crumb.data.isNotEmpty()) {
                Text(
                    text = crumb.data.entries.joinToString(" · ") { "${it.key}=${it.value}" },
                    style = MonoCodeStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun QueuedLogRow(entity: LogEntity) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatusBadge(label = entity.level, color = levelColor(entity.level))
                Text(
                    text = "${entity.recordType} · ${entity.tag}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Text(
                text = "${entity.payloadBytes} B · retry=${entity.retryCount}",
                style = MonoCodeStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = entity.message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}