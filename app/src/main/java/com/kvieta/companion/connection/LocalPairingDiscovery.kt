package com.kvieta.companion.connection

import android.os.SystemClock
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.util.UUID

internal object LocalPairingDiscovery {
    private const val port = 24883
    private const val requestPrefix = "kvieta-pair-v1 "

    fun find(): List<DesktopConnection> {
        val request = requestPrefix + UUID.randomUUID().toString().replace("-", "")
        val bytes = request.toByteArray(Charsets.US_ASCII)
        val targets = NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { iface -> iface.interfaceAddresses.mapNotNull { it.broadcast } }
            .toSet() + InetAddress.getByName("255.255.255.255")
        val found = linkedSetOf<DesktopConnection>()
        DatagramSocket().use { socket ->
            socket.broadcast = true
            repeat(2) {
                for (target in targets) {
                    runCatching { socket.send(DatagramPacket(bytes, bytes.size, target, port)) }
                }
                val end = SystemClock.elapsedRealtime() + 450
                val response = DatagramPacket(ByteArray(180), 180)
                while (found.size < 6) {
                    val left = (end - SystemClock.elapsedRealtime()).toInt()
                    if (left <= 0) break
                    socket.soTimeout = left
                    response.length = response.data.size
                    try { socket.receive(response) } catch (_: SocketTimeoutException) { break }
                    if (response.port != port) continue
                    val payload = String(response.data, 0, response.length, Charsets.US_ASCII)
                    val parts = payload.removePrefix("$request ").split(' ')
                    if (!payload.startsWith("$request ") || parts.size != 3 ||
                        parts[0] != response.address.hostAddress) continue
                    runCatching { DesktopConnection("https://${parts[0]}:${parts[1]}", parts[2]) }
                        .getOrNull()?.let { found.add(it) }
                }
            }
        }
        return found.toList()
    }
}
