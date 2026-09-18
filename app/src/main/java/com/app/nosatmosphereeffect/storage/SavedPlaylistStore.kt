package com.app.nosatmosphereeffect.storage

import java.io.File
import java.io.IOException
import java.io.StringWriter
import java.security.MessageDigest
import java.util.Properties
import java.util.UUID

internal data class SavedPlaylist(
    val id: String,
    val name: String,
    val mode: String,
    val rotationMinutes: Long,
    val fingerprint: String
)

/** Immutable image snapshots; names can change without changing an editor's source files. */
internal class SavedPlaylistStore(private val root: File) {
    fun list(): List<SavedPlaylist> = root.listFiles().orEmpty()
        .filter { it.isDirectory && !it.name.startsWith(".") }
        .mapNotNull { directory ->
            try { read(directory.name) } catch (_: Exception) { null }
        }.sortedBy { it.name.lowercase() }

    fun directory(id: String): File {
        require(UUID.fromString(id).toString() == id) { "Invalid playlist ID" }
        return File(root, id)
    }

    fun read(id: String): SavedPlaylist {
        val properties = Properties().apply {
            File(directory(id), "playlist.properties").inputStream().use { load(it) }
        }
        val mode = properties.getProperty("mode")
        collectionNames(mode) // Validate before exposing paths to an editor.
        return SavedPlaylist(id, properties.getProperty("name"), mode,
            properties.getProperty("rotation").toLong().coerceAtLeast(0),
            properties.getProperty("fingerprint"))
    }

    fun save(source: File, mode: String, rotationMinutes: Long, name: String? = null): SavedPlaylist {
        val names = collectionNames(mode)
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update("$mode:$rotationMinutes".toByteArray())
        val files = names.flatMap { collection ->
            val directory = File(source, collection)
            if (!directory.isDirectory && !collection.endsWith("originals")) {
                throw IOException("Missing playlist collection: $collection")
            }
            directory.walkTopDown().filter { it.isFile }.toList()
        }.sortedBy { it.relativeTo(source).path }
        if (files.none { it.name.startsWith("wallpaper_") }) throw IOException("Playlist is empty")
        files.forEach { file ->
            digest.update(file.relativeTo(source).path.toByteArray())
            digest.update(file.length().toString().toByteArray())
            file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
        }
        val fingerprint = digest.digest().joinToString("") { "%02x".format(it) }
        list().firstOrNull { it.fingerprint == fingerprint }?.let { existing ->
            return if (name == null) existing else rename(existing.id, name)
        }
        val id = UUID.randomUUID().toString()
        val staged = File(root, ".$id.staged")
        val saved = SavedPlaylist(id, name?.trim()?.takeIf { it.isNotEmpty() }
            ?: "${if (mode == "theme") "Theme playlist" else "Playlist"} ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())}",
            mode, rotationMinutes.coerceAtLeast(0), fingerprint)
        try {
            FileTransactions.prepareEmptyDirectory(staged)
            names.forEach { collection ->
                val sourceDirectory = File(source, collection)
                val destination = File(staged, collection)
                if (!sourceDirectory.exists() && collection.endsWith("originals")) {
                    FileTransactions.prepareEmptyDirectory(destination)
                } else if (!sourceDirectory.copyRecursively(destination)) {
                    throw IOException("Could not copy playlist")
                }
            }
            write(staged, saved)
            FileTransactions.moveReplacing(staged, directory(id))
            return saved
        } finally {
            FileTransactions.deleteRecursively(staged)
        }
    }

    fun rename(id: String, name: String): SavedPlaylist {
        require(name.isNotBlank()) { "Enter a playlist name" }
        val saved = read(id).copy(name = name.trim())
        write(directory(id), saved)
        return saved
    }

    fun delete(id: String) = FileTransactions.deleteRecursively(directory(id))

    private fun write(directory: File, saved: SavedPlaylist) {
        val properties = Properties().apply {
            setProperty("name", saved.name)
            setProperty("mode", saved.mode)
            setProperty("rotation", saved.rotationMinutes.toString())
            setProperty("fingerprint", saved.fingerprint)
        }
        val text = StringWriter().also { properties.store(it, null) }.toString()
        FileTransactions.writeTextAtomically(File(directory, "playlist.properties"), text)
    }

    companion object {
        fun collectionNames(mode: String): List<String> = when (mode) {
            "standard" -> listOf("playlist", "playlist_originals")
            "theme" -> listOf("playlist_light", "playlist_light_originals", "playlist_dark", "playlist_dark_originals")
            else -> throw IllegalArgumentException("Unsupported playlist mode: $mode")
        }
    }
}
