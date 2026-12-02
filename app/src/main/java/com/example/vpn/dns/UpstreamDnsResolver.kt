package com.example.vpn.dns

import android.util.Log
import com.example.data.preferences.DnsProtocolType
import com.example.data.preferences.UpstreamDnsServer
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Forwards allowed DNS queries via UDP, DNS-over-HTTPS (DoH), or DNS-over-TLS (DoT)
 * while protecting sockets from looping through the active VpnService.
 */
class UpstreamDnsResolver(
    private val protectSocket: (Socket) -> Boolean,
    private val protectDatagram: (DatagramSocket) -> Boolean
) {
    private val protectedSocketFactory = object : SocketFactory() {
        override fun createSocket(): Socket {
            return Socket().also { protectSocket(it) }
        }

        override fun createSocket(host: String?, port: Int): Socket {
            return Socket().apply {
                protectSocket(this)
                connect(InetSocketAddress(host, port), TIMEOUT_MS)
            }
        }

        override fun createSocket(
            host: String?,
            port: Int,
            localHost: InetAddress?,
            localPort: Int
        ): Socket {
            return Socket().apply {
                protectSocket(this)
                bind(InetSocketAddress(localHost, localPort))
                connect(InetSocketAddress(host, port), TIMEOUT_MS)
            }
        }

        override fun createSocket(host: InetAddress?, port: Int): Socket {
            return Socket().apply {
                protectSocket(this)
                connect(InetSocketAddress(host, port), TIMEOUT_MS)
            }
        }

        override fun createSocket(
            address: InetAddress?,
            port: Int,
            localAddress: InetAddress?,
            localPort: Int
        ): Socket {
            return Socket().apply {
                protectSocket(this)
                bind(InetSocketAddress(localAddress, localPort))
                connect(InetSocketAddress(address, port), TIMEOUT_MS)
            }
        }
    }

    private val dohClient: OkHttpClient = OkHttpClient.Builder()
        .socketFactory(protectedSocketFactory)
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .writeTimeout(4, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    fun resolve(queryPayload: ByteArray, server: UpstreamDnsServer): ByteArray? {
        val response = when (server.protocolType) {
            DnsProtocolType.DOH -> resolveOverHttps(queryPayload, server)
                ?: resolveOverUdp(queryPayload, server.ipAddress)
            DnsProtocolType.DOT -> resolveOverTls(queryPayload, server)
                ?: resolveOverUdp(queryPayload, server.ipAddress)
            DnsProtocolType.UDP -> resolveOverUdp(queryPayload, server.ipAddress)
        }
        return response
    }

    fun onNetworkChanged() {
        runCatching {
            dohClient.connectionPool.evictAll()
        }
    }

    private fun resolveOverUdp(queryPayload: ByteArray, ipAddress: String): ByteArray? {
        var socket: DatagramSocket? = null
        return try {
            socket = DatagramSocket()
            protectDatagram(socket)
            socket.soTimeout = TIMEOUT_MS
            val upstreamAddr = InetAddress.getByName(ipAddress)
            val requestPacket = DatagramPacket(queryPayload, queryPayload.size, upstreamAddr, 53)
            socket.send(requestPacket)

            val buffer = ByteArray(4096)
            val responsePacket = DatagramPacket(buffer, buffer.size)
            socket.receive(responsePacket)
            buffer.copyOfRange(0, responsePacket.length)
        } catch (e: Exception) {
            Log.d(TAG, "UDP DNS forward failed ($ipAddress): ${e.message}")
            null
        } finally {
            runCatching { socket?.close() }
        }
    }

    private fun resolveOverHttps(queryPayload: ByteArray, server: UpstreamDnsServer): ByteArray? {
        val url = server.dohUrl ?: return null
        return try {
            val request = Request.Builder()
                .url(url)
                .header("Accept", DNS_MESSAGE_MIME)
                .post(queryPayload.toRequestBody(DNS_MESSAGE_MEDIA_TYPE))
                .build()

            dohClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    Log.d(TAG, "DoH HTTP ${resp.code} from $url")
                    return null
                }
                resp.body?.bytes()?.takeIf { it.size >= 12 }
            }
        } catch (e: Exception) {
            Log.d(TAG, "DoH failed ($url): ${e.message}")
            null
        }
    }

    private fun resolveOverTls(queryPayload: ByteArray, server: UpstreamDnsServer): ByteArray? {
        val hostname = server.dotHost ?: return null
        var rawSocket: Socket? = null
        var sslSocket: SSLSocket? = null
        return try {
            rawSocket = Socket()
            protectSocket(rawSocket)
            rawSocket.soTimeout = TIMEOUT_MS
            rawSocket.connect(InetSocketAddress(server.ipAddress, 853), TIMEOUT_MS)

            val sslFactory = SSLSocketFactory.getDefault() as SSLSocketFactory
            sslSocket = sslFactory.createSocket(rawSocket, hostname, 853, true) as SSLSocket
            sslSocket.soTimeout = TIMEOUT_MS
            sslSocket.startHandshake()

            val verifier = HttpsURLConnection.getDefaultHostnameVerifier()
            if (!verifier.verify(hostname, sslSocket.session)) {
                Log.w(TAG, "DoT hostname verification failed for $hostname")
                return null
            }

            val output = DataOutputStream(sslSocket.outputStream)
            output.writeShort(queryPayload.size)
            output.write(queryPayload)
            output.flush()

            val input = DataInputStream(sslSocket.inputStream)
            val responseLen = input.readUnsignedShort()
            if (responseLen < 12 || responseLen > 65535) return null
            val response = ByteArray(responseLen)
            input.readFully(response)
            response
        } catch (e: Exception) {
            Log.d(TAG, "DoT failed (${server.ipAddress}): ${e.message}")
            null
        } finally {
            runCatching { sslSocket?.close() }
            runCatching { rawSocket?.close() }
        }
    }

    companion object {
        private const val TAG = "UpstreamDnsResolver"
        private const val TIMEOUT_MS = 3500
        private const val DNS_MESSAGE_MIME = "application/dns-message"
        private val DNS_MESSAGE_MEDIA_TYPE = DNS_MESSAGE_MIME.toMediaType()
    }
}
