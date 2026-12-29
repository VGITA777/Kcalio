package com.kcalio.app.data.ai

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean

interface NetworkMonitor {
    val isOnline: StateFlow<Boolean>
}

class AndroidNetworkMonitor(
    context: Context,
) : NetworkMonitor, AutoCloseable {

    private val appContext = context.applicationContext
    private val connectivityManager: ConnectivityManager? = try {
        appContext.getSystemService(ConnectivityManager::class.java)
    } catch (_: SecurityException) {
        null
    } catch (_: RuntimeException) {
        null
    }
    private val closed = AtomicBoolean(false)
    private var registeredCallback: ConnectivityManager.NetworkCallback? = null

    private val _isOnline = MutableStateFlow(queryCurrentOnlineState())
    override val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()

    init {
        registerCallback()
    }

    private fun registerCallback() {
        val manager = connectivityManager ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val capabilities = runCatching { manager.getNetworkCapabilities(network) }.getOrNull()
                _isOnline.value = hasValidatedInternet(capabilities)
            }

            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities,
            ) {
                _isOnline.value = hasValidatedInternet(networkCapabilities)
            }

            override fun onLost(network: Network) {
                _isOnline.value = queryCurrentOnlineState()
            }

            override fun onUnavailable() {
                _isOnline.value = false
            }
        }

        try {
            manager.registerDefaultNetworkCallback(callback)
            registeredCallback = callback
            _isOnline.value = queryCurrentOnlineState()
        } catch (_: SecurityException) {
            _isOnline.value = false
        } catch (_: RuntimeException) {
            _isOnline.value = false
        }
    }

    private fun queryCurrentOnlineState(): Boolean {
        val manager = connectivityManager ?: return false
        return try {
            val activeNetwork = manager.activeNetwork ?: return false
            val capabilities = manager.getNetworkCapabilities(activeNetwork)
            hasValidatedInternet(capabilities)
        } catch (_: SecurityException) {
            false
        } catch (_: RuntimeException) {
            false
        }
    }

    private fun hasValidatedInternet(capabilities: NetworkCapabilities?): Boolean {
        if (capabilities == null) return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        val manager = connectivityManager ?: return
        val callback = registeredCallback ?: return
        registeredCallback = null
        try {
            manager.unregisterNetworkCallback(callback)
        } catch (_: Exception) {
            // Already unregistered or system unavailable.
        }
    }
}
