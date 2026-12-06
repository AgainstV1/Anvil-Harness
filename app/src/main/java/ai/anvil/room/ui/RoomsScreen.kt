package ai.anvil.room.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ai.anvil.room.model.Room

@Composable
fun RoomsScreen(vm: AppViewModel, onOpenRoom: (String) -> Unit) {
    var editing by remember { mutableStateOf<Room?>(null) }

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(onClick = { editing = vm.newRoom() }) { Text("+") }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(vm.state.rooms, key = { it.id }) { room ->
                val members = room.memberIds.mapNotNull { id ->
                    vm.state.bots.firstOrNull { it.id == id }
                }
                Card(
                    modifier = Modifier.fillMaxWidth().clickable { onOpenRoom(room.id) }
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Text(room.name, style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            members.forEach { BotAvatar(it.name, it.color, 22) }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "${members.size} bots · ${room.messages.size} messages",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                        )
                    }
                }
            }
        }
    }

    val current = editing
    if (current != null) {
        RoomEditor(vm, current, onDismiss = { editing = null })
    }
}

@Composable
private fun RoomEditor(vm: AppViewModel, initial: Room, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(initial.name) }
    var selected by remember { mutableStateOf(initial.memberIds.toSet()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Room") },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true,
                )
                Spacer(Modifier.height(12.dp))
                Text("Who is in the room", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(4.dp))
                Column(
                    Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState())
                ) {
                    vm.state.bots.forEach { bot ->
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .clickable {
                                    selected = if (bot.id in selected) {
                                        selected - bot.id
                                    } else {
                                        selected + bot.id
                                    }
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = bot.id in selected,
                                onCheckedChange = { checked ->
                                    selected = if (checked) selected + bot.id else selected - bot.id
                                },
                            )
                            Spacer(Modifier.width(8.dp))
                            BotAvatar(bot.name, bot.color, 24)
                            Spacer(Modifier.width(8.dp))
                            Text(bot.name)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                vm.upsertRoom(
                    initial.copy(
                        name = name.ifBlank { "Room" },
                        memberIds = selected.toList(),
                    )
                )
                onDismiss()
            }) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
