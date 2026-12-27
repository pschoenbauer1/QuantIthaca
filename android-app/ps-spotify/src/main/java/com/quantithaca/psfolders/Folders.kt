package com.quantithaca.psfolders

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** The top level, which also holds everything that isn't in a folder. */
const val TOP = 0

/** [picture] is the name of a file kept by FolderStore. */
data class Folder(val id: Int, val name: String, val parent: Int = TOP, val picture: String? = null)

/** Also keeps an imported file from naming anything outside the folder for pictures. */
val PICTURE_NAME = Regex("[0-9a-f-]+\\.webp")

/**
 * The folder tree and what is where. Immutable: every change returns a new one, so undoing is going back to the old.
 * [places] maps the URIs of albums and playlists to folder ids. It keeps those that have disappeared from Spotify,
 * so that they return to their folder when saved there again.
 */
data class Folders(
    val folders: List<Folder> = emptyList(),
    val places: Map<String, Int> = emptyMap(),
    /** Folders things were last moved to, the latest first. */
    val recent: List<Int> = emptyList(),
) {
    private val byId = folders.associateBy { it.id }

    fun find(id: Int): Folder? = byId[id]

    fun folderOf(uri: String): Int = places[uri] ?: TOP

    fun children(id: Int): List<Folder> = folders.filter { it.parent == id }

    /** From the outermost folder to [id] itself; empty for the top level. */
    fun path(id: Int): List<Folder> = generateSequence(byId[id]) { byId[it.parent] }.toList().asReversed()

    fun pathText(id: Int): String = path(id).joinToString(" › ") { it.name }.ifEmpty { "Unsorted" }

    /** False inside one of the [moving] folders. */
    fun canMove(moving: Set<Int>, to: Int): Boolean = path(to).none { it.id in moving }

    /** Returns the id of the new folder as well. */
    fun create(name: String, parent: Int): Pair<Folders, Int> {
        require(parent == TOP || parent in byId)
        val id = (folders.maxOfOrNull { it.id } ?: TOP) + 1
        return copy(folders = folders + Folder(id, name.trim(), parent)) to id
    }

    fun rename(id: Int, name: String): Folders =
        copy(folders = folders.map { if (it.id == id) it.copy(name = name.trim()) else it })

    fun setPicture(id: Int, picture: String?): Folders =
        copy(folders = folders.map { if (it.id == id) it.copy(picture = picture) else it })

    fun move(moving: Set<Int>, uris: Set<String>, to: Int): Folders {
        require((to == TOP || to in byId) && canMove(moving, to))
        return copy(
            folders = folders.map { if (it.id in moving) it.copy(parent = to) else it },
            places = if (to == TOP) places - uris else places + uris.associateWith { to },
            recent = if (to == TOP) recent else (listOf(to) + recent).distinct().take(4),
        )
    }

    /** Removes the folder; what was in it moves up a level. */
    fun delete(id: Int): Folders {
        val parent = byId[id]?.parent ?: return this
        val moved = if (parent == TOP) places.filterValues { it != id } else places.mapValues { if (it.value == id) parent else it.value }
        return Folders(
            folders.filter { it.id != id }.map { if (it.parent == id) it.copy(parent = parent) else it },
            moved,
            recent - id,
        )
    }

    fun toJson(): JSONObject = JSONObject()
        .put("folders", JSONArray(folders.map(::folderToJson)))
        .put("places", JSONObject(places))
        .put("recent", JSONArray(recent))

    private fun folderToJson(folder: Folder) =
        JSONObject().put("id", folder.id).put("name", folder.name).put("parent", folder.parent).apply {
            if (folder.picture != null) put("picture", folder.picture)
        }

    companion object {
        /** Throws a JSONException unless [json] is a proper tree, as it may come from any file the user picks. */
        fun fromJson(json: JSONObject): Folders {
            val list = json.getJSONArray("folders")
            val folders = (0 until list.length()).map(list::getJSONObject)
                .map { Folder(it.getInt("id"), it.getString("name"), it.getInt("parent"), it.optString("picture").takeIf(PICTURE_NAME::matches)) }
            val parents = folders.associate { it.id to it.parent }
            if (parents.size != folders.size || TOP in parents) throw JSONException("Folder ids are not unique")
            for (folder in folders) {
                var id = folder.id
                var steps = 0
                while (id != TOP) {
                    id = parents[id] ?: throw JSONException("Folder $id is missing")
                    if (++steps > folders.size) throw JSONException("Folder ${folder.id} is inside itself")
                }
            }
            val places = json.getJSONObject("places")
            val recent = json.optJSONArray("recent") ?: JSONArray()
            return Folders(
                folders,
                places.keys().asSequence().associateWith(places::getInt).filterValues { it in parents },
                (0 until recent.length()).map(recent::getInt).filter { it in parents },
            )
        }
    }
}
