package com.example.vpn

import com.example.data.preferences.UpstreamDnsServer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class VpnConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED
}

enum class NetworkTransportType {
    WIFI,
    CELLULAR,
    OTHER,
    OFFLINE
}

data class VpnRuntimeStatus(
    val connectionState: VpnConnectionState = VpnConnectionState.DISCONNECTED,
    val networkType: NetworkTransportType = NetworkTransportType.OTHER,
    val activeDnsServer: UpstreamDnsServer = UpstreamDnsServer.CLOUDFLARE_DOH,
    val sessionBlockedCount: Int = 0,
    val sessionQueriesCount: Int = 0,
    val lastError: String? = null
)

object VpnStateHolder {
    private val _status = MutableStateFlow(VpnRuntimeStatus())
    val status: StateFlow<VpnRuntimeStatus> = _status.asStateFlow()

    fun setConnectionState(state: VpnConnectionState, error: String? = null) {
        _status.update { current ->
            current.copy(
                connectionState = state,
                lastError = error,
                sessionBlockedCount = if (state == VpnConnectionState.DISCONNECTED) 0 else current.sessionBlockedCount,
                sessionQueriesCount = if (state == VpnConnectionState.DISCONNECTED) 0 else current.sessionQueriesCount
            )
        }
    }

    fun setNetworkType(networkType: NetworkTransportType) {
        _status.update { it.copy(networkType = networkType) }
    }

    fun setActiveDnsServer(server: UpstreamDnsServer) {
        _status.update { it.copy(activeDnsServer = server) }
    }

    fun recordSessionPacket(blocked: Boolean) {
        _status.update { current ->
            current.copy(
                sessionQueriesCount = current.sessionQueriesCount + 1,
                sessionBlockedCount = current.sessionBlockedCount + if (blocked) 1 else 0
            )
        }
    }

    fun clearError() {
        _status.update { it.copy(lastError = null) }
    }
}
