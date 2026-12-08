package com.ni7o.d878.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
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
    val edits = remember(list) { mutableStateListOf<RadioListChange>() }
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
        draft.add(destination, draft.removeAt(position))
        edits += RadioListChange(3, position, destination)
    }

    AlertDialog(
        onDismissRequest = { if (!busy) directory.closeList() },
        title = { Text(if (review) "Review changes" else list.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!review && loaded) {
                    Row {
                        TextButton(enabled = rename && !busy, onClick = { rename = false }) { Text("Members") }
                        TextButton(enabled = !rename && !busy, onClick = { rename = true }) { Text("Rename") }
                    }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (loaded && rename) {
                    if (review) Text("Rename ${list.name} to $name")
                    else OutlinedTextField(name, { name = it.take(16) }, label = { Text("Name") }, singleLine = true)
                } else if (loaded) {
                    Text("${draft.size} members")
                    if (!review) {
                        Row {
                            TextButton(enabled = editable && draft.size < limit, onClick = { pickMember = true }) {
                                Text("Add member")
                            }
                            if (edits.isNotEmpty()) TextButton(enabled = !busy, onClick = {
                                edits.clear()
                                draft.clear()
                                draft.addAll(directory.members)
                            }) { Text("Reset") }
                        }
                        if (edits.size == 12) Text("Review and save this batch to continue editing.")
                    }
                    LazyColumn(Modifier.heightIn(max = 310.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        itemsIndexed(draft) { index, member ->
                            Column {
                                Text(member.name, style = MaterialTheme.typography.titleSmall)
                                if (!review) Row {
                                    TextButton(enabled = editable && index > 0, onClick = { move(index, index - 1) }) { Text("Up") }
                                    TextButton(enabled = editable && index < draft.lastIndex, onClick = { move(index, index + 1) }) { Text("Down") }
                                    TextButton(enabled = editable && (list.kind != RadioListKind.ZONE || draft.size > 1), onClick = {
                                        edits += RadioListChange(2, index, member.id)
                                        draft.removeAt(index)
                                    }) { Text("Remove") }
                                }
                            }
                        }
                    }
                }
                directory.note.value?.let { Text(it, color = Palette.dim) }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && changed, onClick = {
                when {
                    !review -> review = true
                    rename -> directory.renameList(name)
                    else -> directory.saveMembers(edits)
                }
            }) { Text(if (review) "Write to radio" else "Review changes") }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = { if (review) review = false else directory.closeList() }) {
                Text(if (review) "Edit" else "Cancel")
            }
        },
    )

    if (pickMember) {
        val alreadyAdded = draft.map { it.id }.toSet()
        val close: () -> Unit = {
            pickMember = false
            directory.closeCandidates()
            directory.contactResult.value = null
        }
        val select: (RadioListMember) -> Unit = { member ->
            edits += RadioListChange(1, draft.size, member.id)
            draft += member
            close()
        }
        if (list.kind == RadioListKind.GROUP) GroupContactPicker(directory, alreadyAdded, close, select)
        else ListMemberPicker(directory, alreadyAdded, close, select)
    }
}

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
