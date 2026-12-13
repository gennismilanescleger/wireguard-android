/*
 * Copyright © 2017-2025 WireGuard LLC. All Rights Reserved.
 * SPDX-License-Identifier: Apache-2.0
 */

package com.wireguard.android.turbo

import android.content.Context

/** WG Turbo preferences: armed flag, chosen tunnel and chosen games. Local only. */
object TurboPrefs {
    private const val PREFS = "wg_turbo"
    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isArmed(context: Context): Boolean = prefs(context).getBoolean("armed", false)
    fun setArmed(context: Context, armed: Boolean) =
        prefs(context).edit().putBoolean("armed", armed).apply()

    fun tunnelName(context: Context): String? = prefs(context).getString("tunnel", null)
    fun setTunnelName(context: Context, name: String?) =
        prefs(context).edit().putString("tunnel", name).apply()

    fun packages(context: Context): Set<String> =
        prefs(context).getStringSet("packages", emptySet()) ?: emptySet()

    fun setPackages(context: Context, packages: Set<String>) =
        prefs(context).edit().putStringSet("packages", packages).apply()
}
