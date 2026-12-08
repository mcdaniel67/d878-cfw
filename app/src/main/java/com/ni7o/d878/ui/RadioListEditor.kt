package com.ni7o.d878.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ni7o.d878.MemoryDirectory
import com.ni7o.d878.RadioList
import com.ni7o.d878.RadioListChange
import com.ni7o.d878.RadioListKind
import com.ni7o.d878.RadioListMember

@Composable
internal fun RadioListEditor(directory: MemoryDirectory, list: RadioList) {
    val loaded = directory.members.size == list.count
    val draft = remember(list, loaded) { mutableStateListOf<RadioListMember>().apply { if (loaded) addAll(directory.members) } }
    val edits = remember(list) { mutableStateListOf<DraftListEdit>() }
    var name by remember(list) { mutableStateOf(list.name) }
    var rename by remember(list) { mutableStateOf(false) }
    var review by remember(list) { mutableStateOf(false) }
    var pickMember by remember(list) { mutableStateOf(false) }
    val busy = directory.loading.value
    val editable = loaded && !busy && edits.size < 12
    val limit = list.kind.capacity
    val validName = name != list.name && name.isNotBlank() && name.all { it in ' '..'~' }
    val changed = if (rename) validName else loaded && draft.toList() != directory.members.toList()

    fun move(position: Int, destination: Int) {
        if (!editable || destination !in draft.indices) return
        val member = draft.removeAt(position)
        draft.add(destination, member)
        edits += DraftListEdit(RadioListChange(3, position, destination), "Move ${member.name} to position ${destination + 1}")
    }

    val listLabel = when (list.kind) {
        RadioListKind.ZONE -> "Zone"
        RadioListKind.SCAN -> "Scan list"
        RadioListKind.GROUP -> "Receive group"
    }
    ProgrammingEditor(
        title = if (review) "Review changes" else list.name,
        subtitle = if (review) list.name else listLabel,
        reviewing = review, enabled = changed, busy = busy, note = directory.note.value,
        onClose = directory::closeList, onEdit = { review = false },
        onConfirm = {
            when {
                !review -> review = true
                rename -> directory.renameList(name)
                else -> directory.saveMembers(edits.map { it.change })
            }
        },
    ) {
        if (!review && loaded) {
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !rename, enabled = !busy, onClick = { rename = false }, label = { Text("Members") })
                FilterChip(selected = rename, enabled = !busy, onClick = { rename = true }, label = { Text("Rename") })
            }
        }
        if (loaded && rename) {
            if (review) Text("${list.name} → $name", Modifier.padding(top = 16.dp))
            else OutlinedTextField(name, { name = it.take(16) }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                label = { Text("Name") }, singleLine = true)
        } else if (loaded) {
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                val number = draft.size
                val unit = if (number == 1) "member" else "members"
                Text("$number $unit", Modifier.weight(1f), color = Palette.dim, style = MaterialTheme.typography.labelLarge)
                if (!review) {
                    if (edits.isNotEmpty()) TextButton(enabled = !busy, onClick = {
                        edits.clear()
                        draft.clear()
                        draft.addAll(directory.members)
                    }) { Text("Reset") }
                    TextButton(enabled = editable && draft.size < limit, onClick = { pickMember = true }) {
                        Text("Add member")
                    }
                }
            }
            if (!review && edits.size == 12) Text("Review and save this batch to continue editing.",
                color = Palette.amber, style = MaterialTheme.typography.bodySmall)
            if (review) {
                LazyColumn(contentPadding = PaddingValues(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(edits) { edit ->
                        Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = Palette.surface) {
                            Text(edit.description, Modifier.padding(14.dp), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            } else {
                LazyColumn(contentPadding = PaddingValues(bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    itemsIndexed(draft) { index, member ->
                        Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = Palette.surface) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(member.name, Modifier.weight(1f).padding(start = 14.dp, top = 8.dp, bottom = 8.dp),
                                    style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                IconButton(enabled = editable && index > 0, onClick = { move(index, index - 1) }) {
                                    Icon(Icons.Rounded.KeyboardArrowUp, "Move ${member.name} up")
                                }
                                IconButton(enabled = editable && index < draft.lastIndex, onClick = { move(index, index + 1) }) {
                                    Icon(Icons.Rounded.KeyboardArrowDown, "Move ${member.name} down")
                                }
                                IconButton(enabled = editable && (list.kind != RadioListKind.ZONE || draft.size > 1), onClick = {
                                    edits += DraftListEdit(RadioListChange(2, index, member.id), "Remove ${member.name}")
                                    draft.removeAt(index)
                                }) {
                                    Icon(Icons.Rounded.RemoveCircleOutline, "Remove ${member.name}")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (pickMember) {
        val alreadyAdded = draft.map { it.id }.toSet()
        val close: () -> Unit = {
            pickMember = false
            directory.closeCandidates()
            directory.contactResult.value = null
        }
        val select: (RadioListMember) -> Unit = { member ->
            edits += DraftListEdit(RadioListChange(1, draft.size, member.id), "Add ${member.name}")
            draft += member
            close()
        }
        if (list.kind == RadioListKind.GROUP) GroupContactPicker(directory, alreadyAdded, close, select)
        else ListMemberPicker(directory, alreadyAdded, close, select)
    }
}

private data class DraftListEdit(val change: RadioListChange, val description: String)

@Composable
private fun GroupContactPicker(directory: MemoryDirectory, alreadyAdded: Set<Int>, close: () -> Unit, select: (RadioListMember) -> Unit) {
    var number by remember { mutableStateOf("") }
    val id = number.toIntOrNull()?.takeIf { it in 1..0xffffff }
    val result = directory.contactResult.value
    val busy = directory.loading.value
    AlertDialog(
        onDismissRequest = { if (!busy) close() },
        title = { Text("Add a saved talkgroup") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(number, {
                    number = it.filter(Char::isDigit).take(8)
                    directory.contactResult.value = null
                }, enabled = !busy, label = { Text("Talkgroup ID") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                result?.let { Text(if (it.id in alreadyAdded) "${it.name} is already in this list." else it.name) }
                directory.note.value?.let { Text(it, color = Palette.dim) }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && id != null && (result == null || result.id !in alreadyAdded), onClick = {
                if (result != null) select(result) else if (id != null) directory.lookupGroup(id)
            }) { Text(if (result == null) "Find on radio" else "Add member") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = close) { Text("Cancel") } },
    )
}

@Composable
private fun ListMemberPicker(directory: MemoryDirectory, alreadyAdded: Set<Int>, close: () -> Unit, select: (RadioListMember) -> Unit) {
    val source = directory.candidateZone.value
    var query by remember(source?.id) { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(source?.name ?: "Choose a source zone") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (source != null) TextButton(onClick = directory::closeCandidates) { Text("Choose another zone") }
                OutlinedTextField(query, { query = it }, label = { Text(if (source == null) "Search zones" else "Search memories") },
                    singleLine = true)
                if (directory.loading.value) LinearProgressIndicator(Modifier.fillMaxWidth())
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    if (source == null) {
                        items(directory.zones.filter { it.name.contains(query, ignoreCase = true) }, key = { it.id }) { zone ->
                            TextButton(onClick = { directory.loadCandidates(zone) }) { Text(zone.name) }
                        }
                    } else {
                        items(directory.candidates.distinctBy { it.id }.filter {
                            it.id !in alreadyAdded && it.name.contains(query, ignoreCase = true)
                        }, key = { it.id }) { channel ->
                            TextButton(onClick = { select(RadioListMember(channel.id, channel.name)) }) { Text(channel.name) }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text("Cancel") } },
    )
}
