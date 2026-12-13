/*
 * Copyright © 2017-2025 WireGuard LLC. All Rights Reserved.
 * SPDX-License-Identifier: Apache-2.0
 */

package com.wireguard.android.util

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.fragment.app.FragmentManager
import com.wireguard.android.Application
import com.wireguard.android.R
import com.wireguard.android.backend.Tunnel
import com.wireguard.android.fragment.ConfigNamingDialogFragment
import com.wireguard.android.model.ObservableTunnel
import com.wireguard.config.Config
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipInputStream

object TunnelImporter {
    /** A validated configuration that has not been created yet. */
    data class ParsedImport(val proposedName: String, val sourceName: String, val config: Config)

    data class ParseError(val sourceName: String, val throwable: Throwable)

    data class ParseResult(val imports: List<ParsedImport>, val errors: List<ParseError>)

    // A WireGuard config is a few hundred bytes; these caps are generous while
    // still stopping zip bombs and accidental huge text files.
    private const val MAX_CONFIG_BYTES = 1024 * 1024
    private const val MAX_ZIP_BYTES = 8 * 1024 * 1024
    private const val MAX_ZIP_ENTRIES = 50
    private const val MAX_TOTAL_UNCOMPRESSED_BYTES = 4 * 1024 * 1024

    /**
     * Reads and validates configurations from external URIs (ACTION_VIEW /
     * ACTION_SEND) without creating anything. The caller must show a
     * confirmation UI before creating tunnels from the result. Bytes are read
     * immediately because the URI grant is only temporary.
     */
    suspend fun parseExternalImports(contentResolver: ContentResolver, uris: List<Uri>): ParseResult =
        withContext(Dispatchers.IO) {
            val imports = ArrayList<ParsedImport>()
            val errors = ArrayList<ParseError>()
            for (uri in uris) {
                val sourceName = displayName(contentResolver, uri)
                try {
                    imports += parseUri(contentResolver, uri, sourceName, requireKnownExtension = false)
                } catch (e: Throwable) {
                    errors += ParseError(sourceName, e)
                }
            }
            ParseResult(uniquifyNames(imports), errors)
        }

    suspend fun importTunnel(contentResolver: ContentResolver, uri: Uri, messageCallback: (CharSequence) -> Unit) =
        withContext(Dispatchers.IO) {
            val context = Application.get().applicationContext
            val tunnels = ArrayList<ObservableTunnel>()
            val throwables = ArrayList<Throwable>()
            try {
                val sourceName = displayName(contentResolver, uri)
                val parsed = try {
                    parseUri(contentResolver, uri, sourceName, requireKnownExtension = true)
                } catch (e: Throwable) {
                    throwables += e
                    emptyList()
                }
                if (parsed.isEmpty() && throwables.isEmpty())
                    throwables += IllegalArgumentException(context.getString(R.string.no_configs_error))
                for (item in parsed) {
                    try {
                        tunnels += Application.getTunnelManager().create(item.proposedName, item.config)
                    } catch (e: Throwable) {
                        throwables += e
                    }
                }
            } catch (e: Throwable) {
                throwables += e
            }
            withContext(Dispatchers.Main.immediate) { onTunnelImportFinished(tunnels, throwables, messageCallback) }
        }

    fun importTunnel(parentFragmentManager: FragmentManager, configText: String, messageCallback: (CharSequence) -> Unit) {
        try {
            // Ensure the config text is parseable before proceeding…
            Config.parse(ByteArrayInputStream(configText.toByteArray(StandardCharsets.UTF_8)))

            // Config text is valid, now create the tunnel…
            ConfigNamingDialogFragment.newInstance(configText).show(parentFragmentManager, null)
        } catch (e: Throwable) {
            onTunnelImportFinished(emptyList(), listOf<Throwable>(e), messageCallback)
        }
    }

    private fun parseUri(
        contentResolver: ContentResolver,
        uri: Uri,
        sourceName: String,
        requireKnownExtension: Boolean
    ): List<ParsedImport> {
        val context = Application.get().applicationContext
        val lowerName = sourceName.lowercase()
        val isZipName = lowerName.endsWith(".zip")
        if (requireKnownExtension && !isZipName && !lowerName.endsWith(".conf"))
            throw IllegalArgumentException(context.getString(R.string.bad_extension_error))

        val input = contentResolver.openInputStream(uri)
            ?: throw IOException(context.getString(R.string.import_open_error, sourceName))
        input.use { stream ->
            val bytes = readLimited(stream, if (isZipName) MAX_ZIP_BYTES else MAX_CONFIG_BYTES, sourceName)
            val looksLikeZip = bytes.size >= 4 &&
                bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte() &&
                bytes[2] == 3.toByte() && bytes[3] == 4.toByte()
            return if (isZipName || looksLikeZip) {
                parseZip(bytes)
            } else {
                // External files may arrive as .txt or with no extension at all
                // (text/plain / octet-stream); Config.parse is the real check.
                listOf(ParsedImport(sanitizeTunnelName(sourceName), sourceName, Config.parse(ByteArrayInputStream(bytes))))
            }
        }
    }

    private fun parseZip(bytes: ByteArray): List<ParsedImport> {
        val context = Application.get().applicationContext
        val imports = ArrayList<ParsedImport>()
        val errors = ArrayList<Throwable>()
        var entries = 0
        var totalUncompressed = 0
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory)
                    continue
                if (++entries > MAX_ZIP_ENTRIES)
                    throw IllegalArgumentException(context.getString(R.string.import_too_many_error, MAX_ZIP_ENTRIES))
                val entryName = entry.name.substringAfterLast('/')
                if (!entryName.lowercase().endsWith(".conf"))
                    continue
                try {
                    val entryBytes = readLimited(zip, MAX_CONFIG_BYTES, entryName)
                    totalUncompressed += entryBytes.size
                    if (totalUncompressed > MAX_TOTAL_UNCOMPRESSED_BYTES)
                        throw IllegalArgumentException(context.getString(R.string.import_too_large_error, entryName))
                    imports += ParsedImport(
                        sanitizeTunnelName(entryName),
                        entryName,
                        Config.parse(ByteArrayInputStream(entryBytes))
                    )
                } catch (e: Throwable) {
                    errors += e
                }
            }
        }
        if (imports.isEmpty()) {
            if (errors.isNotEmpty())
                throw errors[0]
            throw IllegalArgumentException(context.getString(R.string.no_configs_error))
        }
        return imports
    }

    private fun readLimited(input: InputStream, maxBytes: Int, sourceName: String): ByteArray {
        val context = Application.get().applicationContext
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0)
                break
            total += read
            if (total > maxBytes)
                throw IllegalArgumentException(context.getString(R.string.import_too_large_error, sourceName))
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

    private fun displayName(contentResolver: ContentResolver, uri: Uri): String {
        var name = ""
        try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0))
                    name = cursor.getString(0) ?: ""
            }
        } catch (_: Throwable) {
            // Some providers do not answer queries; fall back to the URI path.
        }
        if (name.isEmpty())
            name = Uri.decode(uri.lastPathSegment) ?: ""
        return name.substringAfterLast('/').ifEmpty { "config.conf" }
    }

    /** Turns a file name into a tunnel name that passes Tunnel.NAME_PATTERN. */
    fun sanitizeTunnelName(rawName: String): String {
        var name = rawName.substringAfterLast('/')
        for (extension in listOf(".conf", ".zip", ".txt")) {
            if (name.lowercase().endsWith(extension)) {
                name = name.dropLast(extension.length)
                break
            }
        }
        name = name.replace(Regex("[^A-Za-z0-9_=+.-]"), "-")
            .trim('-', '.', '_')
            .take(Tunnel.NAME_MAX_LENGTH)
            .trimEnd('-', '.', '_')
        return name.ifEmpty { "importado" }
    }

    private fun uniquifyNames(imports: List<ParsedImport>): List<ParsedImport> {
        val seen = HashSet<String>()
        return imports.map { item ->
            var name = item.proposedName
            var suffix = 2
            while (!seen.add(name)) {
                val tail = "-$suffix"
                name = item.proposedName.take(Tunnel.NAME_MAX_LENGTH - tail.length).trimEnd('-', '.', '_') + tail
                suffix++
            }
            if (name == item.proposedName) item else item.copy(proposedName = name)
        }
    }

    private fun onTunnelImportFinished(tunnels: List<ObservableTunnel>, throwables: Collection<Throwable>, messageCallback: (CharSequence) -> Unit) {
        val context = Application.get().applicationContext
        var message = ""
        for (throwable in throwables) {
            val error = ErrorMessages[throwable]
            message = context.getString(R.string.import_error, error)
            // Never log the throwable itself: config text must not reach logcat.
            Log.e(TAG, message)
        }
        if (tunnels.size == 1 && throwables.isEmpty())
            message = context.getString(R.string.import_success, tunnels[0].name)
        else if (tunnels.isEmpty() && throwables.size == 1)
        else if (throwables.isEmpty())
            message = context.resources.getQuantityString(
                R.plurals.import_total_success,
                tunnels.size, tunnels.size
            )
        else if (!throwables.isEmpty())
            message = context.resources.getQuantityString(
                R.plurals.import_partial_success,
                tunnels.size + throwables.size,
                tunnels.size, tunnels.size + throwables.size
            )

        messageCallback(message)
    }

    private const val TAG = "WireGuard/TunnelImporter"
}
