package com.rarestardev.logrelay.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver

/**
 * Privacy classification applied to Jetpack Compose UI nodes via [Modifier.logRelayMask] and
 * [Modifier.logRelayUnmask].
 */
enum class LogRelayPrivacyMode {
    /** Inherits privacy behavior from the surrounding container or default SDK policy. */
    INHERIT,

    /** Marks the node as containing sensitive user input (e.g., OTP, password, payment card). */
    MASKED,

    /** Explicitly marks the node as safe to observe inside an otherwise masked subtree. */
    UNMASKED,
}

/**
 * Compose semantics key storing a node's [LogRelayPrivacyMode].
 */
val LogRelayPrivacyModeKey: SemanticsPropertyKey<LogRelayPrivacyMode> =
    SemanticsPropertyKey(name = "LogRelayPrivacyMode")

/**
 * Compose semantics key storing a human-readable observability tag for UI breadcrumbs and diagnostics.
 */
val LogRelayTagKey: SemanticsPropertyKey<String> =
    SemanticsPropertyKey(name = "LogRelayTag")

/**
 * Semantics receiver property exposing [LogRelayPrivacyModeKey] inside a {@code Modifier.semantics} block.
 */
var SemanticsPropertyReceiver.logRelayPrivacyMode: LogRelayPrivacyMode by LogRelayPrivacyModeKey

/**
 * Semantics receiver property exposing [LogRelayTagKey] inside a {@code Modifier.semantics} block.
 */
var SemanticsPropertyReceiver.logRelayTag: String by LogRelayTagKey

/**
 * [androidx.compose.runtime.CompositionLocal] holding the active [LogRelayPrivacyMode] for a subtree.
 */
val LocalLogRelayPrivacyMode = compositionLocalOf { LogRelayPrivacyMode.INHERIT }

/**
 * Provides an explicit [LogRelayPrivacyMode] to all descendant composables in [content].
 */
@Composable
fun LogRelayPrivacyScope(
    mode: LogRelayPrivacyMode,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalLogRelayPrivacyMode provides mode, content = content)
}
