package com.rarestardev.logrelay.serialization

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.rarestardev.logrelay.model.Breadcrumb
import com.rarestardev.logrelay.model.LogEventPayload
import com.rarestardev.logrelay.model.RecordType
import com.rarestardev.logrelay.model.ThrowablePayload
import com.rarestardev.logrelay.model.UserContext
import com.rarestardev.logrelay.privacy.PiiScrubber

/**
 * Serializes [LogEventPayload] instances into canonical LogRelay v2 JSON while enforcing
 * PII redaction and automatic breadcrumb attachment rules.
 *
 * @param piiScrubber Redactor applied to messages, parameters, user attributes, throwables, and breadcrumbs.
 */
class PayloadSerializer(
    private val piiScrubber: PiiScrubber = PiiScrubber(),
) {

    private val compactGson: Gson = GsonBuilder()
        .disableHtmlEscaping()
        .create()

    private val prettyGson: Gson = GsonBuilder()
        .disableHtmlEscaping()
        .setPrettyPrinting()
        .create()

    /**
     * Returns {@code true} if breadcrumbs should be attached for the given [level] and [recordType].
     *
     * Breadcrumbs are attached for {@code WARN}, {@code WARNING}, {@code ERROR}, {@code ASSERT},
     * {@code WTF}, and [RecordType.CRASH] records, and omitted for verbose/debug/info records.
     */
    fun shouldAttachBreadcrumbs(level: String, recordType: RecordType): Boolean {
        if (recordType == RecordType.CRASH || recordType == RecordType.ANR) return true
        return when (level.trim().uppercase()) {
            "WARN", "WARNING", "ERROR", "ASSERT", "WTF", "FATAL" -> true
            else -> false
        }
    }

    /**
     * Applies PII scrubbing and breadcrumb attachment rules to [payload], returning a
     * sanitized copy ready for serialization.
     */
    fun preparePayload(
        payload: LogEventPayload,
        breadcrumbs: List<Breadcrumb> = emptyList(),
    ): LogEventPayload {
        val scrubbedBreadcrumbs = if (shouldAttachBreadcrumbs(payload.level, payload.recordType)) {
            val source = payload.breadcrumbs ?: breadcrumbs
            source.map { crumb ->
                crumb.copy(
                    message = piiScrubber.scrubString(crumb.message),
                    data = piiScrubber.scrubMap(crumb.data),
                )
            }
        } else {
            null
        }

        val scrubbedUser: UserContext? = payload.user?.let { user ->
            user.copy(attributes = piiScrubber.scrubMap(user.attributes))
        }

        val scrubbedThrowable: ThrowablePayload? = payload.throwable?.let { t ->
            t.copy(
                message = t.message?.let { piiScrubber.scrubString(it) },
                stackTrace = piiScrubber.scrubString(t.stackTrace),
            )
        }

        return payload.copy(
            schemaVersion = LogEventPayload.SCHEMA_VERSION,
            message = piiScrubber.scrubString(payload.message),
            params = piiScrubber.scrubMap(payload.params),
            throwable = scrubbedThrowable,
            breadcrumbs = scrubbedBreadcrumbs,
            user = scrubbedUser,
        )
    }

    /**
     * Scrubs and serializes [payload] into compact canonical v2 JSON.
     */
    fun serialize(
        payload: LogEventPayload,
        breadcrumbs: List<Breadcrumb> = emptyList(),
    ): String {
        val prepared = preparePayload(payload, breadcrumbs)
        return compactGson.toJson(prepared)
    }

    /**
     * Scrubs and serializes [payload] into human-readable pretty-printed JSON (ideal for
     * inspectors and sample apps).
     */
    fun serializePretty(
        payload: LogEventPayload,
        breadcrumbs: List<Breadcrumb> = emptyList(),
    ): String {
        val prepared = preparePayload(payload, breadcrumbs)
        return prettyGson.toJson(prepared)
    }

    /**
     * Formats an existing compact JSON string into pretty-printed JSON when possible.
     */
    fun formatPrettyJson(rawJson: String): String {
        return runCatching {
            val parsed = com.google.gson.JsonParser.parseString(rawJson)
            prettyGson.toJson(parsed)
        }.getOrDefault(rawJson)
    }
}