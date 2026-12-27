package com.quantithaca.psfolders

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage

@Composable
fun FolderPage(model: Model) {
    val context = LocalContext.current
    val signedIn = Library.client.signedIn(context)
    val folders = model.folders
    val selecting = model.selection.size > 0
    val searching = model.query.isNotBlank()

    BackHandler(selecting || searching || model.current != TOP) {
        when {
            selecting -> model.selection = Selection()
            searching -> model.query = ""
            else -> model.go(folders.find(model.current)?.parent ?: TOP)
        }
    }
    if (!signedIn && model.items.isEmpty()) return ConnectPage()

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) {
        if (it != null) model.setPicture(it)
    }
    val choosePicture = { folder: Folder ->
        model.pictureFor = folder.id
        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
    val listing = remember(model.items, folders, model.current, model.query, model.kind, model.byArtist) {
        list(model.items, folders, model.current, model.query, model.kind, model.byArtist)
    }
    Column(Modifier.fillMaxSize()) {
        if (selecting) SelectionBar(model, listing) else TitleBar(model, choosePicture)
        if (!signedIn) {
            Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Spotify wants you to sign in again.", Modifier.weight(1f), fontSize = 14.sp)
                TextButton(onClick = { Library.client.signIn(context) }) { Text("Connect") }
            }
        }
        if (model.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        OutlinedTextField(
            value = model.query,
            onValueChange = { model.query = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            placeholder = { Text("Search your library") },
            singleLine = true,
            trailingIcon = if (model.query.isEmpty()) null else {
                { TextButton(onClick = { model.query = "" }) { Text("Clear") } }
            },
        )
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (kind in Kind.entries) {
                FilterChip(model.kind == kind, onClick = { model.kind = kind }, label = { Text(kind.label) })
            }
            FilterChip(model.byArtist, onClick = { model.byArtist = !model.byArtist }, label = { Text("Sort by artist") })
        }
        key(model.current, searching) { Listing(model, listing, selecting, searching, choosePicture) } // each starts at its top
    }
}

@Composable
private fun Listing(
    model: Model,
    listing: Listing,
    selecting: Boolean,
    searching: Boolean,
    onPicture: (Folder) -> Unit,
) {
    val folders = model.folders
    val columns = (LocalConfiguration.current.screenWidthDp / 120).coerceAtLeast(2)
    val counts = remember(folders, model.items) {
        (folders.folders.map { it.parent } + model.items.map { folders.folderOf(it.uri) }).groupingBy { it }.eachCount()
    }
    fun inside(folder: Folder) = counts[folder.id] ?: 0
    LazyColumn(Modifier.fillMaxSize(), rememberLazyListState()) {
        if (listing.folders.isNotEmpty()) {
            item(key = "folders") {
                SectionTitle("Folders · ${listing.folders.size}")
            }
        }
        if (model.tiles && !searching) { // search results need room to say where a folder is
            items(listing.folders.chunked(columns), key = { "tiles ${it.first().id}" }) { row ->
                Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (folder in row) FolderTile(model, folder, inside(folder), selecting, onPicture, Modifier.weight(1f))
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        } else {
            items(listing.folders, key = { it.id }) { folder ->
                val detail = if (searching && folder.parent != TOP) folders.pathText(folder.parent) else "${inside(folder)} inside"
                Line(
                    folder.name, detail,
                    selected = if (selecting) folder.id in model.selection.folders else null,
                    onClick = { if (selecting) model.selection = model.selection.toggle(folder) else model.go(folder.id) },
                    onLongClick = { model.selection = model.selection.toggle(folder) },
                    picture = { FolderPicture(model, folder) },
                    action = { FolderMenu(model, folder, onPicture) },
                )
            }
        }
        val unsorted = model.current == TOP && !searching
        if (unsorted || listing.items.isNotEmpty()) {
            item(key = "music") {
                Column(Modifier.padding(top = if (listing.folders.isEmpty()) 0.dp else 28.dp)) {
                    SectionTitle("${if (unsorted) "Unsorted" else "Albums and playlists"} · ${listing.items.size}")
                    if (unsorted && folders.folders.isEmpty()) {
                        Box(Modifier.padding(horizontal = 16.dp)) {
                            Detail("Tap New folder, then press and hold an album or playlist to move it.", lines = 2)
                        }
                    }
                }
            }
        }
        items(listing.items, key = { it.uri }) { item ->
            val kind = if (item.isAlbum) "Album" else "Playlist"
            val place = if (searching) folders.pathText(folders.folderOf(item.uri)) else ""
            Line(
                item.name, listOf(kind, item.by, place).filter { it.isNotEmpty() }.joinToString(" · "),
                selected = if (selecting) item.uri in model.selection.uris else null,
                onClick = { if (selecting) model.selection = model.selection.toggle(item) else model.open(item) },
                onLongClick = { model.selection = model.selection.toggle(item) },
                picture = { Cover(item, 48.dp) },
            )
        }
        if (listing.folders.isEmpty() && listing.items.isEmpty() && !model.loading) {
            item(key = "empty") {
                Text(if (searching) "Nothing found" else "Nothing here", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) = Text(
    text,
    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    color = MaterialTheme.colorScheme.primary,
    fontSize = 14.sp,
    fontWeight = FontWeight.SemiBold,
)

@Composable
private fun ConnectPage() {
    val context = LocalContext.current
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("ps-spotify", fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
        if (!Library.client.configured) {
            Text("This build has no Spotify client ID. Set spotifyFoldersClientId in gradle.properties and build again.")
        } else {
            Text("Sign in to see your albums and playlists. Playing music needs Spotify Premium.")
            Button(onClick = { Library.client.signIn(context) }) { Text("Connect Spotify") }
        }
    }
}

/** The path to the current folder, with each part leading there, and what can be done here. */
@Composable
private fun TitleBar(model: Model, onPicture: (Folder) -> Unit) {
    var naming by rememberSaveable { mutableStateOf(false) }
    val scroll = rememberScrollState()
    LaunchedEffect(model.current, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
    Row(Modifier.padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(scroll), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { model.go(TOP) }) { Text("Library", fontSize = 18.sp) }
            for (folder in model.folders.path(model.current)) {
                Text("›")
                TextButton(onClick = { model.go(folder.id) }) { Text(folder.name, fontSize = 18.sp) }
            }
        }
        TextButton(onClick = { naming = true }) { Text("New folder") }
        val folder = model.folders.find(model.current)
        if (folder != null) FolderMenu(model, folder, onPicture) else LibraryMenu(model)
    }
    if (naming) {
        NameDialog("New folder", "", "Create", onClose = { naming = false }) { model.createFolder(it, model.current) }
    }
}

@Composable
private fun SelectionBar(model: Model, listing: Listing) {
    Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { model.selection = Selection() }) { Text("Cancel") }
        Text("${model.selection.size} selected", Modifier.weight(1f), maxLines = 1)
        // Not the folders: usually the point is to move things into them
        TextButton(onClick = {
            model.selection = model.selection.copy(uris = model.selection.uris + listing.items.map { it.uri })
        }) { Text("Select all") }
        Button(onClick = { model.moving = model.selection }) { Text("Move") }
    }
}

@Composable
private fun LibraryMenu(model: Model) {
    var asking by rememberSaveable { mutableStateOf("") }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) {
        if (it != null) model.export(it)
    }
    // Any type: file managers disagree about what a .json file is
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) model.import(it)
    }
    Menu(
        "More",
        "Refresh from Spotify" to { model.refresh() },
        "Folder style" to { asking = "style" },
        "Export folders" to { export.launch("ps-spotify-folders.json") },
        "Import folders" to {
            if (model.folders.folders.isEmpty()) import.launch(arrayOf("*/*")) else asking = "import"
        },
        "Disconnect Spotify" to { asking = "disconnect" },
    )
    if (asking == "style") {
        AlertDialog(
            onDismissRequest = { asking = "" },
            title = { Text("Folder style") },
            text = {
                Column {
                    for ((label, tiles) in listOf("List" to false, "Tiles with large pictures" to true)) {
                        Row(
                            Modifier.fillMaxWidth().selectable(model.tiles == tiles, role = Role.RadioButton) {
                                model.showTiles(tiles)
                                asking = ""
                            }.padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            RadioButton(model.tiles == tiles, onClick = null)
                            Text(label)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { asking = "" }) { Text("Cancel") } },
        )
    }
    if (asking == "import") {
        AlertDialog(
            onDismissRequest = { asking = "" },
            title = { Text("Replace your folders?") },
            text = { Text("The folders in the file take the place of the ones you have now.") },
            confirmButton = {
                Button(onClick = {
                    asking = ""
                    import.launch(arrayOf("*/*"))
                }) { Text("Choose file") }
            },
            dismissButton = { TextButton(onClick = { asking = "" }) { Text("Cancel") } },
        )
    }
    if (asking == "disconnect") {
        var deleteFolders by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { asking = "" },
            title = { Text("Disconnect Spotify?") },
            text = {
                Column {
                    Text("Nothing changes in Spotify itself.")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(deleteFolders, onCheckedChange = { deleteFolders = it })
                        Text("Also delete my folders")
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    asking = ""
                    model.disconnect(deleteFolders)
                }) { Text("Disconnect") }
            },
            dismissButton = { TextButton(onClick = { asking = "" }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun FolderMenu(model: Model, folder: Folder, onPicture: (Folder) -> Unit, small: Boolean = false) {
    var renaming by rememberSaveable { mutableStateOf(false) }
    Menu(
        "Options for ${folder.name}",
        "Rename" to { renaming = true },
        "Choose picture" to { onPicture(folder) },
        *(if (folder.picture == null) emptyArray() else arrayOf("Remove picture" to { model.removePicture(folder) })),
        "Move" to { model.moving = Selection(folders = setOf(folder.id)) },
        "Delete folder, keep contents" to { model.deleteFolder(folder) },
        small = small,
    )
    if (renaming) {
        NameDialog("Rename folder", folder.name, "Rename", onClose = { renaming = false }) { model.renameFolder(folder, it) }
    }
}

@Composable
private fun Menu(label: String, vararg entries: Pair<String, () -> Unit>, small: Boolean = false) {
    var open by remember { mutableStateOf(false) }
    Box {
        if (small) { // an IconButton always takes up 48 dp
            Box(Modifier.size(24.dp).clip(CircleShape).clickable { open = true }, contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_more), label, Modifier.size(14.dp))
            }
        } else {
            IconButton(onClick = { open = true }) { Icon(painterResource(R.drawable.ic_more), label) }
        }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            for ((text, action) in entries) {
                DropdownMenuItem(text = { Text(text) }, onClick = {
                    open = false
                    action()
                })
            }
        }
    }
}

@Composable
fun NameDialog(title: String, initial: String, button: String, onClose: () -> Unit, onName: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = {
            OutlinedTextField(name, { name = it }, Modifier.focusRequester(focus), label = { Text("Name") }, singleLine = true)
        },
        confirmButton = {
            Button(enabled = name.isNotBlank(), onClick = {
                onClose()
                onName(name)
            }) { Text(button) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}

/** A folder, album or playlist. [selected] is null unless things are being selected. */
@Composable
private fun Line(
    title: String,
    detail: String,
    selected: Boolean?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    picture: @Composable () -> Unit,
    action: @Composable () -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth()
            .background(if (selected == true) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .combinedClickable(onLongClickLabel = "Select", onLongClick = onLongClick, onClick = onClick)
            .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        picture()
        Column(Modifier.weight(1f)) {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Detail(detail)
        }
        if (selected != null) Checkbox(selected, onCheckedChange = null, Modifier.padding(12.dp)) else action()
    }
}

@Composable
fun Detail(text: String, lines: Int = 1) = Text(
    text,
    fontSize = 12.sp,
    lineHeight = 16.sp,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    maxLines = lines,
    overflow = TextOverflow.Ellipsis,
)

@Composable
fun FolderIcon() = Icon(
    painterResource(R.drawable.ic_folder), null, Modifier.size(48.dp).padding(6.dp), tint = MaterialTheme.colorScheme.primary,
)

/** A folder as a large square picture, with its name and the number of things inside below. */
@Composable
private fun FolderTile(
    model: Model,
    folder: Folder,
    inside: Int,
    selecting: Boolean,
    onPicture: (Folder) -> Unit,
    modifier: Modifier,
) {
    val selected = folder.id in model.selection.folders
    Column(
        modifier.clip(RoundedCornerShape(8.dp))
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .combinedClickable(
                onLongClickLabel = "Select",
                onLongClick = { model.selection = model.selection.toggle(folder) },
                onClick = { if (selecting) model.selection = model.selection.toggle(folder) else model.go(folder.id) },
            ),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
            val file = remember(folder.picture) { model.pictureFile(folder) }
            if (file != null) {
                AsyncImage(file, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else {
                Icon(
                    painterResource(R.drawable.ic_folder), null, Modifier.fillMaxSize(0.6f).align(Alignment.Center),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            // On a dark disc, to be visible on any picture
            Box(Modifier.align(Alignment.TopEnd).padding(4.dp).background(Color.Black.copy(alpha = 0.6f), CircleShape)) {
                if (selecting) {
                    Checkbox(selected, onCheckedChange = null, Modifier.padding(4.dp))
                } else {
                    FolderMenu(model, folder, onPicture, small = true)
                }
            }
        }
        Row(Modifier.padding(4.dp)) {
            Text(folder.name, Modifier.weight(1f, fill = false).alignByBaseline(), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(" ($inside)", Modifier.alignByBaseline(), fontSize = 10.sp, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** The picture the user chose, or the plain icon. */
@Composable
fun FolderPicture(model: Model, folder: Folder) {
    val file = remember(folder.picture) { model.pictureFile(folder) } ?: return FolderIcon()
    AsyncImage(file, null, Modifier.size(48.dp).clip(RoundedCornerShape(4.dp)), contentScale = ContentScale.Crop)
}

@Composable
fun Cover(item: Item, size: Dp) {
    val shape = Modifier.size(size).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)
    AsyncImage(item.cover, null, shape, contentScale = ContentScale.Crop)
}
