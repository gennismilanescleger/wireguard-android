/*
 * Copyright © 2017-2025 WireGuard LLC. All Rights Reserved.
 * SPDX-License-Identifier: Apache-2.0
 */

package com.wireguard.android.util

import com.wireguard.android.Application
import com.wireguard.android.R
import com.wireguard.android.backend.Tunnel
import com.wireguard.android.model.ObservableTunnel
import com.wireguard.config.Config
import com.wireguard.config.Peer
import com.wireguard.crypto.Curve25519
import com.wireguard.crypto.KeyPair
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * WG Turbo latency: "Respuesta WG ≈ X ms" next to each tunnel.
 *
 * WireGuard silently drops unauthenticated packets, so the only valid
 * measurement is a real Noise IK handshake initiation built with the
 * tunnel's own keys, timing the authenticated response (1 RTT). It is
 * never called ping. DNS is resolved before timing. The active tunnel
 * is never probed: authenticating would move its endpoint on the server
 * (roaming) and could steal the real session's return path.
 *
 * The preshared key, if any, is mixed by the responder when deriving
 * transport keys; the initiation itself does not use it, so a response
 * still proves the endpoint answers even if the PSK were wrong.
 */
object LatencyProbe {
    private const val TIMEOUT_MS = 1800
    private const val ATTEMPTS = 2
    private const val CACHE_TTL_MS = 60_000L
    private val semaphore = Semaphore(3)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cache = HashMap<String, Pair<Long, String>>()
    private val inFlight = HashSet<String>()

    /** Refreshes labels for [tunnels]; cached results younger than the TTL are kept unless [force]. */
    fun refresh(tunnels: List<ObservableTunnel>, force: Boolean = false) {
        for (tunnel in tunnels) {
            if (tunnel.state == Tunnel.State.UP) {
                tunnel.onLatencyChanged(text(R.string.latency_active))
                continue
            }
            synchronized(cache) {
                val cached = cache[tunnel.name]
                if (!force && cached != null && System.currentTimeMillis() - cached.first < CACHE_TTL_MS) {
                    tunnel.onLatencyChanged(cached.second)
                    return@synchronized
                }
                if (!inFlight.add(tunnel.name)) return@synchronized
                tunnel.onLatencyChanged(text(R.string.latency_measuring))
                scope.launch {
                    val label = try {
                        measure(tunnel)
                    } catch (_: Throwable) {
                        text(R.string.latency_error)
                    }
                    synchronized(cache) {
                        cache[tunnel.name] = System.currentTimeMillis() to label
                        inFlight.remove(tunnel.name)
                    }
                    withContext(Dispatchers.Main) { tunnel.onLatencyChanged(label) }
                }
            }
        }
    }

    private fun text(resId: Int, vararg args: Any): String =
        Application.get().resources.getString(resId, *args)

    private suspend fun measure(tunnel: ObservableTunnel): String {
        val config = try {
            tunnel.getConfigAsync()
        } catch (_: Throwable) {
            return text(R.string.latency_error)
        }
        val peers = config.peers.filter { it.endpoint.isPresent }
        if (peers.isEmpty()) return text(R.string.latency_no_endpoint)
        val results = peers.map { peer ->
            scope.async { semaphore.withPermit { measurePeer(config, peer) } }
        }.awaitAll()
        val times = results.filterIsInstance<PeerResult.Ok>().map { it.millis }
        return when {
            times.isNotEmpty() && times.size == 1 ->
                text(R.string.latency_value, times[0])
            times.isNotEmpty() ->
                text(R.string.latency_range, times.min(), times.max())
            results.any { it is PeerResult.DnsError } -> text(R.string.latency_dns_error)
            results.any { it is PeerResult.NoResponse } -> text(R.string.latency_no_response)
            else -> text(R.string.latency_error)
        }
    }

    private sealed class PeerResult {
        data class Ok(val millis: Long) : PeerResult()
        object NoResponse : PeerResult()
        object DnsError : PeerResult()
        object Error : PeerResult()
    }

    private fun measurePeer(config: Config, peer: Peer): PeerResult {
        val endpoint = peer.endpoint.orElse(null) ?: return PeerResult.Error
        // DNS outside the measurement; getResolved prefers IPv4 upstream.
        val resolved = try {
            endpoint.resolved.orElse(null)
        } catch (_: Throwable) {
            null
        } ?: return PeerResult.DnsError
        val address = try {
            InetAddress.getByName(resolved.host)
        } catch (_: Throwable) {
            return PeerResult.DnsError
        }
        var best: Long? = null
        repeat(ATTEMPTS) {
            try {
                val millis = probeOnce(config, peer, address, resolved.port)
                if (millis != null && (best == null || millis < best!!)) best = millis
            } catch (_: SocketTimeoutException) {
                // No answer this attempt; try again / report no response.
            } catch (_: Throwable) {
                return PeerResult.Error
            }
        }
        return best?.let { PeerResult.Ok(it) } ?: PeerResult.NoResponse
    }

    /** Sends one handshake initiation and times the validated response. */
    private fun probeOnce(config: Config, peer: Peer, address: InetAddress, port: Int): Long? {
        val senderIndex = SecureRandom().nextInt()
        val message = buildInitiation(config, peer, senderIndex)
        DatagramSocket().use { socket ->
            socket.soTimeout = TIMEOUT_MS
            socket.connect(address, port)
            val start = System.nanoTime()
            socket.send(DatagramPacket(message, message.size, address, port))
            val buffer = ByteArray(256)
            while (true) {
                val packet = DatagramPacket(buffer, buffer.size)
                socket.receive(packet) // throws SocketTimeoutException on timeout
                val elapsedMs = (System.nanoTime() - start) / 1_000_000
                if (packet.address != address || packet.port != port) continue
                if (isValidResponse(buffer, packet.length, senderIndex, config))
                    return elapsedMs
                // Unrelated packet: keep waiting until the timeout.
            }
        }
    }

    private fun buildInitiation(config: Config, peer: Peer, senderIndex: Int): ByteArray {
        val responderStatic = peer.publicKey.bytes
        val initiatorStatic = config.`interface`.keyPair.publicKey.bytes
        val initiatorPrivate = config.`interface`.keyPair.privateKey.bytes

        var chainingKey = Blake2s.hash("Noise_IKpsk2_25519_ChaChaPoly_BLAKE2s".toByteArray())
        var hash = Blake2s.hash(chainingKey, "WireGuard v1 zx2c4 Jason@zx2c4.com".toByteArray())
        hash = Blake2s.hash(hash, responderStatic)

        val ephemeral = KeyPair()
        val ephemeralPublic = ephemeral.publicKey.bytes
        hash = Blake2s.hash(hash, ephemeralPublic)

        var derived = Blake2s.hkdf(chainingKey, dh(ephemeral.privateKey.bytes, responderStatic), 2)
        chainingKey = derived[0]
        val encryptedStatic = aead(derived[1], initiatorStatic, hash)
        hash = Blake2s.hash(hash, encryptedStatic)

        derived = Blake2s.hkdf(chainingKey, dh(initiatorPrivate, responderStatic), 2)
        val encryptedTimestamp = aead(derived[1], tai64nNow(), hash)

        val message = ByteBuffer.allocate(148).order(ByteOrder.LITTLE_ENDIAN)
        message.putInt(1)
        message.putInt(senderIndex)
        message.put(ephemeralPublic)
        message.put(encryptedStatic)
        message.put(encryptedTimestamp)
        val mac1Key = Blake2s.hash("mac1----".toByteArray(), responderStatic)
        val mac1 = Blake2s.mac(mac1Key, message.array().copyOfRange(0, 116))
        message.put(mac1.copyOfRange(0, 16))
        message.put(ByteArray(16)) // mac2: no cookie held
        return message.array()
    }

    private fun isValidResponse(
        data: ByteArray,
        length: Int,
        senderIndex: Int,
        config: Config
    ): Boolean {
        if (length < 12) return false
        val buffer = ByteBuffer.wrap(data, 0, length).order(ByteOrder.LITTLE_ENDIAN)
        val type = buffer.int
        return when (type) {
            2 -> {
                // Handshake response: receiver index must be ours and
                // mac1 must authenticate against our static public key.
                if (length != 92) return false
                buffer.int // responder sender index
                if (buffer.int != senderIndex) return false
                val mac1Key = Blake2s.hash(
                    "mac1----".toByteArray(),
                    config.`interface`.keyPair.publicKey.bytes
                )
                val expected = Blake2s.mac(mac1Key, data.copyOfRange(0, 60)).copyOfRange(0, 16)
                expected.contentEquals(data.copyOfRange(60, 76))
            }
            3 -> {
                // Cookie reply (server under load): still an authenticated
                // answer from the endpoint for RTT purposes.
                if (length != 64) return false
                buffer.int == senderIndex // receiver index
            }
            else -> false
        }
    }

    private fun dh(privateKey: ByteArray, publicKey: ByteArray): ByteArray {
        val out = ByteArray(32)
        Curve25519.eval(out, 0, privateKey, publicKey)
        return out
    }

    private fun aead(key: ByteArray, plaintext: ByteArray, associatedData: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("ChaCha20-Poly1305")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(key, "ChaCha20"),
            IvParameterSpec(ByteArray(12)) // counter 0, as in the protocol
        )
        cipher.updateAAD(associatedData)
        return cipher.doFinal(plaintext)
    }

    private fun tai64nNow(): ByteArray {
        val now = System.currentTimeMillis()
        val buffer = ByteBuffer.allocate(12).order(ByteOrder.BIG_ENDIAN)
        buffer.putLong(now / 1000 + 4611686018427387914L)
        buffer.putInt(((now % 1000) * 1_000_000).toInt())
        return buffer.array()
    }
}
