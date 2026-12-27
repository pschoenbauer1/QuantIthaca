package com.quantithaca.psfolders

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.Collator

/** All folders in tree order with their depth, except those inside the [moving] ones. */
fun targets(folders: Folders, moving: Set<Int>): List<Pair<Folder, Int>> {
    val collator = Collator.getInstance()
    fun below(id: Int, depth: Int): List<Pair<Folder, Int>> =
        folders.children(id).filter { it.id !in moving }.sortedWith { a, b -> collator.compare(a.name, b.name) }
            .flatMap { listOf(it to depth) + below(it.id, depth + 1) }
    return below(TOP, 0)
}

/** Choosing where [what] goes: tapping a folder moves it there. */
@Composable
fun MovePage(model: Model, what: Selection) {
    val folders = model.folders
    /** The folder in which a new one is being named. */
    var namingIn by rememberSaveable { mutableStateOf<Int?>(null) }
    val targets = remember(folders, what) { targets(folders, what.folders) }
    val recent = folders.recent.filter { folders.canMove(what.folders, it) }
    BackHandler { model.moving = null }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (what.size == 1) "Move to" else "Move ${what.size} items to",
                Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
            )
            TextButton(onClick = { model.moving = null }) { Text("Cancel") }
        }
        LazyColumn {
            // With few folders, all are in view anyway
            if (targets.size > 8 && recent.isNotEmpty()) {
                item { Heading("Recently used") }
                items(recent, key = { "recent $it" }) { id ->
                    Target(folders.pathText(id), 0, { folders.find(id)?.let { FolderPicture(model, it) } }, onClick = { model.moveTo(id) })
                }
                item { Heading("All folders") }
            }
            item {
                Target("Library (unsorted)", 0, { FolderIcon() }, onClick = { model.moveTo(TOP) }, onNew = { namingIn = TOP })
            }
            items(targets, key = { it.first.id }) { (folder, depth) ->
                Target(
                    folder.name, depth + 1, { FolderPicture(model, folder) },
                    onClick = { model.moveTo(folder.id) },
                    onNew = { namingIn = folder.id },
                )
            }
        }
    }
    namingIn?.let { parent ->
        val title = if (parent == TOP) "New folder" else "New folder in ${folders.find(parent)?.name}"
        NameDialog(title, "", "Create and move", onClose = { namingIn = null }) { model.moveTo(parent, newFolder = it) }
    }
}

@Composable
private fun Heading(text: String) = Text(text, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), fontWeight = FontWeight.SemiBold)

@Composable
private fun Target(
    name: String,
    depth: Int,
    picture: @Composable () -> Unit,
    onClick: () -> Unit,
    onNew: (() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = (12 + 20 * depth.coerceAtMost(6)).dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        picture()
        Text(name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (onNew != null) {
            TextButton(onClick = onNew, Modifier.semantics { contentDescription = "New folder in $name" }) { Text("+ New") }
        }
    }
}
