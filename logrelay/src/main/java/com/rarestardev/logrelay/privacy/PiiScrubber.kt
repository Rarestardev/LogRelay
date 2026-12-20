package com.rarestardev.logrelay.privacy

import java.util.Locale

/**
 * Automatic recursive PII and secret redactor designed for Google Play privacy compliance.
 *
 * Redacts sensitive keys (such as {@code token}, {@code authorization}, {@code password},
 * {@code otp}, {@code api_key}, {@code phone}, and any caller-supplied keys), Bearer/Basic
 * credentials embedded in free-form strings, phone numbers, and sensitive URL query parameters.
 *
 * @param customSensitiveKeys Additional key names to redact (matched case-insensitively).
 */
class PiiScrubber(
    customSensitiveKeys: Set<String> = emptySet(),
) {

    private val sensitiveKeys: Set<String> = (DEFAULT_SENSITIVE_KEYS + customSensitiveKeys)
        .map { normalizeKey(it) }
        .filter { it.isNotEmpty() }
        .toSet()

    /**
     * Recursively scrubs all entries of [input], redacting values whose keys match sensitive
     * patterns and sanitizing free-form strings and nested collections.
     */
    fun scrubMap(input: Map<String, Any?>): Map<String, Any?> {
        if (input.isEmpty()) return emptyMap()
        val result = LinkedHashMap<String, Any?>(input.size)
        for ((key, value) in input) {
            result[key] = scrubValue(key, value)
        }
        return result
    }

    /**
     * Scrubs a single value optionally associated with [key].
     */
    fun scrubValue(key: String?, value: Any?): Any? {
        if (key != null && isSensitiveKey(key)) {
            return REDACTED
        }
        return when (value) {
            null -> null
            is String -> scrubString(value)
            is Map<*, *> -> {
                val nested = LinkedHashMap<String, Any?>(value.size)
                for ((k, v) in value) {
                    val keyStr = k?.toString() ?: continue
                    nested[keyStr] = scrubValue(keyStr, v)
                }
                nested
            }
            is List<*> -> value.map { scrubValue(null, it) }
            is Array<*> -> value.map { scrubValue(null, it) }
            is Set<*> -> value.map { scrubValue(null, it) }
            else -> value
        }
    }

    /**
     * Returns {@code true} if [key] matches any built-in or custom sensitive key rule.
     */
    fun isSensitiveKey(key: String): Boolean {
        val normalized = normalizeKey(key)
        if (normalized.isEmpty()) return false
        if (normalized in sensitiveKeys) return true
        return sensitiveKeys.any { sensitive ->
            normalized.contains(sensitive)
        }
    }

    /**
     * Redacts Bearer/Basic credentials, inline secret key-value pairs, and phone numbers
     * from a free-form string.
     */
    fun scrubString(input: String): String {
        if (input.isEmpty()) return input
        var output = input

        // 1. Redact Bearer / Basic authorization tokens
        output = AUTH_SCHEME_REGEX.replace(output) { match ->
            "${match.groupValues[1]} $REDACTED"
        }

        // 2. Redact inline key=value or key: value secret assignments
        output = INLINE_SECRET_REGEX.replace(output) { match ->
            "${match.groupValues[1]}${match.groupValues[2]}$REDACTED"
        }

        // 3. Redact URLs with credentials or sensitive query params embedded in text
        output = URL_IN_TEXT_REGEX.replace(output) { match ->
            scrubUrl(match.value)
        }

        // 4. Redact phone numbers while avoiding ISO dates (YYYY-MM-DD) and UUIDs
        output = PHONE_REGEX.replace(output) { match ->
            val candidate = match.value
            val digitsOnly = candidate.count { it.isDigit() }
            if (digitsOnly in 10..15 && !looksLikeDateOrTimestamp(candidate)) {
                REDACTED
            } else {
                candidate
            }
        }

        return output
    }

    /**
     * Strips credentials and redacts sensitive query parameters from an HTTP/WebSocket [url]
     * while preserving the scheme, host, path, and non-sensitive query parameters.
     */
    fun scrubUrl(url: String): String {
        if (url.isBlank()) return url
        var working = url.trim()

        // Strip userinfo credentials (e.g., https://user:pass@host/path -> https://[REDACTED]@host/path)
        working = URL_USERINFO_REGEX.replace(working) { match ->
            "${match.groupValues[1]}$REDACTED@"
        }

        val fragmentSplit = working.split("#", limit = 2)
        val withoutFragment = fragmentSplit[0]
        val fragment = if (fragmentSplit.size == 2) "#${fragmentSplit[1]}" else ""

        val queryIndex = withoutFragment.indexOf('?')
        if (queryIndex < 0) {
            return working
        }

        val base = withoutFragment.substring(0, queryIndex)
        val query = withoutFragment.substring(queryIndex + 1)
        if (query.isEmpty()) {
            return "$base$fragment"
        }

        val scrubbedParams = query.split("&").joinToString("&") { pair ->
            val eqIndex = pair.indexOf('=')
            if (eqIndex < 0) {
                if (isSensitiveKey(pair)) "$pair=$REDACTED" else pair
            } else {
                val paramKey = pair.substring(0, eqIndex)
                val paramVal = pair.substring(eqIndex + 1)
                if (isSensitiveKey(paramKey)) {
                    "$paramKey=$REDACTED"
                } else {
                    "$paramKey=${scrubString(paramVal)}"
                }
            }
        }

        return "$base?$scrubbedParams$fragment"
    }

    private fun normalizeKey(key: String): String {
        return key.trim()
            .lowercase(Locale.US)
            .replace("-", "_")
            .replace(" ", "_")
    }

    private fun looksLikeDateOrTimestamp(candidate: String): Boolean {
        return ISO_DATE_PREFIX_REGEX.containsMatchIn(candidate)
    }

    /**
     * Constants and default redaction patterns used by [PiiScrubber].
     */
    companion object {
        /** Replacement token substituted for redacted values. */
        const val REDACTED: String = "[REDACTED]"

        /** Default normalized sensitive key names redacted automatically. */
        val DEFAULT_SENSITIVE_KEYS: Set<String> = setOf(
            "token",
            "access_token",
            "refresh_token",
            "id_token",
            "auth_token",
            "authorization",
            "password",
            "passwd",
            "pwd",
            "secret",
            "otp",
            "pin",
            "api_key",
            "apikey",
            "x_api_key",
            "cookie",
            "set_cookie",
            "ssn",
            "credit_card",
            "card_number",
            "cvv",
            "phone",
            "phone_number",
            "mobile",
            "telephone",
        )

        private val AUTH_SCHEME_REGEX = Regex(
            pattern = """\b(Bearer|Basic)\s+[A-Za-z0-9\-._~+/]+=*""",
            option = RegexOption.IGNORE_CASE,
        )

        private val INLINE_SECRET_REGEX = Regex(
            pattern = """\b(token|access_token|refresh_token|authorization|password|passwd|secret|otp|pin|api_key|apikey|cookie)(\s*[:=]\s*)([^\s,;'"&}]+)""",
            option = RegexOption.IGNORE_CASE,
        )

        private val URL_IN_TEXT_REGEX = Regex(
            pattern = """https?://[^\s"'<>]+|wss?://[^\s"'<>]+""",
            option = RegexOption.IGNORE_CASE,
        )

        private val URL_USERINFO_REGEX = Regex(
            pattern = """^([a-zA-Z][a-zA-Z0-9+.-]*://)([^/@\s]+@)""",
        )

        // Matches international (+98912..., +1-555-123-4567), local Iranian (09123456789),
        // and standard 10-digit US-style phone numbers (555-123-4567, (555) 123-4567).
        private val PHONE_REGEX = Regex(
            pattern = """(?<![A-Za-z0-9_-])(?:\+\d{1,3}[\s.-]?(?:\(\d{1,4}\)[\s.-]?)?\d(?:[\s.-]?\d){7,13}|09\d{9}|\(\d{3}\)[\s.-]?\d{3}[\s.-]?\d{4}|\b\d{3}[\s.-]\d{3}[\s.-]\d{4}\b)(?![A-Za-z0-9_-])""",
        )

        private val ISO_DATE_PREFIX_REGEX = Regex("""^\d{4}-\d{2}-\d{2}""")
    }
}
