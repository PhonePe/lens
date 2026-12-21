package com.phonepe.appandroid.lens.core.api

import android.content.Context
import android.content.pm.ApplicationInfo
import androidx.compose.runtime.State
import com.phonepe.appandroid.lens.core.logging.LensLogger
import com.phonepe.appandroid.lens.core.runtime.LensRuntime
import com.phonepe.appandroid.lens.feature.interceptor.NetworkInterceptorManager
import com.phonepe.appandroid.lens.feature.interceptor.NetworkMockInterceptor

object Lens {
    const val DEFAULT_PORT = 8081

    private val runtime = LensRuntime()
    private val controller = LensController(runtime)

    /** The manager shared by the Lens dashboard and application [NetworkMockInterceptor]s. */
    val networkInterceptorManager: NetworkInterceptorManager
        get() = runtime.networkInterceptorManager

    internal val port: Int
        get() = runtime.port

    internal val serverRunning: State<Boolean>
        get() = runtime.serverRunning

    internal val deviceIp: State<String>
        get() = runtime.deviceIp

    internal val currentPort: State<Int>
        get() = runtime.currentPort

    internal val preferredPort: State<Int>
        get() = runtime.preferredPort

    internal val startFailure: State<String?>
        get() = runtime.startFailure

    internal val computerPort: State<Int?>
        get() = runtime.computerPort

    internal val computerPortDetected: State<Boolean>
        get() = runtime.computerPortDetected

    internal val options: LensOptions
        get() = runtime.currentOptions

    @JvmStatic
    fun start(context: Context, options: LensOptions = LensOptions()) = controller.start(context, options)

    @JvmStatic
    fun stop() = controller.stop()

    @JvmStatic
    fun restart(context: Context) = controller.restart(context)

    @JvmStatic
    fun isRunning(): Boolean = runtime.isRunning()

    @JvmStatic
    fun getIpAddress(): String = runtime.getIpAddress()

    internal fun getCurrentActivity() = runtime.getCurrentActivity()

    internal fun auth(context: Context) = runtime.auth(context)

    internal fun getSavedPort(context: Context): Int = runtime.getSavedPort(context)

    internal fun savePort(context: Context, port: Int) = runtime.savePort(context, port)

    internal fun loadComputerPort(context: Context) = runtime.loadComputerPort(context)

    internal fun saveComputerPort(context: Context, computerPort: Int?) = runtime.saveComputerPort(context, computerPort)

    internal fun isDebuggable(applicationFlags: Int): Boolean =
        applicationFlags and ApplicationInfo.FLAG_DEBUGGABLE != 0
}

internal interface LensLifecycle {
    fun start(context: Context, options: LensOptions)
    fun stop()
    fun restart(context: Context)
}

internal class LensController(private val runtime: LensLifecycle) {
    fun start(context: Context, options: LensOptions) {
        if (!Lens.isDebuggable(context.applicationInfo.flags)) {
            runtime.stop()
            LensLogger.w("Lens", "Lens is disabled for non-debuggable applications")
            return
        }
        runtime.start(context, options)
    }

    fun restart(context: Context) {
        if (!Lens.isDebuggable(context.applicationInfo.flags)) {
            runtime.stop()
            return
        }
        runtime.restart(context)
    }

    fun stop() = runtime.stop()
}
