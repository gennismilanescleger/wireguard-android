/*
 * Copyright © 2017-2025 WireGuard LLC. All Rights Reserved.
 * SPDX-License-Identifier: Apache-2.0
 */

package com.wireguard.android.activity

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.wireguard.android.Application
import com.wireguard.android.R
import com.wireguard.android.backend.Tunnel
import com.wireguard.android.model.ObservableTunnel
import com.wireguard.android.util.ErrorMessages
import com.wireguard.android.util.TunnelImporter
import kotlinx.coroutines.launch

/**
 * Entry point for opening/sharing .conf files from other apps
 * (ACTION_VIEW / ACTION_SEND / ACTION_SEND_MULTIPLE).
 *
 * Nothing is created until the user confirms on this screen, and the
 * confirmation only shows non-secret data (endpoint, AllowedIPs, DNS,
 * addresses) — never keys. Imported tunnels are never auto-activated.
 */
class ImportActivity : AppCompatActivity() {
    private class Row(
        val item: TunnelImporter.ParsedImport,
        val nameField: EditText,
        val replaceBox: CheckBox?
    )

    private val rows = ArrayList<Row>()
    private var importing = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = getString(R.string.import_confirm_title)
        showMessage(getString(R.string.import_reading))
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (!importing) {
            rows.clear()
            showMessage(getString(R.string.import_reading))
            handleIntent(intent)
        }
    }

    private fun handleIntent(intent: Intent?) {
        val uris = extractUris(intent)
        if (uris.isEmpty()) {
            showInvalid(listOf(getString(R.string.import_no_file_error)))
            return
        }
        lifecycleScope.launch {
            val result = TunnelImporter.parseExternalImports(contentResolver, uris)
            if (result.imports.isEmpty()) {
                showInvalid(result.errors.map { "${it.sourceName}: ${ErrorMessages[it.throwable]}" })
                return@launch
            }
            val existing = Application.getTunnelManager().getTunnels()
            showConfirmation(result) { existing[it] }
        }
    }

    private fun extractUris(intent: Intent?): List<Uri> {
        if (intent == null)
            return emptyList()
        val uris = LinkedHashSet<Uri>()
        when (intent.action) {
            Intent.ACTION_VIEW -> intent.data?.let { uris += it }
            Intent.ACTION_SEND -> streamUri(intent)?.let { uris += it }
            Intent.ACTION_SEND_MULTIPLE -> uris += streamUris(intent)
        }
        if (uris.isEmpty()) {
            val clipData = intent.clipData
            if (clipData != null) {
                for (i in 0 until clipData.itemCount)
                    clipData.getItemAt(i).uri?.let { uris += it }
            }
        }
        return uris.toList()
    }

    private fun streamUri(intent: Intent): Uri? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri
        }

    private fun streamUris(intent: Intent): List<Uri> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java) ?: emptyList()
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM) ?: emptyList()
        }

    private fun showMessage(text: String) {
        val view = TextView(this).apply {
            this.text = text
            setPadding(dp(24), dp(24), dp(24), dp(24))
            textSize = 16f
        }
        setContentView(view)
    }

    private fun showInvalid(messages: List<String>) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.import_invalid_title)
            .setMessage(getString(R.string.import_invalid_message, messages.joinToString("\n")))
            .setPositiveButton(android.R.string.ok) { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }

    private fun showConfirmation(
        result: TunnelImporter.ParseResult,
        existing: (String) -> ObservableTunnel?
    ) {
        val padding = dp(20)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding, padding, padding)
        }
        container.addView(TextView(this).apply {
            text = getString(R.string.import_confirm_message)
            textSize = 16f
        })
        if (result.errors.isNotEmpty()) {
            container.addView(TextView(this).apply {
                text = getString(
                    R.string.import_some_invalid,
                    result.errors.joinToString("\n") { "${it.sourceName}: ${ErrorMessages[it.throwable]}" }
                )
                setPadding(0, dp(12), 0, 0)
            })
        }

        for (item in result.imports) {
            val nameField = EditText(this).apply {
                setText(item.proposedName)
                hint = getString(R.string.tunnel_name)
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                setSingleLine(true)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(20) }
            }
            container.addView(nameField)
            container.addView(TextView(this).apply {
                text = summarize(item)
                setPadding(0, dp(4), 0, 0)
            })
            val existingTunnel = existing(item.proposedName)
            val replaceBox = if (existingTunnel != null) {
                CheckBox(this).apply {
                    text = getString(
                        if (existingTunnel.state == Tunnel.State.UP)
                            R.string.import_replace_active_warning
                        else
                            R.string.import_replace_existing,
                        item.proposedName
                    )
                    isChecked = false
                }.also { container.addView(it) }
            } else {
                null
            }
            rows += Row(item, nameField, replaceBox)
        }

        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(24), 0, 0)
        }
        buttons.addView(Button(this).apply {
            text = getString(R.string.cancel)
            setOnClickListener { finish() }
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        buttons.addView(Button(this).apply {
            text = getString(R.string.import_button)
            setOnClickListener { importConfirmed() }
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        container.addView(buttons)
        setContentView(ScrollView(this).apply { addView(container) })
    }

    /** Non-secret summary only: endpoint, AllowedIPs, DNS and addresses. */
    private fun summarize(item: TunnelImporter.ParsedImport): String {
        val config = item.config
        val endpoints = config.peers.mapNotNull { peer ->
            peer.endpoint.map { it.toString() }.orElse(null)
        }
        val allowedIps = config.peers.flatMap { it.allowedIps }.map { it.toString() }
        val dns = config.`interface`.dnsServers.map { it.hostAddress ?: it.toString() } +
            config.`interface`.dnsSearchDomains
        val addresses = config.`interface`.addresses.map { it.toString() }
        return listOf(
            getString(R.string.import_source, item.sourceName),
            getString(
                R.string.import_summary_endpoint,
                endpoints.joinToString(", ").ifEmpty { getString(R.string.import_no_endpoint) }
            ),
            getString(R.string.import_summary_allowed, allowedIps.joinToString(", ")),
            getString(R.string.import_summary_dns, dns.joinToString(", ").ifEmpty { "—" }),
            getString(R.string.import_summary_addresses, addresses.joinToString(", "))
        ).joinToString("\n")
    }

    private fun importConfirmed() {
        if (importing)
            return
        val names = rows.map { it.nameField.text.toString().trim() }
        for ((index, name) in names.withIndex()) {
            if (Tunnel.isNameInvalid(name)) {
                rows[index].nameField.error = getString(R.string.import_name_invalid)
                rows[index].nameField.requestFocus()
                return
            }
        }
        if (names.size != names.toSet().size) {
            Toast.makeText(this, R.string.import_name_duplicate, Toast.LENGTH_LONG).show()
            return
        }
        importing = true
        lifecycleScope.launch {
            val manager = Application.getTunnelManager()
            val existing = manager.getTunnels()
            val imported = ArrayList<String>()
            val problems = ArrayList<String>()
            for ((index, row) in rows.withIndex()) {
                val name = names[index]
                try {
                    val current = existing[name]
                    when {
                        current == null -> {
                            manager.create(name, row.item.config)
                            imported += name
                        }
                        row.replaceBox?.isChecked == true -> {
                            manager.setTunnelConfig(current, row.item.config)
                            imported += name
                        }
                        else -> problems += getString(R.string.import_exists_skipped, name)
                    }
                } catch (e: Throwable) {
                    problems += "$name: ${ErrorMessages[e]}"
                }
            }
            importing = false
            showResult(imported, problems)
        }
    }

    private fun showResult(imported: List<String>, problems: List<String>) {
        val message = buildString {
            if (imported.isNotEmpty())
                append(getString(R.string.import_result_success, imported.joinToString(", ")))
            if (problems.isNotEmpty()) {
                if (isNotEmpty())
                    append("\n\n")
                append(problems.joinToString("\n"))
            }
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.import_done_title)
            .setMessage(message)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                if (imported.isNotEmpty()) {
                    startActivity(
                        Intent(this, MainActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    )
                }
                finish()
            }
            .setOnCancelListener { finish() }
            .show()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
