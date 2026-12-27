package com.quantithaca.psfolders

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.os.Looper
import androidx.activity.compose.setContent
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ActivityScenario
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.request.allowHardware
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Copied into a throwaway project by render.sh. Spotify itself is not there, so the library is made up. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w360dp-h740dp-xhdpi")
class FoldersRenderTest {
    @get:Rule
    val rule = createEmptyComposeRule()

    private val app: Context get() = RuntimeEnvironment.getApplication()
    private lateinit var activity: MainActivity
    private val model get() = activity.model

    private fun item(kind: String, id: Int, name: String, by: String) = Item("spotify:$kind:$id", name, by, null, 9)
    private val library = listOf(
        item("album", 1, "Kind of Blue", "Miles Davis"),
        item("album", 2, "Blue Train", "John Coltrane"),
        item("album", 3, "Abbey Road", "The Beatles"),
        item("playlist", 4, "Slow mornings", "Me"),
        item("playlist", 5, "Dinner jazz", "Me"),
    )

    /** In one test, as Android's view model factory would give later ones the first one's application. */
    @OptIn(DelicateCoilApi::class)
    @Test
    fun screens() {
        // Screenshots are drawn in software, which may leave out pictures kept in graphics memory
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(app).allowHardware(false).build())
        for (part in listOf(::signsIn, ::filesMusic, ::showsAlbumAndPlayer)) {
            app.filesDir.listFiles()?.forEach { it.delete() }
            part()
        }
    }

    /** Also lets work return from background threads, which the Compose rule doesn't know about. */
    private fun waitFor(condition: () -> Boolean) = rule.waitUntil(5_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    private fun launch(): ActivityScenario<MainActivity> =
        ActivityScenario.launch(MainActivity::class.java).onActivity { activity = it }

    private fun picture(): Bitmap = rule.runOnUiThread {
        val view = activity.window.decorView
        Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
    }

    private fun screenshot(name: String) {
        rule.waitForIdle()
        picture().let { bitmap ->
            File(System.getProperty("out"), "$name.png").outputStream().use {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
    }

    private fun tap(text: String) = rule.onNodeWithText(text).performClick()

    private fun signsIn() {
        launch().use {
            screenshot("folders-start")
            tap("Connect Spotify")
            val page = shadowOf(activity).nextStartedActivity.data!!
            assertEquals("accounts.spotify.com", page.host)
            assertEquals(Library.REDIRECT_URI, page.getQueryParameter("redirect_uri"))
        }
    }

    private fun filesMusic() {
        FolderStore(app).saveLibrary(library)
        launch().use {
            screenshot("folders-empty")
            // Not through the dialogs for names: in Robolectric, a dialog with a text field never comes to rest
            rule.runOnUiThread { model.createFolder("Jazz", TOP) }
            rule.onNodeWithText("Jazz").assertExists()

            rule.onNodeWithText("Kind of Blue").performTouchInput { longClick() }
            tap("Dinner jazz")
            screenshot("folders-selecting")
            tap("Move")
            screenshot("folders-move")
            tap("Jazz")
            rule.onNodeWithText("Moved 2 items to Jazz").assertExists()
            rule.onNodeWithText("Unsorted · 3").assertExists()
            tap("Undo")
            rule.onNodeWithText("Unsorted · 5").assertExists()

            // Again, into a new folder inside Jazz
            rule.onNodeWithText("Blue Train").performTouchInput { longClick() }
            tap("Kind of Blue")
            tap("Move")
            rule.onNodeWithContentDescription("New folder in Jazz").assertExists()
            rule.runOnUiThread { model.moveTo(1, newFolder = "Fifties") }
            screenshot("folders-moved")
            tap("Jazz")
            tap("Fifties")
            rule.onNodeWithText("Blue Train").assertExists()
            screenshot("folders-inside")

            rule.runOnUiThread { model.renameFolder(model.folders.find(2)!!, "1950s") }
            rule.onNodeWithText("1950s").assertExists()
            rule.runOnUiThread { activity.onBackPressedDispatcher.onBackPressed() }
            assertEquals("Jazz", model.folders.find(model.current)?.name)
            rule.onNode(hasSetTextAction()).performTextInput("davis")
            rule.onNodeWithText("Album · Miles Davis · Jazz › 1950s").assertExists()
            screenshot("folders-search")
        }
        val stored = FolderStore(app).loadFolders()
        launch().use {
            assertEquals(stored, model.folders) // still there after a restart
            assertEquals(2, stored.places.size)

            // A wide picture: red, with a blue square in the middle that should be what remains
            val image = File(app.cacheDir, "wide.png")
            val wide = Bitmap.createBitmap(1200, 400, Bitmap.Config.ARGB_8888)
            Canvas(wide).run {
                drawColor(Color.RED)
                clipRect(400, 0, 800, 400)
                drawColor(Color.BLUE)
            }
            image.outputStream().use { wide.compress(Bitmap.CompressFormat.PNG, 100, it) }
            rule.runOnUiThread {
                model.pictureFor = 1
                model.setPicture(Uri.fromFile(image))
            }
            waitFor { model.folders.find(1)?.picture != null }
            val withPicture = model.folders
            val file = model.pictureFile(withPicture.find(1)!!)!!
            val small = BitmapFactory.decodeFile(file.path)
            assertEquals(400 to 400, small.width to small.height)
            for (x in listOf(5, 200, 395)) assertTrue(Color.blue(small.getPixel(x, 200)) > 200)
            // The image loader works in the background; look for the blue on the screen, next to the name
            val row = rule.onNodeWithText("Jazz").fetchSemanticsNode().boundsInWindow
            waitFor {
                rule.waitForIdle()
                Thread.sleep(50)
                Color.blue(picture().getPixel(80, row.center.y.toInt())) > 200
            }
            screenshot("folders-picture")

            rule.onNodeWithContentDescription("More").performClick()
            tap("Folder style")
            tap("Tiles with large pictures")
            assertTrue(FolderStore(app).tiles)
            rule.onNodeWithText("(1)", substring = true).assertExists()
            rule.runOnUiThread { for (name in listOf("Rock", "Classical music for work", "Dinner")) model.createFolder(name, TOP) }
            waitFor {
                rule.waitForIdle()
                Thread.sleep(50)
                screenshot("folders-tiles")
                Color.blue(picture().getPixel(500, 560)) > 200 || Color.blue(picture().getPixel(60, 800)) > 200
            }
            rule.onNodeWithText("Rock").performTouchInput { longClick() }
            assertEquals(1, model.selection.folders.size)
            screenshot("folders-tiles-selecting")
            tap("Cancel")
            tap("Jazz")
            assertEquals(1, model.current)
            rule.runOnUiThread {
                model.go(TOP)
                for (folder in model.folders.folders.filter { it.id > 2 }) model.deleteFolder(folder)
            }
            assertEquals(withPicture, model.folders)

            val backup = Uri.fromFile(File(app.cacheDir, "backup.json"))
            rule.runOnUiThread { model.export(backup) }
            waitFor { model.message.startsWith("Exported 2") }
            rule.runOnUiThread { model.disconnect(deleteFolders = true) }
            assertTrue(FolderStore(app).loadFolders().folders.isEmpty())
            assertFalse(file.exists())
            rule.runOnUiThread { model.import(backup) }
            waitFor { model.folders == withPicture }
            assertTrue(file.exists())
        }
    }

    private fun showsAlbumAndPlayer() {
        FolderStore(app).saveLibrary(library)
        launch().use {
            tap("Kind of Blue") // without a sign-in, the songs can't be loaded
            waitFor { model.tracksNote.startsWith("Please sign in to Spotify. The songs can't be listed") }
            tap("Play")
            waitFor { model.message == "The Spotify app is not installed." } // true for Robolectric
            screenshot("folders-album")
            // Songs remembered from an earlier visit are listed anyway
            val songs = listOf(Track(0, "Come Together", "The Beatles"), Track(2, "Something", "The Beatles"))
            FolderStore(app).saveTracks(library[2], songs)
            rule.runOnUiThread { model.open(library[2]) }
            waitFor { model.tracksNote.endsWith("These are the songs from last time.") }
            assertEquals(songs, model.tracks)
            rule.onNodeWithText("Something").assertExists()
            screenshot("folders-offline")
            tap("Open in Spotify")
            val opened = shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity
            assertEquals("https://open.spotify.com/album/3", opened.dataString)
            var action: Control? = null
            var tapped = false
            rule.runOnUiThread {
                activity.setContent { MiniPlayerBar("So What", "Miles Davis", false, true, onOpen = { tapped = true }) { action = it } }
            }
            rule.onNodeWithContentDescription("Pause").performClick()
            assertEquals(Control.PAUSE, action)
            assertFalse(tapped)
            tap("So What")
            assertTrue(tapped)
            screenshot("folders-player")
        }
    }
}
