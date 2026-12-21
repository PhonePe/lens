package com.phonepe.appandroid.lens.connect.viewmodel

import android.content.Context
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import com.phonepe.appandroid.lens.core.api.Lens
import com.phonepe.appandroid.lens.core.auth.LensClientSession
import com.phonepe.appandroid.lens.core.runtime.LensAdbPort

/**
 * ViewModel for the Lens connect screen. Server lifecycle is delegated to Lens so the screen
 * cannot create a duplicate server instance.
 */
internal class LensConnectViewModel : ViewModel() {

    // Delegate to Lens singleton for server state
    val serverRunning: State<Boolean> get() = Lens.serverRunning
    val requirePinForAdb: Boolean get() = Lens.options.requirePinForAdb
    val deviceIp: State<String> get() = Lens.deviceIp
    val currentPort: State<Int> get() = Lens.currentPort
    val preferredPort: State<Int> get() = Lens.preferredPort
    val startFailure: State<String?> get() = Lens.startFailure
    val computerPort: State<Int?> get() = Lens.computerPort
    val computerPortDetected: State<Boolean> get() = Lens.computerPortDetected

    // Port editing state. It follows the saved port, not the fallback port Lens may be running on.
    private val _portText = mutableStateOf(Lens.preferredPort.value.toString())
    val portText: State<String> get() = _portText

    // ── Security / Auth state ──────────────────────────────────────────────────

    private val _isPinSet = mutableStateOf(false)
    val isPinSet: State<Boolean> get() = _isPinSet

    private val _connectedClientsCount = mutableIntStateOf(0)
    val connectedClientsCount: State<Int> get() = _connectedClientsCount

    /** Reload auth state from SharedPreferences and in-memory sessions. */
    fun loadAuthState(context: Context) {
        val auth = Lens.auth(context)
        _isPinSet.value = auth.isPinSet()
        _connectedClientsCount.intValue = auth.getActiveSessions().size
    }

    fun activeSessions(context: Context): List<LensClientSession> = Lens.auth(context).getActiveSessions()

    fun revokeSession(context: Context, token: String) {
        Lens.auth(context).revokeSession(token)
        loadAuthState(context)
    }

    /**
     * Set a new PIN. Also enables Wi-Fi authentication automatically.
     * @return false if the PIN is not 4–16 digits.
     */
    fun setPin(context: Context, pin: String): Boolean {
        val ok = Lens.auth(context).setPin(pin)
        if (ok) loadAuthState(context)
        return ok
    }

    /**
     * Change the PIN after verifying the current one.
     * @return false if [currentPin] is wrong or [newPin] is not 4–16 digits.
     */
    fun changePin(context: Context, currentPin: String, newPin: String): Boolean {
        val ok = Lens.auth(context).changePin(currentPin, newPin)
        if (ok) loadAuthState(context)
        return ok
    }

    /** Remove the PIN, disable auth and revoke all active sessions. */
    fun removePin(context: Context) {
        Lens.auth(context).removePin()
        loadAuthState(context)
    }

    /** Revoke all active browser sessions (everyone must re-enter the PIN). */
    fun revokeAllSessions(context: Context) {
        Lens.auth(context).revokeAllSessions()
        loadAuthState(context)
    }

    fun startServer(context: Context) {
        // Delegate to Lens - it handles duplicate start attempts safely.
        // Reuse the options the app started Lens with, so opening this screen never downgrades them.
        Lens.start(context, Lens.options)
        _portText.value = Lens.preferredPort.value.toString()
    }

    /** Try again, for example after the busy ports have been freed. */
    fun retryServer(context: Context) {
        Lens.restart(context)
        _portText.value = Lens.preferredPort.value.toString()
    }

    /**
     * Update the port text field value
     */
    fun updatePortText(text: String) {
        // Only allow digits
        _portText.value = text.filter { it.isDigit() }
    }

    /**
     * Save the port and restart the server on the new port
     */
    fun savePortAndRestart(context: Context) {
        val newPort = _portText.value.toIntOrNull() ?: Lens.DEFAULT_PORT
        if (newPort < 1024 || newPort > 65535) {
            // Invalid port range, reset to the saved port
            _portText.value = Lens.preferredPort.value.toString()
            return
        }

        // Save port to SharedPreferences
        Lens.savePort(context, newPort)

        Lens.restart(context)
    }

    /**
     * Initialize port text from saved preferences
     */
    fun loadSavedPort(context: Context) {
        val savedPort = Lens.getSavedPort(context)
        _portText.value = savedPort.toString()
        Lens.loadComputerPort(context)
    }

    // Empty means "same as the device port".
    private val _computerPortText = mutableStateOf("")
    val computerPortText: State<String> get() = _computerPortText

    fun updateComputerPortText(text: String) {
        _computerPortText.value = text.filter { it.isDigit() }
    }

    /** Opens the computer port editor prefilled with the port the card currently shows. */
    fun startEditingComputerPort() {
        _computerPortText.value = (Lens.computerPort.value ?: Lens.currentPort.value).toString()
    }

    /** Saves the computer port; an empty value goes back to using the device port. */
    fun saveComputerPort(context: Context) {
        val text = _computerPortText.value
        if (text.isEmpty()) {
            Lens.saveComputerPort(context, null)
            return
        }
        val port = text.toIntOrNull() ?: return
        if (!LensAdbPort.isValid(port)) return
        Lens.saveComputerPort(context, port.takeIf { it != Lens.currentPort.value })
    }

    override fun onCleared() {
        super.onCleared()
        // Don't stop the server - it's managed by Lens globally
    }
}
