package com.rarestardev.logrelay.compose

import androidx.compose.foundation.clickable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.semantics.semantics
import com.rarestardev.logrelay.core.LogTags
import com.rarestardev.logrelay.core.LogTracker

/**
 * Marks a composable as [LogRelayPrivacyMode.MASKED] in the Compose semantics tree.
 *
 * Use on sensitive inputs such as passwords, OTP fields, card numbers, or personal details so
 * observability tools, UI breadcrumb trackers, and future screenshot/view-tree capture never
 * expose sensitive content.
 */
fun Modifier.logRelayMask(): Modifier = this.semantics {
    logRelayPrivacyMode = LogRelayPrivacyMode.MASKED
}

/**
 * Explicitly marks a composable as [LogRelayPrivacyMode.UNMASKED] in the Compose semantics tree.
 *
 * Useful for allowing non-sensitive controls (such as a submit button or public title) inside a
 * masked container to remain observable.
 */
fun Modifier.logRelayUnmask(): Modifier = this.semantics {
    logRelayPrivacyMode = LogRelayPrivacyMode.UNMASKED
}

/**
 * Attaches an observability tag to a composable's semantics node for consistent UI breadcrumbs
 * and diagnostic identification.
 *
 * @param tag Short, stable identifier (e.g., {@code "otp_field"}, {@code "checkout_cta"}).
 */
fun Modifier.logRelayTag(tag: String): Modifier = this.semantics {
    logRelayTag = tag
}

/**
 * Makes a composable clickable while automatically recording a {@code "ui"} breadcrumb and a
 * structured click event via [LogTracker] before invoking [onClick].
 *
 * If the current [LocalLogRelayPrivacyMode] is [LogRelayPrivacyMode.MASKED], telemetry capture is
 * suppressed while [onClick] still executes normally.
 *
 * @param name Stable event/control name (e.g., {@code "checkout_submit"}).
 * @param tag Logical tag attached to the recorded event (default: [LogTags.UI]).
 * @param params Optional structured parameters (automatically PII-scrubbed by [LogTracker]).
 * @param enabled Controls whether clicks are enabled on the underlying [clickable] modifier.
 * @param onClick Callback invoked when the user clicks the composable.
 */
fun Modifier.logRelayTrackClick(
    name: String,
    tag: String = LogTags.UI,
    params: Map<String, Any?> = emptyMap(),
    enabled: Boolean = true,
    onClick: () -> Unit,
): Modifier = composed {
    val privacyMode = LocalLogRelayPrivacyMode.current
    this
        .semantics { logRelayTag = name }
        .clickable(enabled = enabled) {
            if (privacyMode != LogRelayPrivacyMode.MASKED) {
                LogTracker.addBreadcrumb(
                    category = "ui",
                    message = "Clicked $name",
                    level = "INFO",
                    data = mapOf("control" to name, "tag" to tag),
                )
                LogTracker.trackEvent(
                    name = "ui_click_$name",
                    params = LinkedHashMap<String, Any?>(params.size + 2).apply {
                        putAll(params)
                        put("control", name)
                        put("sourceTag", tag)
                    },
                )
            }
            onClick()
        }
}

/**
 * Automatically calls [LogTracker.trackScreen] once whenever [screenName] enters composition.
 *
 * @param screenName Logical screen identifier (e.g., {@code "home"}, {@code "player_tv"}).
 * @param params Optional scrubbed parameters associated with the screen view.
 */
fun Modifier.logRelayTrackScreen(
    screenName: String,
    params: Map<String, Any?> = emptyMap(),
): Modifier = composed {
    LaunchedEffect(screenName) {
        LogTracker.trackScreen(screenName = screenName, params = params)
    }
    this
}

/**
 * Automatically calls [LogTracker.trackEvent] once when this composable enters composition.
 *
 * @param eventName Structured impression event name (e.g., {@code "promo_banner_shown"}).
 * @param params Optional scrubbed parameters associated with the impression.
 */
fun Modifier.logRelayTrackImpression(
    eventName: String,
    params: Map<String, Any?> = emptyMap(),
): Modifier = composed {
    LaunchedEffect(eventName) {
        LogTracker.trackEvent(name = eventName, params = params)
    }
    this
}
