package com.ni7o.d878.ui

import android.location.Location
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ni7o.d878.FmMemoryPreset
import com.ni7o.d878.Gps
import com.ni7o.d878.RepeaterBook

@Composable
internal fun NearbyRepeaters(location: Location?, close: () -> Unit, pick: (FmMemoryPreset) -> Unit) {
    val context = LocalContext.current
    val fresh = location?.takeIf { Gps.ageMs(it) in 0..120_000 }
    var origin by remember { mutableStateOf(fresh) }
    var result by remember { mutableStateOf<RepeaterBook.Result?>(null) }
    LaunchedEffect(origin) {
        result = null
        result = RepeaterBook.load(context, origin?.latitude, origin?.longitude)
    }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = Palette.bg) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Nearby FM repeaters", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                    TextButton(onClick = close) { Text("Close") }
                }
                Text(
                    if (origin == null) "Using your last search in RepeaterBook"
                    else "Using your phone’s location and RepeaterBook filters",
                    color = Palette.dim, style = MaterialTheme.typography.bodyMedium,
                )
                if (origin == null && fresh != null) {
                    FilterChip(selected = false, onClick = { origin = fresh }, label = { Text("Use phone location") })
                }
                when (val list = result) {
                    null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    RepeaterBook.Result.MissingApp -> Text("Install the RepeaterBook Android app and activate RepeaterBook Connect.")
                    RepeaterBook.Result.ConnectRequired -> Text("Activate RepeaterBook Connect in the RepeaterBook app to browse repeaters here.")
                    RepeaterBook.Result.Unavailable -> Text("Open RepeaterBook and check your Connect subscription and downloaded data.")
                    is RepeaterBook.Result.Matches -> {
                        if (list.entries.isEmpty()) Text("No compatible FM results. Check your filters and downloads in RepeaterBook.")
                        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(list.entries) { entry ->
                                val repeater = entry.preset
                                Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = Palette.surface) {
                                    Column(
                                        Modifier.clickable { pick(repeater) }.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(repeater.name, style = MaterialTheme.typography.titleSmall)
                                        Text("${mhzLabel(repeater.rx)} MHz · ${entry.place}".trimEnd(' ', '·'),
                                            color = Palette.dim, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                        Text("Data courtesy of RepeaterBook.com.", color = Palette.dim, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
