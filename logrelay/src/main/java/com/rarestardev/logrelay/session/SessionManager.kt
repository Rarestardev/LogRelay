package com.rarestardev.logrelay.session

import android.content.Context
import com.rarestardev.logrelay.model.UserContext
import com.rarestardev.logrelay.privacy.PiiScrubber
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

/**
 * Persistence abstraction for storing the app-scoped {@code installId} UUID without
 * accessing any restricted hardware identifiers (no IMEI, MAC, Serial, or ANDROID_ID).
 */
interface InstallIdStore {
    /**
     * Returns the previously persisted install identifier, or {@code null} if none exists yet.
     */
    fun getInstallId(): String?

    /**
     * Persists the generated app-scoped install identifier.
     */
    fun saveInstallId(installId: String)
}

/**
 * [InstallIdStore] backed by private application [android.content.SharedPreferences].
 *
 * @param context Any Android context (application context is retained internally).
 */
class SharedPreferencesInstallIdStore(context: Context) : InstallIdStore {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun getInstallId(): String? = prefs.getString(KEY_INSTALL_ID, null)

    override fun saveInstallId(installId: String) {
        prefs.edit().putString(KEY_INSTALL_ID, installId).apply()
    }

    private companion object {
        const val PREFS_NAME = "com.rarestardev.logrelay.session"
        const val KEY_INSTALL_ID = "install_id"
    }
}

/**
 * In-memory [InstallIdStore] useful for unit tests or ephemeral environments.
 */
class InMemoryInstallIdStore(initialId: String? = null) : InstallIdStore {
    @Volatile
    private var storedId: String? = initialId

    override fun getInstallId(): String? = storedId

    override fun saveInstallId(installId: String) {
        storedId = installId
    }
}

/**
 * Manages the per-launch {@code sessionId}, app-scoped {@code installId}, and thread-safe
 * authenticated [UserContext] lifecycle.
 *
 * @param installIdStore Backing store for the persistent app-scoped UUID.
 * @param piiScrubber Redactor applied to user attributes passed to [setUser].
 */
class SessionManager(
    private val installIdStore: InstallIdStore,
    private val piiScrubber: PiiScrubber = PiiScrubber(),
) {
    private val userLock = Any()

    /**
     * Unique UUID v4 generated for this application launch/session.
     */
    @Volatile
    var sessionId: String = UUID.randomUUID().toString()
        private set

    /**
     * Persistent app-scoped UUID v4 generated once per installation (never derived from hardware IDs).
     */
    val installId: String = synchronized(this) {
        installIdStore.getInstallId()?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString().also {
            installIdStore.saveInstallId(it)
        }
    }

    private val _currentUserFlow = MutableStateFlow<UserContext?>(null)

    /**
     * Reactive stream of the currently authenticated user, or {@code null} when logged out.
     */
    val currentUserFlow: StateFlow<UserContext?> = _currentUserFlow.asStateFlow()

    /**
     * Sets or updates the active user context immediately in a thread-safe manner.
     *
     * Sensitive keys inside [attributes] are automatically redacted via [piiScrubber].
     *
     * @param userId Application-level user identifier.
     * @param attributes Optional user metadata attributes.
     */
    fun setUser(userId: String, attributes: Map<String, Any?> = emptyMap()) {
        val scrubbed = piiScrubber.scrubMap(attributes)
        val context = UserContext(userId = userId, attributes = scrubbed)
        synchronized(userLock) {
            _currentUserFlow.value = context
        }
    }

    /**
     * Clears the active user context immediately (e.g., on logout).
     */
    fun clearUser() {
        synchronized(userLock) {
            _currentUserFlow.value = null
        }
    }

    /**
     * Returns the current [UserContext], or {@code null} if no user is set.
     */
    fun getCurrentUser(): UserContext? = _currentUserFlow.value

    /**
     * Generates and activates a fresh per-session UUID v4.
     *
     * @return The newly generated session identifier.
     */
    fun renewSession(): String {
        val next = UUID.randomUUID().toString()
        sessionId = next
        return next
    }
}
