package com.example.network

import com.example.diagnostics.DiagnosticRepository
import com.example.diagnostics.LogSeverity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okio.Timeout
import java.io.IOException
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicInteger

/**
 * Thrown whenever an app-owned network request is blocked or cancelled because
 * the in-app Internet switch is turned OFF.
 */
class AppNetworkBlockedException(
    message: String = "Blocked by in-app Internet OFF policy"
) : IOException(message)

/**
 * App-wide network policy service.
 * Enforces in-app Internet On/Off state across:
 * - All registered OkHttpClient instances (via [policyInterceptor] and [cancelAllInFlight])
 * - All wrapped OkHttp [Call.Factory] instances (including MapLibre's HTTP stack)
 * - MapLibre's connectivity gate ([org.maplibre.android.MapLibre.setConnected])
 * - Optional policy change listeners (e.g. VisibleTileCoordinator, Online Assisted Location)
 *
 * NOTE: Controls app-owned network activity ONLY; it does not change the
 * device's Wi-Fi or cellular connections and does not block Android system
 * location providers.
 */
object AppNetworkPolicy {
    private val _isInternetEnabled = MutableStateFlow(true)
    val isInternetEnabled: StateFlow<Boolean> = _isInternetEnabled.asStateFlow()

    private val _diagnosticsLog = MutableStateFlow<List<String>>(emptyList())
    val diagnosticsLog: StateFlow<List<String>> = _diagnosticsLog.asStateFlow()

    private val clientsLock = Any()
    private val registeredClients = Collections.newSetFromMap(WeakHashMap<OkHttpClient, Boolean>())
    private val activeCalls = Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<Call, Boolean>())
    private val policyListeners = CopyOnWriteArraySet<(Boolean) -> Unit>()
    private val blockedRequestCounter = AtomicInteger(0)

    val blockedRequestCount: Int
        get() = blockedRequestCounter.get()

    /**
     * Shared OkHttp interceptor that fails fast before any network I/O when
     * in-app Internet is OFF.
     */
    val policyInterceptor: Interceptor = Interceptor { chain ->
        if (!isNetworkAllowed()) {
            blockedRequestCounter.incrementAndGet()
            throw AppNetworkBlockedException()
        }
        chain.proceed(chain.request())
    }

    /**
     * Configures an [OkHttpClient.Builder] with [policyInterceptor] and registers
     * the built client so toggling Internet OFF cancels both queued and in-flight calls.
     */
    fun applyPolicy(builder: OkHttpClient.Builder): OkHttpClient {
        if (builder.interceptors().none { it === policyInterceptor }) {
            builder.interceptors().add(0, policyInterceptor)
        }
        val client = builder.build()
        registerClient(client)
        return client
    }

    /**
     * Registers an existing [OkHttpClient] so its dispatcher is cancelled immediately
     * when [setInternetEnabled] switches to `false`.
     */
    fun registerClient(client: OkHttpClient) {
        synchronized(clientsLock) {
            registeredClients.add(client)
        }
    }

    /**
     * Wraps any [Call.Factory] (such as an [OkHttpClient] passed to MapLibre's
     * [org.maplibre.android.module.http.HttpRequestUtil.setOkHttpClient]) so every
     * call is tracked for immediate cancellation and rejected before execution
     * whenever in-app Internet is OFF.
     */
    fun wrapCallFactory(delegate: Call.Factory): Call.Factory {
        if (delegate is OkHttpClient) {
            registerClient(delegate)
        }
        return Call.Factory { request ->
            val rawCall = delegate.newCall(request)
            PolicyEnforcedCall(rawCall)
        }
    }

    fun addPolicyChangeListener(listener: (Boolean) -> Unit) {
        policyListeners.add(listener)
    }

    fun removePolicyChangeListener(listener: (Boolean) -> Unit) {
        policyListeners.remove(listener)
    }

    fun setInternetEnabled(enabled: Boolean) {
        _isInternetEnabled.value = enabled
        val msg = "Network policy toggled to: " + if (enabled) "ONLINE" else "OFFLINE (App Blocked)"
        logDiagnostic(msg)

        if (!enabled) {
            cancelAllInFlight()
        }

        try {
            if (org.maplibre.android.MapLibre.hasInstance()) {
                org.maplibre.android.MapLibre.setConnected(enabled)
            }
        } catch (_: Throwable) {
            // Handled safely before MapLibre singleton is initialized
        }

        policyListeners.forEach { listener ->
            try {
                listener(enabled)
            } catch (_: Throwable) {
            }
        }

        DiagnosticRepository.log(
            severity = if (enabled) LogSeverity.INFO else LogSeverity.WARNING,
            source = "AppNetworkPolicy",
            description = "$msg (MapLibre.setConnected: $enabled)"
        )
    }

    fun cancelAllInFlight(): Int {
        var cancelledCount = 0
        val snapshotCalls = activeCalls.toList()
        for (call in snapshotCalls) {
            try {
                call.cancel()
                cancelledCount++
            } catch (_: Throwable) {
            } finally {
                activeCalls.remove(call)
            }
        }

        val snapshotClients = synchronized(clientsLock) { registeredClients.toList() }
        for (client in snapshotClients) {
            try {
                client.dispatcher.cancelAll()
            } catch (_: Throwable) {
            }
        }
        return cancelledCount
    }

    fun isNetworkAllowed(): Boolean = _isInternetEnabled.value

    fun logDiagnostic(message: String) {
        val timestamp = System.currentTimeMillis()
        val entry = "[$timestamp] $message"
        _diagnosticsLog.value = (_diagnosticsLog.value + entry).takeLast(50)
    }

    internal fun resetForTestingOnly() {
        blockedRequestCounter.set(0)
        cancelAllInFlight()
        _isInternetEnabled.value = true
    }

    private class PolicyEnforcedCall(
        private val delegate: Call
    ) : Call {
        @Volatile
        private var cancelledByPolicy = false

        override fun request(): Request = delegate.request()

        override fun execute(): Response {
            if (!isNetworkAllowed()) {
                blockedRequestCounter.incrementAndGet()
                cancelledByPolicy = true
                delegate.cancel()
                throw AppNetworkBlockedException()
            }
            activeCalls.add(this)
            return try {
                if (!isNetworkAllowed()) {
                    blockedRequestCounter.incrementAndGet()
                    cancelledByPolicy = true
                    delegate.cancel()
                    throw AppNetworkBlockedException()
                }
                delegate.execute()
            } finally {
                activeCalls.remove(this)
            }
        }

        override fun enqueue(responseCallback: Callback) {
            if (!isNetworkAllowed()) {
                blockedRequestCounter.incrementAndGet()
                cancelledByPolicy = true
                delegate.cancel()
                responseCallback.onFailure(this, AppNetworkBlockedException())
                return
            }
            activeCalls.add(this)
            delegate.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    activeCalls.remove(this@PolicyEnforcedCall)
                    responseCallback.onFailure(this@PolicyEnforcedCall, e)
                }

                override fun onResponse(call: Call, response: Response) {
                    activeCalls.remove(this@PolicyEnforcedCall)
                    if (!isNetworkAllowed()) {
                        blockedRequestCounter.incrementAndGet()
                        response.close()
                        responseCallback.onFailure(this@PolicyEnforcedCall, AppNetworkBlockedException())
                        return
                    }
                    responseCallback.onResponse(this@PolicyEnforcedCall, response)
                }
            })
        }

        override fun cancel() {
            cancelledByPolicy = true
            activeCalls.remove(this)
            delegate.cancel()
        }

        override fun isExecuted(): Boolean = delegate.isExecuted()

        override fun isCanceled(): Boolean = cancelledByPolicy || delegate.isCanceled()

        override fun timeout(): Timeout = delegate.timeout()

        override fun clone(): Call = PolicyEnforcedCall(delegate.clone())
    }
}
