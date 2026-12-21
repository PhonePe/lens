package com.phonepe.appandroid.lens.core.runtime

import android.app.Activity
import android.app.Application
import android.content.Context
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import com.phonepe.appandroid.lens.core.api.Lens
import com.phonepe.appandroid.lens.core.api.LensFeatureRegistry
import com.phonepe.appandroid.lens.core.api.LensLifecycle
import com.phonepe.appandroid.lens.core.api.LensOptions
import com.phonepe.appandroid.lens.core.auth.LensAuthManager
import com.phonepe.appandroid.lens.core.auth.SharedPreferencesPinStore
import com.phonepe.appandroid.lens.core.logging.LensLogger as Log
import com.phonepe.appandroid.lens.core.routing.lensServerModule
import com.phonepe.appandroid.lens.feature.BuiltInFeatureCatalog
import com.phonepe.appandroid.lens.feature.BuiltInFeatureIds
import com.phonepe.appandroid.lens.feature.ManagedBuiltInFeature
import com.phonepe.appandroid.lens.feature.vpntraffic.service.VpnTrafficManager
import com.phonepe.appandroid.lens.feature.vpntraffic.store.TrafficStore
import io.ktor.server.cio.CIO
import io.ktor.server.cio.CIOApplicationEngine
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import java.lang.ref.WeakReference
import java.net.Inet4Address
import java.net.NetworkInterface
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

internal const val LENS_CONNECT_TAG = "LensConnect"
private const val BIND_ADDRESS = "0.0.0.0"

internal fun wifiUrl(deviceIp: String, port: Int): String? =
    if (deviceIp.isBlank() || deviceIp == "Unknown" || deviceIp == BIND_ADDRESS) null
    else "http://$deviceIp:$port"

internal fun connectionLogMessage(
    packageName: String,
    computerPort: Int,
    devicePort: Int,
    options: LensOptions,
    deviceIp: String
): String = buildString {
    appendLine("Lens connection instructions for $packageName")
    appendLine("1. Open the Lens activity on the device:")
    appendLine("adb shell am start -a android.intent.action.VIEW -d \"lens://$packageName/connect\"")
    appendLine("2. Forward the device port to your computer:")
    appendLine(LensAdbPort.forwardCommand(computerPort, devicePort))
    val pinNote = if (options.requirePinForAdb) " (PIN required)" else ""
    appendLine("3. Open this URL on your computer$pinNote:")
    append(LensAdbPort.localUrl(computerPort))
    wifiUrl(deviceIp, devicePort)?.let { url ->
        appendLine()
        append("Wi-Fi (PIN required): $url")
    }
}

internal class LensRuntime(
    private val authFactory: (Context) -> LensAuthManager = { LensAuthManager(SharedPreferencesPinStore(it)) }
) : LensLifecycle {

    private val tag = "Lens"
    private val preferencesName = "lens_preferences"
    private val portPreferenceKey = "lens_server_port"
    private val computerPortPreferenceKey = "lens_adb_computer_port"
    private val computerPortDetectedPreferenceKey = "lens_adb_computer_port_detected"

    // The port the server is bound to. It starts from the saved port, but moves to the next free one
    // when that port is busy, so it is written from the server coroutine as well.
    @Volatile
    var port: Int = Lens.DEFAULT_PORT
        private set

    private var server: EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>? = null
    private var appContext: Context? = null
    private var serverScope: CoroutineScope? = null
    private var startJob: Job? = null
    private var options: LensOptions = LensOptions()
    private var vpnEnabled = false
    private val catalog by lazy { BuiltInFeatureCatalog() }
    private val startedFeatures = mutableListOf<ManagedBuiltInFeature>()

    val networkInterceptorManager get() = catalog.interceptor.manager

    /** The options the server was last started with. */
    val currentOptions: LensOptions get() = options

    @Volatile
    private var authManager: LensAuthManager? = null

    /** The auth state shared by the server and the in-app Web Inspector screen. */
    fun auth(context: Context): LensAuthManager = authManager ?: synchronized(this) {
        authManager ?: authFactory(context.applicationContext).also { authManager = it }
    }

    // Activity tracking for screenshots + permission requests
    private var activityLifecycleCallbacks: android.app.Application.ActivityLifecycleCallbacks? = null
    private val currentAppActivity = MutableStateFlow<WeakReference<Activity>?>(null)

    /** Public accessor for the current foreground activity (used by VPN permission flow) */
    fun getCurrentActivity(): Activity? = currentAppActivity.value?.get()

    private fun warnAboutUnknownDisabledIds() {
        LensFeatureRegistry.disabledIds
            .filterNot(LensFeatureRegistry::isRegistered)
            .forEach { id ->
                Log.w(tag, "disableBuiltInFeature(\"$id\") matches no feature; check the id")
            }
    }

    // Observable state
    private val _serverRunning = mutableStateOf(false)
    val serverRunning: State<Boolean> get() = _serverRunning

    private val _deviceIp = mutableStateOf("Unknown")
    val deviceIp: State<String> get() = _deviceIp

    private val _currentPort = mutableStateOf(Lens.DEFAULT_PORT)
    val currentPort: State<Int> get() = _currentPort

    // The saved port Lens tries first. [currentPort] differs from it while a fallback port is in use.
    private val _preferredPort = mutableStateOf(Lens.DEFAULT_PORT)
    val preferredPort: State<Int> get() = _preferredPort

    // Why the server could not start, or null while it is starting or running.
    private val _startFailure = mutableStateOf<String?>(null)
    val startFailure: State<String?> get() = _startFailure

    // The port on the computer side of `adb forward`. Null means "same as the device port".
    private val _computerPort = mutableStateOf<Int?>(null)
    val computerPort: State<Int?> get() = _computerPort

    // True when the computer port came from a real browser connection rather than the user.
    private val _computerPortDetected = mutableStateOf(false)
    val computerPortDetected: State<Boolean> get() = _computerPortDetected

    fun effectiveComputerPort(): Int = _computerPort.value ?: port

    fun loadComputerPort(context: Context) {
        val prefs = context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
        _computerPort.value = prefs.getInt(computerPortPreferenceKey, 0).takeIf(LensAdbPort::isValid)
        _computerPortDetected.value = _computerPort.value != null && prefs.getBoolean(computerPortDetectedPreferenceKey, false)
    }

    /** Saves the computer port the user entered; null goes back to using the device port. */
    fun saveComputerPort(context: Context, computerPort: Int?) {
        storeComputerPort(context, computerPort?.takeIf(LensAdbPort::isValid), detected = false)
    }

    /** Called for each browser request that reached Lens through `adb forward`. */
    fun onAdbBrowserPort(computerPort: Int) {
        if (_computerPort.value == computerPort || (_computerPort.value == null && computerPort == port)) return
        val context = appContext ?: return
        Log.i(tag, "Browser connected through computer port $computerPort")
        storeComputerPort(context, computerPort, detected = true)
    }

    private fun storeComputerPort(context: Context, computerPort: Int?, detected: Boolean) {
        context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE).edit().apply {
            if (computerPort == null) remove(computerPortPreferenceKey) else putInt(computerPortPreferenceKey, computerPort)
            putBoolean(computerPortDetectedPreferenceKey, detected)
        }.apply()
        _computerPort.value = computerPort
        _computerPortDetected.value = detected
    }

    /**
     * Get the saved port from SharedPreferences
     */
    fun getSavedPort(context: Context): Int {
        val prefs = context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
        return prefs.getInt(portPreferenceKey, Lens.DEFAULT_PORT)
    }

    /**
     * Save the port to SharedPreferences
     */
    fun savePort(context: Context, port: Int) {
        val prefs = context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
        prefs.edit().putInt(portPreferenceKey, port).apply()
        this.port = port
        _currentPort.value = port
        _preferredPort.value = port
    }

    /**
     * Start the LENS web inspector server automatically.
     * Call this in Application.onCreate() to enable Lens without opening LensConnectActivity.
     *
     * @param context any context; Lens keeps and uses only its application context
     */
    @Synchronized
    override fun start(context: Context, options: LensOptions) {
        // Lens outlives screens, so it only keeps and passes on the application context.
        val appContext = context.applicationContext ?: context
        // Check if already running
        if (_serverRunning.value) {
            Log.d(tag, "Lens server already running")
            return
        }

        // A bind that is still in flight (app start, then the Web Inspector screen opens) must not be
        // started twice: the second one would hop to the next port and Lens would run on two ports.
        if (startJob?.isActive == true) {
            Log.d(tag, "Lens server is already starting")
            return
        }

        // The saved port is only the preferred one. When it is busy the server moves to the next free port.
        val savedPort = getSavedPort(appContext)
        _preferredPort.value = savedPort
        port = savedPort
        _currentPort.value = savedPort
        _startFailure.value = null
        loadComputerPort(appContext)

        this.options = options

        // If server object exists but not marked as running, try to stop it first
        if (server != null) {
                Log.d(tag, "Cleaning up existing server instance")
            try {
                server?.stop(100, 100)
            } catch (e: Exception) {
                Log.w(tag, "Error stopping existing server: ${e.message}")
            }
            server = null
        }

        this.appContext = appContext

        Log.d(tag, "Starting Lens web inspector")

        if (activityLifecycleCallbacks == null) {
            registerActivityLifecycleCallbacks(appContext)
        }
        if (context is Activity) currentAppActivity.value = WeakReference(context)

        // Register built-in features (generic Android features)
        LensFeatureRegistry.replaceBuiltInFeatures(catalog.features)
        warnAboutUnknownDisabledIds()
        val enabledFeatures = LensFeatureRegistry.builtInFeatures
        val managedFeatures = enabledFeatures.filterIsInstance<ManagedBuiltInFeature>()
        startedFeatures.filterNot { it in managedFeatures }.asReversed().forEach { feature ->
            runCleanup(feature.id, feature::stop)
            startedFeatures.remove(feature)
        }
        managedFeatures.filterNot { it in startedFeatures }.forEach { feature ->
            feature.start(appContext as Application)
            startedFeatures.add(feature)
        }

        vpnEnabled = enabledFeatures.any { it.id == BuiltInFeatureIds.VPN_TRAFFIC }
        if (vpnEnabled) {
            TrafficStore.initialize(appContext)
        }

        // VPN is NOT auto-started here. User enables it manually from
        // the Network Traffic tab in the browser by clicking "Enable Capture".

        val auth = auth(appContext)
        auth.reset()

        // Use exception handler to prevent crashes from BindException
        val exceptionHandler = kotlinx.coroutines.CoroutineExceptionHandler { _, throwable ->
            when (throwable) {
                is java.net.BindException -> Log.e(tag, "Port $port is already in use", throwable)
                else -> Log.e(tag, "Server error: ${throwable.message}", throwable)
            }
            markStartFailed(throwable)
        }

        serverScope?.cancel()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        serverScope = scope
        startJob = scope.launch(exceptionHandler) {
            try {
                val chosenPort = LensPortFinder.firstAvailable(savedPort, BIND_ADDRESS)
                if (chosenPort == null) {
                    val tried = LensPortFinder.candidates(savedPort)
                    Log.e(tag, "No free port between ${tried.first()} and ${tried.last()}")
                    markStartFailed(
                        "Ports ${tried.first()}–${tried.last()} are all in use. " +
                            "Free one up or choose another port, then tap Retry."
                    )
                    return@launch
                }
                if (chosenPort != savedPort) {
                    Log.w(tag, "Port $savedPort is in use, using port $chosenPort instead")
                }
                port = chosenPort
                _currentPort.value = chosenPort

                Log.d(tag, "Binding to $BIND_ADDRESS:$chosenPort")

                server = embeddedServer(CIO, port = chosenPort, host = BIND_ADDRESS) {
                    lensServerModule(
                        appContext, options, auth, chosenPort,
                        deviceIp = { _deviceIp.value },
                        onAdbBrowserPort = ::onAdbBrowserPort
                    )
                }

                server?.start(wait = false) ?: return@launch

                _deviceIp.value = getDeviceIpAddress()
                _serverRunning.value = true

                val computerPort = effectiveComputerPort()
                Log.i(LENS_CONNECT_TAG, connectionLogMessage(
                    appContext.packageName, computerPort, chosenPort, options, _deviceIp.value
                ))
                scope.launch(Dispatchers.Main) {
                    LensConnectionBanner.show(currentAppActivity.map { it?.get() }, chosenPort)
                }

            } catch (e: java.net.BindException) {
                Log.e(tag, "Port $port is already in use", e)
                markStartFailed(e)
            } catch (e: Exception) {
                Log.e(tag, "Failed to start server on port $port: ${e.message}")
                markStartFailed(e)
            }
        }
    }

    // Bind failures are wrapped by Ktor's engine, so look through the whole cause chain for the real reason.
    private fun markStartFailed(error: Throwable) {
        val addressInUse = generateSequence(error) { it.cause }.any { it is java.net.BindException }
        _startFailure.value = if (addressInUse) {
            "Port $port is already in use. Tap Retry, or choose another port."
        } else {
            "Could not start the server: ${error.message ?: error.javaClass.simpleName}"
        }
        _serverRunning.value = false
        server = null
    }

    private fun markStartFailed(message: String) {
        _startFailure.value = message
        _serverRunning.value = false
        server = null
    }

    /**
     * Stop the LENS server
     */
    @Synchronized
    override fun stop() {
        startJob?.cancel()
        startJob = null

        runCleanup("server") { server?.stop(1000, 2000) }
        server = null
        serverScope?.cancel()
        serverScope = null
        startedFeatures.asReversed().forEach { feature ->
            runCleanup(feature.id, feature::stop)
        }
        startedFeatures.clear()

        runCleanup("activity callbacks", ::unregisterActivityLifecycleCallbacks)
        runCleanup("log capture") {
            com.phonepe.appandroid.lens.feature.logviewer.service.LogCaptureManager.stopCapture()
        }
        if (vpnEnabled) {
            appContext?.let { context ->
                runCleanup("VPN capture") {
                    VpnTrafficManager.stopVpnCapture(context)
                }
            }
        }
        vpnEnabled = false

        authManager?.revokeAllSessions()
        currentAppActivity.value = null
        appContext = null
        _serverRunning.value = false
        Log.d(tag, "Lens server stopped")
    }

    override fun restart(context: Context) {
        val configuredOptions = options
        stop()
        start(context, configuredOptions)
    }

    /**
     * Check if LENS server is running
     */
    fun isRunning(): Boolean = _serverRunning.value

    /**
     * Get the device IP address
     */
    fun getIpAddress(): String = _deviceIp.value

    private fun getDeviceIpAddress(): String {
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            for (iface in interfaces) {
                val addresses = iface.inetAddresses
                for (addr in addresses) {
                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                        return addr.hostAddress ?: "Unknown"
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(tag, "Error getting IP address", e)
        }
        return "Unknown"
    }

    private fun registerActivityLifecycleCallbacks(appContext: Context) {
        try {
            val application = appContext as? android.app.Application ?: return

            activityLifecycleCallbacks = object : android.app.Application.ActivityLifecycleCallbacks {
                override fun onActivityCreated(activity: Activity, savedInstanceState: android.os.Bundle?) {}
                override fun onActivityStarted(activity: Activity) {}
                override fun onActivityResumed(activity: Activity) {
                    currentAppActivity.value = WeakReference(activity)
                }
                override fun onActivityPaused(activity: Activity) {}
                override fun onActivityStopped(activity: Activity) {}
                override fun onActivitySaveInstanceState(activity: Activity, outState: android.os.Bundle) {}
                override fun onActivityDestroyed(activity: Activity) {
                    if (getCurrentActivity() == activity) {
                        currentAppActivity.value = null
                    }
                }
            }

            application.registerActivityLifecycleCallbacks(activityLifecycleCallbacks)
        } catch (e: Exception) {
            Log.e(tag, "Error registering lifecycle callbacks", e)
        }
    }

    private fun unregisterActivityLifecycleCallbacks() {
        try {
            val application = appContext as? android.app.Application ?: return
            activityLifecycleCallbacks?.let {
                application.unregisterActivityLifecycleCallbacks(it)
            }
            activityLifecycleCallbacks = null
        } catch (e: Exception) {
            Log.e(tag, "Error unregistering lifecycle callbacks", e)
        }
    }

    private inline fun runCleanup(component: String, cleanup: () -> Unit) {
        try {
            cleanup()
        } catch (error: Exception) {
            Log.w(tag, "Failed to stop $component: ${error.message}")
        }
    }
}
