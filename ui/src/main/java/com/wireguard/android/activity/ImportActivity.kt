/*
 * Copyright © 2017-2025 WireGuard LLC. All Rights Reserved.
 * SPDX-License-Identifier: Apache-2.0
 */

package com.wireguard.android.activity

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import com.wireguard.android.Application
import com.wireguard.android.R
import com.wireguard.android.backend.Tunnel
import com.wireguard.android.model.ObservableTunnel
import com.wireguard.android.util.Diagnostics
import com.wireguard.android.util.ErrorMessages
import com.wireguard.android.util.TunnelImporter
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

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
        // Floating modal over the sending app: no full screen, no title
        // bar (translucent dialog theme in the manifest).
        setFinishOnTouchOutside(true)
        window.setLayout(
            (resources.displayMetrics.widthPixels * 0.88).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        showMessage(getString(R.string.import_reading))
        handleIntentSafely(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (!importing) {
            rows.clear()
            showMessage(getString(R.string.import_reading))
            handleIntentSafely(intent)
        }
    }

    /**
     * This screen must never close in silence: every failure ends in a
     * visible message (and a diagnostics record), never in a dead share
     * sheet. That was the turbo1 bug reported from 3Force Manager.
     */
    private fun handleIntentSafely(intent: Intent?) {
        try {
            handleIntent(intent)
        } catch (e: Throwable) {
            Diagnostics.recordImport(this, "error_inesperado", intent?.action, intent?.type, null, e)
            showErrorScreen(
                getString(R.string.import_invalid_title),
                getString(R.string.import_unexpected_error, e.javaClass.simpleName)
            )
        }
    }

    private fun handleIntent(intent: Intent?) {
        val uris = extractUris(intent)
        val sharedText = intent?.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() }
        Diagnostics.recordImport(this, "recibido", intent?.action, intent?.type, uris.firstOrNull())
        if (uris.isEmpty() && sharedText == null) {
            Diagnostics.recordImport(this, "sin_archivo", intent?.action, intent?.type, null)
            showErrorScreen(
                getString(R.string.import_invalid_title),
                getString(R.string.import_no_file_error)
            )
            return
        }
        lifecycleScope.launch {
            try {
                var result = if (uris.isEmpty()) {
                    TunnelImporter.ParseResult(emptyList(), emptyList())
                } else {
                    TunnelImporter.parseExternalImports(contentResolver, uris)
                }
                if (result.imports.isEmpty() && sharedText != null) {
                    // Some senders share the config as text, or the file Uri
                    // arrives without a read grant but the text is usable.
                    try {
                        val parsed = TunnelImporter.parseExternalText(sharedText)
                        result = TunnelImporter.ParseResult(listOf(parsed), result.errors)
                    } catch (e: Throwable) {
                        if (result.errors.isEmpty())
                            result = TunnelImporter.ParseResult(
                                emptyList(),
                                listOf(TunnelImporter.ParseError("texto compartido", e))
                            )
                    }
                }
                if (result.imports.isEmpty()) {
                    val permissionDenied = result.errors.any { it.throwable is SecurityException }
                    Diagnostics.recordImport(
                        this@ImportActivity,
                        if (permissionDenied) "sin_permiso_lectura" else "invalido",
                        intent?.action, intent?.type, uris.firstOrNull(),
                        result.errors.firstOrNull()?.throwable
                    )
                    val detail = result.errors.joinToString("\n") {
                        "${it.sourceName}: ${ErrorMessages[it.throwable]}"
                    }
                    showErrorScreen(
                        getString(R.string.import_invalid_title),
                        if (permissionDenied) {
                            getString(R.string.import_permission_error) + "\n\n" + detail
                        } else {
                            getString(R.string.import_invalid_message, detail)
                        }
                    )
                    return@launch
                }
                Diagnostics.recordImport(
                    this@ImportActivity, "confirmacion",
                    intent?.action, intent?.type, uris.firstOrNull()
                )
                // Never hang on the tunnel list: if it does not load in
                // time, confirm without duplicate detection instead of
                // dying or spinning forever.
                val existing = withTimeoutOrNull(10_000) {
                    Application.getTunnelManager().getTunnels()
                }
                showConfirmation(result) { name -> existing?.get(name) }
            } catch (e: Throwable) {
                Diagnostics.recordImport(
                    this@ImportActivity, "error_inesperado",
                    intent?.action, intent?.type, uris.firstOrNull(), e
                )
                showErrorScreen(
                    getString(R.string.import_invalid_title),
                    getString(R.string.import_unexpected_error, e.javaClass.simpleName)
                )
            }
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

    /** Small floating card used by every state of this modal. */
    private fun card(): LinearLayout {
        val padding = dp(20)
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding, padding, padding)
            val background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                val typed = android.util.TypedValue()
                theme.resolveAttribute(com.google.android.material.R.attr.colorSurface, typed, true)
                setColor(typed.data)
            }
            this.background = background
        }
    }

    private fun showMessage(text: String) {
        val container = card()
        container.addView(TextView(this).apply {
            this.text = text
            textSize = 16f
        })
        setContentView(container)
    }

    /**
     * Full-screen result/error, instead of a dialog: the user always sees
     * what happened and can copy the diagnostic before closing.
     */
    private fun showErrorScreen(titleText: String, message: String) {
        val container = card()
        container.addView(TextView(this).apply {
            text = titleText
            textSize = 18f
        })
        container.addView(TextView(this).apply {
            text = message
            textSize = 16f
            setPadding(0, dp(16), 0, 0)
        })
        container.addView(Button(this).apply {
            text = getString(R.string.copy_diagnostic_title)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(24) }
            setOnClickListener {
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(
                    ClipData.newPlainText("WG Turbo diagnóstico", Diagnostics.buildReport(this@ImportActivity))
                )
                Toast.makeText(
                    this@ImportActivity,
                    R.string.copy_diagnostic_done,
                    Toast.LENGTH_SHORT
                ).show()
            }
        })
        container.addView(Button(this).apply {
            text = getString(android.R.string.ok)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
            setOnClickListener { finish() }
        })
        setContentView(ScrollView(this).apply { addView(container) })
    }

    /**
     * Compact floating modal (Saw's design): editable name already
     * filled with the sanitized final name, one short server line,
     * Import/Cancel. Duplicate/replace warning only when it applies.
     */
    private fun showConfirmation(
        result: TunnelImporter.ParseResult,
        existing: (String) -> ObservableTunnel?
    ) {
        val container = card()
        if (result.errors.isNotEmpty()) {
            container.addView(TextView(this).apply {
                text = getString(
                    R.string.import_some_invalid,
                    result.errors.joinToString("\n") { "${it.sourceName}: ${ErrorMessages[it.throwable]}" }
                )
                textSize = 13f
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
                ).apply { topMargin = dp(8) }
            }
            container.addView(nameField)
            val endpoint = item.config.peers.firstNotNullOfOrNull { peer ->
                peer.endpoint.map { it.toString() }.orElse(null)
            }
            container.addView(TextView(this).apply {
                text = getString(
                    R.string.import_summary_endpoint,
                    endpoint ?: getString(R.string.import_no_endpoint)
                )
                textSize = 13f
                setPadding(0, dp(2), 0, 0)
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
            setPadding(0, dp(16), 0, 0)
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

    private fun importConfirmed() {
        if (importing)
            return
        // Whatever Saw types (spaces, accents, emojis, long names) is
        // sanitized; if the final name changes, show it in the modal
        // first and let him tap Import again with the real name visible.
        var changed = false
        val seen = HashSet<String>()
        val names = rows.map { row ->
            val typed = row.nameField.text.toString()
            val sanitized = TunnelImporter.sanitizeTunnelName(typed, seen)
            seen += sanitized
            if (sanitized != typed.trim()) {
                row.nameField.setText(sanitized)
                changed = true
            }
            sanitized
        }
        if (changed) {
            Toast.makeText(this, R.string.import_name_adjusted, Toast.LENGTH_LONG).show()
            return
        }
        importing = true
        lifecycleScope.launch {
          try {
            val manager = Application.getTunnelManager()
            val existing = withTimeoutOrNull(10_000) { manager.getTunnels() }
                ?: throw IllegalStateException("tunnel list timeout")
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
            Diagnostics.recordImport(
                this@ImportActivity,
                if (imported.isNotEmpty()) "importado" else "no_importado",
                intent?.action, intent?.type, null
            )
            showResult(imported, problems)
          } catch (e: Throwable) {
            importing = false
            Diagnostics.recordImport(
                this@ImportActivity, "error_importando",
                intent?.action, intent?.type, null, e
            )
            showErrorScreen(
                getString(R.string.import_invalid_title),
                getString(R.string.import_unexpected_error, e.javaClass.simpleName)
            )
          }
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
        if (imported.isNotEmpty() && problems.isEmpty()) {
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            finish()
        } else {
            showErrorScreen(getString(R.string.import_done_title), message)
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
