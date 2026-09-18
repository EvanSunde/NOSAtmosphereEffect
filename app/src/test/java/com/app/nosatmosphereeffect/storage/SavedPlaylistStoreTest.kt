package com.app.nosatmosphereeffect.storage

import java.io.File
import java.io.IOException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SavedPlaylistStoreTest {
    @get:Rule val temporaryFolder = TemporaryFolder()
    private val root get() = temporaryFolder.root
    private fun store() = SavedPlaylistStore(File(root, "saved"))

    private fun collection(source: File, mode: String, image: String) {
        SavedPlaylistStore.collectionNames(mode).forEach { name ->
            File(source, name).apply { mkdirs() }.also { directory ->
                File(directory, if (name.endsWith("originals")) "original_0.jpg" else "wallpaper_0.jpg")
                    .writeText(image)
                if (!name.endsWith("originals")) File(directory, "metadata.json").writeText("crop:$image")
            }
        }
    }

    @Test fun `multiple named playlists survive replacement and single image cleanup`() {
        val active = File(root, "active")
        collection(active, "standard", "first")
        val first = store().save(active, "standard", 15, "Nature")
        collection(active, "standard", "second")
        val second = store().save(active, "standard", 30, "Space")
        active.deleteRecursively() // Same destructive cleanup used by single image mode.
        val reopened = store()
        assertEquals(setOf("Nature", "Space"), reopened.list().map { it.name }.toSet())
        assertEquals("first", File(reopened.directory(first.id), "playlist/wallpaper_0.jpg").readText())
        assertEquals("crop:first", File(reopened.directory(first.id), "playlist/metadata.json").readText())
        assertEquals("second", File(reopened.directory(second.id), "playlist_originals/original_0.jpg").readText())
        assertEquals(15L, reopened.read(first.id).rotationMinutes)
    }

    @Test fun `theme snapshots retain both collections and originals`() {
        val active = File(root, "active")
        collection(active, "theme", "theme image")
        val saved = store().save(active, "theme", 5, "Day and night")
        active.deleteRecursively()
        SavedPlaylistStore.collectionNames("theme").forEach {
            assertTrue(File(store().directory(saved.id), it).isDirectory)
        }
        assertEquals("theme", store().read(saved.id).mode)
    }

    @Test fun `automatic preservation deduplicates unchanged collections and retains names`() {
        val active = File(root, "active")
        collection(active, "standard", "image")
        val first = store().save(active, "standard", 0, "Favorites")
        assertEquals(first.id, store().save(active, "standard", 0).id)
        assertEquals("Favorites", store().list().single().name)
        store().rename(first.id, "Renamed")
        assertEquals("Renamed", store().read(first.id).name)
    }

    @Test fun `deleting one playlist cannot remove others or active files`() {
        val active = File(root, "active")
        collection(active, "standard", "first")
        val first = store().save(active, "standard", 0)
        collection(active, "standard", "second")
        val second = store().save(active, "standard", 0)
        store().delete(first.id)
        assertEquals(second.id, store().list().single().id)
        assertEquals("second", File(active, "playlist/wallpaper_0.jpg").readText())
        assertThrows(IllegalArgumentException::class.java) { store().delete("../active") }
    }

    @Test fun `failed saves leave existing snapshots intact and publish no partial collection`() {
        val active = File(root, "active")
        collection(active, "standard", "image")
        val saved = store().save(active, "standard", 0)
        assertThrows(IOException::class.java) { store().save(active, "theme", 0) }
        File(store().directory(saved.id).parentFile, ".unfinished.staged").mkdirs()
        assertEquals(saved.id, store().list().single().id)
    }

    @Test fun `legacy playlist without originals is preserved`() {
        val active = File(root, "active")
        collection(active, "standard", "legacy")
        File(active, "playlist_originals").deleteRecursively()
        val saved = store().save(active, "standard", 0)
        assertEquals("legacy", File(store().directory(saved.id), "playlist/wallpaper_0.jpg").readText())
        assertTrue(File(store().directory(saved.id), "playlist_originals").isDirectory)
    }
}
