package com.rarestardev.logrelay.core

/**
 * Standard log tags for consistent categorization and filtering across mobile and Android TV apps.
 */
object LogTags {
    /** UI interactions and view lifecycle events. */
    const val UI = "UI_EVENT"

    /** Network and HTTP API operations. */
    const val NETWORK = "NETWORK_OP"

    /** Local database and persistence operations. */
    const val DATABASE = "DATABASE_OP"

    /** Authentication, login, and session flows. */
    const val AUTH = "AUTH_FLOW"

    /** Application foreground, background, and startup events. */
    const val APP_LIFECYCLE = "APP_LIFECYCLE"

    /** Background WorkManager sync operations. */
    const val WORKER = "BACKGROUND_WORKER"

    /** Product analytics and custom business events. */
    const val ANALYTICS = "ANALYTICS"

    /** Screen navigation transitions. */
    const val SCREEN = "SCREEN_VIEW"

    /** Structured API error reports. */
    const val API = "API_ERROR"

    /** Media and video player diagnostics. */
    const val PLAYER = "PLAYER_ERROR"

    /** Uncaught crash reports. */
    const val CRASH = "UNCAUGHT_CRASH"

    /** Application Not Responding (ANR) watchdog reports. */
    const val ANR = "ANR_WATCHDOG"

    /** Support ticket submissions and manual flushes. */
    const val SUPPORT = "SUPPORT_TICKET"

    /** Internal SDK diagnostic messages. */
    const val INTERNAL = "LOG_TRACKER_INTERNAL"
}
