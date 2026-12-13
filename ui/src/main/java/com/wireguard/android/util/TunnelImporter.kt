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

    /**
     * Validates a configuration shared as plain text (EXTRA_TEXT), for
     * senders that share the config contents instead of a file Uri.
     * Nothing is created; the caller still asks for confirmation.
     */
    fun parseExternalText(text: String): ParsedImport {
        val bytes = text.toByteArray(StandardCharsets.UTF_8)
        val context = Application.get().applicationContext
        if (bytes.size > MAX_CONFIG_BYTES)
            throw IllegalArgumentException(context.getString(R.string.import_too_large_error, "texto"))
        return ParsedImport("importado", "texto compartido", Config.parse(ByteArrayInputStream(bytes)))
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
                val existingNames = try {
                    Application.getTunnelManager().getTunnels().map { it.name }.toHashSet()
                } catch (_: Throwable) {
                    HashSet()
                }
                for (item in parsed) {
                    try {
                        val finalName = sanitizeTunnelName(item.proposedName, existingNames)
                        existingNames += finalName
                        tunnels += Application.getTunnelManager().create(finalName, item.config)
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
        if (requireKnownExtension && !isZipName && !lowerName.endsWith(".conf") &&
            !lowerName.endsWith(".conf.txt") && !lowerName.endsWith(".txt"))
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
                val lowerEntry = entryName.lowercase()
                if (!lowerEntry.endsWith(".conf") && !lowerEntry.endsWith(".conf.txt"))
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

    /**
     * Turns ANY file name or typed text into a valid tunnel name
     * (1-15 chars, [A-Za-z0-9_=+.-]): accents/ñ transliterated, spaces,
     * parentheses, emojis and other symbols become '-', double
     * extensions (.conf.txt) stripped, long names cut to 15, empty
     * results fall back to "importado", duplicates get a -2/-3 suffix
     * without exceeding the limit. "Mi Túnel (Casa) ñandú.conf" becomes
     * "Mi-Tunel-Casa-n" style output the user sees before importing.
     */
    fun sanitizeTunnelName(rawName: String?, existing: Set<String> = emptySet()): String {
        var name = rawName?.trim().orEmpty().substringAfterLast('/')
        name = name.replace(Regex("(?i)\\.(conf|txt|zip)(\\.(conf|txt|zip))?$"), "")
        name = java.text.Normalizer.normalize(name, java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
        name = name.replace("ß", "ss").replace("æ", "ae").replace("Æ", "AE")
            .replace("ø", "o").replace("Ø", "O").replace("đ", "d").replace("Đ", "D")
        name = name.replace(Regex("[^A-Za-z0-9_=+.\\-]+"), "-")
            .replace(Regex("-{2,}"), "-")
            .trim('-', '.', '_')
        if (name.length > Tunnel.NAME_MAX_LENGTH)
            name = name.substring(0, Tunnel.NAME_MAX_LENGTH).trimEnd('-', '.', '_')
        if (name.isEmpty())
            name = "importado"
        if (!existing.contains(name))
            return name
        var counter = 2
        while (true) {
            val suffix = "-$counter"
            val base = name.take(Tunnel.NAME_MAX_LENGTH - suffix.length).trimEnd('-', '.', '_')
            val candidate = base + suffix
            if (!existing.contains(candidate))
                return candidate
            counter++
        }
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
