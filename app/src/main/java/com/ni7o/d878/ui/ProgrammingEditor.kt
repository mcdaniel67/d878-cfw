package com.ni7o.d878.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** Keep review and write actions visible while the editor content scrolls. */
@Composable
internal fun ProgrammingEditor(
    title: String,
    subtitle: String,
    reviewing: Boolean,
    enabled: Boolean,
    busy: Boolean,
    note: String?,
    onClose: () -> Unit,
    onEdit: () -> Unit,
    onConfirm: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val back = { if (!busy) { if (reviewing) onEdit() else onClose() } }
    Dialog(onDismissRequest = back, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = Palette.bg) {
            Column(Modifier.fillMaxSize().imePadding()) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 10.dp, end = 20.dp, top = 8.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(enabled = !busy, onClick = onClose) { Icon(Icons.Rounded.Close, "Close editor") }
                    Column(Modifier.weight(1f).padding(start = 8.dp)) {
                        Text(subtitle, style = MaterialTheme.typography.labelMedium, color = Palette.dim)
                        Text(title, style = MaterialTheme.typography.headlineSmall)
                    }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth()) else HorizontalDivider(color = Palette.line)
                Column(Modifier.weight(1f).padding(horizontal = 20.dp), content = content)
                if (note != null) Text(note, Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodyMedium, color = Palette.amber)
                HorizontalDivider(color = Palette.line)
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                ) {
                    TextButton(enabled = !busy, onClick = back) { Text(if (reviewing) "Back to edit" else "Cancel") }
                    Button(enabled = enabled && !busy, onClick = onConfirm) {
                        Text(if (reviewing) "Write to radio" else "Review changes")
                    }
                }
            }
        }
    }
}
