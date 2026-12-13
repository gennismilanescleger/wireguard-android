/*
 * Copyright © 2017-2025 WireGuard LLC. All Rights Reserved.
 * SPDX-License-Identifier: Apache-2.0
 */

package com.wireguard.android.backend;

import android.content.Context;
import android.net.ConnectivityManager;
import android.os.Build;
import android.os.Process;
import android.system.OsConstants;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * WG Turbo firewall decision point, called from the native filtering
 * TUN wrapper (api-android.go via jni.c) for each new flow.
 *
 * A flow is allowed only if ConnectivityManager.getConnectionOwnerUid
 * attributes it to one of the selected games (or to WG Turbo itself).
 * Everything else captured by the VPN is dropped inside the TUN, so
 * other apps get no Internet while Turbo isolates. Unknown owners are
 * dropped too: isolation fails closed.
 */
public final class TurboFirewall {
    private static volatile Set<Integer> allowedUids = Collections.emptySet();
    private static volatile ConnectivityManager connectivityManager;
    private static final ConcurrentHashMap<String, Boolean> FLOW_CACHE = new ConcurrentHashMap<>();

    private TurboFirewall() {
    }

    public static void configure(final Context context, final Set<Integer> uids) {
        connectivityManager = (ConnectivityManager) context.getApplicationContext()
                .getSystemService(Context.CONNECTIVITY_SERVICE);
        allowedUids = Collections.unmodifiableSet(new HashSet<>(uids));
        FLOW_CACHE.clear();
    }

    public static void clear() {
        allowedUids = Collections.emptySet();
        FLOW_CACHE.clear();
    }

    public static boolean isConfigured() {
        return !allowedUids.isEmpty();
    }

    /**
     * Called from native code on wireguard-go threads. Addresses are raw
     * IP bytes (4 or 16). Must stay fast and never throw.
     */
    public static boolean isFlowAllowed(final int protocol, final byte[] src, final int srcPort,
                                        final byte[] dst, final int dstPort) {
        try {
            if (allowedUids.isEmpty())
                return false;
            if (protocol != OsConstants.IPPROTO_TCP && protocol != OsConstants.IPPROTO_UDP)
                return false;
            final String key = protocol + "|" + hex(src) + ":" + srcPort + ">" + hex(dst) + ":" + dstPort;
            final Boolean cached = FLOW_CACHE.get(key);
            if (cached != null)
                return cached;
            boolean allowed = false;
            final ConnectivityManager cm = connectivityManager;
            if (cm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                final int uid = cm.getConnectionOwnerUid(protocol,
                        new InetSocketAddress(InetAddress.getByAddress(src), srcPort),
                        new InetSocketAddress(InetAddress.getByAddress(dst), dstPort));
                allowed = uid == Process.myUid() || allowedUids.contains(uid);
            }
            if (FLOW_CACHE.size() > 4096)
                FLOW_CACHE.clear();
            FLOW_CACHE.put(key, allowed);
            return allowed;
        } catch (final Throwable ignored) {
            return false;
        }
    }

    private static String hex(final byte[] bytes) {
        final StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (final byte b : bytes)
            sb.append(Character.forDigit((b >> 4) & 0xf, 16)).append(Character.forDigit(b & 0xf, 16));
        return sb.toString();
    }
}
