package com.phonepe.appandroid.lens.core.auth

import android.content.Context
import com.phonepe.appandroid.lens.core.logging.LensLogger as Log
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

/**
 * Represents an active browser/client session connected to LENS over the network.
 *
 * [lastSeenTime] is informational only (shown in the connected-clients list); it never extends the session.
 */
internal data class LensClientSession(
    val token: String,
    val remoteIp: String,
    val userAgent: String,
    val loginTime: Long,
    @Volatile var lastSeenTime: Long = loginTime
)

/** Where the salted PIN hash is persisted. */
internal interface LensPinStore {
    fun read(): String?
    fun write(hash: String?)
}

internal class SharedPreferencesPinStore(context: Context) : LensPinStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun read(): String? = prefs.getString(KEY_PIN_HASH, null)

    override fun write(hash: String?) {
        prefs.edit().apply { if (hash == null) remove(KEY_PIN_HASH) else putString(KEY_PIN_HASH, hash) }.apply()
    }

    private companion object {
        const val PREFS_NAME = "lens_preferences"
        const val KEY_PIN_HASH = "lens_auth_pin_hash"
    }
}

/**
 * Authentication state for LENS. One instance is owned by the Lens runtime; collaborators are injected so
 * the behaviour can be tested with a fake clock, token generator and PIN store.
 *
 * Security model:
 *  - The owner sets a 4–16 digit PIN, stored as a salted adaptive hash.
 *  - Wi-Fi visitors enter the PIN on the login page and receive a random session token (cookie).
 *  - Sessions have an absolute lifetime of [SESSION_MAX_AGE_MS] from login. Activity does not extend them,
 *    matching the cookie's Max-Age.
 *  - Brute-force protection: [MAX_FAILED_ATTEMPTS] wrong PINs from one client IP lock that IP out for
 *    [LOCKOUT_DURATION_MS].
 *  - The owner can see all connected clients and revoke any or all sessions.
 */
internal class LensAuthManager(
    private val pinStore: LensPinStore,
    private val clock: () -> Long = System::currentTimeMillis,
    private val newToken: () -> String = ::secureRandomToken
) {

    private val activeSessions = ConcurrentHashMap<String, LensClientSession>()
    private data class AttemptState(var failures: Int = 0, var lockoutUntil: Long = 0L)

    private val attemptsByClient = ConcurrentHashMap<String, AttemptState>()

    /** Called from Lens start-up to drop sessions and lockouts from a previous run. */
    fun reset() {
        revokeAllSessions()
        attemptsByClient.clear()
        Log.d(TAG, "Initialized — pinSet=${isPinSet()}")
    }

    // ─── PIN management ─────────────────────────────────────────────────────────

    fun isPinSet(): Boolean = pinStore.read() != null

    /** @return false if [pin] is not 4–16 digits. */
    fun setPin(pin: String): Boolean {
        if (!isValidPinFormat(pin)) return false
        pinStore.write(PinHasher.create(pin))
        Log.d(TAG, "PIN configured — Wi-Fi auth enabled")
        return true
    }

    /** @return false if [currentPin] is wrong or [newPin] is not 4–16 digits. */
    fun changePin(currentPin: String, newPin: String): Boolean {
        if (!verifyPin(currentPin)) return false
        return setPin(newPin)
    }

    /** Remove the PIN, disable authentication and revoke all active sessions. */
    fun removePin() {
        pinStore.write(null)
        revokeAllSessions()
        Log.d(TAG, "PIN removed — auth disabled, all sessions revoked")
    }

    fun verifyPin(pin: String): Boolean {
        val stored = pinStore.read() ?: return false
        val verified = if (PinHasher.isCurrentFormat(stored)) {
            PinHasher.verify(pin, stored)
        } else {
            MessageDigest.isEqual(hashLegacyPin(pin).toByteArray(), stored.toByteArray())
        }
        if (verified && !PinHasher.isCurrentFormat(stored)) {
            pinStore.write(PinHasher.create(pin))
        }
        return verified
    }

    // ─── Brute-force protection ──────────────────────────────────────────────────
    // Keyed by client IP: unlike headers such as User-Agent, the client cannot change it per request.

    fun isLockedOut(clientId: String): Boolean =
        clock() < (attemptsByClient[clientId]?.lockoutUntil ?: 0L)

    fun getLockoutRemainingSeconds(clientId: String): Long =
        maxOf(0L, ((attemptsByClient[clientId]?.lockoutUntil ?: 0L) - clock()) / 1000)

    fun recordFailedAttempt(clientId: String) {
        val lockedOut = synchronized(attemptsByClient) {
            val next = attemptsByClient[clientId] ?: AttemptState()
            next.failures++
            if (next.failures >= MAX_FAILED_ATTEMPTS) {
                next.lockoutUntil = clock() + LOCKOUT_DURATION_MS
                next.failures = 0
            }
            attemptsByClient[clientId] = next
            next.lockoutUntil > clock()
        }
        Log.w(TAG, "Failed PIN attempt from $clientId")
        if (lockedOut) Log.w(TAG, "Client locked out for ${LOCKOUT_DURATION_MS / 1000}s")
    }

    // ─── Session management ──────────────────────────────────────────────────────

    /** @return the opaque session token to store in the browser cookie. */
    fun createSession(remoteIp: String, userAgent: String): String {
        cleanExpiredSessions()
        val token = newToken()
        activeSessions[token] = LensClientSession(
            token = token,
            remoteIp = remoteIp,
            userAgent = userAgent,
            loginTime = clock()
        )
        attemptsByClient.remove(remoteIp)
        Log.d(TAG, "New session for $remoteIp — ${activeSessions.size} active session(s)")
        return token
    }

    /** @return the session if [token] is known and younger than [SESSION_MAX_AGE_MS], null otherwise. */
    fun validateSession(token: String): LensClientSession? {
        val session = activeSessions[token] ?: return null
        val now = clock()
        if (isExpired(session, now)) {
            activeSessions.remove(token)
            return null
        }
        session.lastSeenTime = now
        return session
    }

    fun revokeSession(token: String) {
        activeSessions.remove(token)
        Log.d(TAG, "Session revoked")
    }

    /** Forces everyone to re-authenticate. */
    fun revokeAllSessions() {
        val n = activeSessions.size
        activeSessions.clear()
        Log.d(TAG, "$n session(s) revoked")
    }

    /** All non-expired sessions, newest first. */
    fun getActiveSessions(): List<LensClientSession> {
        cleanExpiredSessions()
        return activeSessions.values.sortedByDescending { it.loginTime }
    }

    // ─── Internal helpers ────────────────────────────────────────────────────────

    private fun isExpired(session: LensClientSession, now: Long) = now - session.loginTime >= SESSION_MAX_AGE_MS

    private fun cleanExpiredSessions() {
        val now = clock()
        val expired = activeSessions.values.filter { isExpired(it, now) }
        expired.forEach { activeSessions.remove(it.token) }
        if (expired.isNotEmpty()) Log.d(TAG, "Pruned ${expired.size} expired session(s)")
    }

    /** Legacy format retained only to migrate PINs created by older releases. */
    private fun hashLegacyPin(pin: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(pin.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val TAG = "🔐 LensAuth"

        /** Absolute session lifetime from login; also used for the cookie's Max-Age. */
        const val SESSION_MAX_AGE_MS = 8L * 60 * 60 * 1000
        const val LOCKOUT_DURATION_MS = 60_000L
        const val MAX_FAILED_ATTEMPTS = 5

        private val PIN_FORMAT = Regex("[0-9]{4,16}")

        /** The PIN rule shared by the app's Set PIN dialog, the login API and the login page. */
        fun isValidPinFormat(pin: String): Boolean = PIN_FORMAT.matches(pin)

        private fun secureRandomToken(): String =
            ByteArray(32).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
    }
}
