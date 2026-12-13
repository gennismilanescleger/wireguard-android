/*
 * Copyright © 2017-2025 WireGuard LLC. All Rights Reserved.
 * SPDX-License-Identifier: Apache-2.0
 */

package com.wireguard.android.util

/**
 * Minimal BLAKE2s-256 (RFC 7693), unkeyed and keyed, plus HMAC/HKDF
 * helpers. Needed to build a WireGuard handshake initiation for the
 * latency probe; the tunnel module has no BLAKE2s and we add no
 * dependency for it. Verified against RFC 7693 test vectors in
 * development; only used for the probe, never for tunnel traffic.
 */
object Blake2s {
    private val IV = intArrayOf(
        0x6A09E667, 0xBB67AE85.toInt(), 0x3C6EF372, 0xA54FF53A.toInt(),
        0x510E527F, 0x9B05688C.toInt(), 0x1F83D9AB, 0x5BE0CD19
    )
    private val SIGMA = arrayOf(
        intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15),
        intArrayOf(14, 10, 4, 8, 9, 15, 13, 6, 1, 12, 0, 2, 11, 7, 5, 3),
        intArrayOf(11, 8, 12, 0, 5, 2, 15, 13, 10, 14, 3, 6, 7, 1, 9, 4),
        intArrayOf(7, 9, 3, 1, 13, 12, 11, 14, 2, 6, 5, 10, 4, 0, 15, 8),
        intArrayOf(9, 0, 5, 7, 2, 4, 10, 15, 14, 1, 11, 12, 6, 8, 3, 13),
        intArrayOf(2, 12, 6, 10, 0, 11, 8, 3, 4, 13, 7, 5, 15, 14, 1, 9),
        intArrayOf(12, 5, 1, 15, 14, 13, 4, 10, 0, 7, 6, 3, 9, 2, 8, 11),
        intArrayOf(13, 11, 7, 14, 12, 1, 3, 9, 5, 0, 15, 4, 8, 6, 2, 10),
        intArrayOf(6, 15, 14, 9, 11, 3, 0, 8, 12, 2, 13, 7, 1, 4, 10, 5),
        intArrayOf(10, 2, 8, 4, 7, 6, 1, 5, 15, 11, 9, 14, 3, 12, 13, 0)
    )

    fun hash(vararg parts: ByteArray): ByteArray = digest(null, parts)

    /** Keyed BLAKE2s-256, as WireGuard's MAC uses it. */
    fun mac(key: ByteArray, vararg parts: ByteArray): ByteArray = digest(key, parts)

    fun hmac(key: ByteArray, vararg parts: ByteArray): ByteArray {
        val blockKey = if (key.size > 64) hash(key) else key
        val ipad = ByteArray(64) { i -> ((if (i < blockKey.size) blockKey[i].toInt() else 0) xor 0x36).toByte() }
        val opad = ByteArray(64) { i -> ((if (i < blockKey.size) blockKey[i].toInt() else 0) xor 0x5c).toByte() }
        return hash(opad, hash(ipad, *parts))
    }

    /** HKDF with BLAKE2s as in the WireGuard protocol (1-3 outputs). */
    fun hkdf(chainingKey: ByteArray, input: ByteArray, outputs: Int): List<ByteArray> {
        val temp = hmac(chainingKey, input)
        val result = ArrayList<ByteArray>()
        var previous = ByteArray(0)
        for (i in 1..outputs) {
            previous = hmac(temp, previous, byteArrayOf(i.toByte()))
            result += previous
        }
        return result
    }

    private fun digest(key: ByteArray?, parts: Array<out ByteArray>): ByteArray {
        val h = IV.copyOf()
        h[0] = h[0] xor 0x01010000 xor ((key?.size ?: 0) shl 8) xor 32
        val buffer = ByteArray(64)
        var bufferLength = 0
        var total: Long = 0

        fun update(data: ByteArray) {
            var offset = 0
            while (offset < data.size) {
                if (bufferLength == 64) {
                    total += 64
                    compress(h, buffer, total, false)
                    bufferLength = 0
                }
                val take = minOf(64 - bufferLength, data.size - offset)
                System.arraycopy(data, offset, buffer, bufferLength, take)
                bufferLength += take
                offset += take
            }
        }

        if (key != null) {
            val keyBlock = ByteArray(64)
            System.arraycopy(key, 0, keyBlock, 0, key.size)
            update(keyBlock)
            // Key block counts as a full block even though it is padded;
            // force it out as the first block on the next update/final.
            bufferLength = 64
        }
        for (part in parts) update(part)
        total += bufferLength
        for (i in bufferLength until 64) buffer[i] = 0
        compress(h, buffer, total, true)
        val out = ByteArray(32)
        for (i in 0 until 8) putLe32(out, i * 4, h[i])
        return out
    }

    private fun compress(h: IntArray, block: ByteArray, total: Long, last: Boolean) {
        val m = IntArray(16) { getLe32(block, it * 4) }
        val v = IntArray(16)
        System.arraycopy(h, 0, v, 0, 8)
        System.arraycopy(IV, 0, v, 8, 8)
        v[12] = v[12] xor (total and 0xffffffffL).toInt()
        v[13] = v[13] xor (total ushr 32).toInt()
        if (last) v[14] = v[14].inv()
        for (round in 0 until 10) {
            val s = SIGMA[round]
            g(v, 0, 4, 8, 12, m[s[0]], m[s[1]])
            g(v, 1, 5, 9, 13, m[s[2]], m[s[3]])
            g(v, 2, 6, 10, 14, m[s[4]], m[s[5]])
            g(v, 3, 7, 11, 15, m[s[6]], m[s[7]])
            g(v, 0, 5, 10, 15, m[s[8]], m[s[9]])
            g(v, 1, 6, 11, 12, m[s[10]], m[s[11]])
            g(v, 2, 7, 8, 13, m[s[12]], m[s[13]])
            g(v, 3, 4, 9, 14, m[s[14]], m[s[15]])
        }
        for (i in 0 until 8) h[i] = h[i] xor v[i] xor v[i + 8]
    }

    private fun g(v: IntArray, a: Int, b: Int, c: Int, d: Int, x: Int, y: Int) {
        v[a] = v[a] + v[b] + x
        v[d] = Integer.rotateRight(v[d] xor v[a], 16)
        v[c] = v[c] + v[d]
        v[b] = Integer.rotateRight(v[b] xor v[c], 12)
        v[a] = v[a] + v[b] + y
        v[d] = Integer.rotateRight(v[d] xor v[a], 8)
        v[c] = v[c] + v[d]
        v[b] = Integer.rotateRight(v[b] xor v[c], 7)
    }

    private fun getLe32(data: ByteArray, offset: Int): Int =
        (data[offset].toInt() and 0xff) or
            ((data[offset + 1].toInt() and 0xff) shl 8) or
            ((data[offset + 2].toInt() and 0xff) shl 16) or
            ((data[offset + 3].toInt() and 0xff) shl 24)

    private fun putLe32(data: ByteArray, offset: Int, value: Int) {
        data[offset] = value.toByte()
        data[offset + 1] = (value ushr 8).toByte()
        data[offset + 2] = (value ushr 16).toByte()
        data[offset + 3] = (value ushr 24).toByte()
    }
}
