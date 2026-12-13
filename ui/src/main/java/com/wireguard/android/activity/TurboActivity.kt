/*
 * Copyright © 2017-2025 WireGuard LLC. All Rights Reserved.
 * SPDX-License-Identifier: Apache-2.0
 */

package com.wireguard.android.activity

import android.Manifest
import android.app.AppOpsManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.wireguard.android.Application
import com.wireguard.android.R
import com.wireguard.android.turbo.TurboPrefs
import com.wireguard.android.turbo.TurboService
import kotlinx.coroutines.launch

/**
 * WG Turbo setup: choose games, choose tunnel, grant the one-time
 * permissions (VPN, usage access, battery unrestricted) and arm.
 * After that it is automatic: opening a chosen game isolates it.
 */
class TurboActivity : AppCompatActivity() {
    private lateinit var status: TextView
    private lateinit var armSwitch: Switch
    private lateinit var tunnelSpinner: Spinner
    private val selected = HashSet<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = getString(R.string.turbo_title)
        selected += TurboPrefs.packages(this)
        buildUi()
    }

    override fun onResume() {
        super.onResume()
        updateStatus()
    }

    private fun buildUi() {
        val padding = dp(20)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding, padding, padding)
        }
        container.addView(TextView(this).apply {
            text = getString(R.string.turbo_explanation)
            textSize = 15f
        })
        status = TextView(this).apply {
            setPadding(0, dp(16), 0, 0)
            textSize = 15f
        }
        container.addView(status)

        container.addView(Button(this).apply {
            text = getString(R.string.turbo_perm_vpn)
            setOnClickListener {
                val prepare = VpnService.prepare(this@TurboActivity)
                if (prepare != null) startActivity(prepare)
                else Toast.makeText(this@TurboActivity, R.string.turbo_perm_ok, Toast.LENGTH_SHORT).show()
            }
        })
        container.addView(Button(this).apply {
            text = getString(R.string.turbo_perm_usage)
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            }
        })
        container.addView(Button(this).apply {
            text = getString(R.string.turbo_perm_battery)
            setOnClickListener {
                try {
                    startActivity(
                        Intent(
                            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            Uri.parse("package:$packageName")
                        )
                    )
                } catch (_: Throwable) {
                    startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                }
            }
        })
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            container.addView(Button(this).apply {
                text = getString(R.string.turbo_perm_notifications)
                setOnClickListener {
                    requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
                }
            })
        }

        container.addView(TextView(this).apply {
            text = getString(R.string.turbo_choose_tunnel)
            textSize = 17f
            setPadding(0, dp(20), 0, dp(8))
        })
        tunnelSpinner = Spinner(this)
        container.addView(tunnelSpinner)
        lifecycleScope.launch {
            val tunnels = Application.getTunnelManager().getTunnels()
            val names = tunnels.map { it.name }
            tunnelSpinner.adapter = ArrayAdapter(
                this@TurboActivity, android.R.layout.simple_spinner_dropdown_item, names
            )
            val saved = TurboPrefs.tunnelName(this@TurboActivity)
            val index = names.indexOf(saved)
            if (index >= 0) tunnelSpinner.setSelection(index)
            tunnelSpinner.setOnItemSelectedListener(object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onItemSelected(
                    parent: android.widget.AdapterView<*>?, view: android.view.View?,
                    position: Int, id: Long
                ) {
                    TurboPrefs.setTunnelName(this@TurboActivity, names.getOrNull(position))
                }

                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
            })
        }

        armSwitch = Switch(this).apply {
            text = getString(R.string.turbo_arm)
            textSize = 17f
            isChecked = TurboPrefs.isArmed(this@TurboActivity)
            setPadding(0, dp(20), 0, 0)
            setOnCheckedChangeListener { _, checked ->
                if (checked && !canArm()) {
                    isChecked = false
                    Toast.makeText(this@TurboActivity, R.string.turbo_missing_setup, Toast.LENGTH_LONG).show()
                    updateStatus()
                    return@setOnCheckedChangeListener
                }
                TurboPrefs.setArmed(this@TurboActivity, checked)
                if (checked) TurboService.start(this@TurboActivity)
                else TurboService.stop(this@TurboActivity)
                updateStatus()
            }
        }
        container.addView(armSwitch)

        container.addView(TextView(this).apply {
            text = getString(R.string.turbo_choose_games)
            textSize = 17f
            setPadding(0, dp(20), 0, dp(8))
        })
        for ((label, pkg) in launchableApps()) {
            container.addView(CheckBox(this).apply {
                text = label
                isChecked = selected.contains(pkg)
                setOnCheckedChangeListener { _, checked ->
                    if (checked) selected += pkg else selected -= pkg
                    TurboPrefs.setPackages(this@TurboActivity, selected)
                    updateStatus()
                }
            })
        }
        container.addView(TextView(this).apply {
            text = getString(R.string.turbo_limits)
            textSize = 13f
            setPadding(0, dp(20), 0, 0)
        })
        setContentView(ScrollView(this).apply { addView(container) })
    }

    private fun launchableApps(): List<Pair<String, String>> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = packageManager.queryIntentActivities(intent, 0)
            .map { it.activityInfo.packageName }
            .distinct()
            .filter { it != packageName }
            .map { pkg ->
                val label = try {
                    packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
                } catch (_: Throwable) {
                    pkg
                }
                label to pkg
            }
            .sortedBy { it.first.lowercase() }
        return apps
    }

    private fun hasUsageAccess(): Boolean {
        val appOps = getSystemService(AppOpsManager::class.java) ?: return false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private fun canArm(): Boolean =
        selected.isNotEmpty() &&
            TurboPrefs.tunnelName(this) != null &&
            VpnService.prepare(this) == null &&
            hasUsageAccess()

    private fun updateStatus() {
        if (!::status.isInitialized) return
        val power = getSystemService(PowerManager::class.java)
        val batteryOk = power?.isIgnoringBatteryOptimizations(packageName) == true
        status.text = getString(
            R.string.turbo_status,
            if (VpnService.prepare(this) == null) "✓" else "✗",
            if (hasUsageAccess()) "✓" else "✗",
            if (batteryOk) "✓" else "✗",
            selected.size,
            TurboPrefs.tunnelName(this) ?: "—",
            if (TurboPrefs.isArmed(this)) getString(R.string.turbo_armed) else getString(R.string.turbo_disarmed)
        )
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
