package com.rarestardev.logtracker.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rarestardev.logrelay.core.LogTracker
import com.rarestardev.logtracker.ui.theme.Amber500
import com.rarestardev.logtracker.ui.theme.Emerald500
import com.rarestardev.logtracker.ui.theme.Indigo500
import com.rarestardev.logtracker.ui.theme.Rose500
import com.rarestardev.logtracker.ui.theme.Sky500

@Composable
fun SimulatorTab(
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showCrashDialog by remember { mutableStateOf(false) }
    var breadcrumbCounter by remember { mutableIntStateOf(1) }
    var flushing by remember { mutableStateOf(false) }

    if (showCrashDialog) {
        AlertDialog(
            onDismissRequest = { showCrashDialog = false },
            title = { Text("Trigger Test Uncaught Crash?") },
            text = {
                Text(
                    "This will intentionally throw an uncaught RuntimeException. " +
                        "LogRelay's CrashHandler will persist the stack trace and current breadcrumbs " +
                        "to disk and enqueue them automatically on the next app launch.",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showCrashDialog = false
                        LogTracker.addBreadcrumb("crash_test", "User confirmed simulated crash", level = "WARN")
                        throw RuntimeException("LogRelay v2 simulated uncaught crash for diagnostics test")
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Rose500),
                ) {
                    Text("Crash Now")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCrashDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Prominent Support Ticket + Immediate Flush
        item {
            SectionCard(
                title = "Support Ticket Diagnostics",
                subtitle = "Attach user context + breadcrumbs and flush queue immediately",
                trailing = {
                    StatusBadge(label = "FLUSH NOW", color = Emerald500)
                },
            ) {
                Button(
                    onClick = {
                        if (flushing) return@Button
                        flushing = true
                        LogTracker.trackEvent(
                            name = "support_ticket_submitted",
                            params = mapOf(
                                "ticketCategory" to "playback_issue",
                                "attachedBreadcrumbs" to LogTracker.getBreadcrumbs().size,
                            ),
                        )
                        LogTracker.flushNow { success ->
                            flushing = false
                            onNotify(
                                if (success) {
                                    "Support ticket flushed to server!"
                                } else {
                                    "Ticket queued offline (demo endpoint unreachable — will retry with backoff)"
                                },
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Emerald500, contentColor = Color.White),
                ) {
                    Text(
                        text = if (flushing) "Flushing Offline Queue..." else "Submit Support Ticket + Flush Now",
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(vertical = 4.dp),
                    )
                }
            }
        }

        // Standard Level Logs (D / I / W / E)
        item {
            SectionCard(
                title = "Structured Level Logs",
                subtitle = "Backward-compatible d/i/w/e APIs emitting v2 JSON payloads",
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LevelButton(label = "D", color = Sky500, modifier = Modifier.weight(1f)) {
                        LogTracker.d("PlaybackCache", "Prefetched 4 HLS segments (4.2 MB)")
                        onNotify("Logged DEBUG record")
                    }
                    LevelButton(label = "I", color = Emerald500, modifier = Modifier.weight(1f)) {
                        LogTracker.i("CatalogSync", "Synced 142 featured titles in 210 ms")
                        onNotify("Logged INFO record")
                    }
                    LevelButton(label = "W", color = Amber500, modifier = Modifier.weight(1f)) {
                        LogTracker.w("NetworkMonitor", "Bitrate dropped from 1080p to 480p on cellular")
                        onNotify("Logged WARN record (+ breadcrumbs attached)")
                    }
                    LevelButton(label = "E", color = Rose500, modifier = Modifier.weight(1f)) {
                        LogTracker.e("DRM", "Widevine license renewal timed out after 8000ms")
                        onNotify("Logged ERROR record (+ breadcrumbs attached)")
                    }
                }
            }
        }

        // Events, Screens & Breadcrumbs
        item {
            SectionCard(
                title = "User Journey & Breadcrumbs",
                subtitle = "Track screens, structured events, and ring-buffer breadcrumbs",
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = {
                            LogTracker.trackEvent(
                                name = "checkout_started",
                                params = mapOf(
                                    "plan" to "annual_vip",
                                    "currency" to "IRR",
                                    "coupon" to "WELCOME20",
                                ),
                            )
                            onNotify("Tracked event: checkout_started")
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text("trackEvent")
                    }
                    Button(
                        onClick = {
                            LogTracker.trackScreen(
                                screenName = "VideoPlayerScreen",
                                params = mapOf("contentId" to "movie_481516", "isTv" to false),
                            )
                            onNotify("Tracked screen: VideoPlayerScreen")
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text("trackScreen")
                    }
                }
                OutlinedButton(
                    onClick = {
                        val step = breadcrumbCounter++
                        LogTracker.addBreadcrumb(
                            category = "ui.click",
                            message = "Tapped quality selector #$step",
                            level = "INFO",
                            data = mapOf("selectedQuality" to "1080p", "step" to step),
                        )
                        onNotify("Added breadcrumb #$step (check Inspector tab)")
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text("Add Breadcrumb (ui.click)")
                }
            }
        }

        // Specialized API & Video Player Error Helpers
        item {
            SectionCard(
                title = "Specialized Error Helpers",
                subtitle = "Structured API & Video Player telemetry with automatic PII scrubbing",
            ) {
                Button(
                    onClick = {
                        LogTracker.logApiError(
                            endpoint = "https://api.example.com/v2/auth/verify?token=eyJhbGciOiJIUzI1NiJ9.secretPayload&otp=482910&phone=+989123456789",
                            httpMethod = "POST",
                            httpStatus = 503,
                            durationMs = 1420L,
                            errorSnippet = "Upstream timeout; Authorization: Bearer sk_live_9876543210; otp=482910",
                            extra = mapOf("retryAttempt" to 2, "sessionSecret" to "top_secret_value"),
                        )
                        onNotify("API Error logged — open Inspector to verify token/OTP redaction")
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Indigo500, contentColor = Color.White),
                ) {
                    Text("Simulate API Error (with Token & OTP PII)")
                }
                OutlinedButton(
                    onClick = {
                        LogTracker.logPlayerError(
                            contentId = "movie_481516",
                            playerErrorCode = "EXO_DECODER_INIT_FAILED",
                            quality = "1080p",
                            streamType = "HLS",
                            positionMs = 184_500L,
                            extra = mapOf("codec" to "video/hevc", "audioTrack" to "fa"),
                        )
                        onNotify("Video Player Error logged (HLS · 1080p · 184.5s)")
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text("Simulate Video Player Error")
                }
            }
        }

        // Exceptions & Crash Reporting
        item {
            SectionCard(
                title = "Exceptions & Crash Reporting",
                subtitle = "Chained UncaughtExceptionHandler persists crashes across restarts",
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            val ex = IllegalStateException("Receipt verification failed for order #9021")
                            LogTracker.e("Billing", "Caught exception during purchase verify", ex)
                            onNotify("Logged caught IllegalStateException (+ stack trace)")
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text("Caught Exception")
                    }
                    Button(
                        onClick = { showCrashDialog = true },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Rose500, contentColor = Color.White),
                    ) {
                        Text("Test Crash")
                    }
                }
            }
        }
    }
}

@Composable
private fun LevelButton(
    label: String,
    color: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.5.dp, color.copy(alpha = 0.65f)),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = color),
        contentPadding = PaddingValues(vertical = 10.dp),
    ) {
        Text(text = label, fontWeight = FontWeight.Bold)
    }
}
