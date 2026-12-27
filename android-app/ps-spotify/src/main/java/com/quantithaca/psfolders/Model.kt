package com.quantithaca.psfolders

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.quantithaca.spotify.SpotifyError
import java.io.File
import java.io.IOException
import java.text.Collator
import java.text.Normalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException

enum class Kind(val label: String) { ALL("All"), ALBUMS("Albums"), PLAYLISTS("Playlists") }

/** What is selected for moving. */
data class Selection(val folders: Set<Int> = emptySet(), val uris: Set<String> = emptySet()) {
    val size get() = folders.size + uris.size

    fun toggle(folder: Folder) = copy(folders = if (folder.id in folders) folders - folder.id else folders + folder.id)
    fun toggle(item: Item) = copy(uris = if (item.uri in uris) uris - item.uri else uris + item.uri)
}

/** A change that can still be undone by returning to [before]. */
data class Undo(val text: String, val before: Folders)

/** Everything the screens show, and what they can do. */
class Model(app: Application) : AndroidViewModel(app) {
    private val store = FolderStore(app)
    val player = Player(app)

    var items by mutableStateOf(store.loadLibrary())
        private set
    var folders by mutableStateOf(Folders())
        private set
    var undo by mutableStateOf<Undo?>(null)
    var message by mutableStateOf("")
    var loading by mutableStateOf(false)
        private set

    var current by mutableStateOf(TOP)
        private set
    var query by mutableStateOf("")
    var kind by mutableStateOf(Kind.ALL)
    var byArtist by mutableStateOf(false)
    var tiles by mutableStateOf(store.tiles)
        private set
    var selection by mutableStateOf(Selection())
    /** What the page for choosing a folder is open for. */
    var moving by mutableStateOf<Selection?>(null)

    var open by mutableStateOf<Item?>(null)
        private set
    /** Null while loading, or if they can't be shown. */
    var tracks by mutableStateOf<List<Track>?>(null)
        private set
    var tracksNote by mutableStateOf("")
        private set

    private var refreshing: Job? = null

    init {
        try {
            folders = store.loadFolders()
            store.cleanPictures(folders)
        } catch (e: IOException) {
            message = e.message.orEmpty()
        }
        // Spotify limits the number of requests, without saying to how many
        if (Library.client.signedIn(app) && store.libraryAge() > 3_600_000) refresh(quietly = items.isNotEmpty())
    }

    /** With [quietly], a failure isn't shown: the stored library is good enough without internet. */
    fun refresh(quietly: Boolean = false) {
        if (refreshing?.isActive == true) return
        loading = true
        refreshing = attempt {
            try {
                val loaded = withContext(Dispatchers.IO) { Library.load(getApplication()) }
                items = loaded
                message = ""
                store.saveLibrary(loaded)
            } catch (e: IOException) {
                if (!quietly) throw e
                Log.i("Model", "Library not refreshed", e)
            } finally {
                loading = false
            }
        }
    }

    fun finishSignIn(uri: Uri) = attempt {
        if (withContext(Dispatchers.IO) { Library.client.finishSignIn(getApplication(), uri) }) {
            message = ""
            refresh()
        }
    }

    fun disconnect(deleteFolders: Boolean) {
        refreshing?.cancel() // or it would store the library again
        player.disconnect()
        Library.client.signOut(getApplication())
        store.deleteLibrary()
        items = emptyList()
        close()
        go(TOP)
        if (deleteFolders) {
            undo = null
            if (set(Folders())) store.cleanPictures(folders)
        }
    }

    fun showTiles(on: Boolean) {
        tiles = on
        store.tiles = on
    }

    fun go(folder: Int) {
        current = folder
        query = ""
    }

    fun open(item: Item) {
        open = item
        tracks = null
        tracksNote = "Loading…"
        attempt {
            val stored = withContext(Dispatchers.IO) { store.loadTracks(item) }
            if (open == item) tracks = stored // at once; what Spotify says now replaces it
            var note = ""
            val loaded = try {
                withContext(Dispatchers.IO) {
                    Library.tracks(getApplication(), item).also { store.saveTracks(item, it) }
                }
            } catch (e: IOException) {
                val refused = !item.isAlbum && e is SpotifyError && e.status in listOf(403, 404)
                note = when {
                    refused -> "Spotify only lists the songs of your own playlists."
                    stored != null -> "${e.message.orEmpty()} These are the songs from last time."
                    else -> "${e.message.orEmpty()} The songs can't be listed until you open this once with internet."
                }
                stored
            }
            if (open == item) {
                tracks = loaded
                tracksNote = note
            }
        }
    }

    /** Plays [item], from the track at [position] if given. */
    fun play(item: Item, shuffle: Boolean = false, position: Int? = null) = attempt {
        try {
            if (position == null) player.play(item, shuffle) else player.playFrom(item, position)
        } catch (e: RefusedOffline) {
            Log.w("Model", "Opening Spotify instead", e)
            message = "Without internet, music can only be started in Spotify itself. Press play there."
            openInSpotify(item)
        }
    }

    fun openInSpotify(item: Item) {
        try {
            val page = Intent(Intent.ACTION_VIEW, Uri.parse(item.link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            getApplication<Application>().startActivity(page)
        } catch (_: ActivityNotFoundException) {
            message = "Nothing can open Spotify links on this phone."
        }
    }

    fun close() {
        open = null
    }

    fun createFolder(name: String, parent: Int) = change("Created ${name.trim()}", folders.create(name, parent).first)

    fun renameFolder(folder: Folder, name: String) = change("Renamed to ${name.trim()}", folders.rename(folder.id, name))

    /** The folder a picture is being chosen for. */
    var pictureFor by mutableStateOf<Int?>(null)

    fun pictureFile(folder: Folder): File? = folder.picture?.let(store::picture)?.takeIf { it.exists() }

    fun setPicture(uri: Uri) {
        val id = pictureFor ?: return
        pictureFor = null
        attempt {
            val picture = withContext(Dispatchers.IO) { store.addPicture(uri) }
            val folder = folders.find(id) ?: return@attempt
            change("New picture for ${folder.name}", folders.setPicture(id, picture))
        }
    }

    fun removePicture(folder: Folder) = change("Removed the picture of ${folder.name}", folders.setPicture(folder.id, null))

    fun deleteFolder(folder: Folder) {
        if (current == folder.id) go(folder.parent)
        change("Deleted ${folder.name}", folders.delete(folder.id))
    }

    /** Moves what [moving] says to the folder [to], or to a new folder in it called [newFolder]. */
    fun moveTo(to: Int, newFolder: String? = null) {
        val what = moving ?: return
        val (tree, target) = if (newFolder == null) folders to to else folders.create(newFolder, to)
        val moved = tree.move(what.folders, what.uris, target)
        val count = if (what.size == 1) "1 item" else "${what.size} items"
        change("Moved $count to ${moved.pathText(target)}", moved)
        moving = null
        selection = Selection()
    }

    private fun change(text: String, new: Folders) {
        val before = folders
        if (set(new)) undo = Undo(text, before)
    }

    fun undo() {
        val before = undo?.before ?: return
        undo = null
        set(before)
    }

    /** Stores first, so that the screen never shows something that would be gone after a restart. */
    private fun set(new: Folders): Boolean {
        try {
            store.saveFolders(new)
        } catch (e: IOException) {
            message = "Couldn't store the folders. ${e.message.orEmpty()}"
            return false
        }
        folders = new
        if (current != TOP && new.find(current) == null) current = TOP
        selection = selection.copy(folders = selection.folders.filter { new.find(it) != null }.toSet())
        return true
    }

    fun export(uri: Uri) = attempt {
        val exported = folders
        withContext(Dispatchers.IO) {
            val text = store.backup(exported)
            val stream = getApplication<Application>().contentResolver.openOutputStream(uri, "wt")
                ?: throw IOException("Couldn't write the file.")
            stream.use { it.write(text.toByteArray()) }
        }
        message = "Exported ${exported.folders.size} folders."
    }

    fun import(uri: Uri) = attempt {
        val imported = try {
            withContext(Dispatchers.IO) {
                val stream = getApplication<Application>().contentResolver.openInputStream(uri)
                    ?: throw IOException("Couldn't read the file.")
                store.restore(stream.use { it.readBytes().decodeToString() })
            }
        } catch (_: JSONException) {
            throw IOException("This file is not a backup of the folders.")
        }
        change("Imported ${imported.folders.size} folders", imported)
    }

    /** Runs [action] and shows what went wrong, if anything. */
    fun attempt(action: suspend () -> Unit): Job = viewModelScope.launch {
        try {
            action()
        } catch (e: IOException) {
            message = e.message.orEmpty()
        } catch (_: JSONException) {
            message = "Spotify sent an unexpected reply."
        } catch (e: SecurityException) { // a file that can't be opened any more
            message = e.message.orEmpty()
        }
    }

    override fun onCleared() = player.disconnect()
}

/** What a page of the library lists. */
class Listing(val folders: List<Folder>, val items: List<Item>)

/** The contents of [current]; with a [query], all that matches it anywhere. */
fun list(items: List<Item>, folders: Folders, current: Int, query: String, kind: Kind, byArtist: Boolean): Listing {
    val words = plain(query).split(' ').filter { it.isNotEmpty() }
    fun matches(text: String) = plain(text).let { plain -> words.all { it in plain } }
    val collator = Collator.getInstance()
    val byName = Comparator<Item> { a, b -> collator.compare(a.name, b.name) }
    val order = if (byArtist) Comparator<Item> { a, b -> collator.compare(a.by, b.by) }.then(byName) else byName
    return Listing(
        (if (words.isEmpty()) folders.children(current) else folders.folders.filter { matches(it.name) })
            .sortedWith { a, b -> collator.compare(a.name, b.name) },
        items.filter { kind == Kind.ALL || it.isAlbum == (kind == Kind.ALBUMS) }
            .filter { if (words.isEmpty()) folders.folderOf(it.uri) == current else matches("${it.name} ${it.by}") }
            .sortedWith(order),
    )
}

/** Lower case without accents, for searching. */
private fun plain(text: String) =
    Normalizer.normalize(text, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()
