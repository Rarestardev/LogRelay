package com.rarestardev.logrelay.privacy

import com.rarestardev.logrelay.model.RecordType
import java.util.Locale
import kotlin.random.Random

/**
 * Controls event volume in production via minimum log level filtering and probabilistic sampling.
 *
 * High-priority diagnostic records — warnings, errors, assertions, crashes, ANRs, API errors,
 * and media player errors — **always bypass sampling** so critical issues are captured at 100%.
 *
 * @param sampleRate Sampling rate in {@code 0.0..1.0} applied to routine logs, custom events,
 * and screen views (default: {@code 1.0}, capturing all events).
 * @param minLogLevel Minimum severity level accepted for standard [RecordType.LOG] records
 * (default: {@code "VERBOSE"}).
 * @param randomProvider Source of uniform random doubles in {@code [0.0, 1.0)} (injectable for deterministic tests).
 */
class EventSampler(
    sampleRate: Double = 1.0,
    minLogLevel: String = "VERBOSE",
    private val randomProvider: () -> Double = { Random.nextDouble() },
) {

    /** Normalized sampling probability clamped to {@code 0.0..1.0}. */
    val normalizedSampleRate: Double = sampleRate.coerceIn(0.0, 1.0)

    /** Normalized minimum log level string. */
    val normalizedMinLogLevel: String = minLogLevel.trim().uppercase(Locale.US)

    private val minLevelRank: Int = levelRank(normalizedMinLogLevel)

    /**
     * Returns {@code true} if a record of the given [recordType] and [level] should be captured.
     */
    fun shouldRecord(recordType: RecordType, level: String): Boolean {
        if (isAlwaysCapturedType(recordType)) return true

        val normalizedLevel = level.trim().uppercase(Locale.US)
        if (isHighPriorityLevel(normalizedLevel)) return true

        if (recordType == RecordType.LOG && levelRank(normalizedLevel) < minLevelRank) {
            return false
        }

        return when {
            normalizedSampleRate <= 0.0 -> false
            normalizedSampleRate >= 1.0 -> true
            else -> randomProvider() < normalizedSampleRate
        }
    }

    private fun isAlwaysCapturedType(recordType: RecordType): Boolean {
        return when (recordType) {
            RecordType.CRASH,
            RecordType.ANR,
            RecordType.API_ERROR,
            RecordType.PLAYER_ERROR,
            -> true
            RecordType.LOG,
            RecordType.EVENT,
            RecordType.SCREEN,
            -> false
        }
    }

    private fun isHighPriorityLevel(normalizedLevel: String): Boolean {
        return levelRank(normalizedLevel) >= RANK_WARNING
    }

    /**
     * Severity ranking helpers for [EventSampler].
     */
    companion object {
        private const val RANK_VERBOSE = 1
        private const val RANK_DEBUG = 2
        private const val RANK_INFO = 3
        private const val RANK_WARNING = 4
        private const val RANK_ERROR = 5
        private const val RANK_ASSERT = 6

        /**
         * Maps a level string to a numeric severity rank.
         */
        fun levelRank(level: String): Int {
            return when (level.trim().uppercase(Locale.US)) {
                "VERBOSE", "V" -> RANK_VERBOSE
                "DEBUG", "D" -> RANK_DEBUG
                "INFO", "I" -> RANK_INFO
                "WARN", "WARNING", "W" -> RANK_WARNING
                "ERROR", "E" -> RANK_ERROR
                "ASSERT", "WTF", "FATAL" -> RANK_ASSERT
                else -> RANK_INFO
            }
        }
    }
}
