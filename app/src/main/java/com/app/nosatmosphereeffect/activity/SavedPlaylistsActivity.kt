package com.app.nosatmosphereeffect.activity

import android.content.ClipData
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.app.nosatmosphereeffect.storage.SavedPlaylist
import com.app.nosatmosphereeffect.storage.SavedPlaylists
import com.app.nosatmosphereeffect.storage.WallpaperStorageCoordinator
import com.app.nosatmosphereeffect.ui.theme.AtmoEngineTheme
import java.util.concurrent.Executors

class SavedPlaylistsActivity : ComponentActivity() {
    private val ioExecutor = Executors.newSingleThreadExecutor()
    private var playlists by mutableStateOf<List<SavedPlaylist>>(emptyList())
    private var busy by mutableStateOf(false)
    private var error by mutableStateOf<String?>(null)

    private val pickImages = registerForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) {
            startActivity(Intent(this, PlaylistEditorActivity::class.java).apply {
                data = uris.first()
                clipData = ClipData.newUri(contentResolver, "Images", uris.first()).also { clip ->
                    uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
                }
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                putExtra("EFFECT_ID", intent.getStringExtra("EFFECT_ID") ?: "ORIGINAL")
            })
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AtmoEngineTheme {
                var rename by remember { mutableStateOf<SavedPlaylist?>(null) }
                var deleting by remember { mutableStateOf<SavedPlaylist?>(null) }
                var name by remember { mutableStateOf("") }
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.safeDrawingPadding().padding(20.dp)) {
                        TextButton(onClick = { finish() }) { Text("Back") }
                        Text("Saved playlists", style = MaterialTheme.typography.headlineMedium)
                        Text("Playlists are saved automatically when applied or replaced. Open one to review it, then tap Apply.",
                            modifier = Modifier.padding(vertical = 12.dp))
                        TextButton(enabled = !busy, onClick = { pickImages.launch("image/*") }) { Text("New playlist") }
                        TextButton(enabled = !busy, onClick = {
                            startActivity(Intent(this@SavedPlaylistsActivity, ThemePlaylistEditorActivity::class.java).apply {
                                putExtra("EFFECT_ID", intent.getStringExtra("EFFECT_ID") ?: "ORIGINAL")
                            })
                        }) { Text("New theme playlists") }
                        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        if (!busy && playlists.isEmpty()) {
                            Text("No saved playlists yet. Create and apply a playlist to save it here.")
                        }
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(playlists, key = { it.id }) { playlist ->
                                Card(Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(16.dp)) {
                                        Text(playlist.name, style = MaterialTheme.typography.titleMedium)
                                        Text(if (playlist.mode == "theme") "Light and dark playlists" else "Standard playlist")
                                        Row {
                                            TextButton(enabled = !busy, onClick = { open(playlist) }) { Text("Open") }
                                            TextButton(enabled = !busy, onClick = {
                                                name = playlist.name
                                                rename = playlist
                                            }) { Text("Rename") }
                                            TextButton(enabled = !busy, onClick = { deleting = playlist }) { Text("Delete") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                rename?.let { playlist ->
                    AlertDialog(onDismissRequest = { rename = null }, title = { Text("Playlist name") },
                        text = { OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true) },
                        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = {
                            val newName = name
                            rename = null
                            update { SavedPlaylists.store(this).rename(playlist.id, newName) }
                        }) { Text("Save") } },
                        dismissButton = { TextButton(onClick = { rename = null }) { Text("Cancel") } })
                }
                deleting?.let { playlist ->
                    AlertDialog(onDismissRequest = { deleting = null }, title = { Text("Delete saved playlist?") },
                        text = { Text("Delete “${playlist.name}”? Your currently applied wallpaper will keep running.") },
                        confirmButton = { TextButton(onClick = {
                            deleting = null
                            update { SavedPlaylists.store(this).delete(playlist.id) }
                        }) { Text("Delete") } },
                        dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } })
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        update {
            // Import pre-upgrade collections once; do not recreate an explicitly deleted copy on resume.
            val root = java.io.File(filesDir, "saved_playlists")
            if (!root.exists()) {
                SavedPlaylists.preserveCurrent(this)
                if (!root.exists() && !root.mkdirs()) throw java.io.IOException("Could not create saved playlists")
            }
        }
    }

    private fun update(operation: () -> Unit) {
        if (busy) return
        busy = true
        error = null
        ioExecutor.execute {
            try {
                val updated = WallpaperStorageCoordinator.runExclusive {
                    operation()
                    SavedPlaylists.store(this).list()
                }
                runOnUiThread {
                    if (!isDestroyed) {
                        playlists = updated
                        busy = false
                    }
                }
            } catch (failure: Exception) {
                android.util.Log.e("SavedPlaylists", "Could not access saved playlists", failure)
                runOnUiThread {
                    if (!isDestroyed) {
                        error = "Could not access saved playlists. Check available storage and try again."
                        busy = false
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        // Let an in-flight snapshot finish publishing atomically.
        ioExecutor.shutdown()
        super.onDestroy()
    }

    private fun open(playlist: SavedPlaylist) {
        val target = if (playlist.mode == "theme") ThemePlaylistEditorActivity::class.java
            else PlaylistEditorActivity::class.java
        startActivity(Intent(this, target).apply {
            putExtra("EDIT_EXISTING", true)
            putExtra("EFFECT_ID", intent.getStringExtra("EFFECT_ID") ?: "ORIGINAL")
            putExtra(SavedPlaylists.EXTRA_ID, playlist.id)
        })
    }
}
