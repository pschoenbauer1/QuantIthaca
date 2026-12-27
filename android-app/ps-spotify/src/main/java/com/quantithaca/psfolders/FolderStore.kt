package com.quantithaca.psfolders

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Rect
import android.net.Uri
import android.util.AtomicFile
import android.util.Base64
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.UUID
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Keeps the folders, and separately a copy of the library, which can be fetched again at any time. */
class FolderStore(context: Context) {
    private val folders = File(context.filesDir, "folders.json")
    private val pictures = File(context.filesDir, "pictures")
    private val resolver = context.contentResolver
    private val settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val tracks = File(context.filesDir, "tracks")
    private val library = File(context.filesDir, "library.json")

    /** Throws an IOException if the file is damaged; a copy of it is kept then. */
    fun loadFolders(): Folders {
        val text = read(folders) ?: return Folders()
        return try {
            Folders.fromJson(JSONObject(text))
        } catch (e: JSONException) {
            folders.copyTo(File(folders.path + ".damaged"), overwrite = true)
            throw IOException("The stored folders are damaged. Import a backup if you have one.", e)
        }
    }

    fun saveFolders(value: Folders) = write(folders, value.toJson().toString())

    /** Whether folders are shown as large pictures instead of a list. */
    var tiles: Boolean
        get() = settings.getBoolean("tiles", false)
        set(value) = settings.edit().putBoolean("tiles", value).apply()

    fun picture(name: String) = File(pictures, name)

    /** Stores a small square copy of the image at [uri] and returns its name. Blocking. */
    fun addPicture(uri: Uri): String {
        val source = ImageDecoder.createSource(resolver, uri)
        val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val (width, height) = info.size.width to info.size.height
            val shorter = minOf(width, height)
            val side = minOf(shorter, 512) // sharp enough for a tile
            val newWidth = (width.toLong() * side / shorter).toInt()
            val newHeight = (height.toLong() * side / shorter).toInt()
            decoder.setTargetSize(newWidth, newHeight)
            val left = (newWidth - side) / 2
            val top = (newHeight - side) / 2
            decoder.crop = Rect(left, top, left + side, top + side)
        }
        val bytes = ByteArrayOutputStream()
        @Suppress("DEPRECATION") // its successor needs Android 11
        bitmap.compress(Bitmap.CompressFormat.WEBP, 85, bytes)
        return "${UUID.randomUUID()}.webp".also { savePicture(it, bytes.toByteArray()) }
    }

    private fun savePicture(name: String, bytes: ByteArray) {
        pictures.mkdirs()
        picture(name).writeBytes(bytes)
    }

    /** Deletes pictures no folder has. Only when nothing can be undone any more, as that could need them again. */
    fun cleanPictures(folders: Folders) {
        val used = folders.folders.mapNotNull { it.picture }.toSet()
        pictures.listFiles()?.filter { it.name !in used }?.forEach { it.delete() }
    }

    /** The folders with their pictures, as one text. Blocking. */
    fun backup(folders: Folders): String {
        val images = JSONObject()
        for (name in folders.folders.mapNotNull { it.picture }) {
            val file = picture(name)
            if (file.exists()) images.put(name, Base64.encodeToString(file.readBytes(), Base64.NO_WRAP))
        }
        return folders.toJson().put("pictures", images).toString(2)
    }

    /** Reads what [backup] wrote, and stores the pictures. Blocking. */
    fun restore(text: String): Folders {
        val json = JSONObject(text)
        val folders = Folders.fromJson(json)
        val images = json.optJSONObject("pictures") ?: return folders // from before there were pictures
        for (name in folders.folders.mapNotNull { it.picture }) {
            val image = images.optString(name).ifEmpty { null } ?: continue
            try {
                savePicture(name, Base64.decode(image, Base64.DEFAULT))
            } catch (e: IllegalArgumentException) {
                throw JSONException("Damaged picture $name: ${e.message}")
            }
        }
        return folders
    }

    fun loadLibrary(): List<Item> = try {
        val list = JSONArray(read(library) ?: "[]")
        (0 until list.length()).map { itemFromJson(list.getJSONObject(it)) }
    } catch (e: JSONException) {
        Log.w("FolderStore", "Ignoring the stored library", e)
        emptyList()
    }

    fun saveLibrary(items: List<Item>) = write(library, JSONArray(items.map { it.toJson() }).toString())

    /** Milliseconds since the library was fetched; very long if it never was. */
    fun libraryAge(): Long = System.currentTimeMillis() - library.lastModified()

    /** The songs of [item] when it was last opened, for when there is no internet; null if it never was. */
    fun loadTracks(item: Item): List<Track>? = try {
        read(trackFile(item))?.let { text ->
            val list = JSONArray(text)
            (0 until list.length()).map(list::getJSONObject)
                .map { Track(it.getInt("position"), it.getString("name"), it.getString("by")) }
        }
    } catch (e: JSONException) {
        Log.w("FolderStore", "Ignoring stored songs", e)
        null
    }

    fun saveTracks(item: Item, list: List<Track>) {
        tracks.mkdirs()
        val json = list.map { JSONObject().put("position", it.position).put("name", it.name).put("by", it.by) }
        write(trackFile(item), JSONArray(json).toString())
    }

    private fun trackFile(item: Item) = File(tracks, item.uri.replace(Regex("[^A-Za-z0-9]"), "_") + ".json")

    /** Everything that came from Spotify. */
    fun deleteLibrary() {
        AtomicFile(library).delete()
        tracks.deleteRecursively()
    }

    private fun read(file: File): String? = try {
        AtomicFile(file).readFully().decodeToString()
    } catch (_: FileNotFoundException) {
        null
    }

    private fun write(file: File, text: String) {
        val atomic = AtomicFile(file)
        val stream = atomic.startWrite()
        try {
            stream.write(text.toByteArray())
            atomic.finishWrite(stream)
        } catch (e: IOException) {
            atomic.failWrite(stream)
            throw e
        }
    }
}

fun Item.toJson(): JSONObject = JSONObject()
    .put("uri", uri).put("name", name).put("by", by).put("cover", cover ?: "").put("songs", songs)

fun itemFromJson(json: JSONObject) = Item(
    json.getString("uri"), json.getString("name"), json.getString("by"),
    json.getString("cover").ifEmpty { null }, json.getInt("songs"),
)
